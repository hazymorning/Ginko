package io.github.hazymorning.ginko.ha

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ServerSocket
import java.net.UnknownHostException
import java.time.Duration
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.junit.Assert.assertThrows
import org.junit.Test

class HaHttpTest {
    private val token = "secret-token"
    private val anyNetwork = LocalNetwork(enforced = false) { true }

    /** Resolves only the given names, without asking a real DNS server. */
    private fun dns(vararg entries: Pair<String, String>) = Dns { host ->
        entries.filter { it.first == host }.map { InetAddress.getByName(it.second) }.ifEmpty {
            throw UnknownHostException(host)
        }
    }

    private fun clients(dns: Dns) = HaHttp(
        OkHttpClient
            .Builder()
            .dns(dns)
            .proxy(Proxy.NO_PROXY)
            .build(),
    )

    @Test
    fun `plain http may reach the local network and this device, nothing else`() {
        val local = listOf("192.168.1.10", "10.0.0.2", "172.16.5.4", "169.254.3.4", "fd12:3456::1", "fe80::1")
        val device = listOf("127.0.0.1", "::1")
        val elsewhere = listOf("203.0.113.7", "8.8.8.8", "100.64.1.1", "172.32.0.1", "2001:db8::1")
        (local + device).forEach { literal ->
            assertWithMessage(literal).that(HaHttp.allowsPlainHttp(InetAddress.getByName(literal))).isTrue()
        }
        elsewhere.forEach { literal ->
            assertWithMessage(literal).that(HaHttp.allowsPlainHttp(InetAddress.getByName(literal))).isFalse()
        }
        assertThat(HaHttp.allowsPlainHttp(null)).isFalse()
    }

    @Test
    fun `a plain http socket refuses a public address before it connects`() {
        val socket = LocalOnlySocketFactory().createSocket()
        val refused =
            assertThrows(PlainHttpRefusedException::class.java) {
                socket.connect(InetSocketAddress(InetAddress.getByName("203.0.113.7"), 8123), 1_000)
            }
        assertThat(refused.address).isEqualTo("203.0.113.7")
        assertThat(socket.isConnected).isFalse()
        assertThat(socket.isClosed).isTrue()
    }

    @Test
    fun `https keeps the configured client, plain http and image requests get the guarded one`() {
        val base = OkHttpClient.Builder().build()
        val http = HaHttp(base)
        assertThat(http.forUrl("https://ha.example/".toHttpUrl())).isSameInstanceAs(base)
        assertThat(http.forUrl("http://ha.example:8123/".toHttpUrl()).socketFactory)
            .isInstanceOf(LocalOnlySocketFactory::class.java)
        val images = http.withTimeouts(Duration.ofSeconds(4), Duration.ofSeconds(8))
        assertThat(images.forUrl("http://ha.example:8123/".toHttpUrl()).socketFactory)
            .isInstanceOf(LocalOnlySocketFactory::class.java)
        assertThat(images.forUrl("https://ha.example/".toHttpUrl()).socketFactory)
            .isNotInstanceOf(LocalOnlySocketFactory::class.java)
    }

    @Test
    fun `the token is not sent over plain http when the name points outside the local network`() = runTest {
        val client = HaClient(clients(dns("ha.example" to "203.0.113.7")), anyNetwork)
        val result = client.check(HaConnection("http://ha.example:8123/".toHttpUrl(), token))
        assertThat(result).isEqualTo(HaResult.Failed(HaError.PlainHttpRefused("ha.example", "203.0.113.7")))
    }

    @Test
    fun `a public IP address over plain http is refused as well`() = runTest {
        val client = HaClient(clients(dns()), anyNetwork)
        val result = client.check(HaConnection("http://203.0.113.7:8123/".toHttpUrl(), token))
        assertThat(result).isEqualTo(HaResult.Failed(HaError.PlainHttpRefused("203.0.113.7", "203.0.113.7")))
    }

    @Test
    fun `the WebSocket API follows the same rule`() = runTest {
        val http = clients(dns("ha.example" to "203.0.113.7"))
        // Real time for the handshake timeout: the answer comes from OkHttp's threads.
        val result =
            withContext(Dispatchers.Default) {
                HaSocket.open(http, anyNetwork, HaConnection("http://ha.example:8123/".toHttpUrl(), token), this)
            }
        assertThat(result).isEqualTo(HaResult.Failed(HaError.PlainHttpRefused("ha.example", "203.0.113.7")))
    }

    @Test
    fun `over plain http an address on this device gets the request, token included`() = runTest {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            val request = AtomicReference<String>()
            val serving =
                thread {
                    server.accept().use { socket ->
                        val reader = socket.getInputStream().bufferedReader()
                        val head = generateSequence { reader.readLine() }.takeWhile { it.isNotEmpty() }.toList()
                        val length =
                            head
                                .firstOrNull { it.startsWith("Content-Length:", ignoreCase = true) }
                                ?.substringAfter(':')
                                ?.trim()
                                ?.toInt() ?: 0
                        val body = CharArray(length).also { reader.read(it) }
                        request.set(head.joinToString("\n") + "\n\n" + String(body))
                        socket.getOutputStream().write(
                            "HTTP/1.1 200 OK\r\nContent-Length: 1\r\nConnection: close\r\n\r\n1".toByteArray(),
                        )
                    }
                }
            val client = HaClient(clients(dns("ha.example" to "127.0.0.1")), anyNetwork)
            val result = client.check(HaConnection("http://ha.example:${server.localPort}/".toHttpUrl(), token))
            serving.join(SERVER_WAIT_MILLIS)
            assertThat(result).isEqualTo(HaResult.Ok(Unit))
            assertThat(request.get()).startsWith("POST /api/template HTTP/1.1")
            assertThat(request.get()).contains("Authorization: Bearer $token")
        }
    }

    private companion object {
        const val SERVER_WAIT_MILLIS = 5_000L
    }
}
