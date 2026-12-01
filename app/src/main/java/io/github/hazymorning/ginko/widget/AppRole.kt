package io.github.hazymorning.ginko.widget

import androidx.annotation.StringRes
import io.github.hazymorning.ginko.R

/**
 * The device's default apps a template can name instead of a package (`app:@phone`,
 * `/app-icon/@phone`), so built-in templates work on every phone. [label] names the role in the UI.
 */
enum class AppRole(val key: String, @param:StringRes val label: Int) {
    PHONE("phone", R.string.app_role_phone),
    MESSAGES("messages", R.string.app_role_messages),
    CAMERA("camera", R.string.app_role_camera),
    BROWSER("browser", R.string.app_role_browser),
    ;

    companion object {
        /** Marks a role where a package name would stand: "@phone". */
        const val PREFIX = "@"

        fun of(key: String): AppRole? = entries.firstOrNull { it.key == key }
    }
}
