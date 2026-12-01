package io.github.hazymorning.ginko.widget

import android.app.PendingIntent
import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.util.SizeF
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import io.github.hazymorning.ginko.R
import io.github.hazymorning.ginko.render.ActionElement
import io.github.hazymorning.ginko.render.WidgetSize

/** The rendered images of one widget size; with both themes the launcher switches instantly. */
data class WidgetFrame(
    val size: WidgetSize,
    val light: Bitmap?,
    val dark: Bitmap?,
    val elements: List<ActionElement>,
) {
    val hotspots: List<Hotspot> get() = Hotspot.from(elements)
}

/** Builds the RemoteViews for a widget: image, tap areas, error badge or a placeholder message. */
class WidgetViews(private val context: Context, private val intents: ActionIntents) {
    /** One RemoteViews per size; the launcher picks the one that fits. [errorTap] shows the badge. */
    fun content(widgetId: Int, frames: List<WidgetFrame>, errorTap: PendingIntent?, taps: TapContext): RemoteViews {
        val bySize =
            frames.withIndex().associate { (index, frame) ->
                SizeF(frame.size.widthDp, frame.size.heightDp) to
                    frameViews(widgetId, index, frame, errorTap, taps)
            }
        return bySize.values.singleOrNull() ?: RemoteViews(bySize)
    }

    /** A native message instead of an image, for example "Tap to set up". */
    fun message(text: String, tap: PendingIntent): RemoteViews =
        RemoteViews(context.packageName, R.layout.widget).apply {
            HOTSPOT_IDS.forEach { setViewVisibility(it, View.GONE) }
            setViewVisibility(R.id.widget_error, View.GONE)
            setViewVisibility(R.id.widget_placeholder, View.VISIBLE)
            setTextViewText(R.id.widget_placeholder_text, text)
            setOnClickPendingIntent(R.id.widget_placeholder, tap)
        }

    private fun frameViews(
        widgetId: Int,
        frameIndex: Int,
        frame: WidgetFrame,
        errorTap: PendingIntent?,
        taps: TapContext,
    ): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget)
        views.setViewVisibility(R.id.widget_placeholder, View.GONE)
        val light = frame.light
        val dark = frame.dark
        if (light != null && dark != null) {
            views.setIcon(R.id.widget_image, "setImageIcon", Icon.createWithBitmap(light), Icon.createWithBitmap(dark))
        } else {
            views.setImageViewBitmap(R.id.widget_image, checkNotNull(light ?: dark))
        }
        val hotspots = frame.hotspots
        HOTSPOT_IDS.forEachIndexed { slot, viewId ->
            val hotspot = hotspots.getOrNull(slot)
            if (hotspot == null) {
                views.setViewVisibility(viewId, View.GONE)
            } else {
                val bounds = hotspot.bounds
                views.setViewVisibility(viewId, View.VISIBLE)
                views.setViewLayoutMargin(viewId, RemoteViews.MARGIN_START, bounds.left.toFloat(), PX)
                views.setViewLayoutMargin(viewId, RemoteViews.MARGIN_TOP, bounds.top.toFloat(), PX)
                views.setViewLayoutWidth(viewId, bounds.width.toFloat(), PX)
                views.setViewLayoutHeight(viewId, bounds.height.toFloat(), PX)
                views.setContentDescription(viewId, hotspot.label)
                views.setOnClickPendingIntent(
                    viewId,
                    intents.forHotspot(
                        widgetId,
                        frameIndex * Hotspot.MAX_PER_WIDGET + slot,
                        hotspot.action,
                        taps,
                    ),
                )
            }
        }
        if (errorTap == null) {
            views.setViewVisibility(R.id.widget_error, View.GONE)
        } else {
            views.setViewVisibility(R.id.widget_error, View.VISIBLE)
            views.setOnClickPendingIntent(R.id.widget_error, errorTap)
        }
        return views
    }

    companion object {
        private const val PX = TypedValue.COMPLEX_UNIT_PX

        val HOTSPOT_IDS =
            intArrayOf(
                R.id.hotspot_0,
                R.id.hotspot_1,
                R.id.hotspot_2,
                R.id.hotspot_3,
                R.id.hotspot_4,
                R.id.hotspot_5,
                R.id.hotspot_6,
                R.id.hotspot_7,
                R.id.hotspot_8,
                R.id.hotspot_9,
                R.id.hotspot_10,
                R.id.hotspot_11,
                R.id.hotspot_12,
                R.id.hotspot_13,
                R.id.hotspot_14,
                R.id.hotspot_15,
                R.id.hotspot_16,
                R.id.hotspot_17,
                R.id.hotspot_18,
                R.id.hotspot_19,
                R.id.hotspot_20,
                R.id.hotspot_21,
                R.id.hotspot_22,
                R.id.hotspot_23,
            )
    }
}
