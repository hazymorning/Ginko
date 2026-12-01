package io.github.hazymorning.ginko.widget

/**
 * The app's own tap targets (`url:ginko://…`). The app turns them into explicit intents
 * for its own screens; no component declares the scheme, so other apps cannot send these links
 * to Ginko (for example to bring up the question for calendar access at a moment of their
 * choosing). [uri] is the link's canonical form.
 */
enum class AppLink(val uri: String) {
    /** `ginko://settings`, with any path other than the place's: the settings. */
    SETTINGS("ginko://settings"),

    /** `ginko://settings/location`: the settings with the dialog for the weather's place. */
    PLACE("ginko://settings/location"),

    /** `ginko://permission/calendar`: asks for access to the calendar. */
    CALENDAR_ACCESS("ginko://permission/calendar"),
    ;

    companion object {
        const val SCHEME = "ginko"
        private const val PREFIX = "$SCHEME://"
        private const val SETTINGS_HOST = "settings"
        private const val PLACE_PATH = "/location"
        private const val PERMISSION_HOST = "permission"
        private const val CALENDAR_PATH = "/calendar"

        /** Whether [uri] has the app's scheme (case-sensitive, as Android matches schemes). */
        fun isAppLink(uri: String): Boolean = uri.startsWith("$SCHEME:")

        /** The link [uri] names; null for any other address, also of the app's scheme. */
        fun of(uri: String): AppLink? {
            if (!uri.startsWith(PREFIX)) return null
            val hostAndPath = uri.removePrefix(PREFIX).substringBefore('?').substringBefore('#')
            val host = hostAndPath.substringBefore('/')
            val path = hostAndPath.removePrefix(host)
            return when {
                host == SETTINGS_HOST -> if (path == PLACE_PATH) PLACE else SETTINGS
                host == PERMISSION_HOST && path == CALENDAR_PATH -> CALENDAR_ACCESS
                else -> null
            }
        }
    }
}
