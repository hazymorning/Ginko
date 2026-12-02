package io.github.hazymorning.ginko.widget

enum class AppLink(val uri: String) {
    SETTINGS("ginko://settings"),
    PLACE("ginko://settings/location"),
    CALENDAR_ACCESS("ginko://permission/calendar"),
    ;

    companion object {
        const val SCHEME = "ginko"
        private const val PREFIX = "$SCHEME://"
        private const val SETTINGS_HOST = "settings"
        private const val PLACE_PATH = "/location"
        private const val PERMISSION_HOST = "permission"
        private const val CALENDAR_PATH = "/calendar"

        fun isAppLink(uri: String): Boolean = uri.startsWith("$SCHEME:")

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
