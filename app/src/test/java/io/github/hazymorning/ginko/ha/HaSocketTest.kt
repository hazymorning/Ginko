package io.github.hazymorning.ginko.ha

import com.google.common.truth.Truth.assertThat
import io.github.hazymorning.ginko.data.text
import java.net.Proxy
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Test

class HaSocketTest {
    private val server = MockWebServer().apply { start() }
    private val http = HaHttp(OkHttpClient.Builder().proxy(Proxy.NO_PROXY).build())

    private fun serve(homeAssistant: HomeAssistantSocket) = server.enqueue(homeAssistant.upgrade)

    private fun <T> use(token: String = "token", block: suspend (HaSocket) -> HaResult<T>): HaResult<T> =
        runBlocking { HaSocket.use(http, HaConnection(server.url("/"), token), block) }

    @After
    fun stop() = server.close()

    @Test
    fun `an accepted token opens the connection for requests, another one does not`() {
        serve(
            HomeAssistantSocket { message, id ->
                send("""{"id": $id, "type": "result", "success": true, "result": "${message["of"]}"}""")
            },
        )
        val answer = use { HaResult.Ok(it.request("get_name", mapOf("of" to JsonPrimitive(7))).text("result")) }
        assertThat(server.takeRequest().target).isEqualTo("/api/websocket")
        assertThat(answer).isEqualTo(HaResult.Ok("7"))

        serve(HomeAssistantSocket())
        assertThat(use(token = "old token") { HaResult.Ok(Unit) }).isEqualTo(HaResult.Failed(HaError.Unauthorized))
    }

    @Test
    fun `what Home Assistant refuses fails with its message`() {
        serve(
            HomeAssistantSocket { _, id ->
                send("""{"id": $id, "type": "result", "success": false, "error": {"message": "No"}}""")
            },
        )
        val answer = use { HaResult.Ok(it.request("get_states")) }
        assertThat(answer).isEqualTo(HaResult.Failed(HaError.Rejected("No")))
    }

    @Test
    fun `a lost connection ends the requests that wait for an answer`() {
        serve(HomeAssistantSocket { _, _ -> cancel() })
        assertThat(use { HaResult.Ok(it.request("get_states")) })
            .isEqualTo(HaResult.Failed(HaError.Unreachable("connection closed")))
    }

    @Test
    fun `events reach their subscription, but not one that Home Assistant refused`() {
        val ids = CopyOnWriteArrayList<String>()
        serve(
            HomeAssistantSocket { message, id ->
                if (message.text("type") == "ping") {
                    ids.forEach { send("""{"id": $it, "type": "event", "event": {}}""") }
                    send("""{"id": $id, "type": "pong"}""")
                } else {
                    ids += id
                    send("""{"id": $id, "type": "result", "success": ${message.text("type") == "accepted"}}""")
                }
            },
        )
        val events = CopyOnWriteArrayList<String>()
        use { socket ->
            socket.subscribe("accepted", emptyMap()) { events += "accepted" }
            val refused = runCatching { socket.subscribe("refused", emptyMap()) { events += "refused" } }
            assertThat(refused.exceptionOrNull()).isInstanceOf(HaSocket.HaCommandException::class.java)
            HaResult.Ok(socket.ping())
        }
        assertThat(events).containsExactly("accepted")
    }
}
