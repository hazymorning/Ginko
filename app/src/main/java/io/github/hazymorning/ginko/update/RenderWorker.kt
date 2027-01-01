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
import kotlinx.coroutines.delay

class RenderWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        delay(inputData.getLong(KEY_GATHER_MILLIS, 0))
        val graph = applicationContext.graph
        val widgetIds =
            when {
                !inputData.getBoolean(KEY_PERIODIC, false) ->
                    inputData.getIntArray(KEY_WIDGET_IDS)?.toList()
                        ?: WidgetProvider.placedWidgetIds(applicationContext)

                LiveUpdateService.running -> emptyList()

                else -> graph.scheduler.periodicWidgets().keys
            }
        val force = inputData.getBoolean(KEY_FORCE, false)
        graph.updater.update(widgetIds, force, urgent = inputData.getBoolean(KEY_URGENT, force))
        return Result.success()
    }

    companion object {
        const val KEY_PERIODIC = "periodic"
        private const val KEY_WIDGET_IDS = "widgetIds"
        private const val KEY_FORCE = "force"
        private const val KEY_URGENT = "urgent"
        private const val KEY_GATHER_MILLIS = "gatherMillis"

        /** The update waits for the time to [gather], so that it also shows what comes until then. */
        fun enqueue(
            context: Context,
            widgetIds: IntArray?,
            force: Boolean,
            delay: Duration = Duration.ZERO,
            urgent: Boolean = force,
            gather: Duration = Duration.ZERO,
        ) {
            val input =
                workDataOf(
                    KEY_WIDGET_IDS to widgetIds,
                    KEY_FORCE to force,
                    KEY_URGENT to urgent,
                    KEY_GATHER_MILLIS to gather.toMillis(),
                )
            val request = OneTimeWorkRequestBuilder<RenderWorker>().setInputData(input)
            if (delay == Duration.ZERO) {
                request.setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            } else {
                request.setInitialDelay(delay)
            }
            WorkManager.getInstance(context).enqueue(request.build())
        }
    }
}
