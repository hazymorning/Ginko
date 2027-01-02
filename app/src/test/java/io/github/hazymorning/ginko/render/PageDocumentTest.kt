package io.github.hazymorning.ginko.render

import com.google.common.truth.Truth.assertThat
import io.github.hazymorning.ginko.ha.HaDocument
import io.github.hazymorning.ginko.sources.Battery
import io.github.hazymorning.ginko.sources.WidgetData
import io.github.hazymorning.ginko.template.WidgetValue
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Test

class PageDocumentTest {
    private val device =
        DeviceData(
            now = "2026-11-26T12:00:00Z",
            locale = "en-US",
            hourCycle = "h12",
            battery = Battery(level = 50),
            nextAlarm = null,
        )

    private fun compose(
        template: String,
        permissions: RenderPermissions = RenderPermissions(),
        inspect: Boolean = false,
        data: WidgetData = WidgetData.NONE,
        homeAssistant: Boolean = false,
    ) = PageDocument.compose(
        RenderRequest(
            HaDocument(template, homeAssistant),
            WidgetSize(100f, 100f),
            dark = false,
            async = false,
            permissions = permissions,
            data = data,
            inspect = inspect,
        ),
        device,
        cssVariables = emptyMap(),
        token = 1,
    )

    @Test
    fun `the bundled font is declared and the data fields are always present`() {
        val document = compose("<p>x</p>")
        assertThat(document).contains("font-family:\"Google Sans Flex\"")
        assertThat(document).contains("/assets/fonts/google-sans-flex.woff2")
        assertThat(document).contains(
            """"location":null,"weather":null,"events":null,""" +
                """"bluetooth":null,"storage":null,"network":null,"sound":null,"values":{},""",
        )
    }

    @Test
    fun `no value can end the attribute that holds the data`() {
        val data = WidgetData(location = buildJsonObject { put("name", "L'Aquila & <Roma>") })
        assertThat(compose("<p>x</p>", data = data))
            .contains(""""location":{"name":"L\u0027Aquila \u0026 <Roma>"}""")
    }

    @Test
    fun `values stand in the page from the start`() {
        val page = """<b data-widget-value="time">00:00</b>"""
        assertThat(compose(page, data = WidgetData(texts = mapOf(WidgetValue.TIME to "14:05"))))
            .endsWith("""<b data-widget-value="time">14:05</b>""")
        assertThat(compose(page)).endsWith(page)
    }

    @Test
    fun `what other apps have sent is text for the page, whatever it looks like`() {
        val sent = "<b>L'Aquila</b></script> {{ now() }}"
        val page = """<b data-widget-value="values.test">-</b>"""
        val document = compose(page, data = WidgetData(values = buildJsonObject { put("test", sent) }))
        assertThat(document).contains(""""values":{"test":"<b>L\u0027Aquila</b></script> {{ now() }}"}""")
        assertThat(document).endsWith(
            """<b data-widget-value="values.test">""" +
                "&lt;b&gt;L&#39;Aquila&lt;/b&gt;&lt;/script&gt; {{ now() }}</b>",
        )
    }

    @Test
    fun `widget grid places the widget in the home screen grid`() {
        val grid = LauncherGrid.measure(listOf(listOf(WidgetSize(161f, 159f)), listOf(WidgetSize(351f, 64f))))
        val request = RenderRequest(HaDocument("<p>x</p>"), WidgetSize(161f, 159f), dark = false, async = false)
        assertThat(PageDocument.compose(request, device.copy(grid = grid), emptyMap(), 1)).contains(
            """"grid":{"columns":2,"rows":2,"cellWidth":66.0,"cellHeight":64.0,"gapX":29.0,"gapY":31.0}""",
        )
    }

    @Test
    fun `a script knows whether the device shows 12 or 24 hours`() {
        assertThat(compose("<p>x</p>")).contains(""""locale":"en-US","hourCycle":"h12",""")
    }

    @Test
    fun `a doctype counts as leading only after nothing but comments`() {
        assertThat(compose("<!-- a --> <!-- b -->\n<!doctype html><p>x</p>"))
            .startsWith("<!-- a --> <!-- b -->\n<!doctype html>")
        assertThat(compose("<!-- a --> x --><!doctype html><p>x</p>")).startsWith("<!DOCTYPE html>")
    }

    @Test(timeout = 10_000)
    fun `thousands of comments in front of a page hold nothing up`() {
        val comments = "<!-- a -->\n".repeat(5_000)
        assertThat(compose("$comments<!doctype html><p>x</p>")).startsWith("$comments<!doctype html>")
        assertThat(compose("$comments<p>x</p>")).startsWith("<!DOCTYPE html>")
    }

    @Test
    fun `the app's policy and script come before the template's scripts`() {
        val document = compose("<!DOCTYPE html><html><head><script>layout(innerWidth)</script></head></html>")
        val policy = document.indexOf("http-equiv=\"Content-Security-Policy\"")
        val script = document.indexOf("<script src=\"/assets/page-bridge.js\" data-ginko-page=")
        assertThat(policy).isGreaterThan(0)
        assertThat(script).isGreaterThan(policy)
        assertThat(document.indexOf("layout(innerWidth)")).isGreaterThan(script)
    }

    @Test
    fun `lines keep their number, as messages about scripts name them`() {
        val template = "<!DOCTYPE html>\n<script>\nmissing();\n</script>"
        val document = compose(template)
        assertThat(document.lines().indexOf("missing();")).isEqualTo(template.lines().indexOf("missing();"))
        assertThat(compose("<p>x</p>").lines()).hasSize(1)
    }

    @Test
    fun `widget homeAssistant tells whether Home Assistant rendered the document`() {
        assertThat(compose("<p>x</p>")).contains(""""homeAssistant":false}""")
        assertThat(compose("<p>x</p>", homeAssistant = true)).contains(""""homeAssistant":true}""")
    }

    @Test
    fun `only editor previews are inspected`() {
        assertThat(compose("<p>x</p>")).contains(""""inspect":false""")
        assertThat(compose("<p>x</p>", inspect = true)).contains(""""inspect":true""")
    }

    @Test
    fun `without permissions the page reaches nothing but its own origin`() {
        val policy = PageRequests.contentSecurityPolicy(RenderPermissions())
        assertThat(policy).contains("default-src 'none'")
        assertThat(policy).contains("connect-src 'self';")
        assertThat(policy).contains("worker-src 'none'")
        assertThat(policy).contains("form-action 'none'")
        assertThat(policy).doesNotContain("https://")
        assertThat(policy).contains("require-trusted-types-for 'script'; trusted-types default")
    }

    @Test
    fun `the template's markup goes through the page guard`() {
        val document = compose("<link rel=preconnect href=https://x.example><iframe></iframe>")
        assertThat(document).contains("<meta rel=preconnect href=https://x.example><xmp></xmp>")
        assertThat(document).doesNotContain("<link rel=preconnect")
    }

    @Test
    fun `allowed hosts are added for loading and connecting`() {
        val policy = PageRequests.contentSecurityPolicy(RenderPermissions(internetHosts = setOf("api.example.com")))
        assertThat(policy).contains("connect-src 'self' https://api.example.com wss://api.example.com")
        assertThat(policy).contains("img-src 'self' data: blob: https://api.example.com")
    }
}
