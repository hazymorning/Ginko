package io.github.hazymorning.ginko.render

import android.content.Context

/** Removes markup that reaches the network past interception and CSP. */
internal object PageGuard {
    const val SCRIPT_ASSET = "page-guard.js"

    @Volatile
    private var script: String? = null

    fun script(context: Context): String = script ?: context.assets
        .open(SCRIPT_ASSET)
        .use { it.readBytes().decodeToString() }
        .also { script = it }

    private val HINTS = setOf("preconnect", "dns-prefetch", "prerender")

    /** Frame windows have unguarded DOM functions; xmp parses like iframe. */
    private val FRAMES = mapOf("iframe" to "xmp", "frameset" to "x-frameset", "fencedframe" to "x-fencedframe")

    /** Every tag counts, even in scripts, styles and comments. */
    fun markup(html: String): String {
        val result = StringBuilder(html.length)
        var copied = 0
        var open = html.indexOf('<')
        while (open >= 0) {
            val closing = html.startsWith("</", open)
            val nameStart = open + if (closing) 2 else 1
            if (nameStart < html.length && html[nameStart].isAsciiLetter()) {
                val nameEnd = nameEnd(html, nameStart)
                val name = html.substring(nameStart, nameEnd).asciiLowercase()
                val replacement =
                    when {
                        name in FRAMES -> FRAMES.getValue(name)

                        closing -> null

                        name == "link" &&
                            attributes(html, nameEnd).any { (key, value) -> key == "rel" && isHint(value) } ->
                            "meta"

                        name == "script" &&
                            attributes(html, nameEnd).any { (key, value) -> key == "type" && isRules(value) } ->
                            // Of duplicate attributes, the first wins.
                            "script type=\"text/plain\""

                        else -> null
                    }
                if (replacement != null) {
                    result.append(html, copied, nameStart).append(replacement)
                    copied = nameEnd
                }
            }
            open = html.indexOf('<', open + 1)
        }
        return result.append(html, copied, html.length).toString()
    }

    /** Character references could hide a hint. */
    private fun isHint(rel: String): Boolean = '&' in rel || rel.split(*SPACES).any { it.asciiLowercase() in HINTS }

    private fun isRules(type: String): Boolean = '&' in type || "speculationrules" in type.asciiLowercase()

    private fun attributes(html: String, from: Int): List<Pair<String, String>> {
        val attributes = mutableListOf<Pair<String, String>>()
        var index = from
        while (true) {
            while (index < html.length && (html[index].isSpace() || html[index] == '/')) index++
            if (index >= html.length || html[index] == '>') return attributes
            // A leading "=" is part of the name, as in the HTML tokenizer.
            val nameStart = index++
            while (index < html.length && !html[index].isSpace() && html[index] !in "/>=") index++
            val name = html.substring(nameStart, index).asciiLowercase()
            while (index < html.length && html[index].isSpace()) index++
            if (index >= html.length || html[index] != '=') {
                attributes += name to ""
                continue
            }
            index++
            while (index < html.length && html[index].isSpace()) index++
            val quote = html.getOrNull(index)
            if (quote == '"' || quote == '\'') {
                val end = html.indexOf(quote, index + 1).takeIf { it >= 0 } ?: html.length
                attributes += name to html.substring(index + 1, end)
                index = end + 1
            } else {
                val start = index
                while (index < html.length && !html[index].isSpace() && html[index] != '>') index++
                attributes += name to html.substring(start, index)
            }
        }
    }

    private fun nameEnd(html: String, from: Int): Int {
        var index = from
        while (index < html.length && !html[index].isSpace() && html[index] != '/' && html[index] != '>') index++
        return index
    }

    private val SPACES = charArrayOf('\t', '\n', '\u000C', '\r', ' ')

    private fun Char.isSpace(): Boolean = this in SPACES

    private fun Char.isAsciiLetter(): Boolean = this in 'a'..'z' || this in 'A'..'Z'

    private fun String.asciiLowercase(): String = map { if (it in 'A'..'Z') it + ('a' - 'A') else it }.joinToString("")
}
