package io.github.hazymorning.ginko.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.os.SystemClock
import io.github.hazymorning.ginko.template.TemplateFeatures
import io.github.hazymorning.ginko.template.TemplateRepository
import io.github.hazymorning.ginko.update.RenderWorker
import io.github.hazymorning.ginko.update.UpdateScheduler

/**
 * Puts a widget with a chosen template on the home screen from within the app. The launcher asks
 * the user where to place it and then reports the new widget's id to [ActionReceiver], which binds
 * it to the template via [bindPinned].
 */
class PinRequests(
    private val context: Context,
    private val templates: TemplateRepository,
    private val widgets: WidgetStore,
    private val scheduler: UpdateScheduler,
) {
    private var pending: Pending? = null

    val supported: Boolean get() = AppWidgetManager.getInstance(context).isRequestPinAppWidgetSupported

    /** False if the launcher cannot place widgets for apps. */
    fun request(templateId: String): Boolean {
        val manager = AppWidgetManager.getInstance(context)
        if (!manager.isRequestPinAppWidgetSupported) return false
        // Mutable so the system can add the new widget's id; the receiver is not exported.
        val callback =
            PendingIntent.getBroadcast(
                context,
                0,
                ActionReceiver.pinned(context, templateId),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
            )
        val provider = ComponentName(context, WidgetProvider::class.java)
        val requested = manager.requestPinAppWidget(provider, null, callback)
        if (requested) pending = Pending(templateId, SystemClock.elapsedRealtime())
        return requested
    }

    /**
     * The template of a request from the last minutes. Some launchers open the configuration for a
     * widget placed this way; it then starts with this template chosen.
     */
    fun recentRequest(): String? {
        val request = pending ?: return null
        pending = null
        return request.templateId.takeIf { SystemClock.elapsedRealtime() - request.at < MAX_AGE_MILLIS }
    }

    /** True if the widget now shows the template (also if a launcher's configuration set it up). */
    suspend fun bindPinned(widgetId: Int, templateId: String): Boolean {
        if (widgetId !in WidgetProvider.placedWidgetIds(context)) return false
        // Already set up, for example in the configuration a launcher opened for it.
        if (widgets.record(widgetId) != null) return true
        val source = templates.source(templateId) ?: return false
        widgets.bind(widgetId, templateId, TemplateFeatures.of(source).needsPeriodicUpdates)
        RenderWorker.enqueue(context, intArrayOf(widgetId), force = true)
        scheduler.reconcile()
        return true
    }

    private class Pending(val templateId: String, val at: Long)

    private companion object {
        const val MAX_AGE_MILLIS = 5 * 60 * 1000L
    }
}
