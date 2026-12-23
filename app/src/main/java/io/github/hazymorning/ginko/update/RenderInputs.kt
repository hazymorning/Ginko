package io.github.hazymorning.ginko.update

import io.github.hazymorning.ginko.data.sha256
import io.github.hazymorning.ginko.render.WidgetSize

data class RenderInputs(
    val html: String,
    val sizes: List<WidgetSize>,
    val density: Float,
    val theme: String?,
    val refreshInterval: Long?,
    val permissions: Set<String> = emptySet(),
    val webView: String = "",
    val data: String = "",
    val homeAssistant: Boolean = false,
    val grid: String = "",
) {
    val hash: String =
        sha256(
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
            ).joinToString("") { "${it.length}:$it;" },
        )

    companion object {
        private const val MILLIS_PER_MINUTE = 60_000L

        fun refreshInterval(epochMillis: Long, refreshMinutes: Int): Long =
            epochMillis / MILLIS_PER_MINUTE / refreshMinutes
    }
}
