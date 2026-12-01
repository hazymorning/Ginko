package io.github.hazymorning.ginko.render

/** The `tint` of `/app-icon/…?tint=RRGGBB`: exactly six hex digits, in any case. */
object IconTint {
    private val sixHexDigits = Regex("[0-9A-Fa-f]{6}")
    private const val OPAQUE = 0xFF000000.toInt()

    /** The color as opaque ARGB, or null if [value] is not exactly six hex digits. */
    fun parse(value: String): Int? = if (sixHexDigits.matches(value)) OPAQUE or value.toInt(HEX) else null

    private const val HEX = 16
}
