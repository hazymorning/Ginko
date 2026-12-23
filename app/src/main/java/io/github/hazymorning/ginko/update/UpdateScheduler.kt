package io.github.hazymorning.ginko.update

import android.app.ForegroundServiceStartNotAllowedException
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import io.github.hazymorning.ginko.settings.SettingsStore
import io.github.hazymorning.ginko.widget.WidgetProvider
import io.github.hazymorning.ginko.widget.WidgetRecord
import io.github.hazymorning.ginko.widget.WidgetStore
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.MutableStateFlow

class UpdateScheduler(
    private val context: Context,
    private val widgets: WidgetStore,
    private val settings: SettingsStore,
) {
    val liveServiceBlocked = MutableStateFlow(false)

    /** The live service updates widgets while the screen is on; the periodic work steps in when it does not run. */
    suspend fun reconcile() {
        val needed = periodicWidgets().isNotEmpty()
        val work = WorkManager.getInstance(context)
        if (needed) {
            val periodic =
                PeriodicWorkRequestBuilder<RenderWorker>(SHORTEST_PERIOD_MINUTES, TimeUnit.MINUTES)
                    .setInputData(workDataOf(RenderWorker.KEY_PERIODIC to true))
                    .build()
            work.enqueueUniquePeriodicWork(PERIODIC_WORK, ExistingPeriodicWorkPolicy.KEEP, periodic)
        } else {
            work.cancelUniqueWork(PERIODIC_WORK)
        }
        val service = Intent(context, LiveUpdateService::class.java)
        if (needed && settings.current().liveUpdates) startLiveService(service) else context.stopService(service)
    }

    suspend fun periodicWidgets(): Map<Int, WidgetRecord> {
        val placed = WidgetProvider.placedWidgetIds(context)
        return widgets.records().filter { (widgetId, record) -> record.periodic && widgetId in placed }
    }

    private fun startLiveService(service: Intent) {
        liveServiceBlocked.value =
            try {
                ContextCompat.startForegroundService(context, service)
                false
            } catch (_: ForegroundServiceStartNotAllowedException) {
                true
            }
    }

    private companion object {
        const val PERIODIC_WORK = "periodic-refresh"
        const val SHORTEST_PERIOD_MINUTES = 15L
    }
}
