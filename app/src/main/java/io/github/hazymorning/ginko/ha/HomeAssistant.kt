package io.github.hazymorning.ginko.ha

import android.os.SystemClock
import io.github.hazymorning.ginko.settings.HomeAssistantSettings
import io.github.hazymorning.ginko.settings.SettingsStore
import io.github.hazymorning.ginko.template.HaActionPolicy
import io.github.hazymorning.ginko.template.TemplateFeatures
import io.github.hazymorning.ginko.widget.WidgetAction
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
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

data class HaDocument(val html: String, val homeAssistant: Boolean, val problem: HaError? = null)

class HomeAssistant(
    private val settings: SettingsStore,
    private val http: HaHttp,
    val localNetwork: LocalNetwork,
    scope: CoroutineScope,
) {
    private val client = HaClient(http, localNetwork)
    private val actions = HaActions(client)
    private val signIn = HaSignIn(http, localNetwork)
    val live = HaLiveTemplates(http, localNetwork, ::connection)

    private val current: StateFlow<HaConnection?> =
        settings.settings
            .map { it.homeAssistant?.let(::connectionOf) }
            .flowOn(Dispatchers.IO)
            .stateIn(scope, SharingStarted.Eagerly, null)

    val images = HaImages(client) { current.value }

    val configured: StateFlow<Boolean> =
        settings.settings.map { it.homeAssistant != null }.stateIn(scope, SharingStarted.Eagerly, false)

    @Volatile
    private var decrypted: Pair<HomeAssistantSettings, HaConnection>? = null

    private val rendered = ConcurrentHashMap<String, Pair<Long, HaRender.Ready>>()
    private val versions = ConcurrentHashMap<String, Long>()
    private val nextVersion = AtomicLong()

    private val optional = OptionalRenders(SystemClock::elapsedRealtime)

    suspend fun connection(): HaConnection? {
        val stored = settings.current().homeAssistant ?: return null
        val previous = decrypted
        previous?.let { (settings, connection) -> if (settings == stored) return connection }
        val connection = withContext(Dispatchers.IO) { connectionOf(stored) }
        // Keystore errors can be transient, so failures are not cached.
        if (connection != null) {
            if (previous != null) optional.clear()
            decrypted = stored to connection
        }
        return connection
    }

    fun changed(template: String) {
        versions[template] = nextVersion.incrementAndGet()
        rendered.remove(template)
        optional.reachable()
    }

    suspend fun check(connection: HaConnection): HaResult<Unit> = client.check(connection)

    suspend fun signIn(baseUrl: HttpUrl, code: String, clientName: String): HaResult<String> {
        val root = HaLoginPage.root(baseUrl)
        return when (val result = signIn.complete(root, code, clientName)) {
            is HaResult.Failed -> result

            is HaResult.Ok -> {
                store(root, result.value.token, result.value.userName)
                HaResult.Ok(result.value.userName)
            }
        }
    }

    suspend fun store(baseUrl: HttpUrl, token: String, userName: String?) {
        val encrypted = withContext(Dispatchers.IO) { TokenCipher.encrypt(token) }
        settings.setHomeAssistant(HomeAssistantSettings(baseUrl.toString(), encrypted, userName))
        optional.clear()
    }

    suspend fun signOut(): Boolean {
        val stored = settings.current().homeAssistant ?: return true
        val connection = connection()
        val revoked = stored.userName == null || (connection != null && signIn.revokeToken(connection))
        settings.setHomeAssistant(null)
        optional.clear()
        return revoked
    }

    suspend fun document(
        template: String,
        features: TemplateFeatures,
        allowed: Boolean,
        retryNow: Boolean = false,
    ): HaRender = when {
        !features.homeAssistant -> HaRender.Ready(HaDocument(template, homeAssistant = false))
        features.homeAssistantOptional -> HaRender.Ready(renderOptional(template, allowed, retryNow))
        else -> render(template)
    }

    private suspend fun render(template: String): HaRender {
        val connection = connection() ?: return HaRender.NotConfigured
        val version = versions[template] ?: 0L
        rendered[template]?.let { (renderedVersion, result) ->
            if (renderedVersion == version && live.isFollowing(template)) return result
        }
        val jinja = JinjaRegion.of(template) ?: return HaRender.Ready(HaDocument(template, homeAssistant = true))
        val result = client.renderTemplate(connection, jinja.request, TemplateVariables.of(template))
        return when (result) {
            is HaResult.Ok -> {
                optional.reachable()
                HaRender.Ready(HaDocument(jinja.splice(result.value), homeAssistant = true)).also { fresh ->
                    if (live.isFollowing(template) && (versions[template] ?: 0L) == version) {
                        rendered[template] = version to fresh
                    }
                }
            }

            is HaResult.Failed -> {
                if (result.error is HaError.Unreachable) optional.unreachable(result.error)
                HaRender.Failed(result.error)
            }
        }
    }

    private suspend fun renderOptional(template: String, allowed: Boolean, retryNow: Boolean): HaDocument {
        if (!allowed || connection() == null) return HaDocument(template, homeAssistant = false)
        if (!retryNow) optional.pause()?.let { error -> return optional.fallback(template, error) }
        return when (val result = render(template)) {
            is HaRender.Ready -> {
                optional.rendered(template, result.document.html)
                result.document
            }

            HaRender.NotConfigured -> HaDocument(template, homeAssistant = false)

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
                        is JsonArray -> ids.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.lowercase() }
                        is JsonPrimitive -> listOfNotNull(ids.contentOrNull?.lowercase())
                        else -> emptyList()
                    }
                HaActionPolicy.Inspected(attributes?.text("device_class").orEmpty(), members)
            }

            // Missing entity: nothing to act on; a classless cover stays secure.
            is HaResult.Failed -> HaActionPolicy.Inspected("", emptyList()).takeIf { state.error == NOT_FOUND }
        }
    }

    suspend fun entities(): HaResult<List<HaEntity>> {
        val connection = connection() ?: return HaResult.Failed(HaError.Unauthorized)
        return coroutineScope {
            when (val opened = HaSocket.open(http, localNetwork, connection, this)) {
                is HaResult.Failed -> opened

                is HaResult.Ok -> {
                    val socket = opened.value
                    try {
                        when (val states = socket.request("get_states")["result"]) {
                            is JsonArray -> HaResult.Ok(states.mapNotNull(::entityOf).sortedBy { it.entityId })
                            else -> HaResult.Failed(HaError.UnexpectedAnswer)
                        }
                    } catch (error: HaSocket.HaSocketException) {
                        HaResult.Failed(HaError.Unreachable(error.message.orEmpty()))
                    } finally {
                        socket.close()
                    }
                }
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
        private val NOT_FOUND = HaError.Http(404)

        /** Lights that were on before the last "all lights off". */
        const val LIGHTS_BEFORE_SCENE = "scene.${HaActions.LIGHTS_BEFORE_ID}"

        fun escaped(template: String): String = "{% autoescape true %}$template{% endautoescape %}"
    }
}
