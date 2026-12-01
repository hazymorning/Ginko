package io.github.hazymorning.ginko.ha

import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.Request

/**
 * Turns a sign-in on the Home Assistant login page into a token for this app
 * (https://developers.home-assistant.io/docs/auth_api): the code is exchanged for a short-lived
 * session, which creates a long-lived access token for the app and is then revoked. Only the
 * long-lived token is kept; it shows up in the user's Home Assistant profile under its name.
 */
class HaSignIn(private val http: HaHttp, private val localNetwork: LocalNetwork) {
    /** The token for this app and the name of the account that signed in. */
    class SignedIn(val token: String, val userName: String) {
        override fun toString(): String = "SignedIn($userName)"
    }

    suspend fun complete(baseUrl: HttpUrl, code: String, clientName: String): HaResult<SignedIn> {
        val blocked = withContext(Dispatchers.IO) { localNetwork.isBlocked(baseUrl.host) }
        if (blocked) return HaResult.Failed(HaError.LocalNetworkDenied)
        val session =
            when (val exchanged = exchange(baseUrl, code)) {
                is HaResult.Failed -> return exchanged
                is HaResult.Ok -> exchanged.value
            }
        return try {
            createToken(HaConnection(baseUrl, session.accessToken), clientName)
        } finally {
            withContext(NonCancellable) { revoke(baseUrl, session.refreshToken) }
        }
    }

    /** Deletes the app's token in Home Assistant; true once Home Assistant no longer accepts it. */
    suspend fun revokeToken(connection: HaConnection): Boolean {
        coroutineScope {
            val opened = HaSocket.open(http, localNetwork, connection, this)
            if (opened is HaResult.Ok) deleteCurrentToken(opened.value)
        }
        // Home Assistant closes the connection that used the deleted token without answering, so
        // the outcome shows only in whether the token still works.
        return HaClient(http, localNetwork).check(connection) == HaResult.Failed(HaError.Unauthorized)
    }

    private suspend fun deleteCurrentToken(socket: HaSocket) {
        try {
            val tokens = socket.requestOrNull("auth/refresh_tokens")?.get("result") as? JsonArray
            val id =
                tokens?.firstNotNullOfOrNull { entry ->
                    (entry as? JsonObject)?.takeIf { it.text("is_current") == "true" }?.text("id")
                }
            if (id != null) {
                socket.requestOrNull("auth/delete_refresh_token", mapOf("refresh_token_id" to JsonPrimitive(id)))
            }
        } finally {
            socket.close()
        }
    }

    private class Session(val accessToken: String, val refreshToken: String)

    private suspend fun exchange(baseUrl: HttpUrl, code: String): HaResult<Session> {
        val body =
            FormBody
                .Builder()
                .add("grant_type", "authorization_code")
                .add("code", code)
                .add("client_id", HaLoginPage.CLIENT_ID)
                .build()
        return postToken(baseUrl, body) { status, json ->
            val access = json?.text("access_token")
            val refresh = json?.text("refresh_token")
            when {
                status == HTTP_OK && access != null && refresh != null -> HaResult.Ok(Session(access, refresh))

                status == HTTP_OK -> HaResult.Failed(HaError.UnexpectedAnswer)

                // An unknown or already used code: 400 {"error": "invalid_request", "error_description": "Invalid code"}.
                else -> HaResult.Failed(HaError.Rejected(json?.text("error_description") ?: "HTTP $status"))
            }
        }
    }

    private suspend fun createToken(connection: HaConnection, clientName: String): HaResult<SignedIn> = coroutineScope {
        when (val opened = HaSocket.open(http, localNetwork, connection, this)) {
            is HaResult.Failed -> opened

            is HaResult.Ok -> {
                val socket = opened.value
                try {
                    val user = socket.request("auth/current_user").obj("result")
                    when {
                        user == null -> HaResult.Failed(HaError.UnexpectedAnswer)

                        // Templates render only for administrators; another account would fail at the first widget.
                        user.text("is_admin") != "true" -> HaResult.Failed(HaError.NotAdmin)

                        else -> {
                            val fields =
                                mapOf(
                                    "client_name" to JsonPrimitive(clientName),
                                    "lifespan" to JsonPrimitive(TOKEN_LIFESPAN_DAYS),
                                )
                            val token = socket.request("auth/long_lived_access_token", fields).text("result")
                            if (token == null) {
                                HaResult.Failed(HaError.UnexpectedAnswer)
                            } else {
                                HaResult.Ok(SignedIn(token, user.text("name").orEmpty()))
                            }
                        }
                    }
                } catch (refused: HaSocket.HaCommandException) {
                    HaResult.Failed(HaError.Rejected(refused.message.orEmpty()))
                } catch (broken: HaSocket.HaSocketException) {
                    HaResult.Failed(HaError.Unreachable(broken.message.orEmpty()))
                } finally {
                    socket.close()
                }
            }
        }
    }

    /** Ends the short-lived session. If this fails, the session stays listed in the Home Assistant profile. */
    private suspend fun revoke(baseUrl: HttpUrl, refreshToken: String): HaResult<Unit> {
        val body =
            FormBody
                .Builder()
                .add("token", refreshToken)
                .add("action", "revoke")
                .build()
        return postToken(baseUrl, body) { status, _ ->
            if (status == HTTP_OK) HaResult.Ok(Unit) else HaResult.Failed(HaError.Http(status))
        }
    }

    private suspend fun <T> postToken(
        baseUrl: HttpUrl,
        body: FormBody,
        handle: (status: Int, json: JsonObject?) -> HaResult<T>,
    ): HaResult<T> = withContext(Dispatchers.IO) {
        val url =
            HaLoginPage
                .root(baseUrl)
                .newBuilder()
                .addPathSegments("auth/token")
                .build()
        try {
            http
                .forUrl(url)
                .newCall(
                    Request
                        .Builder()
                        .url(url)
                        .post(body)
                        .build(),
                ).execute()
                .use { response ->
                    val text = response.body.string()
                    val json =
                        try {
                            JSON.parseToJsonElement(text) as? JsonObject
                        } catch (_: SerializationException) {
                            // Not JSON, for example the error page of a proxy; the status decides.
                            null
                        }
                    handle(response.code, json)
                }
        } catch (error: IOException) {
            HaResult.Failed(HaHttp.errorOf(error, url.host))
        }
    }

    private companion object {
        val JSON = Json { ignoreUnknownKeys = true }
        const val HTTP_OK = 200

        /** As long as Home Assistant's own long-lived tokens: ten years. */
        const val TOKEN_LIFESPAN_DAYS = 3650
    }
}
