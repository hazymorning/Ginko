package io.github.hazymorning.ginko.render

import kotlin.math.abs
import kotlin.math.roundToInt

object PixelMapping {
    private const val VIEWPORT_ROUNDING = 1.5f

    fun dpToPx(dp: Float, density: Float): Int = (dp * density).roundToInt().coerceAtLeast(1)

    fun viewportFits(
        viewportWidth: Float,
        viewportHeight: Float,
        widthPx: Int,
        heightPx: Int,
        density: Float,
    ): Boolean = abs(viewportWidth - widthPx / density) <= VIEWPORT_ROUNDING &&
        abs(viewportHeight - heightPx / density) <= VIEWPORT_ROUNDING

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
