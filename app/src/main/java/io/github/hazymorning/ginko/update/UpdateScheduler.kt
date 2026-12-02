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
import io.github.hazymorning.ginko.widget.WidgetStore
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.MutableStateFlow

class UpdateScheduler(
    private val context: Context,
    private val widgets: WidgetStore,
    private val settings: SettingsStore,
    private val placedWidgetIds: () -> List<Int>,
) {
    val liveServiceBlocked = MutableStateFlow(false)

    suspend fun reconcile() {
        if (periodicWidgetIds().isEmpty()) {
            WorkManager.getInstance(context).cancelUniqueWork(PERIODIC_WORK)
            context.stopService(Intent(context, LiveUpdateService::class.java))
            return
        }
        // Safety net; skips its runs while the live service is active.
        val periodic =
            PeriodicWorkRequestBuilder<RenderWorker>(PERIODIC_MINUTES, TimeUnit.MINUTES)
                .setInputData(workDataOf(RenderWorker.KEY_PERIODIC to true))
                .build()
        WorkManager
            .getInstance(context)
            .enqueueUniquePeriodicWork(PERIODIC_WORK, ExistingPeriodicWorkPolicy.KEEP, periodic)
        if (settings.current().liveUpdates) {
            startLiveService()
        } else {
            context.stopService(Intent(context, LiveUpdateService::class.java))
        }
    }

    suspend fun periodicWidgetIds(): List<Int> {
        val records = widgets.records()
        return placedWidgetIds().filter { records[it]?.periodic == true }
    }

    private fun startLiveService() {
        liveServiceBlocked.value =
            try {
                ContextCompat.startForegroundService(context, Intent(context, LiveUpdateService::class.java))
                false
            } catch (_: ForegroundServiceStartNotAllowedException) {
                true
            }
    }

    private companion object {
        const val PERIODIC_WORK = "periodic-refresh"

        /** WorkManager's minimum. */
        const val PERIODIC_MINUTES = 15L
    }
}
