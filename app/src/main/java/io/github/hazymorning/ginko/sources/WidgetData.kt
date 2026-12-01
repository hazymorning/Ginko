package io.github.hazymorning.ginko.sources

import android.content.Context
import io.github.hazymorning.ginko.render.RenderPermissions
import io.github.hazymorning.ginko.settings.SettingsStore
import io.github.hazymorning.ginko.template.TemplateFeatures
import java.security.MessageDigest
import java.time.ZonedDateTime
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** `widget.location`, `widget.weather` and `widget.events` of one render; JSON null where absent. */
class WidgetData(
    val location: JsonElement = JsonNull,
    val weather: JsonElement = JsonNull,
    val events: JsonElement = JsonNull,
) {
    /** Changes with the data, so widgets render again when it does. */
    val version: String by lazy {
        val digest = MessageDigest.getInstance("SHA-256")
        listOf(location, weather, events).forEach { digest.update("$it;".toByteArray()) }
        digest.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        val NONE = WidgetData()
    }
}

/** Gathers the data a template uses and may see, before it renders. */
class WidgetDataSource(
    private val context: Context,
    private val settings: SettingsStore,
    private val weather: WeatherRepository,
    private val calendar: CalendarEvents,
) {
    /** With [userAsked] (a forced update such as a refresh tap) a failed weather download is retried at once. */
    suspend fun forTemplate(
        features: TemplateFeatures,
        permissions: RenderPermissions,
        userAsked: Boolean = false,
    ): WidgetData {
        if (!features.usesLocation && !features.usesCalendar) return WidgetData.NONE
        val now = ZonedDateTime.now()
        val place = if (features.usesLocation && permissions.location) settings.current().place else null
        val forecast = place?.let { weather.forecast(it, retryNow = userAsked) }
        return WidgetData(
            location =
                place?.let {
                    buildJsonObject {
                        put("name", it.name)
                        put("latitude", it.latitude)
                        put("longitude", it.longitude)
                    }
                } ?: JsonNull,
            weather =
                forecast?.let {
                    OpenMeteo.widgetJson(it, now.toInstant()) { condition, isDay ->
                        context.getString(if (isDay) condition.dayLabel else condition.nightLabel)
                    }
                } ?: JsonNull,
            events = (if (features.usesCalendar && permissions.calendar) calendar.upcoming(now) else null) ?: JsonNull,
        )
    }
}
