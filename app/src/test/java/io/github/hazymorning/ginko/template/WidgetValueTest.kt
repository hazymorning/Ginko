package io.github.hazymorning.ginko.template

import com.google.common.truth.Truth.assertThat
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Test

class WidgetValueTest {
    private val texts = mapOf(WidgetValue.TIME to "14:05", WidgetValue.EVENT to "Lunch <with> Sam & Co, 12:30")

    @Test
    fun `puts texts into elements`() {
        val page = """<p>It is <b data-widget-value="time">00:00</b>.</p><i data-widget-value=event>None</i>"""
        assertThat(WidgetValue.fillIn(page, texts)).isEqualTo(
            """<p>It is <b data-widget-value="time">14:05</b>.</p>""" +
                "<i data-widget-value=event>Lunch &lt;with&gt; Sam &amp; Co, 12:30</i>",
        )
    }

    @Test
    fun `replaces all an element has in it and keeps the lines`() {
        val page = "<div data-widget-value='time'>\n  <div>a</div>\n  <!-- </div> -->\n</div>\n<script>x</script>"
        assertThat(WidgetValue.fillIn(page, texts))
            .isEqualTo("<div data-widget-value='time'>14:05\n\n\n</div>\n<script>x</script>")
        val nested = """<div data-widget-value="time"><b data-widget-value="event">-</b></div>"""
        assertThat(WidgetValue.fillIn(nested, texts)).isEqualTo("""<div data-widget-value="time">14:05</div>""")
    }

    @Test
    fun `an element without an end does not take that of the next one`() {
        val open = """<b data-widget-value="time">a """
        assertThat(WidgetValue.fillIn("$open${open}b</b>", texts))
            .isEqualTo("""$open<b data-widget-value="time">14:05</b>""")
    }

    @Test(timeout = 10_000)
    fun `elements without an end hold nothing up`() {
        val page = """<b data-widget-value="time">""".repeat(40_000)
        assertThat(WidgetValue.fillIn(page, texts)).isEqualTo(page)
    }

    @Test
    fun `puts in what other apps have sent`() {
        val received =
            buildJsonObject {
                put("living_room", "21.5 °C & <dry>")
                put("lines", "one\ntwo")
            }
        val page = """<b data-widget-value="values.Living room">-</b><i data-widget-value="time">-</i>"""
        assertThat(WidgetValue.fillIn(page, texts, received)).isEqualTo(
            """<b data-widget-value="values.Living room">21.5 °C &amp; &lt;dry&gt;</b>""" +
                """<i data-widget-value="time">14:05</i>""",
        )
        assertThat(WidgetValue.fillIn(page, emptyMap(), received)).endsWith("""<i data-widget-value="time">-</i>""")
        // The line breaks of a value do not count as lines of the template.
        assertThat(WidgetValue.fillIn("<p data-widget-value='values.lines'>\n-</p>\n<p>", emptyMap(), received))
            .isEqualTo("<p data-widget-value='values.lines'>one&#10;two\n</p>\n<p>")
        for (unknown in listOf("values.other", "values.", "living_room", "value.living_room")) {
            val element = """<b data-widget-value="$unknown">Unknown</b>"""
            assertThat(WidgetValue.fillIn(element, texts, received)).isEqualTo(element)
        }
    }

    @Test
    fun `leaves alone what has no text`() {
        for (page in listOf(
            """<b data-widget-value="weather">Unknown</b>""",
            """<b data-widget-value="tide">High</b>""",
            """<b data-widget-value>Empty</b>""",
            """<b data-widget-value="time">Never closed""",
            """<!-- <b data-widget-value="time">-</b> --><script>'<b data-widget-value="time">-</b>'</script>""",
        )) {
            assertThat(WidgetValue.fillIn(page, texts)).isEqualTo(page)
        }
    }
}
