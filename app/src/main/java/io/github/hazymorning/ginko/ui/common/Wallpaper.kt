package io.github.hazymorning.ginko.ui.common

import android.app.WallpaperManager
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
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

/** Whether [wallpaperWindow]s of the current screen show the system wallpaper. */
private val LocalWallpaperShown = staticCompositionLocalOf { false }

/**
 * A screen with windows onto the home screen wallpaper. The app's window shows the system
 * wallpaper behind it (Theme.Ginko), so widget previews can sit on the user's real
 * wallpaper. The screen draws its content into one layer on the opaque [color], and each
 * [wallpaperWindow] clears that layer, so only the windows show the wallpaper.
 *
 * Inside, nothing between the screen and a window may draw into a layer of its own (an alpha
 * below 1, an overscroll stretch), or the window shows the screen color instead.
 */
@Composable
fun WallpaperScreen(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.background,
    content: @Composable () -> Unit,
) {
    val shown = wallpaperShown()
    CompositionLocalProvider(LocalWallpaperShown provides shown) {
        Box(
            modifier
                .graphicsLayer { if (shown) compositingStrategy = CompositingStrategy.Offscreen }
                .background(color),
        ) {
            content()
        }
    }
}

/**
 * A window of [shape] onto the wallpaper inside a [WallpaperScreen]. Where the system wallpaper is
 * not shown, a gradient in the wallpaper's main colors stands in for it.
 */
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

/**
 * True if the window shows the wallpaper: the theme asks for it, and the device has one. The
 * second answer comes from a system service, off the main thread; until then the flag decides.
 */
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

/**
 * A backdrop in the wallpaper's main colors, so previews of widgets look as on the home screen:
 * widgets without a frame of their own show the wallpaper, and their text is chosen for it. The
 * wallpaper itself is not readable without special permissions; its colors are.
 */
@Composable
private fun Modifier.wallpaperBackdrop(shape: Shape): Modifier {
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
