package io.github.hazymorning.ginko.template

import io.github.hazymorning.ginko.template.SourceElements.Span

/**
 * The CSS variables of a template's `:root` rules: the colors and sizes that change in one place. A theme can have
 * values of its own, in a `:root` rule for `prefers-color-scheme`.
 */
class StyleVariables private constructor(private val source: String, private val rules: List<Rule>) {
    private enum class Theme { BOTH, LIGHT, DARK }

    private class Rule(val theme: Theme, val start: Int, val close: Int, val values: Map<String, Span>)

    /** The variables the page uses, without those that Home Assistant fills in. */
    val names: List<String> by lazy {
        val used = USE.findAll(source).mapTo(mutableSetOf()) { it.groupValues[1] }
        val computed =
            rules.flatMap { it.values.entries }.filter { (_, span) -> isComputed(textOf(span)) }.map { it.key }
        rules.flatMap { it.values.keys }.distinct().filter { it in used && it !in computed }
    }

    fun value(name: String, dark: Boolean): String? = (own(name, dark) ?: valueIn(Theme.BOTH, name))?.let(::textOf)

    /** Whether both themes have the same value, so that changing it for one changes the other, too. */
    fun isShared(name: String): Boolean = own(name, dark = true) == null && own(name, dark = false) == null

    /** The source with new [values], with [thisThemeOnly] without a change to how the other theme looks. */
    fun with(values: Map<String, String>, dark: Boolean, thisThemeOnly: Boolean): String {
        val added = mutableListOf<String>()
        val edits = mutableListOf<Pair<Span, String>>()
        for ((name, value) in values) {
            val shared = valueIn(Theme.BOTH, name)
            val otherHasOwn = own(name, !dark) != null
            val place = own(name, dark) ?: shared.takeIf { !thisThemeOnly || otherHasOwn }
            if (place != null) edits += place to value else added += "$name: $value;"
        }
        if (added.isNotEmpty()) edits += addition(added, if (dark) Theme.DARK else Theme.LIGHT)
        val result = StringBuilder(source)
        for ((span, text) in edits.sortedByDescending { (span) -> span.start }) {
            result.replace(span.start, span.end, text)
        }
        return result.toString()
    }

    private fun own(name: String, dark: Boolean): Span? = valueIn(if (dark) Theme.DARK else Theme.LIGHT, name)

    private fun valueIn(theme: Theme, name: String): Span? =
        rules.lastOrNull { it.theme == theme && name in it.values }?.values?.get(name)

    private fun textOf(span: Span): String = source.substring(span.start, span.end)

    private fun addition(declarations: List<String>, theme: Theme): Pair<Span, String> {
        val rule = rules.lastOrNull { it.theme == theme }
        if (rule != null) {
            val last = source.substring(rule.start, rule.close).trimEnd()
            val end = rule.start + last.length
            val separator = if (last.endsWith(';')) "" else ";"
            val indent = if ('\n' in last) "\n" + indentAt(end) else " "
            return Span(end, end) to separator + declarations.joinToString("") { indent + it }
        }
        val base = rules.last { it.theme == Theme.BOTH }
        val indent = indentAt(base.start)
        val block =
            listOf("@media (prefers-color-scheme: ${theme.name.lowercase()}) {", "$INDENT:root {") +
                declarations.map { INDENT + INDENT + it } + listOf("$INDENT}", "}")
        return Span(base.close + 1, base.close + 1) to block.joinToString("") { "\n" + indent + it }
    }

    private fun indentAt(offset: Int): String =
        source.substring(source.lastIndexOf('\n', offset - 1) + 1, offset).takeWhile(Char::isWhitespace)

    private class Reader(private val source: String) {
        val rules = mutableListOf<Rule>()

        fun read(from: Int, end: Int, theme: Theme = Theme.BOTH, root: MutableMap<String, Span>? = null) {
            var start = from
            var index = from
            while (index < end) {
                val skipped = skipped(index)
                when {
                    skipped != null -> index = skipped

                    source[index] == '{' -> {
                        val close = blockEnd(index + 1, end)
                        block(withoutComments(start, index), index + 1, close, theme, root)
                        index = close + 1
                        start = index
                    }

                    source[index] == ';' -> {
                        root?.let { declaration(start, index, it) }
                        index++
                        start = index
                    }

                    else -> index++
                }
            }
            root?.let { declaration(start, end, it) }
        }

        private fun block(head: String, start: Int, close: Int, theme: Theme, root: MutableMap<String, Span>?) {
            val inTheme = if (theme == Theme.BOTH) themeOf(head) else null
            if (inTheme == null && (root != null || !isRoot(head))) return
            if (inTheme != null && root == null) return read(start, close, inTheme)
            val values = mutableMapOf<String, Span>()
            read(start, close, inTheme ?: theme, values)
            if (values.isNotEmpty()) rules += Rule(inTheme ?: theme, start, close, values)
        }

        private fun declaration(from: Int, to: Int, values: MutableMap<String, Span>) {
            val name = firstCode(from, to)
            if (!source.startsWith("--", name)) return
            val colon = source.indexOf(':', name).takeIf { it in name until to } ?: return
            val start = firstCode(colon + 1, to)
            val end = codeEnd(start, to)
            if (start < end) values[source.substring(name, colon).trimEnd()] = Span(start, end)
        }

        private fun firstCode(from: Int, to: Int): Int {
            var index = from
            while (index < to) {
                index =
                    when {
                        source[index].isWhitespace() -> index + 1
                        source.startsWith("/*", index) -> SourceElements.skipPast(source, index + 2, "*/")
                        else -> return index
                    }
            }
            return to
        }

        private fun codeEnd(from: Int, to: Int): Int {
            var end = from
            var index = from
            while (index < to) {
                val comment = source.startsWith("/*", index)
                val next = skipped(index) ?: (index + 1)
                if (!comment && !source[index].isWhitespace()) end = next
                index = next
            }
            return end.coerceAtMost(to)
        }

        private fun blockEnd(from: Int, end: Int): Int {
            var depth = 1
            var index = from
            while (index < end) {
                val skipped = skipped(index)
                if (skipped == null) {
                    if (source[index] == '{') depth++
                    if (source[index] == '}') depth--
                    if (depth == 0) return index
                }
                index = skipped ?: (index + 1)
            }
            return end
        }

        /** Behind what starts at [index] if braces and semicolons in it mean nothing, else null. */
        private fun skipped(index: Int): Int? = when {
            source.startsWith("/*", index) -> SourceElements.skipPast(source, index + 2, "*/")
            SourceElements.isJinjaStart(source, index) -> SourceElements.skipJinja(source, index)
            source[index] == '"' || source[index] == '\'' -> stringEnd(index)
            else -> null
        }

        private fun stringEnd(start: Int): Int {
            var index = start + 1
            while (index < source.length && source[index] != '\n') {
                if (source[index] == source[start]) return index + 1
                index += if (source[index] == '\\') 2 else 1
            }
            return index.coerceAtMost(source.length)
        }

        private fun withoutComments(from: Int, to: Int): String =
            source.substring(from, to).replace(COMMENT, " ").trim()
    }

    companion object {
        private const val INDENT = "  "
        private val USE = Regex("""var\(\s*(--[^\s,()]+)""")
        private val COMMENT = Regex("""/\*[\s\S]*?\*/""")
        private val THEME_QUERY =
            Regex(
                """@media\s+(?:(?:only\s+)?(?:all|screen)\s+and\s+)?\(\s*prefers-color-scheme\s*:\s*(dark|light)\s*\)""",
                RegexOption.IGNORE_CASE,
            )
        private val ROOT_SELECTORS = setOf(":root", "html")

        fun of(source: String): StyleVariables {
            val reader = Reader(source)
            for (style in SourceElements.styles(source)) reader.read(style.start, style.end)
            return StyleVariables(source, reader.rules)
        }

        private fun isRoot(selectors: String): Boolean =
            selectors.split(',').any { it.trim().lowercase() in ROOT_SELECTORS }

        private fun themeOf(head: String): Theme? =
            when (THEME_QUERY.matchEntire(head)?.groupValues?.get(1)?.lowercase()) {
                "dark" -> Theme.DARK
                "light" -> Theme.LIGHT
                else -> null
            }

        private fun isComputed(value: String): Boolean = value.indices.any { SourceElements.isJinjaStart(value, it) }
    }
}
