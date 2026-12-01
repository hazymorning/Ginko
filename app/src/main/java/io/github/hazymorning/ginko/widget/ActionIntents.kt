package io.github.hazymorning.ginko.widget

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.net.toUri
import io.github.hazymorning.ginko.template.HaActionPolicy
import io.github.hazymorning.ginko.template.TemplatePermissions
import io.github.hazymorning.ginko.ui.MainActivity

/** What the taps of one widget may do. */
data class TapContext(
    /** The template the widget shows; permissions are stored with it. */
    val templateId: String,
    /** False without a configured Home Assistant: `ha:` taps explain that instead. */
    val homeAssistantReady: Boolean,
    /** What the user allowed the template, see [TemplatePermissions]. */
    val permissions: Set<String>,
)

/**
 * Turns tap actions into PendingIntents. `app:` (a package or a default app), `url:` and `intent`
 * are resolved now and become activity PendingIntents directly on the tap area (`url:` and `intent`
 * never for this app's own activities, see [refusal]); the app's own `ginko://` links
 * ([AppLink]) become explicit intents for its screens; `refresh`, allowed
 * `ha:` actions and anything that cannot be resolved go to [ActionReceiver]; other `ha:` actions
 * ask first ([HaActionActivity], see [homeAssistantRoute]). Every PendingIntent is immutable and
 * unique per widget and slot through [Intent.setIdentifier].
 */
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

    /** Opens one of the app's own screens (editor, configuration). */
    fun forAppScreen(widgetId: Int, purpose: String, intent: Intent): PendingIntent =
        activity("widget/$widgetId/$purpose", intent)

    /** The activity [intent] resolves to, unless [refusal] says no; then a hint with [detail]. */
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

    /** The app's own screen for [link]: an explicit intent, since no component declares the scheme. */
    private fun appLinkIntent(link: AppLink): Intent = when (link) {
        // MainActivity reads the link: the settings, or the settings with the place dialog.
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

                // JSON has no integer width: values that fit become Int extras, larger ones Long.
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

    /** Where a `ha:` tap goes. */
    enum class HaRoute { NOT_CONFIGURED, DIRECT, CONFIRM }

    internal companion object {
        private const val FLAGS = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT

        /**
         * A tap runs [action] directly only if the template is allowed this call, a stepper's with any
         * value ([HaActionPolicy]); everything else asks first. Whether a cover is secure needs its device
         * class, which the worker checks right before the call.
         */
        fun homeAssistantRoute(action: WidgetAction.CallHomeAssistant, taps: TapContext): HaRoute = when {
            !taps.homeAssistantReady -> HaRoute.NOT_CONFIGURED
            action.approvalKey?.let(taps.permissions::contains) == true -> HaRoute.DIRECT
            else -> HaRoute.CONFIRM
        }

        /**
         * Why a `url:` or `intent` tap may not start the activity of [resolvedPackage], or null if
         * it may: [missing] when no activity takes the intent, [Hint.APP_INTERNAL] for one of this
         * app's own activities. A tap's PendingIntent acts as this app, so it could otherwise start
         * activities that are not exported (the confirmation of a Home Assistant action, say) with
         * extras of the template's choosing. The app's screens are reached through [AppLink]s.
         */
        fun refusal(resolvedPackage: String?, ownPackage: String, missing: Hint): Hint? = when (resolvedPackage) {
            null -> missing
            ownPackage -> Hint.APP_INTERNAL
            else -> null
        }
    }
}

/** Why a tap cannot do what the template asked; shown as a short message instead of doing nothing. */
enum class Hint {
    INVALID_ACTION,
    APP_NOT_INSTALLED,

    /** No app fills the role of `app:@<role>`; the detail is the role's key. */
    NO_DEFAULT_APP,
    NO_APP_FOR_LINK,
    NO_APP_FOR_INTENT,
    HOME_ASSISTANT_MISSING,

    /** The link or intent leads to one of this app's own activities; see [ActionIntents.refusal]. */
    APP_INTERNAL,
}
