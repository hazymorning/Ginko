package io.github.hazymorning.ginko.ha

import com.google.common.truth.Truth.assertThat
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Test

class HaLoginPageTest {
    @Test
    fun `login address points at the root of the entered server`() {
        val url = HaLoginPage.authorizeUrl("http://homeassistant.local:8123/lovelace/0?edit=1".toHttpUrl(), "s1")
        assertThat(url.encodedPath).isEqualTo("/auth/authorize")
        assertThat(url.port).isEqualTo(8123)
        assertThat(url.queryParameter("response_type")).isEqualTo("code")
        assertThat(url.queryParameter("client_id")).isEqualTo(HaLoginPage.CLIENT_ID)
        assertThat(url.queryParameter("redirect_uri")).isEqualTo(HaLoginPage.REDIRECT_URI)
        assertThat(url.queryParameter("state")).isEqualTo("s1")
        assertThat(url.queryParameter("edit")).isNull()
    }

    @Test
    fun `redirect with code and matching state completes the sign-in`() {
        val result = HaLoginPage.resultOf("${HaLoginPage.REDIRECT_URI}?code=abc123&state=s1", "s1")
        assertThat(result).isEqualTo(HaLoginPage.Result.Code("abc123"))
    }

    @Test
    fun `redirect without code or with another state is a cancelled sign-in`() {
        assertThat(HaLoginPage.resultOf("${HaLoginPage.REDIRECT_URI}?code=abc123&state=other", "s1"))
            .isEqualTo(HaLoginPage.Result.Cancelled)
        assertThat(HaLoginPage.resultOf("${HaLoginPage.REDIRECT_URI}?error=access_denied&state=s1", "s1"))
            .isEqualTo(HaLoginPage.Result.Cancelled)
    }

    @Test
    fun `other pages are not the end of the sign-in`() {
        assertThat(HaLoginPage.resultOf("http://homeassistant.local:8123/auth/authorize?state=s1", "s1")).isNull()
        assertThat(HaLoginPage.resultOf("${HaLoginPage.CLIENT_ID}/other?code=abc&state=s1", "s1")).isNull()
        assertThat(HaLoginPage.resultOf("not a url", "s1")).isNull()
    }
}
