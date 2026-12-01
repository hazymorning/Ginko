package io.github.hazymorning.ginko.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

/**
 * Material 3 with the wallpaper's dynamic colors, following the system dark mode, in Google Sans
 * Flex and with the standard motion, which settles without the expressive spring's overshoot.
 * Screens and their top app bars sit on a tinted background (the color scheme's `background`);
 * cards, sheets and grouped items are a step lighter ([AppColors.raised]), in light and in dark
 * mode alike.
 */
@Composable
fun GinkoTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val dark = isSystemInDarkTheme()
    val dynamic = if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    val colors = dynamic.copy(background = if (dark) dynamic.surface else dynamic.surfaceContainer)
    val raised = if (dark) dynamic.surfaceContainer else dynamic.surfaceBright
    CompositionLocalProvider(LocalRaised provides raised) {
        MaterialTheme(
            colorScheme = colors,
            motionScheme = MotionScheme.standard(),
            typography = AppTypography,
            content = content,
        )
    }
}

/** Colors of the app beyond the Material color roles. */
object AppColors {
    /** Cards, sheets and grouped list items on the screen background. */
    val raised: Color
        @Composable @ReadOnlyComposable
        get() = LocalRaised.current
}

private val LocalRaised = staticCompositionLocalOf { Color.Unspecified }
