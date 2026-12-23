package io.github.hazymorning.ginko.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.res.Configuration
import android.os.Bundle
import android.util.SizeF
import androidx.core.os.BundleCompat
import io.github.hazymorning.ginko.render.LauncherGrid
import io.github.hazymorning.ginko.render.WidgetSize

object WidgetSizes {
    fun from(options: Bundle): List<WidgetSize> {
        val exact =
            BundleCompat
                .getParcelableArrayList(options, AppWidgetManager.OPTION_APPWIDGET_SIZES, SizeF::class.java)
                .orEmpty()
                .map { WidgetSize(it.width, it.height) }
        val sizes =
            exact.ifEmpty {
                val minWidth = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH).toFloat()
                val minHeight = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT).toFloat()
                val maxWidth = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH).toFloat()
                val maxHeight = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT).toFloat()
                val upright = WidgetSize(minWidth, maxHeight)
                val turned = WidgetSize(maxWidth, minHeight)
                listOf(upright, turned)
            }
        return sizes.filter { it.widthDp >= 1f && it.heightDp >= 1f }.distinct()
    }

    const val NEW_COLUMNS = 2
    const val NEW_ROWS = 2

    private const val LARGE_SCREEN_DP = 600

    fun placed(context: Context): Map<Int, List<WidgetSize>> {
        val manager = AppWidgetManager.getInstance(context)
        return WidgetProvider.placedWidgetIds(context).associateWith { from(manager.getAppWidgetOptions(it)) }
    }

    fun grid(context: Context, placed: Map<Int, List<WidgetSize>> = placed(context)): LauncherGrid =
        grid(placed.values, context.resources.configuration)

    fun grid(placed: Collection<List<WidgetSize>>, configuration: Configuration): LauncherGrid {
        val sizes =
            placed.mapNotNull { reported ->
                onScreen(reported, configuration)?.let { listOf(it.upright, it.turned).distinct() }
            }
        return LauncherGrid.measure(sizes, configuration.smallestScreenWidthDp.toFloat())
    }

    /** Phones keep their home screen upright; larger screens turn it with the device. */
    fun turned(configuration: Configuration): Boolean = configuration.smallestScreenWidthDp >= LARGE_SCREEN_DP &&
        configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    data class OnScreen(val upright: WidgetSize, val turned: WidgetSize)

    /**
     * Of the sizes a launcher reports, one for each screen and orientation, those of the screen in use: the smaller
     * ones on a phone, as on a folded device's outer screen; the larger ones on a larger screen, as when unfolded.
     */
    fun onScreen(sizes: List<WidgetSize>, configuration: Configuration): OnScreen? {
        val byAspect = sizes.sortedBy { it.widthDp / it.heightDp }
        val half = (byAspect.size + 1) / 2
        val pick: (List<WidgetSize>) -> WidgetSize? =
            if (configuration.smallestScreenWidthDp < LARGE_SCREEN_DP) {
                { it.minByOrNull(WidgetSize::area) }
            } else {
                { it.maxByOrNull(WidgetSize::area) }
            }
        val upright = pick(byAspect.take(half)) ?: return null
        return OnScreen(upright, pick(byAspect.takeLast(half)) ?: upright)
    }

    fun shown(sizes: List<WidgetSize>, configuration: Configuration): WidgetSize? =
        onScreen(sizes, configuration)?.let { if (turned(configuration)) it.turned else it.upright }

    fun newWidget(grid: LauncherGrid, configuration: Configuration): WidgetSize =
        grid.size(NEW_COLUMNS, NEW_ROWS, turned(configuration))
}
