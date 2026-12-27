package io.github.hazymorning.ginko.ui.common

import android.app.WallpaperManager
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val LocalWallpaperShown = staticCompositionLocalOf { false }

@Composable
fun WallpaperScreen(content: @Composable () -> Unit) {
    val shown = wallpaperShown()
    CompositionLocalProvider(
        LocalWallpaperShown provides shown,
        LocalContentColor provides MaterialTheme.colorScheme.onBackground,
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { if (shown) compositingStrategy = CompositingStrategy.Offscreen }
                .background(MaterialTheme.colorScheme.background),
        ) {
            content()
        }
    }
}

@Composable
fun Modifier.wallpaperWindow(shape: Shape): Modifier = if (LocalWallpaperShown.current) {
    drawBehind {
        drawOutline(
            shape.createOutline(size, layoutDirection, this),
            Color.Black,
            blendMode = BlendMode.Clear,
        )
    }
} else {
    wallpaperBackdrop(shape)
}

@Composable
private fun wallpaperShown(): Boolean {
    val activity = LocalActivity.current
    val requested =
        activity
            ?.window
            ?.attributes
            ?.flags
            ?.let { it and WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER != 0 } == true
    val shown by produceState(requested, activity) {
        if (activity != null && requested) {
            value = withContext(Dispatchers.IO) { WallpaperManager.getInstance(activity).isWallpaperSupported }
        }
    }
    return shown
}

/** The wallpaper's colors, also for sheets and dialogs, where a window would show the screen below them. */
@Composable
fun Modifier.wallpaperBackdrop(shape: Shape): Modifier {
    val context = LocalContext.current
    val fallback = MaterialTheme.colorScheme.surfaceContainerHighest
    val colors by produceState<List<Color>>(emptyList()) {
        value =
            withContext(Dispatchers.IO) {
                WallpaperManager
                    .getInstance(context)
                    .getWallpaperColors(WallpaperManager.FLAG_SYSTEM)
                    ?.let { listOfNotNull(it.primaryColor, it.secondaryColor, it.tertiaryColor) }
                    .orEmpty()
                    .map { Color(it.toArgb()) }
            }
    }
    val brush =
        when (colors.size) {
            0 -> SolidColor(fallback)
            1 -> SolidColor(colors.single())
            else -> Brush.linearGradient(colors)
        }
    return background(brush, shape)
}
