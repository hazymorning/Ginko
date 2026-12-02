package io.github.hazymorning.ginko.render

/** Only named apps get icons, so scripts cannot probe installed apps. */
internal object AppIconTargets {
    private val named = Regex("""(?:app:|/app-icon/)(@?[A-Za-z0-9_.]+)""")

    fun of(document: String): Set<String> = named.findAll(document).mapTo(mutableSetOf()) { it.groupValues[1] }
}
