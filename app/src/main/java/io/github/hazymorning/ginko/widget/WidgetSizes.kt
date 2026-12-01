package io.github.hazymorning.ginko.widget

import android.appwidget.AppWidgetManager
import android.os.Bundle
import android.util.SizeF
import androidx.core.os.BundleCompat
import io.github.hazymorning.ginko.render.WidgetSize

/** The sizes (in dp) a launcher may show a widget at, usually portrait and landscape. */
object WidgetSizes {
    fun from(options: Bundle): List<WidgetSize> {
        val exact =
            BundleCompat
                .getParcelableArrayList(options, AppWidgetManager.OPTION_APPWIDGET_SIZES, SizeF::class.java)
                .orEmpty()
                .map { WidgetSize(it.width, it.height) }
        val sizes =
            exact.ifEmpty {
                // Launchers without OPTION_APPWIDGET_SIZES report min/max bounds instead:
                // portrait uses the minimum width and maximum height, landscape the opposite.
                val minWidth = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH).toFloat()
                val minHeight = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT).toFloat()
                val maxWidth = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH).toFloat()
                val maxHeight = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT).toFloat()
                listOf(WidgetSize(minWidth, maxHeight), WidgetSize(maxWidth, minHeight))
            }
        return sizes.filter { it.widthDp >= 1f && it.heightDp >= 1f }.distinct()
    }
}
