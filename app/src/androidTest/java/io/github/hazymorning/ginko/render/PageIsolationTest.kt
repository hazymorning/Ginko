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
    fun aTemplateFindsNothingThatTheLastOneLeftInItsWebView(): Unit = runBlocking {
        val leavesTraces =
            "window.name = 'left'; history.replaceState('left', ''); document.cookie = 'left=1'; " +
                "if (window.sessionStorage) sessionStorage.left = 'left'; " +
                "return window.name === 'left' && history.state === 'left';"
        val findsNone =
            "return window.name === '' && history.state === null && document.cookie === '' && " +
                "!(window.sessionStorage && sessionStorage.left);"
        renderer.setScreensVisible(true)
        try {
            assertThat(holds(leavesTraces)).isTrue()
            assertThat(holds(findsNone)).isTrue()
            assertThat(renderer.log.entries().last().reused).isTrue()
        } finally {
            renderer.setScreensVisible(false)
        }
    }

    @Test
    fun templatesHaveNoStorageThatTheAppCannotClear(): Unit = runBlocking {
        assertThat(holds("return !window.caches && !window.cookieStore && !navigator.storageBuckets;")).isTrue()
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
            // Older WebViews lack some of these methods or refuse the options, which insert nothing then.
            "const box = document.createElement('div'); " +
                "for (const name of ['setHTML', 'setHTMLUnsafe', 'appendHTMLUnsafe']) " +
                "for (const options of [[], [{ sanitizer: {} }]]) " +
                "try { box[name]('$hintAndFrameInScriptText', ...options); } catch {} " +
                "return (!box.setHTMLUnsafe || box.children.length > 1) && " +
                "!box.querySelector('link, iframe') && !box.streamHTMLUnsafe;",
            "const request = new XMLHttpRequest(); request.open('GET', '/'); request.responseType = 'document'; " +
                "return request.responseType === '' && request.responseXML === null;",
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
        val everyPartIsFrozen =
            "return [widget, widget.battery, widget.grid, widget.values].every((it) => it && Object.isFrozen(it));"
        assertThat(holds(everyPartIsFrozen)).isTrue()
    }

    @Test
    fun aTemplateThatHangsDoesNotDisturbTheNextOne(): Unit = runBlocking {
        val hung = render("while (true);")
        assertThat((hung as RenderResult.Failure).error).isInstanceOf(RenderError.Timeout::class.java)
        assertThat(holds("return true;")).isTrue()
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

    private suspend fun render(script: String): RenderResult {
        val html = "<!DOCTYPE html><body><script>$script</script></body>"
        return renderer.render(RenderRequest(HaDocument(html), SIZE, dark = false, async = false))
    }

    private suspend fun renderScript(script: String): RenderResult.Success {
        val result = render(script)
        assertWithMessage(result.toString()).that(result).isInstanceOf(RenderResult.Success::class.java)
        return result as RenderResult.Success
    }

    private companion object {
        val SIZE = WidgetSize(80f, 80f)
    }
}
