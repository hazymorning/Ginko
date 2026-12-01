package io.github.hazymorning.ginko.ha

import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive

/**
 * Keeps render_template subscriptions open for the templates of placed widgets and reports when a
 * template's output changes. The widget then renders the template again through the REST API:
 * the WebSocket API parses results that look like numbers, lists or booleans, the REST API returns
 * exactly the text the template produced. Reconnects with exponential backoff and checks the
 * connection with pings.
 */
class HaLiveTemplates(
    private val http: HaHttp,
    private val localNetwork: LocalNetwork,
    private val connection: suspend () -> HaConnection?,
) {
    /** Why following ended on its own; otherwise it runs until cancelled. */
    enum class End { NOT_CONFIGURED, UNAUTHORIZED }

    /** Templates with a subscription on an open connection: any change of theirs is reported. */
    private val subscribed: MutableSet<String> = ConcurrentHashMap.newKeySet()

    fun isFollowing(template: String): Boolean = template in subscribed

    /** Follows [templates] until cancelled; [onChange] gets each template whose output may have changed. */
    suspend fun follow(templates: Set<String>, onChange: (String) -> Unit): End {
        var backoff = INITIAL_BACKOFF
        while (true) {
            val current = connection() ?: return End.NOT_CONFIGURED
            val outcome =
                coroutineScope {
                    when (val opened = HaSocket.open(http, localNetwork, current, this)) {
                        is HaResult.Failed -> {
                            if (opened.error == HaError.Unauthorized) Outcome.UNAUTHORIZED else Outcome.FAILED
                        }

                        is HaResult.Ok -> {
                            if (watch(opened.value, templates, onChange)) Outcome.PROVEN else Outcome.FAILED
                        }
                    }
                }
            // An invalid token stays invalid until the settings change, which restarts following.
            if (outcome == Outcome.UNAUTHORIZED) return End.UNAUTHORIZED
            // Only a connection that answered pings resets the backoff; one that the server or a
            // proxy drops right after authenticating would otherwise be reopened every second.
            if (outcome == Outcome.PROVEN) backoff = INITIAL_BACKOFF
            delay(backoff)
            backoff = (backoff * 2).coerceAtMost(MAX_BACKOFF)
        }
    }

    private enum class Outcome { PROVEN, FAILED, UNAUTHORIZED }

    /** Watches until the connection ends; true if it answered at least one ping. */
    private suspend fun watch(socket: HaSocket, templates: Set<String>, onChange: (String) -> Unit): Boolean {
        var answered = false
        try {
            if (templates.all { subscribe(socket, it, onChange) }) {
                // Ping while the connection lasts; a missing pong ends it and leads to a reconnect.
                do {
                    val closed = withTimeoutOrNull(PING_INTERVAL) { socket.closed.await() } != null
                    val alive = !closed && socket.ping()
                    if (alive) answered = true
                } while (alive)
            }
        } finally {
            subscribed.removeAll(templates)
            socket.close()
        }
        // The connection ended (but following goes on): render again, so a widget shows the error
        // of an unreachable server instead of a state that is no longer current.
        templates.forEach(onChange)
        return answered
    }

    /** False when the connection is gone. */
    private suspend fun subscribe(socket: HaSocket, template: String, onChange: (String) -> Unit): Boolean {
        val fields = subscription(template) ?: return true
        return try {
            // Home Assistant sends an event for the first result and for every change.
            socket.subscribe("render_template", fields) { onChange(template) }
            subscribed += template
            true
        } catch (_: HaSocket.HaCommandException) {
            // Home Assistant rejected this template (for example a token without admin rights);
            // rendering it shows the error, the other templates keep their subscriptions.
            onChange(template)
            true
        } catch (_: HaSocket.HaSocketException) {
            false
        }
    }

    companion object {
        private val INITIAL_BACKOFF: Duration = 1.seconds
        private val MAX_BACKOFF: Duration = 60.seconds
        private val PING_INTERVAL: Duration = 30.seconds

        /**
         * The render_template fields for [template]: its Jinja as the REST render sends it, with
         * errors as events and the same variables, so the entities it reads are followed. Null
         * without Jinja, whose output never changes.
         */
        internal fun subscription(template: String): Map<String, JsonElement>? {
            val jinja = JinjaRegion.of(template) ?: return null
            return mapOf(
                "template" to JsonPrimitive(jinja.request),
                "report_errors" to JsonPrimitive(true),
                "variables" to TemplateVariables.of(template),
            )
        }
    }
}
