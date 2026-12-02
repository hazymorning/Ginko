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

object AppColors {
    val raised: Color
        @Composable @ReadOnlyComposable
        get() = LocalRaised.current
}

private val LocalRaised = staticCompositionLocalOf { Color.Unspecified }
