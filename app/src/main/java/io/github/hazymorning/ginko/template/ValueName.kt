package io.github.hazymorning.ginko.template

import java.text.Normalizer

/** The names of values that other apps send. However an app or a template writes one, it is the same name here. */
object ValueName {
    const val MAX_LENGTH = 100

    /** In front of the name in a [WidgetValue.ATTRIBUTE]. */
    const val PREFIX = "values."

    private val neitherLetterNorDigit = Regex("""[^\p{L}\p{M}\p{N}]+""")

    /** Null where nothing is left to call a value by, or too much. `page-bridge.js` follows the same rule. */
    fun of(written: String): String? = Normalizer
        .normalize(written, Normalizer.Form.NFC)
        .replace(neitherLetterNorDigit, "_")
        .trim('_')
        .lowercase()
        .takeIf { it.length in 1..MAX_LENGTH }

    /** The name in the [key] of an element that shows such a value, null for every other key. */
    fun inKey(key: String): String? {
        val trimmed = key.trim()
        return if (trimmed.startsWith(PREFIX)) of(trimmed.removePrefix(PREFIX)) else null
    }
}
