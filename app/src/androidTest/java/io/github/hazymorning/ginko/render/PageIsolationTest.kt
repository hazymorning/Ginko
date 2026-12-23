package io.github.hazymorning.ginko.render

import android.content.Context
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import io.github.hazymorning.ginko.graph
import io.github.hazymorning.ginko.ha.HaDocument
import io.github.hazymorning.ginko.template.TemplatePermissions
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PageIsolationTest {
    private val renderer = ApplicationProvider.getApplicationContext<Context>().graph.renderer

    @Test
    fun aTemplateFindsNoCookieOfAnotherOne(): Unit = runBlocking {
        val setsCookies =
            "document.cookie = 'named=1'; document.cookie = 'nameless'; " +
                "return ['named=1', 'nameless'].every((it) => document.cookie.includes(it));"
        assertThat(holds(setsCookies)).isTrue()
        assertThat(holds("return document.cookie === '';")).isTrue()
    }

    @Test
    fun scriptsCannotOpenConnectionsPastTheAppsPolicy(): Unit = runBlocking {
        val hintAndFrameInScriptText = "\\u003clink rel=preconnect href=https://x.example>\\u003ciframe>\\u003c/iframe>"
        listOf(
            "return !window.RTCPeerConnection && !window.webkitRTCPeerConnection && !window.RTCDataChannel;",
            "const box = document.createElement('div'); " +
                "box.innerHTML = '$hintAndFrameInScriptText'; " +
                "return box.children.length === 2 && !box.querySelector('link, iframe');",
            "const link = document.createElement('link'); link.rel = 'preconnect'; " +
                "link.setAttribute('rel', 'dns-prefetch'); link.relList.add('prerender'); return link.rel === '';",
            "return !(document.createElement('iframe') instanceof HTMLIFrameElement);",
            "try { trustedTypes.createPolicy('default', {}); return false; } catch { return true; }",
        ).forEach { assertWithMessage(it).that(holds(it)).isTrue() }
    }

    @Test
    fun aRequestToAnotherHostIsBlockedAndNamed(): Unit = runBlocking {
        val result = renderScript("fetch('https://blocked.example/data').catch(() => {});")
        assertThat(result.blocked).containsExactly(TemplatePermissions.internet("blocked.example"))
    }

    @Test
    fun scriptsCannotChangeTheWidgetsData(): Unit = runBlocking {
        val everyPartIsFrozen = "return [widget, widget.battery, widget.grid].every((it) => it && Object.isFrozen(it));"
        assertThat(holds(everyPartIsFrozen)).isTrue()
    }

    private suspend fun holds(check: String): Boolean {
        val bitmap =
            renderScript(
                "const holds = (() => { $check })(); " +
                    "document.documentElement.style.background = holds ? 'rgb(0, 255, 0)' : 'rgb(255, 0, 0)';",
            ).bitmap
        val color = bitmap.getPixel(bitmap.width / 2, bitmap.height / 2)
        return Color.green(color) > Color.red(color)
    }

    private suspend fun renderScript(script: String): RenderResult.Success {
        val html = "<!DOCTYPE html><body><script>$script</script></body>"
        val result = renderer.render(RenderRequest(HaDocument(html), SIZE, dark = false, async = false))
        assertWithMessage(result.toString()).that(result).isInstanceOf(RenderResult.Success::class.java)
        return result as RenderResult.Success
    }

    private companion object {
        val SIZE = WidgetSize(80f, 80f)
    }
}
