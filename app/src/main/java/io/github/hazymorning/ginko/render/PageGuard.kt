package io.github.hazymorning.ginko.render

import android.content.Context

/**
 * Keeps a template from reaching the network past the request interception and the content
 * security policy. Link hints (preconnect, dns-prefetch, prerender) make the browser look up a name,
 * preconnect also opens a connection, and speculation rules fetch, none of it through a request the
 * app sees: a template could spell data into such names. [markup] takes them out of the document;
 * the script [SCRIPT_ASSET], added at the start of every document, out of what scripts build. A frame
 * would bring a fresh window with the browser's own DOM functions, which the script did not guard, so
 * frames are taken out as well.
 *
 * Every tag counts, also one in a script, a style or a comment: there it is text, and changing it
 * does no harm, while one missed because its context was read wrongly would.
 */
internal object PageGuard {
    /** Removes WebRTC and guards what scripts build; added at the start of every document of the page. */
    const val SCRIPT_ASSET = "page-guard.js"

    @Volatile
    private var script: String? = null

    fun script(context: Context): String = script ?: context.assets
        .open(SCRIPT_ASSET)
        .use { it.readBytes().decodeToString() }
        .also { script = it }

    private val HINTS = setOf("preconnect", "dns-prefetch", "prerender")

    /** Elements that would open a window of their own, and the inert ones that take their place. */
    private val FRAMES = mapOf("iframe" to "xmp", "frameset" to "x-frameset", "fencedframe" to "x-fencedframe")

    /**
     * [html] with links that are hints renamed to meta elements, which do nothing, speculation rules
     * turned into plain text, and frames into elements without a window. An `<iframe>` becomes an
     * `<xmp>`, whose content is text just like the iframe's.
     */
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
                            // The first of two type attributes counts.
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

    /** A character reference could spell anything; a value with one counts as a hint. */
    private fun isHint(rel: String): Boolean = '&' in rel || rel.split(*SPACES).any { it.asciiLowercase() in HINTS }

    private fun isRules(type: String): Boolean = '&' in type || "speculationrules" in type.asciiLowercase()

    /** The attributes of the start tag whose name ends at [from], read as the HTML tokenizer reads them. */
    private fun attributes(html: String, from: Int): List<Pair<String, String>> {
        val attributes = mutableListOf<Pair<String, String>>()
        var index = from
        while (true) {
            while (index < html.length && (html[index].isSpace() || html[index] == '/')) index++
            if (index >= html.length || html[index] == '>') return attributes
            // A name may start with "=", which then is part of it.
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

    /** Carriage returns count too: the browser turns them into line feeds before it reads tags. */
    private val SPACES = charArrayOf('\t', '\n', '\u000C', '\r', ' ')

    private fun Char.isSpace(): Boolean = this in SPACES

    private fun Char.isAsciiLetter(): Boolean = this in 'a'..'z' || this in 'A'..'Z'

    /** Tag and attribute names ignore the case of ASCII letters only, as HTML does. */
    private fun String.asciiLowercase(): String = map { if (it in 'A'..'Z') it + ('a' - 'A') else it }.joinToString("")
}
