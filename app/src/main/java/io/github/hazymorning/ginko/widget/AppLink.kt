package io.github.hazymorning.ginko.widget

import io.github.hazymorning.ginko.template.DataKind

/** Screens of the app that a tap can open. With [access], Android's question whether the app may have that data. */
enum class AppLink(val uri: String, val access: DataKind? = null) {
    SETTINGS("ginko://settings"),
    PLACE("ginko://settings/location"),
    VALUES("ginko://settings/values"),
    CALENDAR_ACCESS("ginko://permission/calendar", DataKind.CALENDAR),
    BLUETOOTH_ACCESS("ginko://permission/bluetooth", DataKind.BLUETOOTH),
    ;

    companion object {
        const val SCHEME = "ginko"

        fun isAppLink(uri: String): Boolean = uri.startsWith("$SCHEME:")

        fun of(uri: String): AppLink? {
            val address = uri.substringBefore('?').substringBefore('#')
            return entries.firstOrNull { it.uri == address } ?: SETTINGS.takeIf { address.startsWith("${it.uri}/") }
        }
    }
}
