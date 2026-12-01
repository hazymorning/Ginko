package io.github.hazymorning.ginko.render

import kotlin.math.abs
import kotlin.math.roundToInt

/** Converts between CSS pixels (= dp) and bitmap pixels. */
object PixelMapping {
    /** innerWidth and innerHeight are whole CSS pixels; a bitmap edge can fall between two. */
    private const val VIEWPORT_TOLERANCE = 1.5f

    fun dpToPx(dp: Float, density: Float): Int = (dp * density).roundToInt().coerceAtLeast(1)

    /** Whether a viewport measured by the page (CSS pixels) covers a bitmap of [widthPx] × [heightPx]. */
    fun viewportFits(
        viewportWidth: Float,
        viewportHeight: Float,
        widthPx: Int,
        heightPx: Int,
        density: Float,
    ): Boolean = abs(viewportWidth - widthPx / density) <= VIEWPORT_TOLERANCE &&
        abs(viewportHeight - heightPx / density) <= VIEWPORT_TOLERANCE

    /**
     * Maps a CSS rectangle to bitmap pixels. Edges are rounded independently so adjacent elements
     * stay adjacent, then clipped to the bitmap. Returns null for rectangles without visible area.
     */
    fun cssRectToPx(
        x: Float,
        y: Float,
        width: Float,
        height: Float,
        density: Float,
        bitmapWidth: Int,
        bitmapHeight: Int,
    ): PxRect? {
        val left = (x * density).roundToInt().coerceIn(0, bitmapWidth)
        val top = (y * density).roundToInt().coerceIn(0, bitmapHeight)
        val right = ((x + width) * density).roundToInt().coerceIn(0, bitmapWidth)
        val bottom = ((y + height) * density).roundToInt().coerceIn(0, bitmapHeight)
        return if (right > left && bottom > top) PxRect(left, top, right, bottom) else null
    }
}
