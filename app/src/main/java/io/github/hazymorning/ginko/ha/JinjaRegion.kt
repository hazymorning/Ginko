package io.github.hazymorning.ginko.ha

internal class JinjaRegion private constructor(val prefix: String, val region: String, val suffix: String) {
    val request: String get() = FENCE + HomeAssistant.escaped(region) + FENCE

    fun splice(rendered: String): String = prefix + rendered.removeSurrounding(FENCE) + suffix

    companion object {
        /** HA trims rendered output; the fences keep edge whitespace. */
        private const val FENCE = "|"
        private val OPENING = listOf("{{", "{%", "{#")
        private val CLOSING = listOf("}}", "%}", "#}")
        private const val MARKER_LENGTH = 2
        private const val WHITESPACE_CONTROL = '-'

        fun of(source: String): JinjaRegion? {
            // Jinja turns every line break into \n, even in plain text.
            val template = source.replace("\r\n", "\n").replace('\r', '\n')
            val start = OPENING.map { template.indexOf(it) }.filter { it >= 0 }.minOrNull() ?: return null
            val lastClosing = CLOSING.maxOf { template.lastIndexOf(it) }
            // An unclosed trailing marker extends to the end so HA reports it.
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

        /** Python's whitespace, which adds U+0085 to [Char.isWhitespace]. */
        private fun isJinjaWhitespace(char: Char): Boolean = char.isWhitespace() || char == '\u0085'
    }
}
