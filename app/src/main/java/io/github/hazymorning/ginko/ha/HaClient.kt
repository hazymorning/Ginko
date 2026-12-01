package io.github.hazymorning.ginko.ha

import java.io.IOException
import java.time.Duration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

/** Where Home Assistant runs and how to authenticate. The token is never printed. */
class HaConnection(val baseUrl: HttpUrl, val token: String) {
    override fun toString(): String = "HaConnection($baseUrl)"
}

sealed interface HaError {
    /** Connection failed or timed out; [detail] never contains the token. */
    data class Unreachable(val detail: String) : HaError

    /** Android 17 blocks the local network without the ACCESS_LOCAL_NETWORK permission. */
    data object LocalNetworkDenied : HaError

    data object Unauthorized : HaError

    /** The token's user is not an administrator, which template rendering requires. */
    data object NotAdmin : HaError

    data class Template(val message: String) : HaError

    data class Http(val code: Int) : HaError

    /** Home Assistant answered in a form the app does not understand. */
    data object UnexpectedAnswer : HaError

    /** Home Assistant refused a sign-in step, with its reason. */
    data class Rejected(val message: String) : HaError

    /**
     * Plain http to [host] would have gone to [address] outside the local network; the token was
     * not sent ([HaHttp]).
     */
    data class PlainHttpRefused(val host: String, val address: String) : HaError
}

sealed interface HaResult<out T> {
    data class Ok<T>(val value: T) : HaResult<T>

    data class Failed(val error: HaError) : HaResult<Nothing>
}

/** Home Assistant REST API: template rendering, action calls and images. */
class HaClient(private val http: HaHttp, private val localNetwork: LocalNetwork) {
    /** For actions, which must never reach Home Assistant twice. */
    private val once = http.once()

    /**
     * Images are fetched while a page loads, on the WebView's loader thread, and a page has a few
     * seconds to get ready: an image that does not arrive by then only holds up other pages.
     */
    private val imageHttp = http.withTimeouts(IMAGE_CONNECT_TIMEOUT, IMAGE_CALL_TIMEOUT)

    /** Checks the URL, the token and administrator rights (needed to render templates). */
    suspend fun check(connection: HaConnection): HaResult<Unit> =
        when (val rendered = renderTemplate(connection, "{{ 1 }}")) {
            is HaResult.Ok -> HaResult.Ok(Unit)
            is HaResult.Failed -> rendered
        }

    /** Renders a Jinja template with [variables]; the result is the template's text output. */
    suspend fun renderTemplate(
        connection: HaConnection,
        template: String,
        variables: JsonObject? = null,
    ): HaResult<String> {
        val body = templateBody(template, variables).toString().toRequestBody(JSON_MEDIA_TYPE)
        return send(connection, request(connection, "api/template").post(body).build()) { response ->
            when (response.code) {
                HTTP_OK -> HaResult.Ok(response.body.string())
                HTTP_BAD_REQUEST -> HaResult.Failed(HaError.Template(errorMessage(response)))
                else -> HaResult.Failed(statusError(response.code))
            }
        }
    }

    suspend fun callService(
        connection: HaConnection,
        domain: String,
        service: String,
        data: JsonObject,
    ): HaResult<Unit> {
        val request =
            request(
                connection,
                "api/services/$domain/$service",
            ).post(data.toString().toRequestBody(JSON_MEDIA_TYPE)).build()
        return send(connection, request, once) { response ->
            if (response.code == HTTP_OK) HaResult.Ok(Unit) else HaResult.Failed(statusError(response.code))
        }
    }

    /** The state of [entityId] with its attributes (`GET /api/states/<entity_id>`). */
    suspend fun state(connection: HaConnection, entityId: String): HaResult<JsonObject> {
        if (!ENTITY_ID.matches(entityId)) return HaResult.Failed(HaError.Http(HTTP_NOT_FOUND))
        return send(connection, request(connection, "api/states/$entityId").get().build()) { response ->
            if (response.code != HTTP_OK) return@send HaResult.Failed(statusError(response.code))
            val state =
                try {
                    Json.parseToJsonElement(response.body.string()) as? JsonObject
                } catch (_: SerializationException) {
                    null
                }
            state?.let { HaResult.Ok(it) } ?: HaResult.Failed(HaError.UnexpectedAnswer)
        }
    }

    /** Fetches [pathAndQuery] relative to the Home Assistant URL; blocking, for the WebView's loader thread. */
    fun fetchBlocking(connection: HaConnection, pathAndQuery: String): HaResult<Response> {
        if (localNetwork.isBlocked(connection.baseUrl.host)) return HaResult.Failed(HaError.LocalNetworkDenied)
        val url =
            connection.baseUrl.resolve(pathAndQuery.removePrefix("/"))
                ?: return HaResult.Failed(HaError.Http(HTTP_NOT_FOUND))
        val base = connection.baseUrl
        if (url.scheme != base.scheme || url.host != base.host || url.port != base.port) {
            // Neither "../" nor a full URL may lead the token to another server or to plain http.
            return HaResult.Failed(HaError.Http(HTTP_NOT_FOUND))
        }
        return try {
            HaResult.Ok(imageHttp.forUrl(url).newCall(authorized(connection, url).get().build()).execute())
        } catch (error: IOException) {
            HaResult.Failed(HaHttp.errorOf(error, url.host))
        }
    }

    private suspend fun <T> send(
        connection: HaConnection,
        request: Request,
        client: HaHttp = http,
        handle: (Response) -> HaResult<T>,
    ): HaResult<T> = withContext(Dispatchers.IO) {
        val blocked = localNetwork.isBlocked(connection.baseUrl.host)
        if (blocked) return@withContext HaResult.Failed(HaError.LocalNetworkDenied)
        try {
            client
                .forUrl(request.url)
                .newCall(request)
                .execute()
                .use(handle)
        } catch (error: IOException) {
            HaResult.Failed(HaHttp.errorOf(error, request.url.host))
        }
    }

    private fun request(connection: HaConnection, path: String): Request.Builder = authorized(
        connection,
        connection.baseUrl
            .newBuilder()
            .addPathSegments(path)
            .build(),
    )

    private fun authorized(connection: HaConnection, url: HttpUrl) =
        Request.Builder().url(url).header("Authorization", "Bearer ${connection.token}")

    private fun statusError(code: Int): HaError = when (code) {
        HTTP_UNAUTHORIZED -> HaError.Unauthorized
        HTTP_FORBIDDEN -> HaError.NotAdmin
        else -> HaError.Http(code)
    }

    /** Home Assistant answers template errors with JSON {"message": "..."} or plain text. */
    private fun errorMessage(response: Response): String {
        val text = response.body.string()
        val json =
            try {
                Json.parseToJsonElement(text) as? JsonObject
            } catch (_: SerializationException) {
                // Plain text answer: it is the message itself.
                null
            }
        return json?.text("message") ?: text
    }

    companion object {
        private val IMAGE_CONNECT_TIMEOUT: Duration = Duration.ofSeconds(4)
        private val IMAGE_CALL_TIMEOUT: Duration = Duration.ofSeconds(8)
        private val JSON_MEDIA_TYPE = "application/json".toMediaType()
        private val ENTITY_ID = Regex("""^[a-z0-9_]+\.[a-z0-9_]+$""")
        private const val HTTP_OK = 200
        private const val HTTP_BAD_REQUEST = 400
        private const val HTTP_UNAUTHORIZED = 401
        private const val HTTP_FORBIDDEN = 403
        private const val HTTP_NOT_FOUND = 404

        /** The body of POST /api/template; Home Assistant passes `variables` to the template. */
        internal fun templateBody(template: String, variables: JsonObject?): JsonObject = buildJsonObject {
            put("template", template)
            variables?.let { put("variables", it) }
        }
    }
}
