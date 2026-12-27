package io.github.hazymorning.ginko.ui.editor

import androidx.annotation.StringRes
import io.github.hazymorning.ginko.R

/** What templates call their colors, in the order the editor lists them. */
enum class ColorKind(@param:StringRes val label: Int, private vararg val names: String) {
    BACKGROUND(R.string.color_background, "panel", "background", "bg", "card", "surface"),
    TEXT(R.string.color_text, "ink", "text", "foreground", "fg"),
    ACCENT(R.string.color_accent, "accent"),
    CONTROL(R.string.color_control, "control", "button"),
    TILE(R.string.color_tile, "tile"),
    SYMBOL(R.string.color_symbol, "symbol", "icon"),
    BADGE(R.string.color_badge, "badge"),
    ON(R.string.color_on, "on"),
    CHIP(R.string.color_chip, "chip"),
    MEDIA(R.string.color_media, "media"),
    SOFT_TEXT(R.string.color_soft_text, "ink-soft", "muted"),
    FAINT_TEXT(R.string.color_faint_text, "ink-faint"),
    ALERT(R.string.color_alert, "alert"),
    ALERT_TILE(R.string.color_alert_tile, "alert-tile"),
    LINE(R.string.color_line, "hairline", "line"),
    EDGE(R.string.color_edge, "edge", "border"),
    ;

    companion object {
        fun of(variable: String): ColorKind? = variable.removePrefix("--").let { name ->
            entries.firstOrNull { name in it.names }
        }
    }
}

/** What templates call their sizes, in the order the editor lists them, with the dp the editor offers. */
enum class SizeKind(@param:StringRes val label: Int, val range: IntRange, private vararg val names: String) {
    CORNERS(R.string.size_corners, 0..40, "radius", "corner", "corners"),
    SPACING(R.string.size_spacing, 0..32, "pad", "padding"),
    GAP(R.string.size_gap, 0..24, "gap"),
    INNER_CORNERS(R.string.size_inner_corners, 0..40, "inner"),
    TITLE(R.string.size_title, 10..32, "title"),
    BODY(R.string.size_body, 8..24, "body"),
    LABEL(R.string.size_label, 8..20, "label"),
    SMALL_LABEL(R.string.size_small_label, 8..18, "label-small"),
    ;

    companion object {
        fun of(variable: String): SizeKind? = variable.removePrefix("--").let { name ->
            entries.firstOrNull { name in it.names }
        }
    }
}

/** A name for variables the editor has none for: `--card-width` becomes "Card width". */
internal fun plainName(variable: String): String = variable
    .removePrefix("--")
    .replace(Regex("[-_]+"), " ")
    .trim()
    .replaceFirstChar(Char::uppercaseChar)
    .ifEmpty { variable }
