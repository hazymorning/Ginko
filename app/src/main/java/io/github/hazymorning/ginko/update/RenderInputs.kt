package io.github.hazymorning.ginko.update

import io.github.hazymorning.ginko.render.WidgetSize
import java.security.MessageDigest

/**
 * Everything a widget image depends on. Equal inputs give an equal [hash], so the widget is only
 * rendered again when the template, Home Assistant result (or whether there is one), weather,
 * events, size or theme changed or the next refresh interval began.
 */
data class RenderInputs(
    val html: String,
    val sizes: List<WidgetSize>,
    val density: Float,
    /** Current night mode and system colors, for templates that follow the theme. */
    val theme: String?,
    /** Index of the current refresh interval, for templates with `widget-refresh`. */
    val refreshInterval: Long?,
    /** What the user allowed the template; a new permission can change the image. */
    val permissions: Set<String> = emptySet(),
    /** Version of the system WebView; an update can change how pages look. */
    val webView: String = "",
    /** Version of place, weather and events the template sees. */
    val data: String = "",
    /** [html] went through Home Assistant (`widget.homeAssistant`). */
    val homeAssistant: Boolean = false,
    /** The cells of each size, for templates that read `widget.grid`. */
    val grid: String = "",
) {
    val hash: String
        get() {
            val digest = MessageDigest.getInstance("SHA-256")
            listOf(
                html,
                sizes.joinToString(),
                density.toString(),
                theme.orEmpty(),
                refreshInterval?.toString().orEmpty(),
                permissions.sorted().joinToString(),
                webView,
                data,
                homeAssistant.toString(),
                grid,
            ).forEach { field -> digest.update("${field.length}:$field;".toByteArray()) }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }

    companion object {
        private const val MILLIS_PER_MINUTE = 60_000L

        /** Intervals start at whole multiples of [refreshMinutes] since the epoch (UTC). */
        fun refreshInterval(epochMillis: Long, refreshMinutes: Int): Long =
            epochMillis / MILLIS_PER_MINUTE / refreshMinutes
    }
}
