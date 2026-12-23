package io.github.hazymorning.ginko.widget

object BitmapBudget {
    private const val ANDROID_LIMIT_PER_SCREEN_PIXEL = 6L
    private const val BYTES_PER_PIXEL = 4L

    fun limitBytes(screenWidthPx: Int, screenHeightPx: Int): Long =
        ANDROID_LIMIT_PER_SCREEN_PIXEL * screenWidthPx * screenHeightPx

    fun imageBytes(widthPx: Int, heightPx: Int): Long = BYTES_PER_PIXEL * widthPx * heightPx

    data class Plan(val sizeIndex: Int, val withOtherTheme: Boolean)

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
