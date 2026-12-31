package io.github.hazymorning.ginko.template

/** Start tags in the source, so preview taps can lead back to them. */
object SourceElements {
    private const val MARKER = "data-ginko-src"

    const val MARKER_KEY = "ginkoSrc"

    private val ACTION_ATTRIBUTES =
        setOf(
            "data-action",
            "data-entity",
            "data-data",
            "data-intent-action",
            "data-intent-data",
            "data-intent-package",
            "data-intent-class",
            "data-intent-extras",
        )

    private const val LABEL_ATTRIBUTE = "aria-label"
    private const val ACTION_ATTRIBUTE = "data-action"
    private const val ENTITY_ATTRIBUTE = "data-entity"
    private const val HOME_ASSISTANT_PREFIX = "ha:"

    private val RAW_TEXT =
        setOf("script", "style", "textarea", "title", "xmp", "noembed", "noframes", "noscript", "iframe", "plaintext")

    private val FOREIGN = setOf("svg", "math")

    private val NON_ELEMENT_TAGS = setOf('!', '?')

    private val NOT_MARKED = setOf("html", "head", "body", "meta", "link", "base", "br", "wbr", "template")

    data class Tag(val start: Int, val end: Int, val name: String, val text: String) {
        val dynamic: Boolean get() = "{{" in text || "{%" in text || "{#" in text
    }

    class Annotated(val html: String, val tags: List<Tag>)

    data class Span(val start: Int, val end: Int)

    private enum class PartKind { START, END, SKIPPED }

    /** A piece of markup. What lies between two parts is text. */
    private class Part(val kind: PartKind, val start: Int, val end: Int, val name: String = "")

    fun annotate(source: String): Annotated {
        val tags = tags(source)
        val html = StringBuilder(source.length + tags.size * (MARKER.length + 8))
        var copied = 0
        tags.forEachIndexed { number, tag ->
            val nameEnd = nameEnd(source, tag.start + 1)
            html.append(source, copied, nameEnd).append(' ').append(MARKER).append("=\"").append(number).append('"')
            copied = nameEnd
        }
        html.append(source, copied, source.length)
        return Annotated(html.toString(), tags)
    }

    fun tags(source: String): List<Tag> = parts(source)
        .filter { it.kind == PartKind.START }
        .filter { it.name !in NOT_MARKED && it.name !in FOREIGN && it.name !in RAW_TEXT }
        .map { Tag(it.start, it.end, it.name, source.substring(it.start, it.end)) }
        .toList()

    /** Where the content of the element that starts with [tag] ends, null if nothing closes it. */
    fun contentEnd(source: String, tag: Tag): Int? = contentEnds(source, from = tag.start)[tag.start]

    /** Where the content of each element behind [from] ends, by the start of its tag, found in one pass. */
    fun contentEnds(source: String, from: Int = 0): Map<Int, Int> {
        val open = mutableMapOf<String, MutableList<Int>>()
        val ends = mutableMapOf<Int, Int>()
        for (part in parts(source, from)) {
            when (part.kind) {
                PartKind.START -> open.getOrPut(part.name, ::mutableListOf) += part.start
                PartKind.END -> open[part.name]?.removeLastOrNull()?.let { ends[it] = part.start }
                PartKind.SKIPPED -> Unit
            }
        }
        return ends
    }

    /** Where the page's own content is: behind the head and before the closing tags. */
    fun body(source: String): Span {
        var start = 0
        var end = source.length
        for (part in parts(source)) {
            val opens =
                when (part.kind) {
                    PartKind.START -> part.name == "html" || part.name == "body"
                    PartKind.END -> part.name == "head"
                    PartKind.SKIPPED -> source.startsWith("<!doctype", part.start, ignoreCase = true)
                }
            if (opens) start = part.end
            if (part.kind == PartKind.END && (part.name == "body" || part.name == "html")) {
                end = part.start
                break
            }
        }
        return Span(start, end.coerceAtLeast(start))
    }

    /** The CSS of the style elements that always apply. */
    fun styles(source: String): List<Span> = parts(source)
        .filter { it.name == "style" && it.kind == PartKind.SKIPPED }
        .mapNotNull { part ->
            val start = tagEnd(source, part.start + 1 + part.name.length)
            val conditional = "media" in attributesOf(source.substring(part.start, start))
            val closing = source.lastIndexOf("</", part.end - 1).takeIf { it >= start } ?: part.end
            if (conditional) null else Span(start, closing)
        }.toList()

    /** Whether [offset] is in a tag, a comment, a script or another place where no element can go. */
    fun insideMarkup(source: String, offset: Int): Boolean =
        parts(source).takeWhile { it.start < offset }.any { offset < it.end }

    fun attributesOf(tagText: String): Map<String, String> =
        attributeSpans(tagText, nameEnd(tagText, 1)).associate { it.name to unescape(valueOf(tagText, it)) }

    fun sameAction(tagText: String, other: String): Boolean = actionOf(tagText) == actionOf(other)

    private fun actionOf(tagText: String) = attributesOf(tagText).filterKeys { it in ACTION_ATTRIBUTES }

    /** `data-entity` is either part of an HA action or only displayed. */
    fun retag(tag: Tag, action: List<Pair<String, String>>, label: String?): String {
        require(!tag.dynamic) { "Tags with Jinja are changed in the code" }
        val text = tag.text
        val nameEnd = nameEnd(text, 1)
        val spans = attributeSpans(text, nameEnd)
        val current = spans.firstOrNull { it.name == ACTION_ATTRIBUTE }?.let { valueOf(text, it) }
        val entityGoes =
            action.any { it.first == ENTITY_ATTRIBUTE } ||
                current?.startsWith(HOME_ASSISTANT_PREFIX) == true ||
                (action.isEmpty() && current == null)
        val removed =
            spans.filter {
                (it.name in ACTION_ATTRIBUTES && (it.name != ENTITY_ATTRIBUTE || entityGoes)) ||
                    (label != null && it.name == LABEL_ATTRIBUTE)
            }
        val insertAt = removed.firstOrNull()?.start ?: spans.lastOrNull()?.end ?: nameEnd
        val result = StringBuilder(text)
        for (span in removed.asReversed()) result.delete(span.start, span.end)
        val added = action + listOfNotNull(label?.let { LABEL_ATTRIBUTE to it })
        result.insert(insertAt, added.joinToString("") { (name, value) -> " $name=\"${escape(value)}\"" })
        return result.toString()
    }

    fun escape(value: String): String = value
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&#39;")

    private fun unescape(value: String): String = value
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&apos;", "'")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&amp;", "&")

    private fun valueOf(text: String, span: AttributeSpan): String = text
        .substring(span.start, span.end)
        .substringAfter('=', "")
        .trim()
        .removeSurrounding("\"")
        .removeSurrounding("'")

    private class AttributeSpan(val name: String, val start: Int, val end: Int)

    private fun attributeSpans(text: String, from: Int): List<AttributeSpan> {
        val spans = mutableListOf<AttributeSpan>()
        var index = from
        while (index < text.length) {
            val start = index
            while (index < text.length && text[index].isWhitespace()) index++
            if (index >= text.length || text[index] == '>' || text.startsWith("/>", index)) break
            val nameStart = index
            while (index < text.length && !text[index].isWhitespace() && text[index] != '=' &&
                text[index] != '>' && !text.startsWith("/>", index)
            ) {
                index++
            }
            if (index == nameStart) {
                index++
                continue
            }
            val name = text.substring(nameStart, index).lowercase()
            var valueIndex = index
            while (valueIndex < text.length && text[valueIndex].isWhitespace()) valueIndex++
            if (valueIndex < text.length && text[valueIndex] == '=') {
                valueIndex++
                while (valueIndex < text.length && text[valueIndex].isWhitespace()) valueIndex++
                val quote = text.getOrNull(valueIndex)
                index =
                    if (quote == '"' || quote == '\'') {
                        val close = text.indexOf(quote, valueIndex + 1)
                        if (close < 0) text.length else close + 1
                    } else {
                        var unquoted = valueIndex
                        while (unquoted < text.length && !text[unquoted].isWhitespace() && text[unquoted] != '>') {
                            unquoted++
                        }
                        unquoted
                    }
            }
            spans += AttributeSpan(name, start, index)
        }
        return spans
    }

    private fun nameEnd(source: String, from: Int): Int {
        var index = from
        while (index < source.length &&
            (source[index].isLetterOrDigit() || source[index] == '-' || source[index] == ':')
        ) {
            index++
        }
        return index
    }

    private fun tagEnd(source: String, from: Int): Int {
        var index = from
        var afterEquals = false
        while (index < source.length) {
            val char = source[index]
            when {
                char == '>' -> return index + 1

                isJinjaStart(source, index) -> {
                    index = skipJinja(source, index)
                    afterEquals = false
                }

                afterEquals && (char == '"' || char == '\'') -> {
                    index = quotedEnd(source, index + 1, char)
                    afterEquals = false
                }

                char == '=' -> {
                    afterEquals = true
                    index++
                }

                char.isWhitespace() -> {
                    index++
                }

                else -> {
                    afterEquals = false
                    index++
                }
            }
        }
        return source.length
    }

    private fun quotedEnd(source: String, from: Int, quote: Char): Int {
        var index = from
        while (index < source.length) {
            when {
                isJinjaStart(source, index) -> index = skipJinja(source, index)
                source[index] == quote -> return index + 1
                else -> index++
            }
        }
        return source.length
    }

    private fun parts(source: String, from: Int = 0): Sequence<Part> = sequence {
        var index = from
        while (index < source.length) {
            val part = partAt(source, index)
            if (part != null) yield(part)
            index = part?.end ?: (index + 1)
        }
    }

    private fun partAt(source: String, start: Int): Part? = when {
        isJinjaStart(source, start) -> Part(PartKind.SKIPPED, start, skipJinja(source, start))

        source[start] != '<' -> null

        source.startsWith("<!--", start) -> Part(PartKind.SKIPPED, start, skipPast(source, start + 4, "-->"))

        source.startsWith("</", start) ->
            Part(PartKind.END, start, skipPast(source, start + 2, ">"), nameAt(source, start + 2))

        source.getOrNull(start + 1) in NON_ELEMENT_TAGS ->
            Part(PartKind.SKIPPED, start, skipPast(source, start + 2, ">"))

        source.getOrNull(start + 1)?.isLetter() == true -> elementAt(source, start)

        else -> null
    }

    private fun elementAt(source: String, start: Int): Part {
        val name = nameAt(source, start + 1)
        val end = tagEnd(source, start + 1 + name.length)
        val foreign = name in FOREIGN
        return if ((foreign || name in RAW_TEXT) && !source.startsWith("/>", end - 2)) {
            Part(PartKind.SKIPPED, start, closingTagEnd(source, end, name, nested = foreign), name)
        } else {
            Part(PartKind.START, start, end, name)
        }
    }

    private fun nameAt(source: String, start: Int): String = source.substring(start, nameEnd(source, start)).lowercase()

    internal fun isJinjaStart(source: String, at: Int): Boolean =
        source.startsWith("{{", at) || source.startsWith("{%", at) || source.startsWith("{#", at)

    internal fun skipJinja(source: String, from: Int): Int = when {
        source.startsWith("{{", from) -> skipPast(source, from + 2, "}}")
        source.startsWith("{%", from) -> skipPast(source, from + 2, "%}")
        else -> skipPast(source, from + 2, "#}")
    }

    private fun closingTagEnd(source: String, from: Int, name: String, nested: Boolean): Int {
        var depth = 1
        var index = from
        while (index < source.length) {
            val open = source.indexOf('<', index)
            if (open < 0) return source.length
            if (source.startsWith("</", open) && isTagName(source, open + 2, name)) {
                depth--
                val end = skipPast(source, open + 2, ">")
                if (depth == 0) return end
                index = end
            } else if (nested && isTagName(source, open + 1, name)) {
                val end = tagEnd(source, open + 1 + name.length)
                if (!source.startsWith("/>", end - 2)) depth++
                index = end
            } else {
                index = open + 1
            }
        }
        return source.length
    }

    private fun isTagName(source: String, at: Int, name: String): Boolean {
        if (!source.regionMatches(at, name, 0, name.length, ignoreCase = true)) return false
        val next = source.getOrNull(at + name.length) ?: return true
        return next.isWhitespace() || next == '>' || next == '/'
    }

    internal fun skipPast(source: String, from: Int, end: String): Int {
        val found = source.indexOf(end, from)
        return if (found < 0) source.length else found + end.length
    }
}
