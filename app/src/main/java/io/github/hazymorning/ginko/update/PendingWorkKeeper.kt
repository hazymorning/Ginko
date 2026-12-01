package io.github.hazymorning.ginko.update

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/**
 * Keeps one work request scheduled at all times, so WorkManager never runs out of pending work.
 *
 * WorkManager enables its RescheduleReceiver while any work is pending and disables it when none
 * is left. Each switch is a component change of this app, and Android answers a component change
 * by resetting all of the app's widgets to their loading layout and asking for an update. That
 * update is new work, which switches the receiver again: without other long-lived work (the
 * periodic job of widgets with periodic updates) the widgets would reload endlessly.
 *
 * Its runs, once a day, have nothing to do; being scheduled is its whole purpose.
 */
class PendingWorkKeeper(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result = Result.success()

    companion object {
        private const val UNIQUE_NAME = "keep-work-pending"
        private const val INTERVAL_DAYS = 1L

        /** Cheap to call on every start: an existing schedule is kept as it is. */
        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<PendingWorkKeeper>(INTERVAL_DAYS, TimeUnit.DAYS).build()
            WorkManager
                .getInstance(context)
                .enqueueUniquePeriodicWork(UNIQUE_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}
