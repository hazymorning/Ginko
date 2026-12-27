package io.github.hazymorning.ginko.template

import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test

class SourceElementsTest {
    private val source =
        """
        <!DOCTYPE html><html><head><style>.a > div { color: red }</style></head><body>
        <!-- <div class="commented"> -->
        <div class="tile" data-action="app:x" aria-label="X"><svg viewBox="0 0 24 24"><path d="M0 0"/><svg><g/></svg></svg><span>Hi</span></div>
        {% for i in range(2) %}<p class="{{ 'a' if i else 'b' }}">{{ i }}</p>{% endfor %}
        {{ '<div class="inside-jinja">' }}
        <img src="/app-icon/x" alt="" title="a > b">
        <script>if (a < b) document.write('<div>');</script>
        </body></html>
        """.trimIndent()

    private val markers = Regex(""" data-ginko-src="\d+"""")

    @Test
    fun `visible tags are marked in order, scripts, styles, drawings, comments and Jinja are not`() {
        val annotated = SourceElements.annotate(source)
        assertThat(annotated.tags.map { it.name }).containsExactly("div", "span", "p", "img").inOrder()
        assertThat(annotated.html).contains("""<div data-ginko-src="0" class="tile" data-action="app:x"""")
        assertThat(annotated.html).contains("""<span data-ginko-src="1">""")
        assertThat(annotated.html).contains("""<p data-ginko-src="2" class="{{ 'a' if i else 'b' }}">""")
        assertThat(annotated.html).contains("""<img data-ginko-src="3" src="/app-icon/x"""")
        assertThat(annotated.html.replace(markers, "")).isEqualTo(source)
    }

    @Test
    fun `tags know their place in the source and whether Jinja computes them`() {
        val tags = SourceElements.annotate(source).tags
        for (tag in tags) assertThat(source.substring(tag.start, tag.end)).isEqualTo(tag.text)
        assertThat(tags[0].text).isEqualTo("""<div class="tile" data-action="app:x" aria-label="X">""")
        assertThat(tags[3].text).isEqualTo("""<img src="/app-icon/x" alt="" title="a > b">""")
        assertThat(tags.map { it.dynamic }).containsExactly(false, false, true, false).inOrder()
    }

    @Test
    fun `the end of an element is the tag that closes it, not one inside`() {
        val nested = "<div><p>1</p><div>2</div><!-- </div> --><script>'</div>'</script></div><div></div>"
        val outer = SourceElements.tags(nested).first()
        assertThat(SourceElements.contentEnd(nested, outer)).isEqualTo(nested.indexOf("</div><div></div>"))
        val open = "<main><p>1</p>"
        assertThat(SourceElements.contentEnd(open, SourceElements.tags(open).first())).isNull()
    }

    @Test
    fun `the page's own content lies behind the head and before the closing tags`() {
        fun content(page: String) = SourceElements.body(page).let { page.substring(it.start, it.end) }
        assertThat(content(source)).startsWith("\n<!-- <div")
        assertThat(content(source)).endsWith("</script>\n")
        assertThat(content("<!doctype html><html><p>1</p></html>")).isEqualTo("<p>1</p>")
        assertThat(content("<head><title></body></title></head><p>1</p>")).isEqualTo("<p>1</p>")
        assertThat(content("<p>1</p>")).isEqualTo("<p>1</p>")
        assertThat(content("")).isEmpty()
    }

    @Test
    fun `tags, comments, scripts and drawings are no place for an element`() {
        fun inside(text: String, by: Int = 1) = SourceElements.insideMarkup(source, source.indexOf(text) + by)
        for (text in listOf("<div class=\"tile\"", "commented", "color: red", "M0 0", "a < b", "{% for", "'a' if i")) {
            assertThat(inside(text)).isTrue()
        }
        for (text in listOf("Hi", "<p class", "{{ i }}")) assertThat(inside(text, by = 0)).isFalse()
        assertThat(SourceElements.insideMarkup(source, source.length)).isFalse()
    }

    @Test
    fun `a new action replaces the old one in place and keeps the other attributes`() {
        val tag =
            tag(
                """<div class="tile clock" data-action="intent" """ +
                    """data-intent-action="android.intent.action.SHOW_ALARMS" aria-label="Clock" data-x="1">""",
            )
        val retagged = SourceElements.retag(tag, listOf("data-action" to "app:com.example.clock"), "Clock")
        assertThat(retagged)
            .isEqualTo("""<div class="tile clock" data-action="app:com.example.clock" aria-label="Clock" data-x="1">""")
    }

    @Test
    fun `an element without action gets one after its attributes`() {
        assertThat(SourceElements.retag(tag("""<div class="tile">"""), listOf("data-action" to "refresh"), "Refresh"))
            .isEqualTo("""<div class="tile" data-action="refresh" aria-label="Refresh">""")
        assertThat(SourceElements.retag(tag("""<img src="x" />"""), listOf("data-action" to "refresh"), null))
            .isEqualTo("""<img src="x" data-action="refresh" />""")
        assertThat(SourceElements.retag(tag("<p>"), listOf("data-action" to "refresh"), null))
            .isEqualTo("""<p data-action="refresh">""")
    }

    @Test
    fun `an empty action removes all action attributes and keeps the label`() {
        val tag =
            tag(
                """<a data-action="ha:light.toggle" data-entity="light.kitchen" data-data='{"a": 1}' aria-label="K" class="b">""",
            )
        assertThat(SourceElements.retag(tag, emptyList(), null)).isEqualTo("""<a aria-label="K" class="b">""")
    }

    @Test
    fun `another label or quoting does not change the action`() {
        val tag = """<a data-action="refresh" aria-label="Weather">"""
        assertThat(SourceElements.sameAction(tag, "<a data-action='refresh' aria-label='Refresh' class='b'>")).isTrue()
        assertThat(SourceElements.sameAction(tag, """<a aria-label="Weather">""")).isFalse()
        assertThat(SourceElements.sameAction(tag, """<a data-action="refresh" data-entity="light.a">""")).isFalse()
    }

    @Test
    fun `an entity that is only shown stays when the element gets another action`() {
        val shown = tag("""<div class="tile" data-entity="sensor.power" aria-label="Power">""")
        assertThat(SourceElements.retag(shown, listOf("data-action" to "app:com.example.energy"), "Energy"))
            .isEqualTo(
                """<div class="tile" data-entity="sensor.power" data-action="app:com.example.energy" aria-label="Energy">""",
            )
        assertThat(
            SourceElements.retag(shown, emptyList(), null),
        ).isEqualTo("""<div class="tile" aria-label="Power">""")
        assertThat(SourceElements.retag(shown, listOf("data-entity" to "sensor.water"), "Water"))
            .isEqualTo("""<div class="tile" data-entity="sensor.water" aria-label="Water">""")
    }

    @Test
    fun `the entity of a Home Assistant action goes with the action`() {
        val switch = tag("""<div data-action="ha:light.toggle" data-entity="light.hallway">""")
        assertThat(SourceElements.retag(switch, listOf("data-action" to "refresh"), null))
            .isEqualTo("""<div data-action="refresh">""")
        val shownWithApp = tag("""<div data-entity="sensor.power" data-action='app:com.example.energy'>""")
        assertThat(
            SourceElements.retag(shownWithApp, emptyList(), null),
        ).isEqualTo("""<div data-entity="sensor.power">""")
    }

    @Test
    fun `values are escaped and attribute names match in any case and quoting`() {
        val tag = tag("""<DIV Data-Action=refresh class='x' ARIA-LABEL="Old">""")
        val retagged =
            SourceElements.retag(tag, listOf("data-action" to "url:https://example.com/?a=1&b=\"2\""), "Tom's")
        assertThat(retagged)
            .isEqualTo(
                """<DIV data-action="url:https://example.com/?a=1&amp;b=&quot;2&quot;" aria-label="Tom&#39;s" class='x'>""",
            )
    }

    @Test
    fun `tags with Jinja are only changed in the code`() {
        val tag = tag("""<div data-action="ha:light.toggle" data-entity="{{ light.entity_id }}">""")
        assertThat(tag.dynamic).isTrue()
        assertThrows(IllegalArgumentException::class.java) {
            SourceElements.retag(tag, listOf("data-action" to "refresh"), null)
        }
    }

    @Test
    fun `Jinja and quotes inside a tag do not end it early`() {
        val text = """<div title="{{ "a>b" }}" data-x='>'>after"""
        val tags = SourceElements.annotate(text).tags
        assertThat(tags).hasSize(1)
        assertThat(tags[0].text).isEqualTo("""<div title="{{ "a>b" }}" data-x='>'>""")
    }

    private fun tag(text: String): SourceElements.Tag = SourceElements.annotate(text).tags.single()

    @Test
    fun `tags are found without annotating, and their attributes read as the page sees them`() {
        val source =
            """<div data-action="ha:light.turn_on" data-data="{&quot;brightness_pct&quot;: 30}" """ +
                """DATA-Entity='light.a' hidden><script><b data-action="x"></b></script></div>"""
        val tags = SourceElements.tags(source)
        assertThat(tags.map { it.name }).containsExactly("div")
        assertThat(SourceElements.annotate(source).tags).isEqualTo(tags)
        assertThat(SourceElements.attributesOf(tags.single().text)).containsExactly(
            "data-action",
            "ha:light.turn_on",
            "data-data",
            """{"brightness_pct": 30}""",
            "data-entity",
            "light.a",
            "hidden",
            "",
        )
    }
}
