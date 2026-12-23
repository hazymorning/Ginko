package io.github.hazymorning.ginko.ha

import io.github.hazymorning.ginko.data.jsonObjectOrNull
import io.github.hazymorning.ginko.data.obj
import io.github.hazymorning.ginko.data.text
import java.io.IOException
import java.net.HttpURLConnection.HTTP_OK
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.Request

class HaSignIn(private val http: HaHttp, private val client: HaClient) {
    class SignedIn(val token: String, val userName: String) {
        override fun toString(): String = "SignedIn($userName)"
    }

    suspend fun complete(baseUrl: HttpUrl, code: String, clientName: String): HaResult<SignedIn> =
        exchange(baseUrl, code).then { session ->
            try {
                createToken(HaConnection(baseUrl, session.accessToken), clientName)
            } finally {
                withContext(NonCancellable) { revoke(baseUrl, session.refreshToken) }
            }
        }

    suspend fun revokeToken(connection: HaConnection): Boolean {
        HaSocket.use(http, connection) { socket ->
            val tokens = socket.request("auth/refresh_tokens")["result"] as? JsonArray
            val current = tokens?.firstOrNull { (it as? JsonObject)?.text("is_current") == "true" } as? JsonObject
            current?.get("id")?.let { id ->
                socket.request("auth/delete_refresh_token", mapOf("refresh_token_id" to id))
            }
            HaResult.Ok(Unit)
        }
        return client.check(connection) == HaResult.Failed(HaError.Unauthorized)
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
                status != HTTP_OK ->
                    HaResult.Failed(HaError.Rejected(json?.text("error_description") ?: "HTTP $status"))

                access != null && refresh != null -> HaResult.Ok(Session(access, refresh))

                else -> HaResult.Failed(HaError.UnexpectedAnswer)
            }
        }
    }

    private suspend fun createToken(connection: HaConnection, clientName: String): HaResult<SignedIn> =
        HaSocket.use(http, connection) { socket ->
            val user = socket.request("auth/current_user").obj("result")
            // Home Assistant renders templates only for admin users.
            if (user != null && user.text("is_admin") != "true") return@use HaResult.Failed(HaError.NotAdmin)
            val fields =
                mapOf("client_name" to JsonPrimitive(clientName), "lifespan" to JsonPrimitive(TOKEN_LIFESPAN_DAYS))
            val token = user?.let { socket.request("auth/long_lived_access_token", fields).text("result") }
            if (token == null) {
                HaResult.Failed(HaError.UnexpectedAnswer)
            } else {
                HaResult.Ok(SignedIn(token, user.text("name").orEmpty()))
            }
        }

    private suspend fun revoke(baseUrl: HttpUrl, refreshToken: String) {
        val body = FormBody.Builder().add("token", refreshToken).add("action", "revoke").build()
        postToken(baseUrl, body) { _, _ -> HaResult.Ok(Unit) }
    }

    private suspend fun <T> postToken(
        baseUrl: HttpUrl,
        body: FormBody,
        handle: (status: Int, json: JsonObject?) -> HaResult<T>,
    ): HaResult<T> = withContext(Dispatchers.IO) {
        val url = baseUrl.newBuilder().addPathSegments("auth/token").build()
        try {
            http.forUrl(url).newCall(Request(url, body = body)).execute().use { response ->
                handle(response.code, jsonObjectOrNull(response.body.string()))
            }
        } catch (error: IOException) {
            HaResult.Failed(HaHttp.errorOf(error, url.host))
        }
    }

    private companion object {
        const val TOKEN_LIFESPAN_DAYS = 3650
    }
}
