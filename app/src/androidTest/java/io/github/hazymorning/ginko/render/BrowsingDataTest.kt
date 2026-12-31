package io.github.hazymorning.ginko.render

import android.content.Context
import android.webkit.CookieManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BrowsingDataTest {
    @Test
    fun noCookieOfALoginPageStays(): Unit = runBlocking(Dispatchers.Main) {
        val cookies = CookieManager.getInstance()
        cookies.setCookie(LOGIN_PAGE, "session=1; Max-Age=3600")
        assertThat(cookies.getCookie(LOGIN_PAGE)).isEqualTo("session=1")
        forgetBrowsingData(ApplicationProvider.getApplicationContext<Context>())
        withTimeoutOrNull(10_000) { while (cookies.getCookie(LOGIN_PAGE) != null) delay(10) }
        assertThat(cookies.getCookie(LOGIN_PAGE)).isNull()
    }

    private companion object {
        const val LOGIN_PAGE = "https://home.example/auth/authorize"
    }
}
