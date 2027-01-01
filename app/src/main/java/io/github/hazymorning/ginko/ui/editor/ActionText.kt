package io.github.hazymorning.ginko.ui.editor

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.AlarmClock
import android.provider.MediaStore
import androidx.annotation.StringRes
import androidx.core.net.toUri
import io.github.hazymorning.ginko.R
import io.github.hazymorning.ginko.widget.AppLink
import io.github.hazymorning.ginko.widget.ParsedAction
import io.github.hazymorning.ginko.widget.WidgetAction
import io.github.hazymorning.ginko.widget.toIntent

/** What a tap does, in words that take no knowledge of links and intents. */
class ActionText(private val context: Context) {
    private val packages = context.packageManager

    fun of(action: ParsedAction): String = when (action) {
        is ParsedAction.Invalid -> text(R.string.hotspot_invalid, action.raw)
        is ParsedAction.Valid -> of(action.action)
    }

    private fun of(action: WidgetAction): String = when (action) {
        is WidgetAction.OpenApp -> app(action.packageName)

        is WidgetAction.OpenDefaultApp -> opens(action.role.label)

        is WidgetAction.OpenUri -> link(action.uri)

        is WidgetAction.SendIntent -> intent(action)

        WidgetAction.Refresh -> text(R.string.hotspot_refresh)

        is WidgetAction.CallHomeAssistant -> {
            val service = "${action.domain}.${action.service}"
            action.entityId?.let { text(R.string.hotspot_home_assistant_entity, service, it) }
                ?: text(R.string.hotspot_home_assistant, service)
        }
    }

    private fun link(uri: String): String {
        val target = uri.substringAfter(':').trimStart('/')
        val address = Uri.decode(target.substringBefore('?'))
        return when (uri.substringBefore(':').lowercase()) {
            AppLink.SCHEME -> appScreen(uri)
            "tel" -> text(R.string.hotspot_call, address)
            "sms", "smsto", "mms", "mmsto" -> text(R.string.hotspot_message, address)
            "mailto" -> text(R.string.hotspot_email, address)
            "geo" -> opens(R.string.app_maps)
            "http", "https" -> text(R.string.hotspot_opens, address.removePrefix("www.").trimEnd('/'))
            else -> if (target.startsWith(CALENDAR_PROVIDER)) opens(R.string.app_calendar) else other(uri)
        }
    }

    private fun other(uri: String): String =
        text(R.string.hotspot_opens, appFor(Intent(Intent.ACTION_VIEW, uri.toUri())) ?: uri)

    private fun appScreen(uri: String): String = when (AppLink.of(uri)) {
        AppLink.SETTINGS -> text(R.string.hotspot_own_settings)
        AppLink.PLACE -> text(R.string.hotspot_own_location)
        AppLink.VALUES -> text(R.string.hotspot_own_values)
        AppLink.CALENDAR_ACCESS -> text(R.string.hotspot_own_calendar)
        AppLink.BLUETOOTH_ACCESS -> text(R.string.hotspot_own_bluetooth)
        null -> text(R.string.hotspot_invalid, uri)
    }

    private fun intent(action: WidgetAction.SendIntent): String {
        val opened = OPENED_BY_INTENT[action.action]
        val effect = EFFECT_OF_INTENT[action.action]
        return when {
            action.packageName != null -> app(action.packageName)

            opened != null -> opens(opened)

            effect != null -> text(effect)

            action.action.startsWith(SYSTEM_SETTINGS) -> opens(R.string.app_settings)

            action.data != null && action.action in LINK_INTENTS -> link(action.data)

            else ->
                appFor(action.toIntent())?.let { text(R.string.hotspot_opens, it) }
                    ?: text(R.string.hotspot_intent, action.action)
        }
    }

    private fun app(packageName: String): String =
        nameOf(packageName)?.let { text(R.string.hotspot_opens, it) } ?: text(R.string.hotspot_app_missing, packageName)

    private fun appFor(intent: Intent): String? =
        intent.resolveActivity(packages)?.packageName?.takeIf { it != APP_CHOOSER }?.let(::nameOf)

    private fun nameOf(packageName: String): String? = try {
        packages.getApplicationInfo(packageName, 0).loadLabel(packages).toString()
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }

    private fun opens(@StringRes app: Int) = text(R.string.hotspot_opens, text(app))

    private fun text(@StringRes id: Int, vararg values: Any): String = context.getString(id, *values)

    private companion object {
        const val APP_CHOOSER = "android"
        const val CALENDAR_PROVIDER = "com.android.calendar"
        const val SYSTEM_SETTINGS = "android.settings."

        val LINK_INTENTS = setOf(Intent.ACTION_VIEW, Intent.ACTION_DIAL, Intent.ACTION_SENDTO)

        val OPENED_BY_INTENT =
            mapOf(
                AlarmClock.ACTION_SHOW_ALARMS to R.string.app_clock,
                AlarmClock.ACTION_SHOW_TIMERS to R.string.app_clock,
                Intent.ACTION_POWER_USAGE_SUMMARY to R.string.app_battery_settings,
                MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA to R.string.app_role_camera,
                MediaStore.INTENT_ACTION_VIDEO_CAMERA to R.string.app_role_camera,
            )

        val EFFECT_OF_INTENT =
            mapOf(
                AlarmClock.ACTION_SET_ALARM to R.string.hotspot_set_alarm,
                AlarmClock.ACTION_SET_TIMER to R.string.hotspot_set_timer,
            )
    }
}
