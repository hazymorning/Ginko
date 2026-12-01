package io.github.hazymorning.ginko.render

/**
 * The apps a page gets icons of: those its document names, as a tap action (`app:<target>`) or an
 * icon address (`/app-icon/<target>`). For any other app `/app-icon/` answers as for one that is
 * not installed, so a script cannot find out which apps are installed by trying names.
 */
internal object AppIconTargets {
    /** A package name or `@` and a role, taken whole: `app:com.example.mail` does not name `com.example`. */
    private val named = Regex("""(?:app:|/app-icon/)(@?[A-Za-z0-9_.]+)""")

    fun of(document: String): Set<String> = named.findAll(document).mapTo(mutableSetOf()) { it.groupValues[1] }
}
