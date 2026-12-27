package io.github.hazymorning.ginko.update

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import io.github.hazymorning.ginko.graph
import io.github.hazymorning.ginko.widget.WidgetProvider
import java.time.Duration

class RenderWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val graph = applicationContext.graph
        val widgetIds =
            when {
                !inputData.getBoolean(KEY_PERIODIC, false) ->
                    inputData.getIntArray(KEY_WIDGET_IDS)?.toList()
                        ?: WidgetProvider.placedWidgetIds(applicationContext)

                LiveUpdateService.running -> emptyList()

                else -> graph.scheduler.periodicWidgets().keys
            }
        graph.updater.update(widgetIds, inputData.getBoolean(KEY_FORCE, false))
        return Result.success()
    }

    companion object {
        const val KEY_PERIODIC = "periodic"
        private const val KEY_WIDGET_IDS = "widgetIds"
        private const val KEY_FORCE = "force"

        fun enqueue(context: Context, widgetIds: IntArray?, force: Boolean, delay: Duration = Duration.ZERO) {
            val request =
                OneTimeWorkRequestBuilder<RenderWorker>()
                    .setInputData(workDataOf(KEY_WIDGET_IDS to widgetIds, KEY_FORCE to force))
            if (delay == Duration.ZERO) {
                request.setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            } else {
                request.setInitialDelay(delay)
            }
            WorkManager.getInstance(context).enqueue(request.build())
        }
    }
}
