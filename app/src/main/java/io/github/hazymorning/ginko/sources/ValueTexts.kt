package io.github.hazymorning.ginko.sources

import android.app.AlarmManager
import android.content.Context
import android.icu.text.DateFormat
import android.icu.util.TimeZone
import android.os.BatteryManager
import io.github.hazymorning.ginko.R
import io.github.hazymorning.ginko.template.WidgetValue
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZonedDateTime
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull

/** What `data-widget-value` elements show, in the language and the formats of the device. */
class ValueTexts(private val context: Context) {
    private val locale: Locale get() = context.resources.configuration.locales[0]

    fun of(
        values: Set<WidgetValue>,
        weather: JsonElement,
        events: JsonElement,
        now: ZonedDateTime,
    ): Map<WidgetValue, String> = buildMap {
        for (value in values) of(value, weather, events, now)?.let { put(value, it) }
    }

    private fun of(value: WidgetValue, weather: JsonElement, events: JsonElement, now: ZonedDateTime): String? =
        when (value) {
            WidgetValue.TIME -> time(now)
            WidgetValue.DATE -> format(DATE, now)
            WidgetValue.BATTERY -> battery()
            WidgetValue.ALARM -> alarm(now)
            WidgetValue.WEATHER -> pair(temperature(weather), condition(weather))
            WidgetValue.WEATHER_TEMPERATURE -> temperature(weather)
            WidgetValue.WEATHER_CONDITION -> condition(weather)
            WidgetValue.EVENT -> next(events, now)?.let { pair(title(it), whenOf(it, now)) }
            WidgetValue.EVENT_TITLE -> next(events, now)?.let(::title)
            WidgetValue.EVENT_TIME -> next(events, now)?.let { whenOf(it, now) }
        }

    private fun pair(first: String?, second: String?): String? =
        if (first == null || second == null) null else context.getString(R.string.value_pair, first, second)

    fun time(at: ZonedDateTime): String = format(timeForm(), at)

    private fun timeForm(): String = if (android.text.format.DateFormat.is24HourFormat(context)) "Hm" else "hm"

    /** Alone on the day of [now], else with the weekday. */
    private fun time(at: ZonedDateTime, now: ZonedDateTime): String =
        if (at.toLocalDate() == now.toLocalDate()) time(at) else format(WEEKDAY + timeForm(), at)

    private fun format(form: String, at: ZonedDateTime): String = DateFormat
        .getInstanceForSkeleton(form, locale)
        .apply { timeZone = TimeZone.getTimeZone(at.zone.id) }
        .format(Date.from(at.toInstant()))
        .replace(".,", ",")
        .replace(NARROW_NO_BREAK_SPACE, " ")

    private fun battery(): String? {
        val battery = context.getSystemService(BatteryManager::class.java)
        val level = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).takeIf { it in 0..100 }
        return level?.let { NumberFormat.getPercentInstance(locale).format(it / 100.0) }
    }

    private fun alarm(now: ZonedDateTime): String? = context
        .getSystemService(AlarmManager::class.java)
        .nextAlarmClock
        ?.let { time(Instant.ofEpochMilli(it.triggerTime).atZone(now.zone), now) }

    private fun current(weather: JsonElement): JsonObject? = (weather as? JsonObject)?.get("current") as? JsonObject

    private fun temperature(weather: JsonElement): String? =
        (current(weather)?.get("temperature") as? JsonPrimitive)?.doubleOrNull?.let { "${it.roundToInt()}°" }

    private fun condition(weather: JsonElement): String? = current(weather)?.text("label")

    /** The next one to start with a time, else one that has started, else one that lasts all day. */
    private fun next(events: JsonElement, now: ZonedDateTime): JsonObject? {
        val (allDay, timed) = (events as? JsonArray).orEmpty().filterIsInstance<JsonObject>().partition { it.allDay }
        val ahead = timed.filter { start(it)?.toInstant()?.isAfter(now.toInstant()) == true }
        return (ahead.ifEmpty { timed }.ifEmpty { allDay }).firstOrNull()
    }

    private fun title(event: JsonObject): String? = event.text("title")

    private fun whenOf(event: JsonObject, now: ZonedDateTime): String? {
        if (!event.allDay) return start(event)?.atZoneSameInstant(now.zone)?.let { time(it, now) }
        val day = event.text("start")?.let(LocalDate::parse) ?: return null
        return if (day.isAfter(now.toLocalDate())) {
            format(LONG_WEEKDAY, day.atStartOfDay(now.zone))
        } else {
            context.getString(R.string.value_today)
        }
    }

    private fun start(event: JsonObject): OffsetDateTime? = event.text("start")?.let(OffsetDateTime::parse)

    private val JsonObject.allDay: Boolean get() = (get("allDay") as? JsonPrimitive)?.booleanOrNull == true

    private fun JsonObject.text(name: String): String? =
        (get(name) as? JsonPrimitive)?.takeIf { it != JsonNull }?.contentOrNull

    private companion object {
        const val DATE = "EEEdMMMM"
        const val WEEKDAY = "EEE"
        const val LONG_WEEKDAY = "EEEE"

        /** In front of AM and PM, where it would keep a narrow widget from breaking the line. */
        const val NARROW_NO_BREAK_SPACE = "\u202F"
    }
}
