package io.github.hazymorning.ginko.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.hazymorning.ginko.graph
import io.github.hazymorning.ginko.widget.launchAsync

/**
 * System events after which every widget is rendered again: reboot and app update (also starting
 * the live service again), clock, time zone and language changes, and an uninstalled app (taps
 * on its `app:` elements must now show a hint).
 */
class SystemEventReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            -> {
                RenderWorker.enqueue(context, widgetIds = null, force = true)
                val graph = context.graph
                launchAsync(graph.scope) { graph.scheduler.reconcile() }
            }

            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_LOCALE_CHANGED,
            Intent.ACTION_PACKAGE_FULLY_REMOVED,
            -> RenderWorker.enqueue(context, widgetIds = null, force = true)
        }
    }
}
