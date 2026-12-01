package io.github.hazymorning.ginko.template

/**
 * Template names as the app stores and shows them: one line of at most [MAX_LENGTH] characters,
 * without control, invisible or direction-changing characters. A name comes from a file or an
 * address, and the confirmation of a Home Assistant action shows it; it must not be able to
 * fake the lines around it.
 */
object TemplateNames {
    private const val MAX_LENGTH = 60
    private val space = Regex("""\s+""")

    fun clean(name: String): String {
        val visible = name.map { if (HiddenCharacters.isHidden(it)) ' ' else it }.joinToString("")
        val line = visible.replace(space, " ").trim()
        if (line.length <= MAX_LENGTH) return line
        var cut = MAX_LENGTH - 1
        // Not between the two halves of an emoji.
        if (line[cut - 1].isHighSurrogate()) cut--
        return line.take(cut).trimEnd() + "…"
    }
}
