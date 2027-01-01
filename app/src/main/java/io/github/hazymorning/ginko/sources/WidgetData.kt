package io.github.hazymorning.ginko.sources

import android.content.Context
import io.github.hazymorning.ginko.data.sha256
import io.github.hazymorning.ginko.render.RenderPermissions
import io.github.hazymorning.ginko.settings.SettingsStore
import io.github.hazymorning.ginko.template.DataKind
import io.github.hazymorning.ginko.template.TemplateFeatures
import io.github.hazymorning.ginko.template.WidgetValue
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

data class WidgetData(
    val location: JsonElement = JsonNull,
    val weather: JsonElement = JsonNull,
    val events: JsonElement = JsonNull,
    val bluetooth: JsonElement = JsonNull,
    val storage: JsonElement = JsonNull,
    val network: JsonElement = JsonNull,
    val sound: JsonElement = JsonNull,
    /** What other apps have sent, by name, as far as the template shows it. */
    val values: JsonObject = JsonObject(emptyMap()),
    val texts: Map<WidgetValue, String> = emptyMap(),
) {
    val version: String by lazy { sha256(toString()) }

    companion object {
        val NONE = WidgetData()
    }
}

class WidgetDataSource(
    private val context: Context,
    private val settings: SettingsStore,
    private val weather: WeatherRepository,
    private val received: ReceivedValueStore,
) {
    private val calendar = CalendarEvents(context)
    private val bluetooth = BluetoothDevices(context)
    private val phone = PhoneState(context)
    private val texts = ValueTexts(context)

    suspend fun forTemplate(
        features: TemplateFeatures,
        permissions: RenderPermissions,
        userAsked: Boolean = false,
    ): WidgetData {
        if (features.data.isEmpty() && features.values.isEmpty()) return WidgetData.NONE
        val now = ZonedDateTime.now()
        val data = read(features.data intersect permissions.data, now) { weather.forecast(it, retryNow = userAsked) }
        return data.copy(values = values(features, permissions), texts = texts.of(features.values, data, now))
    }

    private suspend fun values(features: TemplateFeatures, permissions: RenderPermissions): JsonObject {
        val shown =
            if (DataKind.VALUES in features.data intersect permissions.data) {
                received.current().all.filterKeys(features::showsReceived)
            } else {
                emptyMap()
            }
        return JsonObject(shown.mapValues { JsonPrimitive(it.value.text) })
    }

    /** What all values show, as far as that is known without a download. */
    suspend fun knownTexts(permissions: RenderPermissions, now: ZonedDateTime): Map<WidgetValue, String> =
        texts.of(WidgetValue.entries.toSet(), read(permissions.data, now, weather::known), now)

    private suspend fun read(
        kinds: Set<DataKind>,
        now: ZonedDateTime,
        forecast: suspend (Place) -> Forecast?,
    ): WidgetData {
        suspend fun json(kind: DataKind, read: suspend () -> JsonElement?): JsonElement =
            (if (kind in kinds) read() else null) ?: JsonNull
        val place = if (DataKind.LOCATION in kinds) settings.current().place else null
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
                place?.let { forecast(it) }?.let {
                    OpenMeteo.widgetJson(it, now.toInstant()) { condition, isDay -> condition.label(context, isDay) }
                } ?: JsonNull,
            events = json(DataKind.CALENDAR) { calendar.upcoming(now) },
            bluetooth = json(DataKind.BLUETOOTH) { bluetooth.connected() },
            storage = json(DataKind.STORAGE) { phone.storage() },
            network = json(DataKind.NETWORK) { phone.network() },
            sound = json(DataKind.SOUND) { phone.sound() },
        )
    }
}

internal fun isoTime(time: ZonedDateTime): String =
    DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(time.truncatedTo(ChronoUnit.SECONDS))

internal fun cssColor(argb: Int): String = "#%06x".format(argb and 0xFFFFFF)
