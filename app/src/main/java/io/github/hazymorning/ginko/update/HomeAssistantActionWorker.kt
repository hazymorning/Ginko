package io.github.hazymorning.ginko.update

import android.content.Context
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.github.hazymorning.ginko.R
import io.github.hazymorning.ginko.graph
import io.github.hazymorning.ginko.ha.HaErrorText
import io.github.hazymorning.ginko.ha.HaResult
import io.github.hazymorning.ginko.template.HaActionPolicy
import io.github.hazymorning.ginko.widget.WidgetAction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

class HomeAssistantActionWorker(context: Context, parameters: WorkerParameters) :
    CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        // No retries: a cut-off attempt may have reached Home Assistant.
        if (runAttemptCount > 0) return Result.success()
        val graph = applicationContext.graph
        val widgetId = inputData.getInt(KEY_WIDGET_ID, 0)
        val action = WidgetAction.CallHomeAssistant.of(inputData::getString) ?: return Result.failure()
        if (!inputData.getBoolean(KEY_CONFIRMED, false) && !mayRunUnasked(action)) return Result.success()
        val before = graph.updater.shownHash(widgetId)
        when (val result = graph.homeAssistant.call(action)) {
            is HaResult.Failed -> toast(R.string.ha_action_failed, HaErrorText.of(applicationContext, result.error))
            is HaResult.Ok -> if (!LiveUpdateService.running) followUp(widgetId, before)
        }
        return Result.success()
    }

    private suspend fun mayRunUnasked(action: WidgetAction.CallHomeAssistant): Boolean {
        val graph = applicationContext.graph
        val templateId = inputData.getString(KEY_TEMPLATE_ID)
        val permissions = templateId?.let { graph.templates.info(it) }?.permissions.orEmpty()
        if (action.isAllowedBy(permissions)) {
            val inspection = HaActionPolicy.inspect(action.callData, graph.homeAssistant::inspected)
            if (inspection == HaActionPolicy.Inspection.Unavailable) {
                toast(R.string.hint_action_unchecked)
                return false
            }
            if (!HaActionPolicy.isSecure(action.domain, action.callData, inspection)) return true
        }
        toast(R.string.hint_action_needs_confirmation)
        if (templateId != null) graph.revoke(templateId, setOfNotNull(action.approvalKey))
        return false
    }

    private suspend fun toast(@StringRes message: Int, vararg details: String) = withContext(Dispatchers.Main) {
        Toast.makeText(applicationContext, applicationContext.getString(message, *details), Toast.LENGTH_LONG).show()
    }

    private suspend fun followUp(widgetId: Int, before: String?) {
        val graph = applicationContext.graph
        for (wait in FOLLOW_UP_DELAYS_MILLIS) {
            delay(wait)
            graph.updater.update(listOf(widgetId), force = false, urgent = true)
            if (graph.updater.shownHash(widgetId) != before) return
        }
    }

    companion object {
        private const val KEY_WIDGET_ID = "widgetId"
        private const val KEY_TEMPLATE_ID = "templateId"
        private const val KEY_CONFIRMED = "confirmed"

        /** Cumulative: renders about 0.5, 2 and 5 s after the call. */
        private val FOLLOW_UP_DELAYS_MILLIS = longArrayOf(500, 1_500, 3_000)

        fun enqueue(
            context: Context,
            widgetId: Int,
            templateId: String,
            action: WidgetAction.CallHomeAssistant,
            confirmed: Boolean,
        ) {
            val request =
                OneTimeWorkRequestBuilder<HomeAssistantActionWorker>()
                    .setInputData(inputOf(widgetId, templateId, action, confirmed))
                    .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                    .build()
            WorkManager.getInstance(context).enqueue(request)
        }

        internal fun inputOf(
            widgetId: Int,
            templateId: String,
            action: WidgetAction.CallHomeAssistant,
            confirmed: Boolean,
        ): Data = Data
            .Builder()
            .putAll(action.fields)
            .putInt(KEY_WIDGET_ID, widgetId)
            .putString(KEY_TEMPLATE_ID, templateId)
            .putBoolean(KEY_CONFIRMED, confirmed)
            .build()
    }
}
