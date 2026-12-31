package io.github.hazymorning.ginko.ha

import android.os.SystemClock
import io.github.hazymorning.ginko.data.obj
import io.github.hazymorning.ginko.data.text
import io.github.hazymorning.ginko.settings.HomeAssistantSettings
import io.github.hazymorning.ginko.settings.SettingsStore
import io.github.hazymorning.ginko.template.HaActionPolicy
import io.github.hazymorning.ginko.template.TemplateFeatures
import io.github.hazymorning.ginko.widget.WidgetAction
import java.net.HttpURLConnection.HTTP_NOT_FOUND
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

data class HaEntity(val entityId: String, val name: String, val deviceClass: String? = null) {
    val domain: String get() = entityId.substringBefore('.')
}

sealed interface HaRender {
    data class Ready(val document: HaDocument) : HaRender

    data object NotConfigured : HaRender

    data class Failed(val error: HaError) : HaRender
}

data class HaDocument(
    val html: String,
    val homeAssistant: Boolean = false,
    val problem: HaError? = null,
    private val answerEndLine: Int = 0,
    private val lineShift: Int = 0,
) {
    /** Home Assistant's answer can have fewer or more lines than the Jinja it replaces, which moves all that follow. */
    fun lineInTemplate(line: Int): Int = if (line >= answerEndLine) line + lineShift else line
}

class HomeAssistant(private val settings: SettingsStore, private val http: HaHttp) {
    private val client = HaClient(http)
    private val actions = HaActions(client)
    private val signIn = HaSignIn(http, client)
    private val live = HaLiveTemplates(http, ::connection)
    val images = HaImages(client) { runBlocking { connection() } }

    @Volatile
    private var decrypted: Pair<HomeAssistantSettings, HaConnection>? = null

    private val followedRenders = ConcurrentHashMap<String, Pair<Long, HaRender.Ready>>()
    private val changes = ConcurrentHashMap<String, Long>()

    private val optional = OptionalRenders(SystemClock::elapsedRealtime)

    suspend fun connection(): HaConnection? {
        val stored = settings.current().homeAssistant
        val previous = decrypted
        if (previous != null) {
            if (previous.first == stored) return previous.second
            forget()
        }
        // A token that cannot be read now may be readable the next time.
        val connection = stored?.let { withContext(Dispatchers.IO) { connectionOf(it) } } ?: return null
        decrypted = stored to connection
        return connection
    }

    /** Nothing that came from Home Assistant stays in memory longer than the connection to it. */
    private fun forget() {
        decrypted = null
        followedRenders.clear()
        optional.clear()
        images.clear()
    }

    suspend fun follow(templates: Set<String>, onChange: (String) -> Unit) {
        try {
            live.follow(templates) { template ->
                changes.merge(template, 1, Long::plus)
                optional.reachable()
                onChange(template)
            }
        } finally {
            followedRenders.keys.removeAll(templates)
        }
    }

    suspend fun check(connection: HaConnection): HaResult<Unit> = client.check(connection)

    suspend fun signIn(baseUrl: HttpUrl, code: String, clientName: String): HaResult<String> =
        signIn.complete(baseUrl, code, clientName).then { signedIn ->
            store(baseUrl, signedIn.token, signedIn.userName)
            HaResult.Ok(signedIn.userName)
        }

    suspend fun store(baseUrl: HttpUrl, token: String, userName: String?) {
        val encrypted = withContext(Dispatchers.IO) { TokenCipher.encrypt(token) }
        settings.setHomeAssistant(HomeAssistantSettings(baseUrl.toString(), encrypted, userName))
        forget()
    }

    suspend fun signOut(): Boolean {
        val stored = settings.current().homeAssistant ?: return true
        val connection = connection()
        val revoked = stored.userName == null || (connection != null && signIn.revokeToken(connection))
        settings.setHomeAssistant(null)
        forget()
        return revoked
    }

    suspend fun document(
        template: String,
        features: TemplateFeatures,
        allowed: Boolean,
        retryNow: Boolean = false,
    ): HaRender = when {
        !features.homeAssistant -> HaRender.Ready(HaDocument(template))
        features.homeAssistantOptional -> HaRender.Ready(renderOptional(template, allowed, retryNow))
        else -> render(template)
    }

    private suspend fun render(template: String): HaRender {
        val connection = connection() ?: return HaRender.NotConfigured
        val change = changes[template] ?: 0L
        followedRenders[template]?.let { (renderedChange, result) ->
            if (renderedChange == change && live.isFollowing(template)) return result
        }
        val jinja = JinjaRegion.of(template) ?: return HaRender.Ready(HaDocument(template, homeAssistant = true))
        return when (val result = client.renderTemplate(connection, jinja.request, TemplateVariables.of(template))) {
            is HaResult.Ok -> {
                optional.reachable()
                val fresh = HaRender.Ready(jinja.splice(result.value))
                if (live.isFollowing(template)) followedRenders[template] = change to fresh
                fresh
            }

            is HaResult.Failed -> {
                if (result.error is HaError.Unreachable) optional.unreachable(result.error)
                HaRender.Failed(result.error)
            }
        }
    }

    private suspend fun renderOptional(template: String, allowed: Boolean, retryNow: Boolean): HaDocument {
        if (!allowed || connection() == null) return HaDocument(template)
        if (!retryNow) optional.pause()?.let { error -> return optional.fallback(template, error) }
        return when (val result = render(template)) {
            is HaRender.Ready -> {
                optional.rendered(template, result.document)
                result.document
            }

            HaRender.NotConfigured -> HaDocument(template)

            is HaRender.Failed -> optional.fallback(template, result.error)
        }
    }

    suspend fun call(action: WidgetAction.CallHomeAssistant): HaResult<Unit> {
        val connection = connection() ?: return HaResult.Failed(HaError.Unauthorized)
        return actions.call(connection, action.domain, action.service, action.callData)
    }

    suspend fun inspected(entityId: String): HaActionPolicy.Inspected? {
        val connection = connection() ?: return null
        return when (val state = client.state(connection, entityId)) {
            is HaResult.Ok -> {
                val attributes = state.value.obj("attributes")
                val members =
                    when (val ids = attributes?.get("entity_id")) {
                        is JsonArray -> ids.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                        is JsonPrimitive -> listOfNotNull(ids.contentOrNull)
                        else -> emptyList()
                    }
                HaActionPolicy.Inspected(
                    attributes?.text("device_class").orEmpty(),
                    members.map(String::lowercase),
                )
            }

            // Missing entity: nothing to act on; a classless cover stays secure.
            is HaResult.Failed ->
                HaActionPolicy.Inspected("", emptyList()).takeIf { state.error == HaError.Http(HTTP_NOT_FOUND) }
        }
    }

    suspend fun entities(): HaResult<List<HaEntity>> {
        val connection = connection() ?: return HaResult.Failed(HaError.Unauthorized)
        return HaSocket.use(http, connection) { socket ->
            when (val states = socket.request("get_states")["result"]) {
                is JsonArray -> HaResult.Ok(states.mapNotNull(::entityOf).sortedBy { it.entityId })
                else -> HaResult.Failed(HaError.UnexpectedAnswer)
            }
        }
    }

    private fun connectionOf(stored: HomeAssistantSettings): HaConnection? {
        val url = stored.url.toHttpUrlOrNull() ?: return null
        val token = TokenCipher.decrypt(stored.encryptedToken) ?: return null
        return HaConnection(url, token)
    }

    private fun entityOf(element: JsonElement): HaEntity? {
        val state = element as? JsonObject ?: return null
        val entityId = state.text("entity_id") ?: return null
        val attributes = state.obj("attributes")
        return HaEntity(entityId, attributes?.text("friendly_name") ?: entityId, attributes?.text("device_class"))
    }

    companion object {
        /** Lights that were on before the last "all lights off". */
        const val LIGHTS_BEFORE_SCENE = "scene.${HaActions.LIGHTS_BEFORE_ID}"
    }
}
