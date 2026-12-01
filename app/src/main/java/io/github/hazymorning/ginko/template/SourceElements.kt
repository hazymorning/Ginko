package io.github.hazymorning.ginko.template

/**
 * The start tags of a template's elements, so the editor can lead a tap in the preview back to the
 * tag in the source and change what the element does. For the preview render every such tag gets a
 * numbered [MARKER] attribute; the page reports the marked elements with their bounds. Tags inside
 * Jinja, comments, scripts, styles and SVG or MathML drawings are not marked.
 */
object SourceElements {
    /** Attribute added to the tags for the preview render. */
    const val MARKER = "data-ginko-src"

    /** [MARKER] as the page reports it in `element.dataset`. */
    const val MARKER_KEY = "ginkoSrc"

    /** The attributes that make up an action; replaced together when the action changes. */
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

    /** Elements whose content is text, not markup. */
    private val RAW_TEXT =
        setOf("script", "style", "textarea", "title", "xmp", "noembed", "noframes", "noscript", "iframe", "plaintext")

    /** Drawings; their parts are not targets of their own. */
    private val FOREIGN = setOf("svg", "math")

    /** After "<": end tags, declarations and processing instructions, which are not elements. */
    private val NON_ELEMENT_TAGS = setOf('/', '!', '?')

    /** Elements that are not visible targets. */
    private val NOT_MARKED = setOf("html", "head", "body", "meta", "link", "base", "br", "wbr", "template")

    /** A start tag: where it is in the source and its text from "<" to ">". */
    data class Tag(val start: Int, val end: Int, val name: String, val text: String) {
        /** Jinja inside the tag computes attributes, so the tag is only changed in the code. */
        val dynamic: Boolean get() = "{{" in text || "{%" in text || "{#" in text
    }

    class Annotated(
        /** The source with a [MARKER] in every marked tag, for the preview render. */
        val html: String,
        /** The marked tags; a marker's value is the index in this list. */
        val tags: List<Tag>,
    )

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

    /** The start tags of the visible elements, in source order. */
    fun tags(source: String): List<Tag> {
        val tags = mutableListOf<Tag>()
        var index = 0
        while (index < source.length) {
            index =
                when {
                    source.startsWith("{#", index) -> skipPast(source, index + 2, "#}")

                    source.startsWith("{{", index) -> skipPast(source, index + 2, "}}")

                    source.startsWith("{%", index) -> skipPast(source, index + 2, "%}")

                    source.startsWith("<!--", index) -> skipPast(source, index + 4, "-->")

                    source[index] == '<' && source.getOrNull(index + 1) in NON_ELEMENT_TAGS ->
                        skipPast(source, index + 2, ">")

                    source[index] == '<' && source.getOrNull(index + 1)?.isLetter() == true -> {
                        val nameEnd = nameEnd(source, index + 1)
                        val name = source.substring(index + 1, nameEnd).lowercase()
                        val end = tagEnd(source, nameEnd)
                        val selfClosing = source.startsWith("/>", end - 2)
                        when {
                            name in FOREIGN && !selfClosing -> closingTagEnd(source, end, name, nested = true)

                            name in RAW_TEXT && !selfClosing -> closingTagEnd(source, end, name, nested = false)

                            name in NOT_MARKED || name in FOREIGN || name in RAW_TEXT -> end

                            else -> {
                                tags += Tag(index, end, name, source.substring(index, end))
                                end
                            }
                        }
                    }

                    else -> index + 1
                }
        }
        return tags
    }

    /**
     * The attributes of [tag], names in lower case, values without quotes and with the character
     * references [escape] writes decoded, as the page's `element.dataset` would show them.
     */
    fun attributesOf(tag: Tag): Map<String, String> {
        val text = tag.text
        return attributeSpans(text, nameEnd(text, 1)).associate { it.name to unescape(valueOf(text, it)) }
    }

    /**
     * The text of [tag] with [action] as its action attributes, replacing the ones it had; an empty
     * [action] removes the action. [label] replaces the aria-label; null keeps the current one. The
     * new attributes take the place of the old ones, or follow the existing attributes.
     *
     * `data-entity` belongs to a Home Assistant action, or names an entity the element only shows.
     * It goes with its Home Assistant action and when [action] brings an entity of its own; an
     * entity that is only shown stays when the element gets another action, and goes when an
     * element without an action has its entity removed (an empty [action]).
     */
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

    /** Escapes a value for a double-quoted attribute. */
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

    /** The value of the attribute at [span], without quotes and not unescaped. */
    private fun valueOf(text: String, span: AttributeSpan): String = text
        .substring(span.start, span.end)
        .substringAfter('=', "")
        .trim()
        .removeSurrounding("\"")
        .removeSurrounding("'")

    /** An attribute in a tag's text, including the whitespace before it. */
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
                // A stray character such as a lone "/": not an attribute.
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

    /** The index after the ">" that ends a tag; quoted values and Jinja inside it are skipped. */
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

    /** The index after the closing [quote]; Jinja inside the value may contain the quote itself. */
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

    private fun isJinjaStart(source: String, at: Int): Boolean =
        source.startsWith("{{", at) || source.startsWith("{%", at) || source.startsWith("{#", at)

    private fun skipJinja(source: String, from: Int): Int = when {
        source.startsWith("{{", from) -> skipPast(source, from + 2, "}}")
        source.startsWith("{%", from) -> skipPast(source, from + 2, "%}")
        else -> skipPast(source, from + 2, "#}")
    }

    /** The index after the end tag of [name]; with [nested], inner elements of the same name count. */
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

    private fun skipPast(source: String, from: Int, end: String): Int {
        val found = source.indexOf(end, from)
        return if (found < 0) source.length else found + end.length
    }
}
