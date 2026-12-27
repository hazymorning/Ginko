package io.github.hazymorning.ginko.sources

import android.content.Context
import io.github.hazymorning.ginko.data.sha256
import io.github.hazymorning.ginko.render.RenderPermissions
import io.github.hazymorning.ginko.settings.SettingsStore
import io.github.hazymorning.ginko.template.TemplateFeatures
import io.github.hazymorning.ginko.template.WidgetValue
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

class WidgetData(
    val location: JsonElement = JsonNull,
    val weather: JsonElement = JsonNull,
    val events: JsonElement = JsonNull,
    val texts: Map<WidgetValue, String> = emptyMap(),
) {
    val version: String by lazy {
        sha256("$location;$weather;$events;" + texts.entries.joinToString("") { (value, text) -> "$value=$text;" })
    }

    companion object {
        val NONE = WidgetData()
    }
}

class WidgetDataSource(
    private val context: Context,
    private val settings: SettingsStore,
    private val weather: WeatherRepository,
    private val calendar: CalendarEvents,
) {
    private val texts = ValueTexts(context)

    suspend fun forTemplate(
        features: TemplateFeatures,
        permissions: RenderPermissions,
        userAsked: Boolean = false,
    ): WidgetData {
        if (!features.usesLocation && !features.usesCalendar && features.values.isEmpty()) return WidgetData.NONE
        val now = ZonedDateTime.now()
        val place = if (features.usesLocation && permissions.location) settings.current().place else null
        val weather = json(place?.let { weather.forecast(it, retryNow = userAsked) }, now)
        val events = (if (features.usesCalendar && permissions.calendar) calendar.upcoming(now) else null) ?: JsonNull
        return WidgetData(
            location =
                place?.let {
                    buildJsonObject {
                        put("name", it.name)
                        put("latitude", it.latitude)
                        put("longitude", it.longitude)
                    }
                } ?: JsonNull,
            weather = weather,
            events = events,
            texts = texts.of(features.values, weather, events, now),
        )
    }

    /** What all values show, as far as that is known without a download. */
    suspend fun knownTexts(permissions: RenderPermissions, now: ZonedDateTime): Map<WidgetValue, String> {
        val place = if (permissions.location) settings.current().place else null
        val events = (if (permissions.calendar) calendar.upcoming(now) else null) ?: JsonNull
        return texts.of(WidgetValue.entries.toSet(), json(place?.let { weather.known(it) }, now), events, now)
    }

    private fun json(forecast: Forecast?, now: ZonedDateTime): JsonElement = forecast?.let {
        OpenMeteo.widgetJson(it, now.toInstant()) { condition, isDay -> condition.label(context, isDay) }
    } ?: JsonNull
}

internal fun isoTime(time: ZonedDateTime): String =
    DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(time.truncatedTo(ChronoUnit.SECONDS))

internal fun cssColor(argb: Int): String = "#%06x".format(argb and 0xFFFFFF)
