package io.github.hazymorning.ginko.widget

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.net.toUri
import io.github.hazymorning.ginko.ui.MainActivity

data class TapContext(val templateId: String, val homeAssistantReady: Boolean, val permissions: Set<String>)

class ActionIntents(private val context: Context, private val defaultApps: DefaultApps) {
    fun forHotspot(widgetId: Int, slot: Int, action: ParsedAction, taps: TapContext): PendingIntent {
        val identifier = "widget/$widgetId/slot/$slot"
        val valid =
            when (action) {
                is ParsedAction.Invalid -> {
                    return broadcast(
                        identifier,
                        ActionReceiver.hint(context, widgetId, Hint.INVALID_ACTION, action.raw),
                    )
                }

                is ParsedAction.Valid -> action.action
            }
        return when (valid) {
            is WidgetAction.OpenApp -> {
                context.packageManager.getLaunchIntentForPackage(valid.packageName)?.let { activity(identifier, it) }
                    ?: broadcast(
                        identifier,
                        ActionReceiver.hint(context, widgetId, Hint.APP_NOT_INSTALLED, valid.packageName),
                    )
            }

            is WidgetAction.OpenDefaultApp -> {
                defaultApps
                    .packageFor(valid.role)
                    ?.let(context.packageManager::getLaunchIntentForPackage)
                    ?.let { activity(identifier, it) }
                    ?: broadcast(
                        identifier,
                        ActionReceiver.hint(context, widgetId, Hint.NO_DEFAULT_APP, valid.role.key),
                    )
            }

            is WidgetAction.OpenUri -> {
                if (AppLink.isAppLink(valid.uri)) {
                    AppLink.of(valid.uri)?.let { activity(identifier, appLinkIntent(it)) }
                        ?: broadcast(
                            identifier,
                            ActionReceiver.hint(context, widgetId, Hint.NO_APP_FOR_LINK, valid.uri),
                        )
                } else {
                    otherAppsActivity(
                        identifier,
                        widgetId,
                        Intent(Intent.ACTION_VIEW, valid.uri.toUri()),
                        Hint.NO_APP_FOR_LINK,
                        valid.uri,
                    )
                }
            }

            is WidgetAction.SendIntent -> otherAppsActivity(
                identifier,
                widgetId,
                intentOf(valid),
                Hint.NO_APP_FOR_INTENT,
                valid.action,
            )

            WidgetAction.Refresh -> broadcast(identifier, ActionReceiver.refresh(context, widgetId))

            is WidgetAction.CallHomeAssistant -> when (homeAssistantRoute(valid, taps)) {
                HaRoute.NOT_CONFIGURED -> broadcast(
                    identifier,
                    ActionReceiver.hint(context, widgetId, Hint.HOME_ASSISTANT_MISSING, null),
                )

                HaRoute.DIRECT -> broadcast(identifier, ActionReceiver.homeAssistant(context, widgetId, valid))

                HaRoute.CONFIRM -> activity(
                    identifier,
                    HaActionActivity.intent(context, widgetId, taps.templateId, valid),
                )
            }
        }
    }

    fun forAppScreen(widgetId: Int, purpose: String, intent: Intent): PendingIntent =
        activity("widget/$widgetId/$purpose", intent)

    private fun otherAppsActivity(
        identifier: String,
        widgetId: Int,
        intent: Intent,
        missing: Hint,
        detail: String,
    ): PendingIntent {
        val resolved = intent.resolveActivity(context.packageManager)?.packageName
        val hint = refusal(resolved, context.packageName, missing) ?: return activity(identifier, intent)
        return broadcast(identifier, ActionReceiver.hint(context, widgetId, hint, detail))
    }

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
        val intent = Intent(action.action)
        action.data?.let { intent.data = it.toUri() }
        action.packageName?.let { intent.setPackage(it) }
        if (action.packageName != null && action.className != null) {
            intent.setClassName(action.packageName, action.className)
        }
        for ((key, extra) in action.extras) {
            when (extra) {
                is IntentExtra.Text -> intent.putExtra(key, extra.value)

                is IntentExtra.Flag -> intent.putExtra(key, extra.value)

                is IntentExtra.Decimal -> intent.putExtra(key, extra.value)

                is IntentExtra.Whole -> {
                    if (extra.value in Int.MIN_VALUE..Int.MAX_VALUE) {
                        intent.putExtra(key, extra.value.toInt())
                    } else {
                        intent.putExtra(key, extra.value)
                    }
                }
            }
        }
        return intent
    }

    enum class HaRoute { NOT_CONFIGURED, DIRECT, CONFIRM }

    internal companion object {
        private const val FLAGS = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT

        /** Whether a cover or scene is secure is checked by the worker. */
        fun homeAssistantRoute(action: WidgetAction.CallHomeAssistant, taps: TapContext): HaRoute = when {
            !taps.homeAssistantReady -> HaRoute.NOT_CONFIGURED
            action.approvalKey?.let(taps.permissions::contains) == true -> HaRoute.DIRECT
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

enum class Hint {
    INVALID_ACTION,
    APP_NOT_INSTALLED,
    NO_DEFAULT_APP,
    NO_APP_FOR_LINK,
    NO_APP_FOR_INTENT,
    HOME_ASSISTANT_MISSING,
    APP_INTERNAL,
}
