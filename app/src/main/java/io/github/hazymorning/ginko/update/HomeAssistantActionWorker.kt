package io.github.hazymorning.ginko.update

import android.content.Context
import android.widget.Toast
import androidx.work.CoroutineWorker
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import io.github.hazymorning.ginko.R
import io.github.hazymorning.ginko.graph
import io.github.hazymorning.ginko.ha.HaErrorText
import io.github.hazymorning.ginko.ha.HaResult
import io.github.hazymorning.ginko.template.HaActionPolicy
import io.github.hazymorning.ginko.widget.WidgetAction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Runs a `ha:` tap: calls the action in Home Assistant, then, without live updates, renders the
 * widget again after about 0.5, 2 and 5 seconds until its result changed. A tap that did not ask
 * first runs only if the template still has the approval and the policy still allows it
 * ([HaActionPolicy]); for covers and scenes that is decided here, right before the call, from what
 * Home Assistant says about them.
 */
class HomeAssistantActionWorker(context: Context, parameters: WorkerParameters) :
    CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        // Work that was cut off and runs again may have reached Home Assistant already: a second
        // call could repeat a confirmed unlock much later, or switch a light back off.
        if (runAttemptCount > 0) return Result.success()
        val graph = applicationContext.graph
        val widgetId = inputData.getInt(KEY_WIDGET_ID, 0)
        val action =
            WidgetAction.CallHomeAssistant.of(
                inputData.getString(KEY_DOMAIN).orEmpty(),
                inputData.getString(KEY_SERVICE).orEmpty(),
                inputData.getString(KEY_ENTITY),
                inputData.getString(KEY_DATA) ?: "{}",
            ) ?: return Result.failure()
        val templateId = inputData.getString(KEY_TEMPLATE_ID)
        if (!inputData.getBoolean(KEY_CONFIRMED, false)) {
            val refusal = refusal(templateId, action)
            if (refusal == Refusal.MUST_ASK) refuse(templateId, action)
            if (refusal == Refusal.UNCHECKED) toast(applicationContext.getString(R.string.hint_action_unchecked))
            if (refusal != null) return Result.success()
        }
        val before = graph.updater.shownHash(widgetId)
        when (val result = graph.homeAssistant.call(action)) {
            is HaResult.Failed -> {
                val message =
                    applicationContext.getString(
                        R.string.ha_action_failed,
                        HaErrorText.of(applicationContext, result.error),
                    )
                toast(message)
            }

            is HaResult.Ok -> if (!LiveUpdateService.running) followUp(widgetId, before)
        }
        return Result.success()
    }

    private enum class Refusal { MUST_ASK, UNCHECKED }

    /** Why a tap that did not ask may not run [action] now, or null if it may. */
    private suspend fun refusal(templateId: String?, action: WidgetAction.CallHomeAssistant): Refusal? {
        val graph = applicationContext.graph
        val key = action.approvalKey ?: return Refusal.MUST_ASK
        // Taken back since the tap, perhaps while this work waited for its turn.
        val granted = templateId?.let { graph.templates.info(it) }?.permissions.orEmpty()
        if (key !in granted) return Refusal.MUST_ASK
        val inspection = HaActionPolicy.inspect(action.callData, graph.homeAssistant::inspected)
        return when {
            inspection == HaActionPolicy.Inspection.Unavailable -> Refusal.UNCHECKED
            HaActionPolicy.isSecure(action.domain, action.callData, inspection) -> Refusal.MUST_ASK
            else -> null
        }
    }

    /**
     * A direct tap reached a call that must ask, for example on a cover that has become a garage
     * door, or a scene that now unlocks the door: the template loses that approval, and its widgets
     * are drawn again so the next tap asks.
     */
    private suspend fun refuse(templateId: String?, action: WidgetAction.CallHomeAssistant) {
        toast(applicationContext.getString(R.string.hint_action_needs_confirmation))
        val key = action.approvalKey
        if (templateId != null && key != null) applicationContext.graph.revoke(templateId, setOf(key))
    }

    private suspend fun toast(message: String) = withContext(Dispatchers.Main) {
        Toast.makeText(applicationContext, message, Toast.LENGTH_LONG).show()
    }

    private suspend fun followUp(widgetId: Int, before: String?) {
        val graph = applicationContext.graph
        for (wait in FOLLOW_UP_DELAYS_MILLIS) {
            delay(wait)
            // The user waits for the result of the tap: not the long interval between renders.
            graph.updater.update(listOf(widgetId), force = false, urgent = true)
            if (graph.updater.shownHash(widgetId) != before) return
        }
    }

    companion object {
        private const val KEY_WIDGET_ID = "widgetId"
        private const val KEY_TEMPLATE_ID = "templateId"
        private const val KEY_DOMAIN = "domain"
        private const val KEY_SERVICE = "service"
        private const val KEY_ENTITY = "entity"
        private const val KEY_DATA = "data"
        private const val KEY_CONFIRMED = "confirmed"

        /** Waits between follow-up renders: renders happen about 0.5, 2 and 5 seconds after the call. */
        private val FOLLOW_UP_DELAYS_MILLIS = longArrayOf(500, 1_500, 3_000)

        /** [confirmed]: the user confirmed this tap ([io.github.hazymorning.ginko.widget.HaActionActivity]). */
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
        ) = workDataOf(
            KEY_WIDGET_ID to widgetId,
            KEY_TEMPLATE_ID to templateId,
            KEY_DOMAIN to action.domain,
            KEY_SERVICE to action.service,
            KEY_ENTITY to action.entityId,
            KEY_DATA to action.data.toString(),
            KEY_CONFIRMED to confirmed,
        )
    }
}
