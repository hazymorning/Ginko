package io.github.hazymorning.ginko.ha

import com.google.common.truth.Truth.assertThat
import java.net.InetAddress
import java.net.Proxy
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Test

/** "All lights off" keeps the lights that are on, so that the next tap can bring them back. */
class HaActionsTest {
    private data class Request(val path: String, val body: String)

    private val requests = CopyOnWriteArrayList<Request>()
    private val connections = CopyOnWriteArrayList<Socket>()

    /** How the server answers a path: status and body; every action succeeds unless set otherwise. */
    @Volatile
    private var answers: (String) -> Pair<Int, String> = { 200 to "[]" }

    private val server = ServerSocket(0, 5, InetAddress.getLoopbackAddress())
    private val acceptor =
        thread {
            try {
                while (true) {
                    val socket = server.accept()
                    connections.add(socket)
                    thread(isDaemon = true) { serve(socket) }
                }
            } catch (_: SocketException) {
                // The test closed the server.
            }
        }

    private val home = HaConnection("http://127.0.0.1:${server.localPort}/".toHttpUrl(), "secret-token")
    private val client =
        HaClient(HaHttp(OkHttpClient.Builder().proxy(Proxy.NO_PROXY).build()), LocalNetwork(enforced = false) { true })
    private val actions = HaActions(client)

    private fun data(json: String): JsonObject = Json.parseToJsonElement(json).jsonObject

    private fun call(service: String, json: String): HaResult<Unit> = runBlocking {
        actions.call(home, service.substringBefore('.'), service.substringAfter('.'), data(json))
    }

    @After
    fun stop() {
        server.close()
        acceptor.join(5_000)
        // Kept connections would otherwise wait for another request.
        connections.forEach(Socket::close)
    }

    @Test
    fun `lights that are on become the scene, right before all of them go off`() {
        answers = { path -> 200 to if (path == "/api/template") """["light.kitchen", "light.sofa"]""" else "[]" }
        assertThat(call("light.turn_off", """{"entity_id": "all"}""")).isEqualTo(HaResult.Ok(Unit))
        assertThat(requests.map(Request::path))
            .containsExactly("/api/template", "/api/services/scene/create", "/api/services/light/turn_off")
            .inOrder()
        assertThat(data(requests[0].body)["template"]?.jsonPrimitive?.content).isEqualTo(HaActions.LIGHTS_ON)
        assertThat(data(requests[1].body)).isEqualTo(
            data("""{"scene_id": "ginko_lights_before", "snapshot_entities": ["light.kitchen", "light.sofa"]}"""),
        )
        assertThat(data(requests[2].body)).isEqualTo(data("""{"entity_id": "all"}"""))
        assertThat(HomeAssistant.LIGHTS_BEFORE_SCENE).isEqualTo("scene.ginko_lights_before")
    }

    @Test
    fun `with no light on, the scene of the last time stays`() {
        answers = { 200 to "[]" }
        call("light.turn_off", """{"entity_id": "all", "transition": 2}""")
        assertThat(requests.map(Request::path))
            .containsExactly("/api/template", "/api/services/light/turn_off")
            .inOrder()
    }

    @Test
    fun `the lights go off also when Home Assistant cannot say or keep which were on`() {
        answers = { path -> if (path == "/api/template") 500 to "oops" else 200 to "[]" }
        assertThat(call("light.turn_off", """{"entity_id": "all"}""")).isEqualTo(HaResult.Ok(Unit))
        assertThat(requests.map(Request::path))
            .containsExactly("/api/template", "/api/services/light/turn_off")
            .inOrder()

        requests.clear()
        answers = { path ->
            when (path) {
                "/api/template" -> 200 to """["light.kitchen"]"""
                "/api/services/scene/create" -> 400 to "{}"
                else -> 200 to "[]"
            }
        }
        assertThat(call("light.turn_off", """{"entity_id": "all"}""")).isEqualTo(HaResult.Ok(Unit))
        assertThat(requests.map(Request::path))
            .containsExactly("/api/template", "/api/services/scene/create", "/api/services/light/turn_off")
            .inOrder()
    }

    @Test
    fun `other calls go to Home Assistant as they are`() {
        call("light.turn_off", """{"entity_id": "light.kitchen,light.sofa"}""")
        call("light.toggle", """{"entity_id": "all"}""")
        call("scene.turn_on", """{"entity_id": "scene.ginko_lights_before"}""")
        assertThat(requests.map(Request::path))
            .containsExactly(
                "/api/services/light/turn_off",
                "/api/services/light/toggle",
                "/api/services/scene/turn_on",
            ).inOrder()
    }

    @Test
    fun `only light turn_off on all and nothing else is all lights off`() {
        fun allOff(service: String, json: String) =
            HaActions.turnsOffAllLights(service.substringBefore('.'), service.substringAfter('.'), data(json))
        assertThat(allOff("light.turn_off", """{"entity_id": "all"}""")).isTrue()
        assertThat(allOff("light.turn_off", """{"entity_id": " ALL ", "transition": 2}""")).isTrue()
        assertThat(allOff("light.turn_off", """{"entity_id": "light.kitchen"}""")).isFalse()
        assertThat(allOff("light.turn_off", """{"entity_id": "all", "area_id": "kitchen"}""")).isFalse()
        assertThat(allOff("light.turn_off", """{"area_id": "kitchen"}""")).isFalse()
        assertThat(allOff("light.turn_off", "{}")).isFalse()
        assertThat(allOff("light.turn_on", """{"entity_id": "all"}""")).isFalse()
        assertThat(allOff("light.toggle", """{"entity_id": "all"}""")).isFalse()
        assertThat(allOff("switch.turn_off", """{"entity_id": "all"}""")).isFalse()
    }

    @Test
    fun `only light ids from the answer reach the scene`() {
        assertThat(HaActions.lightsOf("""["light.a", "switch.b", 3, "light.a", "light.c"]"""))
            .containsExactly("light.a", "light.c")
            .inOrder()
        assertThat(HaActions.lightsOf("not json")).isEmpty()
        assertThat(HaActions.lightsOf("""{"light.a": "on"}""")).isEmpty()
    }

    /** Answers each request on a kept connection with [answers] and records it, until the connection closes. */
    private fun serve(socket: Socket) {
        try {
            socket.use {
                val input = socket.getInputStream().bufferedReader()
                while (true) {
                    val head = generateSequence { input.readLine() }.takeWhile { it.isNotEmpty() }.toList()
                    if (head.isEmpty()) return
                    val length =
                        head.firstNotNullOfOrNull { it.substringAfter("Content-Length: ", "").toIntOrNull() } ?: 0
                    val body = CharArray(length).also { chars -> repeat(length) { chars[it] = input.read().toChar() } }
                    val path = head.first().split(' ')[1]
                    requests.add(Request(path, String(body)))
                    val (status, text) = answers(path)
                    val bytes = text.toByteArray()
                    val header = "HTTP/1.1 $status X\r\nContent-Length: ${bytes.size}\r\n\r\n"
                    socket.getOutputStream().write(header.toByteArray() + bytes)
                }
            }
        } catch (_: SocketException) {
            // The test closed the connection.
        }
    }
}
