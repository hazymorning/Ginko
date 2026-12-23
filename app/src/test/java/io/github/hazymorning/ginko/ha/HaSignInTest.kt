package io.github.hazymorning.ginko.ha

import com.google.common.truth.Truth.assertThat
import io.github.hazymorning.ginko.data.text
import java.net.Proxy
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okhttp3.WebSocket
import org.junit.After
import org.junit.Test

class HaSignInTest {
    private val server = MockWebServer().apply { start() }
    private val http = HaHttp(OkHttpClient.Builder().proxy(Proxy.NO_PROXY).build())
    private val signIn = HaSignIn(http, HaClient(http))

    @After
    fun stop() = server.close()

    private fun serveSession(answer: WebSocket.(message: JsonObject, id: String?) -> Unit) {
        server.enqueue(MockResponse(body = """{"access_token": "session", "refresh_token": "refresh"}"""))
        server.enqueue(HomeAssistantSocket(accessToken = "session", answer).upgrade)
        server.enqueue(MockResponse())
    }

    private fun WebSocket.succeed(id: String?, result: String) =
        send("""{"id": $id, "type": "result", "success": true, "result": $result}""")

    private fun complete() = runBlocking { signIn.complete(server.url("/"), "code", "Ginko") }

    private fun requests() = List(server.requestCount) { server.takeRequest() }
        .map { it.requestLine.substringBeforeLast(' ') + " " + it.body?.utf8().orEmpty() }

    @Test
    fun `signing in creates a token of the app's own and ends the session it came from`() {
        serveSession { message, id ->
            when (message.text("type")) {
                "auth/current_user" -> succeed(id, """{"name": "Ada", "is_admin": true}""")
                "auth/long_lived_access_token" -> succeed(id, "\"token of ${message.text("client_name")}\"")
            }
        }
        val signedIn = (complete() as HaResult.Ok).value
        assertThat(signedIn.token).isEqualTo("token of Ginko")
        assertThat(signedIn.userName).isEqualTo("Ada")
        val requests = requests()
        assertThat(requests).hasSize(3)
        assertThat(requests.first()).startsWith("POST /auth/token grant_type=authorization_code&code=code&client_id=")
        assertThat(requests.last()).isEqualTo("POST /auth/token token=refresh&action=revoke")
    }

    @Test
    fun `an account that may not render templates gets no token, and its session ends as well`() {
        val asked = mutableListOf<String?>()
        serveSession { message, id ->
            asked += message.text("type")
            succeed(id, """{"name": "Guest", "is_admin": false}""")
        }
        assertThat(complete()).isEqualTo(HaResult.Failed(HaError.NotAdmin))
        assertThat(asked).containsExactly("auth/current_user")
        assertThat(requests().last()).isEqualTo("POST /auth/token token=refresh&action=revoke")
    }

    @Test
    fun `signing out deletes the app's token, no other one`() {
        val deleted = mutableListOf<String?>()
        val socket = HomeAssistantSocket { message, id ->
            when (message.text("type")) {
                "auth/refresh_tokens" ->
                    succeed(id, """[{"id": "phone", "is_current": false}, {"id": "app", "is_current": true}]""")

                "auth/delete_refresh_token" -> {
                    deleted += message.text("refresh_token_id")
                    succeed(id, "{}")
                }
            }
        }
        server.enqueue(socket.upgrade)
        server.enqueue(MockResponse(code = 401))
        val revoked = runBlocking { signIn.revokeToken(HaConnection(server.url("/"), "token")) }
        assertThat(deleted).containsExactly("app")
        assertThat(revoked).isTrue()
    }
}
