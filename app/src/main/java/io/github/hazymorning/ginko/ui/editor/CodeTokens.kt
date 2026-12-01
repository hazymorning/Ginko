package io.github.hazymorning.ginko.ui.editor

/** Kinds of highlighted text in a template. */
enum class TokenKind { TAG, ATTRIBUTE, STRING, COMMENT, KEYWORD, NUMBER, PROPERTY, TEMPLATE }

data class Token(val kind: TokenKind, val start: Int, val end: Int)

/**
 * A simple regex-based tokenizer for HTML with embedded CSS and JavaScript and Jinja blocks.
 * It is meant for coloring only and does not validate anything.
 */
object CodeTokens {
    private val embedded = Regex("""(<(script|style)\b[^>]*>)([\s\S]*?)(</\2\s*>|$)""", RegexOption.IGNORE_CASE)
    private val htmlComment = Regex("""<!--[\s\S]*?(?:-->|$)""")
    private val tag = Regex("""</?[A-Za-z][\w:-]*[^>]*>?""")
    private val tagName = Regex("""^</?[A-Za-z][\w:-]*""")
    private val attributeName = Regex("""\s([A-Za-z_:@][\w:.\-]*)""")
    private val quoted = Regex(""""[^"]*"?|'[^']*'?""")
    private val cssComment = Regex("""/\*[\s\S]*?(?:\*/|$)""")
    private val cssProperty = Regex("""(--)?[A-Za-z-]+(?=\s*:[^:])""")
    private val number = Regex("""(?<![\w-])-?\d+(\.\d+)?(px|dp|em|rem|%|s|ms|vw|vh|deg|fr)?\b""")
    private val jsComment = Regex("""//[^\n]*|/\*[\s\S]*?(?:\*/|$)""")

    // Possessive: the JVM's regex engine recurses once per repetition of a greedy group, which overflows
    // the stack on a long string such as an icon's SVG path.
    private val jsString = Regex(""""(?:\\.|[^"\\\n])*+"?|'(?:\\.|[^'\\\n])*+'?|`(?:\\.|[^`\\])*+`?""")
    private val jsKeyword =
        Regex(
            """\b(const|let|var|function|return|if|else|for|while|of|in|new|await|async|true|false|null|""" +
                """undefined|this|class|try|catch|throw|typeof|document|window|widget)\b""",
        )
    private val jinja = Regex("""\{\{[\s\S]*?(?:\}\}|$)|\{%[\s\S]*?(?:%\}|$)|\{#[\s\S]*?(?:#\}|$)""")

    fun scan(text: CharSequence): List<Token> {
        val tokens = mutableListOf<Token>()
        var htmlStart = 0
        for (block in embedded.findAll(text)) {
            val bodyStart = block.range.first + block.groupValues[1].length
            val body = bodyStart until bodyStart + block.groupValues[3].length
            html(text, htmlStart, bodyStart, tokens)
            val style = block.groupValues[2].equals("style", ignoreCase = true)
            if (style) css(text, body, tokens) else js(text, body, tokens)
            htmlStart = body.last + 1
        }
        html(text, htmlStart, text.length, tokens)
        jinja.findAll(text).forEach { tokens += Token(TokenKind.TEMPLATE, it.range.first, it.range.last + 1) }
        return tokens
    }

    /**
     * Moves the [tokens] of [scanned] onto [text], an edited version of it: tokens before and after the
     * changed part keep their characters, a token around it grows or shrinks with it, and tokens inside
     * it are left out. Every token returned lies within [text].
     */
    fun carryOver(tokens: List<Token>, scanned: CharSequence, text: CharSequence): List<Token> {
        val shorter = minOf(scanned.length, text.length)
        var prefix = 0
        while (prefix < shorter && scanned[prefix] == text[prefix]) prefix++
        if (prefix == scanned.length && prefix == text.length) return tokens
        var suffix = 0
        while (suffix < shorter - prefix && scanned[scanned.length - 1 - suffix] == text[text.length - 1 - suffix]) {
            suffix++
        }
        // The edit replaced scanned[prefix, oldEnd) with text[prefix, newEnd).
        val oldEnd = scanned.length - suffix
        val newEnd = text.length - suffix
        val shift = text.length - scanned.length
        return tokens.mapNotNull { token ->
            val start =
                when {
                    token.start < prefix -> token.start
                    token.start >= oldEnd -> token.start + shift
                    else -> newEnd
                }
            val end =
                when {
                    token.end <= prefix -> token.end
                    token.end >= oldEnd -> token.end + shift
                    else -> prefix
                }
            if (start in 0..<end && end <= text.length) token.copy(start = start, end = end) else null
        }
    }

    private fun html(text: CharSequence, start: Int, end: Int, tokens: MutableList<Token>) {
        if (start >= end) return
        val region = text.subSequence(start, end)
        val comments = htmlComment.findAll(region).map { it.range }.toList()
        comments.forEach { tokens += Token(TokenKind.COMMENT, start + it.first, start + it.last + 1) }
        for (match in tag.findAll(region)) {
            if (comments.any { match.range.first in it }) continue
            val offset = start + match.range.first
            val value = match.value
            tagName.find(value)?.let { tokens += Token(TokenKind.TAG, offset, offset + it.range.last + 1) }
            val strings = quoted.findAll(value).map { it.range }.toList()
            strings.forEach { tokens += Token(TokenKind.STRING, offset + it.first, offset + it.last + 1) }
            for (attribute in attributeName.findAll(value)) {
                // The match starts with the whitespace before the name.
                val first = attribute.range.first + 1
                if (strings.none { first in it }) {
                    tokens += Token(TokenKind.ATTRIBUTE, offset + first, offset + attribute.range.last + 1)
                }
            }
        }
    }

    private fun css(text: CharSequence, body: IntRange, tokens: MutableList<Token>) {
        if (body.isEmpty()) return
        val region = text.subSequence(body.first, body.last + 1)
        add(tokens, TokenKind.PROPERTY, cssProperty, region, body.first)
        add(tokens, TokenKind.NUMBER, number, region, body.first)
        add(tokens, TokenKind.STRING, quoted, region, body.first)
        add(tokens, TokenKind.COMMENT, cssComment, region, body.first)
    }

    private fun js(text: CharSequence, body: IntRange, tokens: MutableList<Token>) {
        if (body.isEmpty()) return
        val region = text.subSequence(body.first, body.last + 1)
        add(tokens, TokenKind.KEYWORD, jsKeyword, region, body.first)
        add(tokens, TokenKind.NUMBER, number, region, body.first)
        add(tokens, TokenKind.STRING, jsString, region, body.first)
        add(tokens, TokenKind.COMMENT, jsComment, region, body.first)
    }

    /** Later tokens are drawn over earlier ones, so strings and comments win over keywords. */
    private fun add(tokens: MutableList<Token>, kind: TokenKind, pattern: Regex, region: CharSequence, offset: Int) {
        pattern.findAll(region).forEach { tokens += Token(kind, offset + it.range.first, offset + it.range.last + 1) }
    }
}
