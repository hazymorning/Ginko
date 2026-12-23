package io.github.hazymorning.ginko.ha

import io.github.hazymorning.ginko.data.jsonObjectOrNull
import io.github.hazymorning.ginko.data.text
import kotlinx.serialization.json.JsonObject
import mockwebserver3.MockResponse
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

class HomeAssistantSocket(
    private val accessToken: String = "token",
    private val answerAfterSignIn: WebSocket.(message: JsonObject, id: String?) -> Unit = { _, _ -> },
) : WebSocketListener() {
    val upgrade = MockResponse.Builder().webSocketUpgrade(this).build()

    override fun onOpen(webSocket: WebSocket, response: Response) {
        webSocket.send("""{"type": "auth_required"}""")
    }

    override fun onMessage(webSocket: WebSocket, text: String) {
        val message = checkNotNull(jsonObjectOrNull(text))
        when {
            message.text("type") != "auth" -> webSocket.answerAfterSignIn(message, message.text("id"))
            message.text("access_token") == accessToken -> webSocket.send("""{"type": "auth_ok"}""")
            else -> webSocket.send("""{"type": "auth_invalid"}""")
        }
    }
}
