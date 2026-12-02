package io.github.hazymorning.ginko.ha

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** IndieAuth: the redirect shares the client_id host and is never loaded. */
object HaLoginPage {
    const val CLIENT_ID = "https://github.com/hazymorning/Ginko"
    const val REDIRECT_URI = "https://github.com/hazymorning/Ginko/ha-login"

    private val redirect = REDIRECT_URI.toHttpUrl()

    fun authorizeUrl(baseUrl: HttpUrl, state: String): HttpUrl = root(baseUrl)
        .newBuilder()
        .addPathSegments("auth/authorize")
        .addQueryParameter("response_type", "code")
        .addQueryParameter("client_id", CLIENT_ID)
        .addQueryParameter("redirect_uri", REDIRECT_URI)
        .addQueryParameter("state", state)
        .build()

    /** HA only serves from the root, so pasted dashboard paths are dropped. */
    fun root(url: HttpUrl): HttpUrl = url
        .newBuilder()
        .encodedPath("/")
        .query(null)
        .fragment(null)
        .build()

    sealed interface Result {
        data class Code(val code: String) : Result

        data object Cancelled : Result
    }

    fun resultOf(url: String, state: String): Result? {
        val target = url.toHttpUrlOrNull() ?: return null
        if (target.scheme != redirect.scheme || target.host != redirect.host ||
            target.encodedPath != redirect.encodedPath
        ) {
            return null
        }
        val code = target.queryParameter("code")
        return if (code != null && target.queryParameter("state") == state) Result.Code(code) else Result.Cancelled
    }
}
