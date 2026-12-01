package io.github.hazymorning.ginko.ha

import com.google.common.truth.Truth.assertThat
import java.net.InetAddress
import java.net.Proxy
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.junit.Test

/** `/ha/` paths of a template: the token never goes anywhere but the configured server. */
class HaClientTest {
    private val anyNetwork = LocalNetwork(enforced = false) { true }
    private val client = HaClient(HaHttp(OkHttpClient.Builder().proxy(Proxy.NO_PROXY).build()), anyNetwork)
    private val refused = HaResult.Failed(HaError.Http(404))

    private fun connection(base: String) = HaConnection(base.toHttpUrl(), "secret-token")

    @Test
    fun `a path that leads to another server, scheme or port is refused before anything is sent`() {
        val home = connection("http://192.168.1.10:8123/")
        assertThat(client.fetchBlocking(home, "https://evil.example/api/x")).isEqualTo(refused)
        assertThat(client.fetchBlocking(home, "http://evil.example:8123/api/x")).isEqualTo(refused)
        assertThat(client.fetchBlocking(home, "https:/evil.example/api/x")).isEqualTo(refused)
        assertThat(client.fetchBlocking(home, "https://192.168.1.10:8123/api/x")).isEqualTo(refused)
        assertThat(client.fetchBlocking(home, "http://192.168.1.10:8124/api/x")).isEqualTo(refused)
        val tls = connection("https://ha.example.com/")
        assertThat(client.fetchBlocking(tls, "http://ha.example.com/api/x")).isEqualTo(refused)
        assertThat(client.fetchBlocking(tls, "https://ha.example.com:8443/api/x")).isEqualTo(refused)
    }

    @Test
    fun `a path on the configured server reaches it, with the token, and stays under it`() {
        val server = ServerSocket(0, 1, InetAddress.getLoopbackAddress())
        val request = AtomicReference<List<String>>()
        val reader =
            thread {
                server.accept().use { socket ->
                    val lines = socket.getInputStream().bufferedReader().lineSequence().takeWhile { it.isNotEmpty() }
                    request.set(lines.toList())
                    socket.getOutputStream().write(
                        "HTTP/1.1 200 OK\r\nContent-Type: image/png\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                            .toByteArray(),
                    )
                }
            }
        val home = connection("http://127.0.0.1:${server.localPort}/")
        val result = client.fetchBlocking(home, "/api/camera_proxy/../camera_proxy/camera.door?width=320")
        reader.join(5_000)
        server.close()
        assertThat(result).isInstanceOf(HaResult.Ok::class.java)
        (result as HaResult.Ok).value.close()
        assertThat(request.get().first()).isEqualTo("GET /api/camera_proxy/camera.door?width=320 HTTP/1.1")
        assertThat(request.get()).contains("Authorization: Bearer secret-token")
    }

    @Test
    fun `an action reaches Home Assistant once, also when its connection breaks before the answer`() {
        val server = ServerSocket(0, 5, InetAddress.getLoopbackAddress())
        val actions = AtomicInteger()
        val acceptor =
            thread {
                try {
                    while (true) {
                        val socket = server.accept()
                        thread { serve(socket, actions) }
                    }
                } catch (_: SocketException) {
                    // The test closed the server.
                }
            }
        val home = connection("http://127.0.0.1:${server.localPort}/")
        runBlocking {
            // A render or lookup leaves its connection open; an action that reused it would be sent
            // again when that connection breaks.
            client.state(home, "light.a")
            client.callService(home, "lock", "open", JsonObject(emptyMap()))
        }
        server.close()
        acceptor.join(5_000)
        assertThat(actions.get()).isEqualTo(1)
    }

    /** Answers lookups on a kept connection and drops it after reading an action, as a lost network would. */
    private fun serve(socket: Socket, actions: AtomicInteger): Unit = socket.use {
        val input = socket.getInputStream().bufferedReader()
        while (true) {
            val head = generateSequence { input.readLine() }.takeWhile { it.isNotEmpty() }.toList()
            if (head.isEmpty()) return
            val length = head.firstNotNullOfOrNull { it.substringAfter("Content-Length: ", "").toIntOrNull() } ?: 0
            repeat(length) { input.read() }
            if (head.first().startsWith("POST ")) {
                actions.incrementAndGet()
                return
            }
            socket.getOutputStream().write(
                "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: 2\r\n\r\n{}".toByteArray(),
            )
        }
    }
}
