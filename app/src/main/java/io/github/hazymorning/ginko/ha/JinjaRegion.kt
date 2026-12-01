package io.github.hazymorning.ginko.ha

/**
 * A template split around its Jinja, so that Home Assistant gets only the part it renders: the
 * [region] from the first Jinja marker to the end of the last one. Jinja passes the text around it
 * through unchanged. Whitespace next to whitespace control at the region's edges (`{{-`, `-}}`)
 * belongs to the region, so that Jinja removes it as in the whole document, or keeps it where the
 * `-` is none: `{#-#}`, or a `-}}` in the text after the last marker.
 */
internal class JinjaRegion private constructor(val prefix: String, val region: String, val suffix: String) {
    /** What Home Assistant renders, over REST and in live subscriptions. */
    val request: String get() = FENCE + HomeAssistant.escaped(region) + FENCE

    /** The document, from what Home Assistant rendered for [request]. */
    fun splice(rendered: String): String = prefix + rendered.removeSurrounding(FENCE) + suffix

    companion object {
        /**
         * Home Assistant trims what it renders, but whitespace the region produces at its edges
         * belongs to the document; between two fences there is none to trim.
         */
        private const val FENCE = "|"
        private val OPENING = listOf("{{", "{%", "{#")
        private val CLOSING = listOf("}}", "%}", "#}")
        private const val MARKER_LENGTH = 2
        private const val WHITESPACE_CONTROL = '-'

        /** Null for a template without Jinja markers: Home Assistant never gets it. */
        fun of(source: String): JinjaRegion? {
            // Jinja reads every line break as \n, also in the text it passes through.
            val template = source.replace("\r\n", "\n").replace('\r', '\n')
            val start = OPENING.map { template.indexOf(it) }.filter { it >= 0 }.minOrNull() ?: return null
            val lastClosing = CLOSING.maxOf { template.lastIndexOf(it) }
            // A marker that opens after the last closing one is never closed; the region then runs
            // to the end, so that Home Assistant still reports the error.
            val closed = lastClosing >= start + MARKER_LENGTH &&
                OPENING.none { template.indexOf(it, lastClosing + MARKER_LENGTH) >= 0 }
            val end = if (closed) lastClosing + MARKER_LENGTH else template.length
            val stripsBefore = template.getOrNull(start + MARKER_LENGTH) == WHITESPACE_CONTROL
            val stripsAfter = closed && template[lastClosing - 1] == WHITESPACE_CONTROL
            val before = template.substring(0, start)
            val after = template.substring(end)
            val from = if (stripsBefore) before.trimEnd(::isJinjaWhitespace).length else start
            val to = if (stripsAfter) template.length - after.trimStart(::isJinjaWhitespace).length else end
            return JinjaRegion(
                prefix = template.substring(0, from),
                region = template.substring(from, to),
                suffix = template.substring(to),
            )
        }

        /** Whitespace to Jinja, which is Python's: [Char.isWhitespace] and U+0085. */
        private fun isJinjaWhitespace(char: Char): Boolean = char.isWhitespace() || char == '\u0085'
    }
}
