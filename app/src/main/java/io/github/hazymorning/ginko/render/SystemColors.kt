package io.github.hazymorning.ginko.render

import android.app.WallpaperColors
import android.app.WallpaperManager
import android.content.Context
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import java.util.Locale

/**
 * The Material 3 dynamic colors (from the wallpaper) as `--sys-*` CSS variables, using the same
 * scheme as the app UI so widgets and app look alike, the corner radii the launcher gives widgets
 * on this device (`--sys-widget-radius`, `--sys-widget-inner-radius`), and colors for text drawn
 * straight onto the wallpaper (`--sys-on-wallpaper`, `--sys-on-wallpaper-variant`,
 * `--sys-wallpaper-shadow`), chosen like the launcher's labels.
 * https://developer.android.com/develop/ui/views/appwidgets/enhance
 */
object SystemColors {
    fun cssVariables(context: Context, dark: Boolean): Map<String, String> {
        val scheme = if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        return roles(scheme).mapValues { (_, color) -> hex(color) } + radii(context) + onWallpaper(context)
    }

    /**
     * Dark text where the wallpaper asks for it (as the launcher does for its labels), otherwise
     * light text; both with a soft shadow in the opposite tone so it stays readable on details.
     */
    private fun onWallpaper(context: Context): Map<String, String> {
        val hints =
            WallpaperManager.getInstance(context).getWallpaperColors(WallpaperManager.FLAG_SYSTEM)?.colorHints ?: 0
        return if (hints and WallpaperColors.HINT_SUPPORTS_DARK_TEXT != 0) {
            mapOf(
                "--sys-on-wallpaper" to "#1f1f1f",
                "--sys-on-wallpaper-variant" to "#444746",
                "--sys-wallpaper-shadow" to "rgba(255, 255, 255, 0.35)",
            )
        } else {
            mapOf(
                "--sys-on-wallpaper" to "#ffffff",
                "--sys-on-wallpaper-variant" to "#e3e3e3",
                "--sys-wallpaper-shadow" to "rgba(0, 0, 0, 0.6)",
            )
        }
    }

    private fun roles(scheme: ColorScheme): Map<String, Color> = mapOf(
        "--sys-primary" to scheme.primary,
        "--sys-on-primary" to scheme.onPrimary,
        "--sys-primary-container" to scheme.primaryContainer,
        "--sys-on-primary-container" to scheme.onPrimaryContainer,
        "--sys-secondary" to scheme.secondary,
        "--sys-on-secondary" to scheme.onSecondary,
        "--sys-secondary-container" to scheme.secondaryContainer,
        "--sys-on-secondary-container" to scheme.onSecondaryContainer,
        "--sys-tertiary" to scheme.tertiary,
        "--sys-on-tertiary" to scheme.onTertiary,
        "--sys-tertiary-container" to scheme.tertiaryContainer,
        "--sys-on-tertiary-container" to scheme.onTertiaryContainer,
        "--sys-error" to scheme.error,
        "--sys-on-error" to scheme.onError,
        "--sys-surface" to scheme.surface,
        "--sys-on-surface" to scheme.onSurface,
        "--sys-surface-variant" to scheme.surfaceVariant,
        "--sys-on-surface-variant" to scheme.onSurfaceVariant,
        "--sys-surface-container-lowest" to scheme.surfaceContainerLowest,
        "--sys-surface-container-low" to scheme.surfaceContainerLow,
        "--sys-surface-container" to scheme.surfaceContainer,
        "--sys-surface-container-high" to scheme.surfaceContainerHigh,
        "--sys-surface-container-highest" to scheme.surfaceContainerHighest,
        "--sys-outline" to scheme.outline,
        "--sys-outline-variant" to scheme.outlineVariant,
    )

    /** In CSS pixels, which are dp in a widget. */
    private fun radii(context: Context): Map<String, String> {
        val resources = context.resources
        val density = resources.displayMetrics.density

        fun px(id: Int) = "%.1fpx".format(Locale.ROOT, resources.getDimension(id) / density)
        return mapOf(
            "--sys-widget-radius" to px(android.R.dimen.system_app_widget_background_radius),
            "--sys-widget-inner-radius" to px(android.R.dimen.system_app_widget_inner_radius),
        )
    }

    private fun hex(color: Color): String = "#%06x".format(color.toArgb() and RGB_MASK)

    private const val RGB_MASK = 0xFFFFFF
}
