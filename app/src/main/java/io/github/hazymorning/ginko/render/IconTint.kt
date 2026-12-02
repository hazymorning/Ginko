package io.github.hazymorning.ginko.render

object IconTint {
    private val sixHexDigits = Regex("[0-9A-Fa-f]{6}")
    private const val OPAQUE = 0xFF000000.toInt()

    fun parse(value: String): Int? = if (sixHexDigits.matches(value)) OPAQUE or value.toInt(HEX) else null

    private const val HEX = 16
}
