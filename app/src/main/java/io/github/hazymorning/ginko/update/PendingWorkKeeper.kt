package io.github.hazymorning.ginko.update

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/** Without any pending work, WorkManager turns off its receiver, and Android then resets all widgets. */
class PendingWorkKeeper(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result = Result.success()

    companion object {
        private const val UNIQUE_NAME = "keep-work-pending"
        private const val INTERVAL_DAYS = 1L

        fun scheduleBeforeAnyOtherWork(context: Context) {
            val request = PeriodicWorkRequestBuilder<PendingWorkKeeper>(INTERVAL_DAYS, TimeUnit.DAYS).build()
            WorkManager
                .getInstance(context)
                .enqueueUniquePeriodicWork(UNIQUE_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}
