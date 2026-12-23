package io.github.hazymorning.ginko.ha

import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Only tells that a result changed: the WebSocket API turns results into numbers and lists, REST keeps the text. */
class HaLiveTemplates(private val http: HaHttp, private val connection: suspend () -> HaConnection?) {
    private val subscribed: MutableSet<String> = ConcurrentHashMap.newKeySet()

    fun isFollowing(template: String): Boolean = template in subscribed

    suspend fun follow(templates: Set<String>, onChange: (String) -> Unit) {
        var backoff = INITIAL_BACKOFF
        while (true) {
            val watched =
                connection()?.let { current ->
                    HaSocket.use(http, current) { HaResult.Ok(watchUntilLost(it, templates, onChange)) }
                }
            when (watched) {
                HaResult.Failed(HaError.Unauthorized) -> return
                HaResult.Ok(true) -> backoff = INITIAL_BACKOFF
                else -> Unit
            }
            delay(backoff)
            backoff = (backoff * 2).coerceAtMost(MAX_BACKOFF)
        }
    }

    private suspend fun watchUntilLost(socket: HaSocket, templates: Set<String>, onChange: (String) -> Unit): Boolean {
        var answered = false
        try {
            if (templates.all { subscribe(socket, it, onChange) }) {
                while (withTimeoutOrNull(PING_INTERVAL) { socket.connected.join() } == null && socket.ping()) {
                    answered = true
                }
            }
        } finally {
            subscribed.removeAll(templates)
        }
        // The widgets show the outage, not a stale state.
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

        internal fun subscription(template: String): JsonObject? {
            val jinja = JinjaRegion.of(template) ?: return null
            return buildJsonObject {
                put("template", jinja.request)
                put("report_errors", true)
                put("variables", TemplateVariables.of(template))
            }
        }
    }
}
