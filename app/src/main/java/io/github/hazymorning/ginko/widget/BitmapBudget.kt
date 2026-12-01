package io.github.hazymorning.ginko.widget

/**
 * Android 17 rejects widget updates whose images together exceed 6 × screen width × screen height
 * bytes (1.5 full-screen ARGB_8888 buffers), across all sizes in one update.
 * https://developer.android.com/about/versions/17/behavior-changes-17#memory-limit-widget
 */
object BitmapBudget {
    private const val SCREENS_OF_ARGB_BYTES = 6L
    private const val BYTES_PER_PIXEL = 4L

    fun limitBytes(screenWidthPx: Int, screenHeightPx: Int): Long =
        SCREENS_OF_ARGB_BYTES * screenWidthPx * screenHeightPx

    fun imageBytes(widthPx: Int, heightPx: Int): Long = BYTES_PER_PIXEL * widthPx * heightPx

    /** Which images to render for one size: the current theme always, the other theme optionally. */
    data class Plan(val sizeIndex: Int, val withOtherTheme: Boolean)

    /**
     * Fits the images into [limitBytes]: drops the other-theme variants first (last size first),
     * then whole sizes from the end. The first size in the current theme is always kept.
     */
    fun plan(imageBytesPerSize: List<Long>, bothThemes: Boolean, limitBytes: Long): List<Plan> {
        val plans = imageBytesPerSize.indices.map { Plan(it, bothThemes) }.toMutableList()

        fun total() = plans.sumOf { imageBytesPerSize[it.sizeIndex] * if (it.withOtherTheme) 2 else 1 }
        for (index in plans.indices.reversed()) {
            if (total() <= limitBytes) return plans
            plans[index] = plans[index].copy(withOtherTheme = false)
        }
        while (plans.size > 1 && total() > limitBytes) plans.removeAt(plans.lastIndex)
        return plans
    }
}
