package io.github.hazymorning.ginko.ha

import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive

/** Signals changes only: the WebSocket API coerces results, REST does not. */
class HaLiveTemplates(
    private val http: HaHttp,
    private val localNetwork: LocalNetwork,
    private val connection: suspend () -> HaConnection?,
) {
    enum class End { NOT_CONFIGURED, UNAUTHORIZED }

    private val subscribed: MutableSet<String> = ConcurrentHashMap.newKeySet()

    fun isFollowing(template: String): Boolean = template in subscribed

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
            if (outcome == Outcome.UNAUTHORIZED) return End.UNAUTHORIZED
            if (outcome == Outcome.PROVEN) backoff = INITIAL_BACKOFF
            delay(backoff)
            backoff = (backoff * 2).coerceAtMost(MAX_BACKOFF)
        }
    }

    private enum class Outcome { PROVEN, FAILED, UNAUTHORIZED }

    private suspend fun watch(socket: HaSocket, templates: Set<String>, onChange: (String) -> Unit): Boolean {
        var answered = false
        try {
            if (templates.all { subscribe(socket, it, onChange) }) {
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
        // Re-render so widgets show the outage, not a stale state.
        templates.forEach(onChange)
        return answered
    }

    private suspend fun subscribe(socket: HaSocket, template: String, onChange: (String) -> Unit): Boolean {
        val fields = subscription(template) ?: return true
        return try {
            socket.subscribe("render_template", fields) { onChange(template) }
            subscribed += template
            true
        } catch (_: HaSocket.HaCommandException) {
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
