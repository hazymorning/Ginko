package io.github.hazymorning.ginko.ui.editor

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.provider.AlarmClock
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.hazymorning.ginko.widget.ActionProblem
import io.github.hazymorning.ginko.widget.AppRole
import io.github.hazymorning.ginko.widget.ParsedAction
import io.github.hazymorning.ginko.widget.WidgetAction
import kotlinx.serialization.json.JsonObject
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

@RunWith(AndroidJUnit4::class)
class ActionTextTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val actionText = ActionText(context)

    private fun effect(action: WidgetAction) = actionText.of(ParsedAction.Valid(action))

    private fun intent(action: String, data: String? = null, packageName: String? = null) =
        WidgetAction.SendIntent(action, data, packageName, null, emptyMap())

    @Before
    fun installApp() {
        val app =
            ApplicationInfo().apply {
                packageName = "com.example.maps"
                nonLocalizedLabel = "Example Maps"
            }
        shadowOf(context.packageManager).installPackage(
            PackageInfo().apply {
                packageName = app.packageName
                applicationInfo = app
            },
        )
    }

    @Test
    fun `apps are called by their names`() {
        assertThat(effect(WidgetAction.OpenApp("com.example.maps"))).isEqualTo("Opens Example Maps")
        assertThat(effect(WidgetAction.OpenApp("com.example.gone"))).isEqualTo("Opens com.example.gone (not installed)")
        assertThat(effect(WidgetAction.OpenDefaultApp(AppRole.PHONE))).isEqualTo("Opens Phone")
        assertThat(effect(intent(Intent.ACTION_MAIN, packageName = "com.example.maps"))).isEqualTo("Opens Example Maps")
    }

    @Test
    fun `links say where they lead`() {
        val links =
            mapOf(
                "https://www.example.com/a/" to "Opens example.com/a",
                "tel:+49%20170" to "Opens Phone with +49 170",
                "smsto:+49170?body=Hi" to "Message to +49170",
                "mailto:name@example.com" to "Email to name@example.com",
                "geo:0,0?q=Berlin" to "Opens Maps",
                "content://com.android.calendar/time/1" to "Opens Calendar",
                "ginko://settings" to "Opens the settings of this app",
                "ginko://settings/location" to "Opens the weather location in this app",
                "ginko://settings/values" to "Opens the values from other apps in this app",
                "ginko://permission/calendar" to "Asks for access to your calendar",
                "ginko://permission/bluetooth" to "Asks for access to your Bluetooth devices",
                "unknown:thing" to "Opens unknown:thing",
            )
        for ((uri, text) in links) assertThat(effect(WidgetAction.OpenUri(uri))).isEqualTo(text)
    }

    @Test
    fun `intents that open a part of the system read like it`() {
        assertThat(effect(intent(AlarmClock.ACTION_SHOW_ALARMS))).isEqualTo("Opens Clock")
        assertThat(effect(intent(AlarmClock.ACTION_SET_TIMER))).isEqualTo("Sets a timer")
        assertThat(effect(intent(Intent.ACTION_POWER_USAGE_SUMMARY))).isEqualTo("Opens Battery settings")
        assertThat(effect(intent("android.settings.WIFI_SETTINGS"))).isEqualTo("Opens Settings")
        assertThat(effect(intent(Intent.ACTION_VIEW, data = "https://example.com"))).isEqualTo("Opens example.com")
    }

    @Test
    fun `other intents name the app that answers, else the intent`() {
        assertThat(effect(intent("com.example.SHOW"))).isEqualTo("Sends the intent com.example.SHOW")
        val component = ComponentName("com.example.maps", "com.example.maps.Main")
        val packages = shadowOf(context.packageManager)
        packages.addActivityIfNotPresent(component)
        packages.addIntentFilterForActivity(
            component,
            IntentFilter("com.example.SHOW").apply { addCategory(Intent.CATEGORY_DEFAULT) },
        )
        assertThat(effect(intent("com.example.SHOW"))).isEqualTo("Opens Example Maps")
    }

    @Test
    fun `refreshing, Home Assistant and mistakes`() {
        assertThat(effect(WidgetAction.Refresh)).isEqualTo("Refreshes the widget")
        assertThat(effect(WidgetAction.CallHomeAssistant("light", "toggle", "light.a", JsonObject(emptyMap()))))
            .isEqualTo("Home Assistant: light.toggle for light.a")
        assertThat(actionText.of(ParsedAction.Invalid("app:", ActionProblem.MissingTarget))).isEqualTo("Invalid: app:")
    }
}
