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

/** An entity for the editor's "HA action" picker. */
data class HaEntity(
    val entityId: String,
    val name: String,
    /** `device_class` from the entity's attributes, such as "garage" for a garage door. */
    val deviceClass: String? = null,
) {
    val domain: String get() = entityId.substringBefore('.')
}

/** What a template shows ([document]), or why Home Assistant could not render it. */
sealed interface HaRender {
    data class Ready(val document: HaDocument) : HaRender

    data object NotConfigured : HaRender

    data class Failed(val error: HaError) : HaRender
}

/** The document a template shows, and whether Home Assistant rendered it (`widget.homeAssistant`). */
data class HaDocument(
    val html: String,
    val homeAssistant: Boolean,
    /** Why Home Assistant did not render an optional template; it then shows an older render or its source. */
    val problem: HaError? = null,
)

/** Home Assistant for the rest of the app: configuration, templates, actions, entities and [images]. */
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

    /**
     * The current connection, kept in memory for the WebView's image loader thread, which cannot
     * wait for [connection].
     */
    private val current: StateFlow<HaConnection?> =
        settings.settings
            .map { it.homeAssistant?.let(::connectionOf) }
            // Decrypting talks to the keystore service; not on the main thread.
            .flowOn(Dispatchers.IO)
            .stateIn(scope, SharingStarted.Eagerly, null)

    val images = HaImages(client) { current.value }

    val configured: StateFlow<Boolean> =
        settings.settings.map { it.homeAssistant != null }.stateIn(scope, SharingStarted.Eagerly, false)

    /** The last decrypted connection with the settings it came from; decrypting talks to the keystore. */
    @Volatile
    private var decrypted: Pair<HomeAssistantSettings, HaConnection>? = null

    /**
     * Rendered templates of followed subscriptions, valid until the subscription reports a change
     * ([changed]); with the version of the template at the time the render started.
     */
    private val rendered = ConcurrentHashMap<String, Pair<Long, HaRender.Ready>>()
    private val versions = ConcurrentHashMap<String, Long>()
    private val nextVersion = AtomicLong()

    /** For templates that use Home Assistant only optionally. */
    private val optional = OptionalRenders(SystemClock::elapsedRealtime)

    /** Null when Home Assistant is not set up, or its token cannot be decrypted on this device. */
    suspend fun connection(): HaConnection? {
        val stored = settings.current().homeAssistant ?: return null
        val previous = decrypted
        previous?.let { (settings, connection) -> if (settings == stored) return connection }
        val connection = withContext(Dispatchers.IO) { connectionOf(stored) }
        // A failed decryption may be a passing keystore error; the next call tries again.
        if (connection != null) {
            // Settings changed since the last connection: what optional templates kept is from the old one.
            if (previous != null) optional.clear()
            decrypted = stored to connection
        }
        return connection
    }

    /**
     * A followed template's output may have changed; the next render asks Home Assistant again,
     * also for optional templates that skipped it after an unreachable server.
     */
    fun changed(template: String) {
        versions[template] = nextVersion.incrementAndGet()
        rendered.remove(template)
        optional.reachable()
    }

    suspend fun check(connection: HaConnection): HaResult<Unit> = client.check(connection)

    /**
     * Completes a sign-in on the Home Assistant login page and stores the resulting token for
     * [baseUrl]; returns the name of the account.
     */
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

    /** Stores the connection; the token is encrypted with a key from the Android Keystore. */
    suspend fun store(baseUrl: HttpUrl, token: String, userName: String?) {
        val encrypted = withContext(Dispatchers.IO) { TokenCipher.encrypt(token) }
        settings.setHomeAssistant(HomeAssistantSettings(baseUrl.toString(), encrypted, userName))
        optional.clear()
    }

    /**
     * Forgets the connection. A token the app created itself is deleted in Home Assistant as well;
     * false if that was not possible (for example offline), then it stays in the user's profile.
     */
    suspend fun signOut(): Boolean {
        val stored = settings.current().homeAssistant ?: return true
        val connection = connection()
        val revoked = stored.userName == null || (connection != null && signIn.revokeToken(connection))
        settings.setHomeAssistant(null)
        optional.clear()
        return revoked
    }

    /**
     * The document a template with [features] shows: itself without Jinja; for one that uses Home
     * Assistant only optionally, see [renderOptional], which never fails; any other is rendered by
     * Home Assistant, which then must be set up and answer. [allowed]: the template has the Home
     * Assistant permission, which a required one was asked for beforehand.
     */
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

    /**
     * Renders a template with autoescape and the app's variables ([TemplateVariables]) through the
     * REST API. While a live subscription follows the template, its last result stays valid until
     * the subscription reports a change, so widget ticks and widgets sharing a template need no
     * further requests.
     */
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
                    // Not cached if a change arrived while rendering: the next render asks again.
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

    /**
     * Renders a template that uses Home Assistant only optionally; [allowed]: it has the Home
     * Assistant permission. Without Home Assistant or the permission it shows its source as it is.
     * If Home Assistant fails, it shows its last render of the past 30 minutes, otherwise its
     * source. After an unreachable server Home Assistant is skipped for 2 minutes, or until it
     * answers again (a live change, another render), unless [retryNow] (the user asked, for
     * example with a refresh tap).
     */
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

    /** Runs a tap's call; "all lights off" first keeps the lights that are on ([LIGHTS_BEFORE_SCENE]). */
    suspend fun call(action: WidgetAction.CallHomeAssistant): HaResult<Unit> {
        val connection = connection() ?: return HaResult.Failed(HaError.Unauthorized)
        return actions.call(connection, action.domain, action.service, action.callData)
    }

    /**
     * What [HaActionPolicy] needs to know about [entityId] right before a tap runs: its device class,
     * to tell a garage door from blinds, and the members of a scene or group. An entity that does not
     * exist has neither; null if Home Assistant cannot answer.
     */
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

            // Nothing to act on; a cover without a class still counts as secure.
            is HaResult.Failed -> HaActionPolicy.Inspected("", emptyList()).takeIf { state.error == NOT_FOUND }
        }
    }

    /** All entities the token's user may read, through the WebSocket API's get_states. */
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

        /**
         * The lights that were on before the last "all lights off" (`light.turn_off` on `all`); a tap
         * with `scene.turn_on` on it brings them back ([HaActions]).
         */
        const val LIGHTS_BEFORE_SCENE = "scene.${HaActions.LIGHTS_BEFORE_ID}"

        /** Values from Home Assistant are HTML-escaped; templates opt out with |safe. */
        fun escaped(template: String): String = "{% autoescape true %}$template{% endautoescape %}"
    }
}
