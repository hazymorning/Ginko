package io.github.hazymorning.ginko.update

import io.github.hazymorning.ginko.render.WidgetSize
import java.security.MessageDigest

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

        fun refreshInterval(epochMillis: Long, refreshMinutes: Int): Long =
            epochMillis / MILLIS_PER_MINUTE / refreshMinutes
    }
}
