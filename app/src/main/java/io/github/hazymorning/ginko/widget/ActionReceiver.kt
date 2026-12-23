package io.github.hazymorning.ginko.widget

import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.widget.Toast
import io.github.hazymorning.ginko.R
import io.github.hazymorning.ginko.graph
import io.github.hazymorning.ginko.update.HomeAssistantActionWorker
import io.github.hazymorning.ginko.update.RenderWorker

class ActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val widgetId = intent.getIntExtra(EXTRA_WIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        when (intent.action) {
            ACTION_REFRESH -> refreshNow(context, widgetId)

            ACTION_HOME_ASSISTANT -> {
                val action = WidgetAction.CallHomeAssistant.of(intent::getStringExtra) ?: return
                launchAsync(context.graph.scope) { runIfStillAllowed(context, widgetId, action) }
            }

            ACTION_PINNED -> {
                val placedId =
                    intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
                val templateId = intent.getStringExtra(EXTRA_TEMPLATE_ID) ?: return
                val graph = context.graph
                launchAsync(graph.scope) {
                    if (graph.pinRequests.bindPinned(placedId, templateId)) {
                        toast(context, context.getString(R.string.pin_done))
                    }
                }
            }

            ACTION_HINT -> {
                val hint = intent.getStringExtra(EXTRA_HINT)?.let(Hint::valueOf) ?: return
                val detail = intent.getStringExtra(EXTRA_DETAIL)
                val role = detail?.takeIf { hint == Hint.NO_DEFAULT_APP }?.let(AppRole::of)
                toast(context, context.getString(hint.message, role?.let { context.getString(it.label) } ?: detail))
                // Taps resolve at render time; the missing app may be installed now.
                if (hint != Hint.INVALID_ACTION && hint != Hint.APP_INTERNAL) refreshNow(context, widgetId)
            }
        }
    }

    /** The approval may have been withdrawn since the widget was drawn. */
    private suspend fun runIfStillAllowed(context: Context, widgetId: Int, action: WidgetAction.CallHomeAssistant) {
        val graph = context.graph
        val template = graph.widgets.record(widgetId)?.let { graph.templates.info(it.templateId) }
        if (template != null && action.isAllowedBy(template.permissions)) {
            HomeAssistantActionWorker.enqueue(context, widgetId, template.id, action, confirmed = false)
        } else {
            toast(context, context.getString(R.string.hint_action_not_allowed))
            refreshNow(context, widgetId)
        }
    }

    private fun refreshNow(context: Context, widgetId: Int) =
        RenderWorker.enqueue(context, intArrayOf(widgetId), force = true)

    private fun toast(context: Context, message: String) = Toast.makeText(context, message, Toast.LENGTH_SHORT).show()

    companion object {
        private const val ACTION_REFRESH = "io.github.hazymorning.ginko.action.REFRESH"
        private const val ACTION_HINT = "io.github.hazymorning.ginko.action.HINT"
        private const val ACTION_HOME_ASSISTANT = "io.github.hazymorning.ginko.action.HOME_ASSISTANT"
        private const val ACTION_PINNED = "io.github.hazymorning.ginko.action.PINNED"
        private const val EXTRA_TEMPLATE_ID = "templateId"
        private const val EXTRA_WIDGET_ID = "widgetId"
        private const val EXTRA_HINT = "hint"
        private const val EXTRA_DETAIL = "detail"

        fun refresh(context: Context, widgetId: Int): Intent = intent(context, ACTION_REFRESH, widgetId)

        fun homeAssistant(context: Context, widgetId: Int, action: WidgetAction.CallHomeAssistant): Intent =
            intent(context, ACTION_HOME_ASSISTANT, widgetId).putExtras(action.fields)

        fun pinned(context: Context, templateId: String): Intent = Intent(context, ActionReceiver::class.java)
            .setAction(ACTION_PINNED)
            .setIdentifier(templateId)
            .putExtra(EXTRA_TEMPLATE_ID, templateId)

        fun hint(context: Context, widgetId: Int, hint: Hint, detail: String?): Intent =
            intent(context, ACTION_HINT, widgetId).putExtra(EXTRA_HINT, hint.name).putExtra(EXTRA_DETAIL, detail)

        private fun intent(context: Context, action: String, widgetId: Int): Intent =
            Intent(context, ActionReceiver::class.java).setAction(action).putExtra(EXTRA_WIDGET_ID, widgetId)
    }
}
