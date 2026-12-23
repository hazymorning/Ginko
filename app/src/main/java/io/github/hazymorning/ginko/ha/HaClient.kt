package io.github.hazymorning.ginko.ha

import io.github.hazymorning.ginko.data.jsonObjectOrNull
import io.github.hazymorning.ginko.data.text
import io.github.hazymorning.ginko.template.HA_NAME
import java.io.IOException
import java.net.HttpURLConnection.HTTP_BAD_REQUEST
import java.net.HttpURLConnection.HTTP_FORBIDDEN
import java.net.HttpURLConnection.HTTP_NOT_FOUND
import java.net.HttpURLConnection.HTTP_OK
import java.net.HttpURLConnection.HTTP_UNAUTHORIZED
import java.time.Duration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.Headers.Companion.headersOf
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

class HaConnection(val baseUrl: HttpUrl, val token: String) {
    override fun toString(): String = "HaConnection($baseUrl)"
}

sealed interface HaError {
    data class Unreachable(val detail: String) : HaError

    data object LocalNetworkDenied : HaError

    data object Unauthorized : HaError

    data object NotAdmin : HaError

    data class Template(val message: String) : HaError

    data class Http(val code: Int) : HaError

    data object UnexpectedAnswer : HaError

    data class Rejected(val message: String) : HaError

    data class PlainHttpRefused(val host: String, val address: String) : HaError
}

sealed interface HaResult<out T> {
    data class Ok<T>(val value: T) : HaResult<T>

    data class Failed(val error: HaError) : HaResult<Nothing>
}

inline fun <T, R> HaResult<T>.then(next: (T) -> HaResult<R>): HaResult<R> = when (this) {
    is HaResult.Ok -> next(value)
    is HaResult.Failed -> this
}

class HaClient(private val http: HaHttp) {
    private val once = http.once()

    private val imageHttp = http.withTimeouts(IMAGE_CONNECT_TIMEOUT, IMAGE_CALL_TIMEOUT)

    suspend fun check(connection: HaConnection): HaResult<Unit> =
        renderTemplate(connection, "{{ 1 }}").then { HaResult.Ok(Unit) }

    suspend fun renderTemplate(
        connection: HaConnection,
        template: String,
        variables: JsonObject? = null,
    ): HaResult<String> {
        val data =
            buildJsonObject {
                put("template", template)
                variables?.let { put("variables", it) }
            }
        return send(request(connection, "api/template", data)) { response ->
            when (response.code) {
                HTTP_OK -> HaResult.Ok(response.body.string())
                HTTP_BAD_REQUEST -> HaResult.Failed(HaError.Template(errorMessage(response.body.string())))
                else -> HaResult.Failed(statusError(response.code))
            }
        }
    }

    suspend fun callService(
        connection: HaConnection,
        domain: String,
        service: String,
        data: JsonObject,
    ): HaResult<Unit> = send(request(connection, "api/services/$domain/$service", data), once) { response ->
        if (response.code == HTTP_OK) HaResult.Ok(Unit) else HaResult.Failed(statusError(response.code))
    }

    suspend fun state(connection: HaConnection, entityId: String): HaResult<JsonObject> {
        if (!HA_NAME.matches(entityId)) return HaResult.Failed(HaError.Http(HTTP_NOT_FOUND))
        return send(request(connection, "api/states/$entityId")) { response ->
            if (response.code != HTTP_OK) return@send HaResult.Failed(statusError(response.code))
            jsonObjectOrNull(response.body.string())?.let { HaResult.Ok(it) }
                ?: HaResult.Failed(HaError.UnexpectedAnswer)
        }
    }

    fun fetchBlocking(connection: HaConnection, pathAndQuery: String): HaResult<Response> {
        val base = connection.baseUrl
        // "../" or a full URL must not send the token to another origin.
        val url =
            base.resolve(pathAndQuery.removePrefix("/"))
                ?.takeIf { it.scheme == base.scheme && it.host == base.host && it.port == base.port }
                ?: return HaResult.Failed(HaError.Http(HTTP_NOT_FOUND))
        return try {
            HaResult.Ok(imageHttp.forUrl(url).newCall(authorized(connection, url)).execute())
        } catch (error: IOException) {
            HaResult.Failed(HaHttp.errorOf(error, url.host))
        }
    }

    private suspend fun <T> send(
        request: Request,
        client: HaHttp = http,
        handle: (Response) -> HaResult<T>,
    ): HaResult<T> = withContext(Dispatchers.IO) {
        try {
            client.forUrl(request.url).newCall(request).execute().use(handle)
        } catch (error: IOException) {
            HaResult.Failed(HaHttp.errorOf(error, request.url.host))
        }
    }

    private fun request(connection: HaConnection, path: String, data: JsonObject? = null): Request =
        authorized(connection, connection.baseUrl.newBuilder().addPathSegments(path).build(), data)

    private fun authorized(connection: HaConnection, url: HttpUrl, data: JsonObject? = null) = Request(
        url,
        headersOf("Authorization", "Bearer ${connection.token}"),
        body = data?.toString()?.toRequestBody(JSON_MEDIA_TYPE),
    )

    private fun statusError(code: Int): HaError = when (code) {
        HTTP_UNAUTHORIZED -> HaError.Unauthorized
        HTTP_FORBIDDEN -> HaError.NotAdmin
        else -> HaError.Http(code)
    }

    private fun errorMessage(answer: String): String = jsonObjectOrNull(answer)?.text("message") ?: answer

    private companion object {
        val IMAGE_CONNECT_TIMEOUT: Duration = Duration.ofSeconds(4)
        val IMAGE_CALL_TIMEOUT: Duration = Duration.ofSeconds(8)
        val JSON_MEDIA_TYPE = "application/json".toMediaType()
    }
}
