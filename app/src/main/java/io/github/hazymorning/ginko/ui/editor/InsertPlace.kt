package io.github.hazymorning.ginko.ui.editor

import androidx.compose.ui.text.TextRange
import io.github.hazymorning.ginko.render.SourceNode
import io.github.hazymorning.ginko.template.SourceElements

/** A change that puts [text] in the place of [range], with the cursor behind the new element. */
data class Insertion(val range: TextRange, val text: String, val cursor: Int)

object InsertPlace {
    /** At the [cursor] if an element can go there, else at the end of the [container], else at the end of the page. */
    fun of(source: String, element: String, cursor: TextRange?, container: SourceElements.Tag?): Insertion {
        val body = SourceElements.body(source)
        val fits =
            cursor != null &&
                cursor.min >= body.start &&
                cursor.max <= body.end &&
                !SourceElements.insideMarkup(source, cursor.min) &&
                !SourceElements.insideMarkup(source, cursor.max)
        if (fits) return Insertion(cursor, element, cursor.min + element.length)
        val end = container?.let { SourceElements.contentEnd(source, it) } ?: body.end
        return atEnd(source, element, end, container)
    }

    /**
     * The innermost element that fills the widget and holds others. What goes in at its end can be seen, while behind
     * it a card that covers the widget would hide it.
     */
    fun container(
        nodes: List<SourceNode>,
        tags: List<SourceElements.Tag>,
        width: Int,
        height: Int,
    ): SourceElements.Tag? {
        val filling =
            nodes.filter { node ->
                node.bounds.width >= width * FILLS &&
                    node.bounds.height >= height * FILLS &&
                    tags.getOrNull(node.tagIndex)?.name in CONTAINERS
            }
        return (filling.lastOrNull { it.holds } ?: filling.lastOrNull())?.let { tags[it.tagIndex] }
    }

    private fun atEnd(source: String, element: String, end: Int, container: SourceElements.Tag?): Insertion {
        val lineStart = source.lastIndexOf('\n', end - 1) + 1
        val closingIndent = source.substring(lineStart, end)
        if (end == source.length) {
            val line = if (closingIndent.isEmpty()) element else "\n$element"
            return Insertion(TextRange(end), line, end + line.length)
        }
        if (lineStart == 0 || closingIndent.isNotBlank()) {
            return Insertion(TextRange(end), element, end + element.length)
        }
        val above = source.substring(0, lineStart).trimEnd()
        val aboveStart = above.lastIndexOf('\n') + 1
        val indent =
            if (container != null && container.start >= aboveStart) {
                closingIndent + INDENT
            } else {
                above.substring(aboveStart).takeWhile(Char::isWhitespace)
            }
        return Insertion(TextRange(lineStart), "$indent$element\n", lineStart + indent.length + element.length)
    }

    private const val INDENT = "  "
    private const val FILLS = 0.75f
    private val CONTAINERS = setOf("div", "main", "section", "article", "aside", "header", "footer", "nav", "form", "a")
}
