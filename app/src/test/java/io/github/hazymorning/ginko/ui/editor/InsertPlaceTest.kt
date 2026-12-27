package io.github.hazymorning.ginko.ui.editor

import androidx.compose.ui.text.TextRange
import com.google.common.truth.Truth.assertThat
import io.github.hazymorning.ginko.render.PxRect
import io.github.hazymorning.ginko.render.SourceNode
import io.github.hazymorning.ginko.template.SourceElements
import org.junit.Test

class InsertPlaceTest {
    private val page =
        """
        <!DOCTYPE html>
        <html>
        <head><style>p { color: red }</style></head>
        <body>
          <main>
            <p>One</p>
          </main>
          <script>show("<p>");</script>
        </body>
        </html>
        """.trimIndent() + "\n"

    private val main = SourceElements.tags(page).first { it.name == "main" }

    private fun inserted(
        source: String = page,
        cursor: TextRange? = null,
        container: SourceElements.Tag? = null,
        element: String = "<b>New</b>",
    ): String {
        val insertion = InsertPlace.of(source, element, cursor, container)
        val result = source.replaceRange(insertion.range.min, insertion.range.max, insertion.text)
        assertThat(result.substring(0, insertion.cursor)).endsWith(element)
        return result
    }

    @Test
    fun `an element goes in at the cursor, in place of what is selected`() {
        val one = page.indexOf("One")
        assertThat(inserted(cursor = TextRange(one))).isEqualTo(page.replace("One", "<b>New</b>One"))
        assertThat(inserted(cursor = TextRange(one + 3, one))).isEqualTo(page.replace("One", "<b>New</b>"))
    }

    @Test
    fun `where no element can go, it lands before the end of the page`() {
        val expected = page.replace("</script>\n", "</script>\n  <b>New</b>\n")
        val nowhere =
            listOf(0, page.indexOf("color"), page.indexOf("main>") + 1, page.indexOf("show"), page.length)
        for (offset in nowhere) assertThat(inserted(cursor = TextRange(offset))).isEqualTo(expected)
        assertThat(inserted()).isEqualTo(expected)
    }

    @Test
    fun `an element goes to the end of the container, indented like what is there`() {
        val expected = page.replace("<p>One</p>\n", "<p>One</p>\n    <b>New</b>\n")
        assertThat(inserted(container = main)).isEqualTo(expected)
    }

    @Test
    fun `an empty container indents one step further, one on a single line stays on it`() {
        val empty = "<body>\n  <main>\n  </main>\n</body>"
        val tag = SourceElements.tags(empty).single()
        assertThat(inserted(empty, container = tag))
            .isEqualTo("<body>\n  <main>\n    <b>New</b>\n  </main>\n</body>")
        val line = "<body><main><p>One</p></main></body>"
        assertThat(inserted(line, container = SourceElements.tags(line).first()))
            .isEqualTo("<body><main><p>One</p><b>New</b></main></body>")
    }

    @Test
    fun `a fragment without closing tags gets a new line at the end`() {
        assertThat(inserted("<p>One</p>")).isEqualTo("<p>One</p>\n<b>New</b>")
        assertThat(inserted("<p>One</p>\n")).isEqualTo("<p>One</p>\n<b>New</b>")
        assertThat(inserted("")).isEqualTo("<b>New</b>")
    }

    @Test
    fun `the container is the innermost element that fills the widget and holds others`() {
        val source = "<main><section><p>One</p></section><i></i></main>"
        val tags = SourceElements.tags(source)
        val whole = PxRect(0, 0, 400, 200)

        fun node(index: Int, bounds: PxRect, holds: Boolean) =
            SourceNode(index, parentTagIndex = null, bounds, inline = false, holds)
        val main = node(0, whole, holds = true)
        val section = node(1, whole, holds = true)
        val text = node(2, PxRect(0, 0, 100, 40), holds = false)
        assertThat(InsertPlace.container(listOf(main, section, text), tags, 400, 200)?.name).isEqualTo("section")
        val empty = section.copy(holds = false)
        assertThat(InsertPlace.container(listOf(main, empty, text), tags, 400, 200)?.name).isEqualTo("main")
        assertThat(InsertPlace.container(listOf(text), tags, 400, 200)).isNull()
    }

    @Test
    fun `a spot in the text is found again after an edit elsewhere`() {
        val change = TextChange("one two three", "one 2 three")
        assertThat(change.moved(0)).isEqualTo(0)
        assertThat(change.moved(8)).isEqualTo(6)
        assertThat(change.moved(5)).isNull()
        assertThat(TextChange("same", "same").nothing).isTrue()
        assertThat(TextChange("same", "same").moved(2)).isEqualTo(2)
    }
}
