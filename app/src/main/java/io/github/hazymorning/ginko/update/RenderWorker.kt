package io.github.hazymorning.ginko.update

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import io.github.hazymorning.ginko.graph

/** Renders widgets in the background, keeping the process alive while it works. */
class RenderWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val graph = applicationContext.graph
        if (inputData.getBoolean(KEY_PERIODIC, false)) {
            // Periodic runs are the fallback for times without the live service.
            if (!LiveUpdateService.running) graph.updater.update(graph.scheduler.periodicWidgetIds(), force = false)
            return Result.success()
        }
        val widgetIds = inputData.getIntArray(KEY_WIDGET_IDS)?.toList() ?: graph.updater.placedWidgetIds()
        graph.updater.update(widgetIds, inputData.getBoolean(KEY_FORCE, false))
        return Result.success()
    }

    companion object {
        const val KEY_PERIODIC = "periodic"
        private const val KEY_WIDGET_IDS = "widgetIds"
        private const val KEY_FORCE = "force"

        /** Renders [widgetIds] (all placed widgets if null) as soon as possible. */
        fun enqueue(context: Context, widgetIds: IntArray?, force: Boolean) {
            val request =
                OneTimeWorkRequestBuilder<RenderWorker>()
                    .setInputData(workDataOf(KEY_WIDGET_IDS to widgetIds, KEY_FORCE to force))
                    .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                    .build()
            WorkManager.getInstance(context).enqueue(request)
        }
    }
}
