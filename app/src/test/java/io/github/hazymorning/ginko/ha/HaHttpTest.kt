package io.github.hazymorning.ginko.ha

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.UnknownHostException
import java.time.Duration
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.junit.Assert.assertThrows
import org.junit.Test

class HaHttpTest {
    private val token = "secret-token"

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
    fun `the token is not sent over plain http when the name points outside the local network`() = runBlocking {
        val client = HaClient(clients(dns("ha.example" to "203.0.113.7")))
        val result = client.check(HaConnection("http://ha.example:8123/".toHttpUrl(), token))
        assertThat(result).isEqualTo(HaResult.Failed(HaError.PlainHttpRefused("ha.example", "203.0.113.7")))
    }

    @Test
    fun `a public IP address over plain http is refused as well`() = runBlocking {
        val client = HaClient(clients(dns()))
        val result = client.check(HaConnection("http://203.0.113.7:8123/".toHttpUrl(), token))
        assertThat(result).isEqualTo(HaResult.Failed(HaError.PlainHttpRefused("203.0.113.7", "203.0.113.7")))
    }

    @Test
    fun `the WebSocket API follows the same rule`() = runBlocking {
        val http = clients(dns("ha.example" to "203.0.113.7"))
        val home = HaConnection("http://ha.example:8123/".toHttpUrl(), token)
        val result = HaSocket.use(http, home) { HaResult.Ok(Unit) }
        assertThat(result).isEqualTo(HaResult.Failed(HaError.PlainHttpRefused("ha.example", "203.0.113.7")))
    }

    @Test
    fun `over plain http an address on this device gets the request, token included`() = runBlocking {
        MockWebServer().use { server ->
            server.start(InetAddress.getByName("127.0.0.1"), 0)
            server.enqueue(MockResponse(body = "1"))
            val client = HaClient(clients(dns("ha.example" to "127.0.0.1")))
            val result = client.check(HaConnection("http://ha.example:${server.port}/".toHttpUrl(), token))
            assertThat(result).isEqualTo(HaResult.Ok(Unit))
            val request = server.takeRequest()
            assertThat(request.requestLine).isEqualTo("POST /api/template HTTP/1.1")
            assertThat(request.headers["Authorization"]).isEqualTo("Bearer $token")
        }
    }

    @Test
    fun `without permission for the local network nothing is sent there`() = runBlocking {
        MockWebServer().use { server ->
            server.start(InetAddress.getByName("127.0.0.1"), 0)
            server.enqueue(MockResponse(body = "1"))
            var permitted = false
            val http =
                HaHttp(
                    OkHttpClient
                        .Builder()
                        .addInterceptor(LocalNetwork { permitted })
                        .dns(dns("ha.local" to "127.0.0.1"))
                        .proxy(Proxy.NO_PROXY)
                        .build(),
                )
            val home = HaConnection("http://ha.local:${server.port}/".toHttpUrl(), token)
            val denied = HaResult.Failed(HaError.LocalNetworkDenied)
            assertThat(HaClient(http).check(home)).isEqualTo(denied)
            assertThat(HaSocket.use(http, home) { HaResult.Ok(Unit) }).isEqualTo(denied)
            assertThat(server.requestCount).isEqualTo(0)
            permitted = true
            assertThat(HaClient(http).check(home)).isEqualTo(HaResult.Ok(Unit))
        }
    }
}
