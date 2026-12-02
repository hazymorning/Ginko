package io.github.hazymorning.ginko.template

/** Shown in HA action confirmations; must not fake surrounding lines. */
object TemplateNames {
    private const val MAX_LENGTH = 60
    private val space = Regex("""\s+""")

    fun clean(name: String): String {
        val visible = name.map { if (HiddenCharacters.isHidden(it)) ' ' else it }.joinToString("")
        val line = visible.replace(space, " ").trim()
        if (line.length <= MAX_LENGTH) return line
        var cut = MAX_LENGTH - 1
        if (line[cut - 1].isHighSurrogate()) cut--
        return line.take(cut).trimEnd() + "…"
    }
}
