package io.github.hazymorning.ginko.sources

import android.app.AlarmManager
import android.content.Context
import android.icu.text.DateFormat
import android.icu.text.MeasureFormat
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import android.icu.util.TimeZone
import android.text.format.Formatter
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
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

/** What `data-widget-value` elements show, in the language and the formats of the device. */
class ValueTexts(private val context: Context) {
    private val locale: Locale get() = context.resources.configuration.locales[0]

    fun of(values: Set<WidgetValue>, data: WidgetData, now: ZonedDateTime): Map<WidgetValue, String> = buildMap {
        for (value in values) of(value, data, now)?.let { put(value, it) }
    }

    private fun of(value: WidgetValue, data: WidgetData, now: ZonedDateTime): String? = when (value) {
        WidgetValue.TIME -> time(now)
        WidgetValue.DATE -> format(DATE, now)
        WidgetValue.BATTERY -> Battery.read(context).level?.let(::percent)
        WidgetValue.BATTERY_CHARGING -> charging(Battery.read(context))
        WidgetValue.ALARM -> alarm(now)
        WidgetValue.WEATHER -> pair(temperature(data.weather), condition(data.weather))
        WidgetValue.WEATHER_TEMPERATURE -> temperature(data.weather)
        WidgetValue.WEATHER_CONDITION -> condition(data.weather)
        WidgetValue.EVENT -> next(data.events, now)?.let { pair(title(it), whenOf(it, now)) }
        WidgetValue.EVENT_TITLE -> next(data.events, now)?.let(::title)
        WidgetValue.EVENT_TIME -> next(data.events, now)?.let { whenOf(it, now) }
        WidgetValue.BLUETOOTH -> devices(data.bluetooth).map(::device).ifEmpty { null }?.joinToString(DEVICE_SEPARATOR)
        WidgetValue.BLUETOOTH_NAME -> devices(data.bluetooth).firstOrNull()?.text("name")
        WidgetValue.BLUETOOTH_BATTERY -> devices(data.bluetooth).firstOrNull()?.let(::level)
        WidgetValue.STORAGE -> storage(data.storage)
        WidgetValue.NETWORK -> network(data.network)
        WidgetValue.SOUND -> sound(data.sound)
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

    private fun percent(value: Int): String = NumberFormat.getPercentInstance(locale).format(value / 100.0)

    /** Null while nothing charges. */
    fun charging(battery: Battery): String? = when {
        !battery.charging -> null
        battery.level == 100 || battery.minutesToFull == 0 -> context.getString(R.string.charging_full)
        battery.minutesToFull == null -> context.getString(R.string.charging_now)
        else -> context.getString(R.string.charging_full_in, duration(battery.minutesToFull))
    }

    private fun duration(minutes: Int): String {
        val hours = Measure(minutes / MINUTES_PER_HOUR, MeasureUnit.HOUR).takeIf { it.number != 0 }
        val rest = Measure(minutes % MINUTES_PER_HOUR, MeasureUnit.MINUTE).takeIf { hours == null || it.number != 0 }
        return MeasureFormat
            .getInstance(locale, MeasureFormat.FormatWidth.SHORT)
            .formatMeasures(*listOfNotNull(hours, rest).toTypedArray())
    }

    private fun alarm(now: ZonedDateTime): String? = context
        .getSystemService(AlarmManager::class.java)
        .nextAlarmClock
        ?.let { time(Instant.ofEpochMilli(it.triggerTime).atZone(now.zone), now) }

    private fun current(weather: JsonElement): JsonObject? = (weather as? JsonObject)?.get("current") as? JsonObject

    private fun temperature(weather: JsonElement): String? =
        current(weather)?.primitive("temperature")?.doubleOrNull?.let { "${it.roundToInt()}°" }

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

    private fun devices(bluetooth: JsonElement): List<JsonObject> =
        (bluetooth as? JsonArray).orEmpty().filterIsInstance<JsonObject>()

    private fun device(device: JsonObject): String =
        listOfNotNull(device.text("name"), level(device)).joinToString(",$NO_BREAK_SPACE")

    private fun level(device: JsonObject): String? = device.primitive("battery")?.intOrNull?.let(::percent)

    private fun storage(storage: JsonElement): String? = (storage as? JsonObject)?.primitive("free")?.longOrNull?.let {
        context.getString(R.string.storage_free, Formatter.formatShortFileSize(context, it))
    }

    private fun network(network: JsonElement): String? = (network as? JsonObject)?.let {
        context.getString(
            when {
                it.primitive("online")?.booleanOrNull != true -> R.string.network_offline
                it.text("type") == "wifi" -> R.string.network_wifi
                it.text("type") == "mobile" -> R.string.network_mobile
                it.text("type") == "ethernet" -> R.string.network_ethernet
                else -> R.string.network_other
            },
        )
    }

    private fun sound(sound: JsonElement): String? = (sound as? JsonObject)?.let {
        context.getString(
            when {
                it.primitive("doNotDisturb")?.booleanOrNull == true -> R.string.sound_do_not_disturb
                it.text("mode") == "silent" -> R.string.sound_silent
                it.text("mode") == "vibrate" -> R.string.sound_vibrate
                else -> R.string.sound_on
            },
        )
    }

    private val JsonObject.allDay: Boolean get() = primitive("allDay")?.booleanOrNull == true

    private fun JsonObject.text(name: String): String? = primitive(name)?.contentOrNull

    private fun JsonObject.primitive(name: String): JsonPrimitive? = get(name) as? JsonPrimitive

    private companion object {
        const val DATE = "EEEdMMMM"
        const val WEEKDAY = "EEE"
        const val LONG_WEEKDAY = "EEEE"
        const val MINUTES_PER_HOUR = 60

        /** With [DEVICE_SEPARATOR], lines break between devices, not between a name and its level. */
        const val NO_BREAK_SPACE = "\u00A0"
        const val DEVICE_SEPARATOR = "$NO_BREAK_SPACE· "

        /** In front of AM and PM, where it would keep a narrow widget from breaking the line. */
        const val NARROW_NO_BREAK_SPACE = "\u202F"
    }
}
