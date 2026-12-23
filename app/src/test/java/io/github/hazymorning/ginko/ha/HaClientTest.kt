package io.github.hazymorning.ginko.ha

import com.google.common.truth.Truth.assertThat
import java.net.Proxy
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.SocketEffect
import okhttp3.Headers.Companion.headersOf
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Test

class HaClientTest {
    private val server = MockWebServer().apply { start() }
    private val home = HaConnection(server.url("/"), "secret-token")
    private val client = HaClient(HaHttp(OkHttpClient.Builder().proxy(Proxy.NO_PROXY).build()))

    @After
    fun stop() = server.close()

    @Test
    fun `a path that leads to another server, scheme or port is refused before anything is sent`() {
        val refused = HaResult.Failed(HaError.Http(404))
        val home = HaConnection("http://192.168.1.10:8123/".toHttpUrl(), "secret-token")
        assertThat(client.fetchBlocking(home, "https://evil.example/api/x")).isEqualTo(refused)
        assertThat(client.fetchBlocking(home, "http://evil.example:8123/api/x")).isEqualTo(refused)
        assertThat(client.fetchBlocking(home, "https:/evil.example/api/x")).isEqualTo(refused)
        assertThat(client.fetchBlocking(home, "https://192.168.1.10:8123/api/x")).isEqualTo(refused)
        assertThat(client.fetchBlocking(home, "http://192.168.1.10:8124/api/x")).isEqualTo(refused)
        val tls = HaConnection("https://ha.example.com/".toHttpUrl(), "secret-token")
        assertThat(client.fetchBlocking(tls, "http://ha.example.com/api/x")).isEqualTo(refused)
        assertThat(client.fetchBlocking(tls, "https://ha.example.com:8443/api/x")).isEqualTo(refused)
    }

    @Test
    fun `a path on the configured server reaches it, with the token, and stays under it`() {
        server.enqueue(MockResponse(headers = headersOf("Content-Type", "image/png")))
        val result = client.fetchBlocking(home, "/api/camera_proxy/../camera_proxy/camera.door?width=320")
        assertThat(result).isInstanceOf(HaResult.Ok::class.java)
        (result as HaResult.Ok).value.close()
        val request = server.takeRequest()
        assertThat(request.requestLine).isEqualTo("GET /api/camera_proxy/camera.door?width=320 HTTP/1.1")
        assertThat(request.headers["Authorization"]).isEqualTo("Bearer secret-token")
    }

    @Test
    fun `an action reaches Home Assistant once, also when its connection breaks before the answer`() {
        server.enqueue(MockResponse(body = "{}"))
        server.enqueue(MockResponse.Builder().onResponseStart(SocketEffect.CloseSocket()).build())
        server.enqueue(MockResponse(body = "[]"))
        runBlocking {
            client.state(home, "light.a")
            client.callService(home, "lock", "open", JsonObject(emptyMap()))
        }
        assertThat(List(server.requestCount) { server.takeRequest().requestLine })
            .containsExactly("GET /api/states/light.a HTTP/1.1", "POST /api/services/lock/open HTTP/1.1")
            .inOrder()
    }

    @Test
    fun `a render sends the template's variables, a check of the connection has none`() {
        fun sent() = Json.parseToJsonElement(server.takeRequest().body!!.utf8()).jsonObject
        val variables = TemplateVariables.of("""<i data-entity="light.a"></i>""")
        server.enqueue(MockResponse(body = "21"))
        server.enqueue(MockResponse(body = "1"))
        runBlocking {
            assertThat(client.renderTemplate(home, "{{ 20 + 1 }}", variables)).isEqualTo(HaResult.Ok("21"))
            assertThat(client.check(home)).isEqualTo(HaResult.Ok(Unit))
        }
        assertThat(sent()).containsExactly("template", JsonPrimitive("{{ 20 + 1 }}"), "variables", variables)
        assertThat(sent().keys).containsExactly("template")
    }
}
