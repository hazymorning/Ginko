package io.github.hazymorning.ginko.widget

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.annotation.StringRes
import androidx.core.net.toUri
import io.github.hazymorning.ginko.R
import io.github.hazymorning.ginko.ui.MainActivity
import java.io.Serializable

data class TapContext(val templateId: String, val homeAssistantReady: Boolean, val permissions: Set<String>)

class ActionIntents(private val context: Context, private val defaultApps: DefaultApps) {
    fun forHotspot(widgetId: Int, slot: Int, action: ParsedAction, taps: TapContext): PendingIntent {
        val identifier = "widget/$widgetId/slot/$slot"

        fun hint(hint: Hint, detail: String? = null): PendingIntent =
            broadcast(identifier, ActionReceiver.hint(context, widgetId, hint, detail))

        fun launch(packageName: String?): PendingIntent? =
            packageName?.let(context.packageManager::getLaunchIntentForPackage)?.let { activity(identifier, it) }

        fun openWithOtherApp(intent: Intent, missing: Hint, detail: String): PendingIntent {
            val resolved = intent.resolveActivity(context.packageManager)?.packageName
            return refusal(resolved, context.packageName, missing)?.let { hint(it, detail) }
                ?: activity(identifier, intent)
        }

        fun run(action: WidgetAction): PendingIntent = when (action) {
            is WidgetAction.OpenApp -> launch(action.packageName) ?: hint(Hint.APP_NOT_INSTALLED, action.packageName)

            is WidgetAction.OpenDefaultApp ->
                launch(defaultApps.packageFor(action.role)) ?: hint(Hint.NO_DEFAULT_APP, action.role.key)

            is WidgetAction.OpenUri ->
                if (AppLink.isAppLink(action.uri)) {
                    AppLink.of(action.uri)?.let { activity(identifier, appLinkIntent(it)) }
                        ?: hint(Hint.NO_APP_FOR_LINK, action.uri)
                } else {
                    val view = Intent(Intent.ACTION_VIEW, action.uri.toUri())
                    openWithOtherApp(view, Hint.NO_APP_FOR_LINK, action.uri)
                }

            is WidgetAction.SendIntent -> openWithOtherApp(intentOf(action), Hint.NO_APP_FOR_INTENT, action.action)

            WidgetAction.Refresh -> broadcast(identifier, ActionReceiver.refresh(context, widgetId))

            is WidgetAction.CallHomeAssistant -> when (homeAssistantRoute(action, taps)) {
                HaRoute.NOT_CONFIGURED -> hint(Hint.HOME_ASSISTANT_MISSING)

                HaRoute.DIRECT -> broadcast(identifier, ActionReceiver.homeAssistant(context, widgetId, action))

                HaRoute.CONFIRM ->
                    activity(identifier, HaActionActivity.intent(context, widgetId, taps.templateId, action))
            }
        }

        return when (action) {
            is ParsedAction.Invalid -> hint(Hint.INVALID_ACTION, action.raw)
            is ParsedAction.Valid -> run(action.action)
        }
    }

    fun forAppScreen(widgetId: Int, purpose: String, intent: Intent): PendingIntent =
        activity("widget/$widgetId/$purpose", intent)

    private fun appLinkIntent(link: AppLink): Intent = when (link) {
        AppLink.SETTINGS, AppLink.PLACE -> Intent(
            Intent.ACTION_VIEW,
            link.uri.toUri(),
            context,
            MainActivity::class.java,
        )

        AppLink.CALENDAR_ACCESS -> CalendarAccessActivity.intent(context)
    }

    private fun activity(identifier: String, intent: Intent): PendingIntent {
        intent.identifier = identifier
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return PendingIntent.getActivity(context, 0, intent, FLAGS)
    }

    private fun broadcast(identifier: String, intent: Intent): PendingIntent {
        intent.identifier = identifier
        return PendingIntent.getBroadcast(context, 0, intent, FLAGS)
    }

    private fun intentOf(action: WidgetAction.SendIntent): Intent {
        val intent = Intent(action.action).putExtras(action.extras)
        action.data?.let { intent.data = it.toUri() }
        action.packageName?.let { packageName ->
            intent.setPackage(packageName)
            action.className?.let { intent.setClassName(packageName, it) }
        }
        return intent
    }

    enum class HaRoute { NOT_CONFIGURED, DIRECT, CONFIRM }

    internal companion object {
        private const val FLAGS = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT

        /** Whether a cover or scene is secure is checked by the worker. */
        fun homeAssistantRoute(action: WidgetAction.CallHomeAssistant, taps: TapContext): HaRoute = when {
            !taps.homeAssistantReady -> HaRoute.NOT_CONFIGURED
            action.isAllowedBy(taps.permissions) -> HaRoute.DIRECT
            else -> HaRoute.CONFIRM
        }

        /** Taps act as this app and must not reach its own activities. */
        fun refusal(resolvedPackage: String?, ownPackage: String, missing: Hint): Hint? = when (resolvedPackage) {
            null -> missing
            ownPackage -> Hint.APP_INTERNAL
            else -> null
        }
    }
}

internal fun Intent.putExtras(extras: Map<String, Serializable?>): Intent = apply {
    extras.forEach { (key, value) -> putExtra(key, value) }
}

enum class Hint(@param:StringRes val message: Int) {
    INVALID_ACTION(R.string.hint_invalid_action),
    APP_NOT_INSTALLED(R.string.hint_app_not_installed),
    NO_DEFAULT_APP(R.string.hint_no_default_app),
    NO_APP_FOR_LINK(R.string.hint_no_app_for_link),
    NO_APP_FOR_INTENT(R.string.hint_no_app_for_intent),
    HOME_ASSISTANT_MISSING(R.string.hint_home_assistant_missing),
    APP_INTERNAL(R.string.hint_app_internal),
}
