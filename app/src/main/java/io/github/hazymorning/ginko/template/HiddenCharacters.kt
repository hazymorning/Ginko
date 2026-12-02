package io.github.hazymorning.ginko.template

object HiddenCharacters {
    private val types =
        setOf(
            Character.CONTROL,
            Character.FORMAT,
            Character.LINE_SEPARATOR,
            Character.PARAGRAPH_SEPARATOR,
        ).map(Byte::toInt)

    fun isHidden(char: Char): Boolean = Character.getType(char) in types

    fun escaped(text: String): String = buildString {
        for (char in text) {
            if (isHidden(char)) append("\\u").append(char.code.toString(16).padStart(4, '0')) else append(char)
        }
    }
}
