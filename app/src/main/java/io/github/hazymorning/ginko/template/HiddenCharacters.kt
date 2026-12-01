package io.github.hazymorning.ginko.template

/**
 * Characters that change how text reads without being seen: controls, invisible formatting,
 * direction changes, and line and paragraph separators.
 */
object HiddenCharacters {
    private val types =
        setOf(
            Character.CONTROL,
            Character.FORMAT,
            Character.LINE_SEPARATOR,
            Character.PARAGRAPH_SEPARATOR,
        ).map(Byte::toInt)

    fun isHidden(char: Char): Boolean = Character.getType(char) in types

    /** [text] with each hidden character written as `\uXXXX`, so that it shows what it is. */
    fun escaped(text: String): String = buildString {
        for (char in text) {
            if (isHidden(char)) append("\\u").append(char.code.toString(16).padStart(4, '0')) else append(char)
        }
    }
}
