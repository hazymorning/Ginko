package io.github.hazymorning.ginko.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import io.github.hazymorning.ginko.graph
import io.github.hazymorning.ginko.update.RenderWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

class WidgetProvider : AppWidgetProvider() {
    companion object {
        fun placedWidgetIds(context: Context): List<Int> = AppWidgetManager
            .getInstance(context)
            .getAppWidgetIds(ComponentName(context, WidgetProvider::class.java))
            .toList()
    }

    // Called after boot and app updates (and for widgets placed without configuration).
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        RenderWorker.enqueue(context, appWidgetIds, force = true)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle,
    ) {
        // The sizes are part of the render inputs; unchanged ones need no render. The others too:
        // a new size can tell more about the home screen grid, which tiles follow.
        RenderWorker.enqueue(context, placedWidgetIds(context).plus(appWidgetId).distinct().toIntArray(), force = false)
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        val graph = context.graph
        launchAsync(graph.scope) {
            graph.widgets.remove(appWidgetIds.toList())
            graph.snapshots.delete(appWidgetIds.toList())
            graph.scheduler.reconcile()
        }
    }

    /** Widgets restored from a backup get new ids; their bindings move along. */
    override fun onRestored(context: Context, oldWidgetIds: IntArray, newWidgetIds: IntArray) {
        val graph = context.graph
        launchAsync(graph.scope) {
            oldWidgetIds.zip(newWidgetIds).forEach { (old, new) ->
                graph.widgets.record(old)?.let { graph.widgets.bind(new, it.templateId, it.periodic) }
            }
            graph.widgets.remove(oldWidgetIds.toList())
            RenderWorker.enqueue(context, newWidgetIds, force = true)
        }
    }
}

/** Runs suspending work from a receiver, keeping the broadcast alive until it is done. */
fun BroadcastReceiver.launchAsync(scope: CoroutineScope, block: suspend () -> Unit) {
    val pending = goAsync()
    scope.launch {
        try {
            block()
        } finally {
            pending.finish()
        }
    }
}
