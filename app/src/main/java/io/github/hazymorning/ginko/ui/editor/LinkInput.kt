package io.github.hazymorning.ginko.ui.editor

/** Turns what someone types as a link into a URI: phone numbers, e-mail and web addresses included. */
object LinkInput {
    private val scheme = Regex("""^[A-Za-z][A-Za-z0-9+.\-]*:.*""")
    private val phoneNumber = Regex("""^\+?[0-9][0-9 ()/\-]{2,}$""")
    private val email = Regex("""^[^\s@:/]+@[^\s@:/]+\.[A-Za-z]{2,}$""")
    private val webAddress = Regex("""^[^\s/:@]+\.[A-Za-z]{2,}(?:[/?#]\S*)?$""")

    /** The URI, or null if the input is none of these. */
    fun normalize(input: String): String? {
        val text = input.trim()
        return when {
            text.isEmpty() -> null
            phoneNumber.matches(text) -> "tel:" + text.filter { it.isDigit() || it == '+' }
            email.matches(text) -> "mailto:$text"
            webAddress.matches(text) -> "https://$text"
            scheme.matches(text) && !text.endsWith("://") -> text
            else -> null
        }
    }
}
