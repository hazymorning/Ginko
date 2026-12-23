package io.github.hazymorning.ginko.ha

import io.github.hazymorning.ginko.data.int
import io.github.hazymorning.ginko.data.jsonObjectOrNull
import io.github.hazymorning.ginko.data.obj
import io.github.hazymorning.ginko.data.text
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.channels.getOrElse
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

class HaSocket private constructor(
    private val socket: WebSocket,
    incoming: ReceiveChannel<JsonObject>,
    scope: CoroutineScope,
) {
    private val nextId = AtomicInteger(1)
    private val pending = ConcurrentHashMap<Int, CompletableDeferred<JsonObject>>()
    private val subscriptions = ConcurrentHashMap<Int, (JsonObject) -> Unit>()

    val connected: Job =
        scope.launch {
            try {
                while (true) dispatch(incoming.receiveCatching().getOrNull() ?: break)
            } finally {
                pending.values.forEach { it.completeExceptionally(HaSocketException("connection closed")) }
            }
        }

    suspend fun request(type: String, fields: Map<String, JsonElement> = emptyMap()): JsonObject =
        send(nextId.getAndIncrement(), type, fields)

    suspend fun subscribe(type: String, fields: Map<String, JsonElement>, onEvent: (JsonObject) -> Unit) {
        val id = nextId.getAndIncrement()
        subscriptions[id] = onEvent
        try {
            send(id, type, fields)
        } catch (error: HaSocketException) {
            subscriptions.remove(id)
            throw error
        }
    }

    suspend fun ping(): Boolean = try {
        request("ping")
        true
    } catch (_: HaSocketException) {
        false
    }

    private suspend fun send(id: Int, type: String, fields: Map<String, JsonElement>): JsonObject {
        val answer = CompletableDeferred<JsonObject>()
        pending[id] = answer
        val message = JsonObject(fields + mapOf("id" to JsonPrimitive(id), "type" to JsonPrimitive(type)))
        val result =
            try {
                if (!socket.send(message.toString())) throw HaSocketException("connection closed")
                withTimeoutOrNull(REQUEST_TIMEOUT) { answer.await() } ?: throw HaSocketException("no answer to $type")
            } finally {
                pending.remove(id)
            }
        if (result.text("success") == "false") {
            throw HaCommandException(result.obj("error")?.text("message") ?: type)
        }
        return result
    }

    private fun dispatch(message: JsonObject) {
        val id = message.int("id") ?: return
        when (message.text("type")) {
            "result", "pong" -> pending[id]?.complete(message)
            "event" -> message.obj("event")?.let { event -> subscriptions[id]?.invoke(event) }
        }
    }

    open class HaSocketException(message: String) : IOException(message)

    class HaCommandException(message: String) : HaSocketException(message)

    companion object {
        private const val NORMAL_CLOSURE = 1000
        private val HANDSHAKE_TIMEOUT = 15.seconds
        private val REQUEST_TIMEOUT = 15.seconds

        suspend fun <T> use(
            http: HaHttp,
            connection: HaConnection,
            block: suspend (HaSocket) -> HaResult<T>,
        ): HaResult<T> = coroutineScope {
            val incoming = Channel<JsonObject>(Channel.UNLIMITED)
            val request = Request(connection.baseUrl.newBuilder().addPathSegments("api/websocket").build())
            val socket = http.forUrl(request.url).newWebSocket(request, Listener(incoming))
            try {
                if (authenticated(socket, incoming, connection.token)) {
                    block(HaSocket(socket, incoming, this))
                } else {
                    HaResult.Failed(HaError.Unauthorized)
                }
            } catch (refused: HaCommandException) {
                HaResult.Failed(HaError.Rejected(refused.message.orEmpty()))
            } catch (error: IOException) {
                HaResult.Failed(HaHttp.errorOf(error, request.url.host))
            } finally {
                socket.cancel()
                incoming.cancel()
            }
        }

        private suspend fun authenticated(
            socket: WebSocket,
            incoming: ReceiveChannel<JsonObject>,
            token: String,
        ): Boolean = withTimeoutOrNull(HANDSHAKE_TIMEOUT) {
            if (incoming.nextType() != "auth_required") throw HaSocketException("unexpected greeting")
            val auth =
                buildJsonObject {
                    put("type", "auth")
                    put("access_token", token)
                }
            socket.send(auth.toString())
            when (incoming.nextType()) {
                "auth_ok" -> true
                "auth_invalid" -> false
                else -> throw HaSocketException("unexpected authentication answer")
            }
        } ?: throw HaSocketException("timeout")

        private suspend fun ReceiveChannel<JsonObject>.nextType(): String? =
            receiveCatching().getOrElse { throw it ?: HaSocketException("connection closed") }.text("type")

        private class Listener(private val incoming: Channel<JsonObject>) : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
                jsonObjectOrNull(text)?.let(incoming::trySend)
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(NORMAL_CLOSURE, null)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                incoming.close()
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                incoming.close(t as? IOException ?: IOException(t))
            }
        }
    }
}
