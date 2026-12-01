package io.github.hazymorning.ginko.ha

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * The sign-in page of Home Assistant (`/auth/authorize`) for this app.
 * https://developers.home-assistant.io/docs/auth_api/#authorize
 *
 * Home Assistant identifies apps by a URL (IndieAuth), names it on its login page ("You are about
 * to give … access") and accepts a redirect address on the same host without loading anything from
 * it. The project page makes that notice recognizable. The login screen catches the navigation to
 * the redirect address and reads the code there, so the address itself is never loaded.
 */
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

    /** Home Assistant serves everything from the root; a pasted address of a dashboard keeps only that. */
    fun root(url: HttpUrl): HttpUrl = url
        .newBuilder()
        .encodedPath("/")
        .query(null)
        .fragment(null)
        .build()

    sealed interface Result {
        data class Code(val code: String) : Result

        /** Left without a code, declined, or a state that does not belong to this sign-in. */
        data object Cancelled : Result
    }

    /** The outcome for a navigation to the redirect address; null for any other address. */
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
