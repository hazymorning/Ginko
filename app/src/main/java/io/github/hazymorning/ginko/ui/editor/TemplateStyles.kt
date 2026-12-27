package io.github.hazymorning.ginko.ui.editor

import androidx.core.graphics.ColorUtils
import io.github.hazymorning.ginko.render.PageStyle
import io.github.hazymorning.ginko.sources.cssColor
import io.github.hazymorning.ginko.template.StyleVariables
import kotlin.math.roundToInt

/** What the preview says about colors and sizes: [systemColors] are those of its theme, by their names in CSS. */
class ShownStyles(
    val styles: List<PageStyle>,
    val dark: Boolean,
    val themed: Boolean,
    val systemColors: Map<String, Int>,
)

/** A color as the editor sets it. With a [role], it is a system color, which follows the wallpaper and the theme. */
data class ColorChoice(val rgb: Int, val opacity: Int = OPAQUE, val role: String? = null) {
    val argb: Int get() = (alpha shl 24) or (rgb and 0xFFFFFF)

    private val alpha: Int get() = (opacity * 255f / OPAQUE).roundToInt()

    val css: String
        get() =
            when {
                role == null && opacity == OPAQUE -> cssColor(rgb)
                role == null -> cssColor(rgb) + "%02x".format(alpha)
                opacity == OPAQUE -> "var($SYSTEM$role)"
                else -> "color-mix(in srgb, var($SYSTEM$role) $opacity%, transparent)"
            }

    companion object {
        const val OPAQUE = 100
        const val SYSTEM = "--sys-"
        private val ROLE = Regex("""var\(\s*--sys-([\w-]+)\s*(?:,[^()]*)?\)""")
        private val MIXED_ROLE =
            Regex("""color-mix\(\s*in\s+srgb\s*,\s*var\(\s*--sys-([\w-]+)\s*\)\s+(\d+)%\s*,\s*transparent\s*\)""")
        private val HEX = Regex("""#([0-9a-fA-F]{6})([0-9a-fA-F]{2})?""")

        /** What [css] stands for, null if only the page can tell. */
        fun parse(css: String, systemColors: Map<String, Int>): ColorChoice? {
            val value = css.trim()
            ROLE.matchEntire(value)?.let { match ->
                val role = match.groupValues[1]
                return systemColors[role]?.let { ColorChoice(it, role = role) }
            }
            MIXED_ROLE.matchEntire(value)?.let { match ->
                val (role, opacity) = match.destructured
                return systemColors[role]?.let { ColorChoice(it, opacity.toInt().coerceAtMost(OPAQUE), role) }
            }
            val (rgb, alpha) = HEX.matchEntire(value)?.destructured ?: return null
            val opacity = if (alpha.isEmpty()) OPAQUE else (alpha.toInt(16) * OPAQUE / 255f).roundToInt()
            return ColorChoice(rgb.toInt(16), opacity)
        }
    }
}

/** [shared] is whether the other theme has the same color, so that it changes too. */
class TemplateColor(val name: String, val choice: ColorChoice, val shared: Boolean) {
    val kind: ColorKind? = ColorKind.of(name)

    /** For the color of what is on another one, the name of that one. */
    val base: String? =
        when {
            name == ON_INK -> "--on"
            name.startsWith(ON) -> "--" + name.removePrefix(ON)
            else -> null
        }

    private companion object {
        const val ON = "--on-"
        const val ON_INK = "--on-ink"
    }
}

class TemplateSize(val name: String, val dp: Int) {
    val kind: SizeKind? = SizeKind.of(name)
}

/** The colors and sizes of a template that change without code: the `:root` variables that the page uses. */
class TemplateStyles(source: String, shownSource: String, private val shown: ShownStyles) {
    private val variables = StyleVariables.of(source)
    private val reported = shown.styles.associateBy { it.name }

    /** The best known first, what is on a color behind it. */
    val colors: List<TemplateColor> =
        variables.names
            .mapNotNull { name ->
                val inPage = reported[name]?.color ?: return@mapNotNull null
                val choice =
                    ColorChoice.parse(variables.value(name, shown.dark).orEmpty(), shown.systemColors)
                        ?: ColorChoice.parse(inPage, shown.systemColors)
                        ?: return@mapNotNull null
                TemplateColor(name, choice, shown.themed && variables.isShared(name))
            }.sortedWith(compareBy({ (ColorKind.of(it.base ?: it.name)?.ordinal ?: LAST) }, { it.base != null }))

    /** Without those that something else in the template decides at the size shown. */
    val sizes: List<TemplateSize> =
        (if (source == shownSource) variables else StyleVariables.of(shownSource)).let { before ->
            variables.names
                .mapNotNull { name ->
                    val inPage = reported[name]?.length?.roundToInt()?.takeIf { it >= 0 } ?: return@mapNotNull null
                    val written = pixels(before.value(name, shown.dark))
                    if (written != null && written != inPage) return@mapNotNull null
                    TemplateSize(name, pixels(variables.value(name, shown.dark)) ?: inPage)
                }.sortedBy { SizeKind.of(it.name)?.ordinal ?: LAST }
        }

    /** The colors that are the template's own, to choose them again. */
    val ownColors: List<Int> =
        colors.map { it.choice }.filter { it.role == null && it.opacity >= COVERING }.map { it.rgb }.distinct()

    val dark: Boolean get() = shown.dark
    val themed: Boolean get() = shown.themed
    val systemColors: Map<String, Int> get() = shown.systemColors

    fun withSize(name: String, dp: Int): String =
        variables.with(mapOf(name to "${dp}px"), shown.dark, thisThemeOnly = false)

    /**
     * The source with another color, and with system colors on top of it that can still be read. A fixed color only
     * changes the theme shown: in the other one, it could make something unreadable without anyone noticing.
     */
    fun withColor(name: String, choice: ColorChoice): String {
        val alone = shown.themed && (choice.role == null || !variables.isShared(name))
        val values = mapOf(name to choice) + readableOn(name, choice)
        return variables.with(values.mapValues { it.value.css }, shown.dark, thisThemeOnly = alone)
    }

    private fun readableOn(name: String, background: ColorChoice): Map<String, ColorChoice> {
        if (background.opacity < COVERING) return emptyMap()
        val readable = background.opposite()
        return colors
            .associateWith(::backgroundsOf)
            .filterValues { backgrounds -> backgrounds.any { it.name == name } }
            .mapNotNull { (color, backgrounds) ->
                val behind = backgrounds.map { if (it.name == name) background else it.choice }
                val chosen = color.choice.role == null && color.choice.solid !in setOf(WHITE.solid, BLACK.solid)
                val lost = !chosen && contrast(color.choice, background) < READABLE
                val better = behind.all { it.opacity < COVERING || contrast(readable, it) >= READABLE }
                val opacity = if (color.kind == ColorKind.SOFT_TEXT) SOFT_OPACITY else color.choice.opacity
                if (lost && better) color.name to readable.copy(opacity = opacity) else null
            }.toMap()
    }

    private fun backgroundsOf(color: TemplateColor): List<TemplateColor> = when {
        color.base != null -> colors.filter { it.name == color.base }

        color.kind == ColorKind.SYMBOL ->
            colors.filter { it.kind == ColorKind.TILE }.ifEmpty { colors.filter { it.kind == ColorKind.BACKGROUND } }

        color.kind in ON_BACKGROUND ->
            colors.filter { it.kind == ColorKind.BACKGROUND || it.kind == ColorKind.TILE }

        else -> emptyList()
    }

    private fun ColorChoice.opposite(): ColorChoice {
        val fixed = if (contrast(WHITE, this) >= contrast(BLACK, this)) WHITE else BLACK
        val suited =
            when {
                role == null -> return fixed
                "on-$role" in shown.systemColors -> "on-$role"
                role.startsWith("surface") -> "on-surface"
                else -> "surface"
            }
        return shown.systemColors[suited]?.let { ColorChoice(it, role = suited) } ?: fixed
    }

    private companion object {
        const val LAST = Int.MAX_VALUE

        /** The least for large text and symbols, as in WCAG. */
        const val READABLE = 3.0

        /** From here on, a color matters more than the wallpaper behind it. */
        const val COVERING = 50
        const val SOFT_OPACITY = 75

        val WHITE = ColorChoice(0xFFFFFF)
        val BLACK = ColorChoice(0x000000)
        val PIXELS = Regex("""(\d+(?:\.\d+)?)px""")
        val ON_BACKGROUND =
            setOf(ColorKind.TEXT, ColorKind.SOFT_TEXT, ColorKind.FAINT_TEXT, ColorKind.ACCENT, ColorKind.LINE)

        fun pixels(css: String?): Int? = css?.let(PIXELS::matchEntire)?.groupValues?.get(1)?.toFloat()?.roundToInt()

        fun contrast(color: ColorChoice, background: ColorChoice): Double =
            ColorUtils.calculateContrast(color.solid, background.solid)

        val ColorChoice.solid: Int get() = rgb or (0xFF shl 24)
    }
}
