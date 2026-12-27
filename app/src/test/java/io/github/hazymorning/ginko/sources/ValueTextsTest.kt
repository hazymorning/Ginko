package io.github.hazymorning.ginko.sources

import android.app.AlarmManager
import android.app.Application
import android.app.PendingIntent
import android.content.Intent
import android.os.BatteryManager
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.hazymorning.ginko.template.TemplateFeatures
import io.github.hazymorning.ginko.template.WidgetValue
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "de-rDE")
class ValueTextsTest {
    private val application = ApplicationProvider.getApplicationContext<Application>()
    private val texts = ValueTexts(application)
    private val now = ZonedDateTime.of(2026, 12, 27, 14, 5, 0, 0, ZoneId.of("Europe/Berlin"))

    @Before
    fun use24Hours() {
        Settings.System.putString(application.contentResolver, Settings.System.TIME_12_24, "24")
    }

    private fun text(value: WidgetValue, weather: JsonElement = JsonNull, events: JsonElement = JsonNull): String? =
        texts.of(setOf(value), weather, events, now)[value]

    private fun events(vararg events: Pair<String, String>): JsonElement = Json.parseToJsonElement(
        events.joinToString(",", "[", "]") { (title, start) ->
            """{ "title": "$title", "start": "$start", "allDay": ${'T' !in start} }"""
        },
    )

    @Test
    fun `date and time follow the language and the clock setting`() {
        assertThat(text(WidgetValue.TIME)).isEqualTo("14:05")
        assertThat(text(WidgetValue.DATE)).isEqualTo("So, 27. Dezember")
        Settings.System.putString(application.contentResolver, Settings.System.TIME_12_24, "12")
        assertThat(text(WidgetValue.TIME)).isEqualTo("2:05 PM")
    }

    @Test
    @Config(qualifiers = "en-rUS")
    fun `date in English`() {
        assertThat(text(WidgetValue.DATE)).isEqualTo("Sun, December 27")
    }

    @Test
    fun `battery and alarm come from the device`() {
        val battery = shadowOf(application.getSystemService(BatteryManager::class.java))
        battery.setIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY, 23)
        assertThat(text(WidgetValue.BATTERY)).isEqualTo("23\u00A0%")

        assertThat(text(WidgetValue.ALARM)).isNull()
        val open = PendingIntent.getActivity(application, 0, Intent("alarm"), PendingIntent.FLAG_IMMUTABLE)
        val alarms = application.getSystemService(AlarmManager::class.java)
        val tomorrow = now.plusDays(1).withHour(7).withMinute(0)
        alarms.setAlarmClock(AlarmManager.AlarmClockInfo(tomorrow.toInstant().toEpochMilli(), null), open)
        assertThat(text(WidgetValue.ALARM)).isEqualTo("Mo, 07:00")
    }

    @Test
    fun `weather is that of now`() {
        val weather = Json.parseToJsonElement("""{ "current": { "temperature": -0.4, "label": "Bedeckt" } }""")
        assertThat(text(WidgetValue.WEATHER, weather)).isEqualTo("0°, Bedeckt")
        assertThat(text(WidgetValue.WEATHER_TEMPERATURE, weather)).isEqualTo("0°")
        assertThat(text(WidgetValue.WEATHER_CONDITION, weather)).isEqualTo("Bedeckt")
        assertThat(text(WidgetValue.WEATHER)).isNull()
    }

    @Test
    fun `the next event is the next to start`() {
        val birthday = "Geburtstag" to "2026-12-27"
        val started = "Mittagessen" to "2026-12-27T13:30:00+01:00"
        val coffee = "Kaffee mit Sam" to "2026-12-27T15:00:00+01:00"
        val flight = "Abflug" to "2026-12-28T08:30:00Z"
        assertThat(text(WidgetValue.EVENT, events = events(birthday, started, coffee, flight)))
            .isEqualTo("Kaffee mit Sam, 15:00")
        assertThat(text(WidgetValue.EVENT, events = events(birthday, started, flight))).isEqualTo("Abflug, Mo, 09:30")
        assertThat(text(WidgetValue.EVENT, events = events(birthday, started))).isEqualTo("Mittagessen, 13:30")
        assertThat(text(WidgetValue.EVENT, events = events(birthday))).isEqualTo("Geburtstag, heute")
        assertThat(text(WidgetValue.EVENT_TIME, events = events("Urlaub" to "2026-12-29"))).isEqualTo("Dienstag")
        assertThat(text(WidgetValue.EVENT_TITLE, events = events(coffee))).isEqualTo("Kaffee mit Sam")
        assertThat(text(WidgetValue.EVENT, events = events())).isNull()
        assertThat(text(WidgetValue.EVENT)).isNull()
    }

    @Test
    fun `samples have texts, too`() {
        val features = TemplateFeatures.of("""<b data-widget-value="weather"></b><b data-widget-value="event"></b>""")
        val filled = SampleData(application).fillIn(features, WidgetData(), now)
        assertThat(filled.sample).isTrue()
        assertThat(filled.data.texts.getValue(WidgetValue.WEATHER)).contains("°, ")
        assertThat(filled.data.texts.getValue(WidgetValue.EVENT)).endsWith(", 14:30")
        assertThat(filled.data.version).isNotEqualTo(WidgetData(filled.data.location, filled.data.weather).version)
    }
}
