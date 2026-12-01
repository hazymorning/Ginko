package io.github.hazymorning.ginko.sources

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

/**
 * Weather from Open-Meteo (free, no key; data under CC BY 4.0): the request URLs, the parsing of
 * its answers and the `widget.weather` object templates get. https://open-meteo.com/en/docs
 */
object OpenMeteo {
    private val json = Json { ignoreUnknownKeys = true }

    fun forecastUrl(place: Place): HttpUrl = "https://api.open-meteo.com/v1/forecast"
        .toHttpUrl()
        .newBuilder()
        .addQueryParameter("latitude", coordinate(place.latitude))
        .addQueryParameter("longitude", coordinate(place.longitude))
        .addQueryParameter(
            "current",
            "temperature_2m,apparent_temperature,relative_humidity_2m,weather_code,is_day,wind_speed_10m,precipitation",
        ).addQueryParameter("hourly", "temperature_2m,weather_code,precipitation_probability,is_day")
        .addQueryParameter(
            "daily",
            "weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max,sunrise,sunset",
        ).addQueryParameter("timezone", "auto")
        .addQueryParameter("forecast_days", FORECAST_DAYS.toString())
        .build()

    fun searchUrl(query: String, language: String): HttpUrl = "https://geocoding-api.open-meteo.com/v1/search"
        .toHttpUrl()
        .newBuilder()
        .addQueryParameter("name", query)
        .addQueryParameter("count", SEARCH_RESULTS.toString())
        .addQueryParameter("language", language)
        .addQueryParameter("format", "json")
        .build()

    /**
     * Two decimals: the requested point lies at most about 800 m from the place, enough for a
     * forecast. Open-Meteo may log the coordinates of a request together with the IP address; the
     * place itself keeps its precision in the app.
     */
    private fun coordinate(value: Double): String = String.format(Locale.ROOT, "%.${REQUEST_DECIMALS}f", value)

    /** Throws [IllegalArgumentException] (also as a serialization error) for an answer of another shape. */
    fun parseForecast(body: String, place: Place, fetchedAt: Long): Forecast {
        val root = json.parseToJsonElement(body).jsonObject
        val current = root.obj("current")
        val hourly = root.obj("hourly")
        val daily = root.obj("daily")
        val hourTimes = hourly.array("time")
        val dayTimes = daily.array("time")
        return Forecast(
            place = place,
            fetchedAt = fetchedAt,
            utcOffsetSeconds = root.int("utc_offset_seconds"),
            current =
                Forecast.Current(
                    temperature = current.double("temperature_2m"),
                    apparentTemperature = current.double("apparent_temperature"),
                    humidity = current.int("relative_humidity_2m"),
                    windSpeed = current.double("wind_speed_10m"),
                    precipitation = current.double("precipitation"),
                    code = current.int("weather_code"),
                    isDay = current.int("is_day") == 1,
                ),
            hours =
                hourTimes.indices.mapNotNull { i ->
                    val temperature = hourly.array("temperature_2m").doubleAt(i) ?: return@mapNotNull null
                    Forecast.Hour(
                        time = hourTimes[i].jsonPrimitive.content,
                        temperature = temperature,
                        code = hourly.array("weather_code").intAt(i) ?: return@mapNotNull null,
                        precipitationProbability = hourly.array("precipitation_probability").intAt(i),
                        isDay = hourly.array("is_day").intAt(i) == 1,
                    )
                },
            days =
                dayTimes.indices.mapNotNull { i ->
                    Forecast.Day(
                        date = dayTimes[i].jsonPrimitive.content,
                        code = daily.array("weather_code").intAt(i) ?: return@mapNotNull null,
                        min = daily.array("temperature_2m_min").doubleAt(i) ?: return@mapNotNull null,
                        max = daily.array("temperature_2m_max").doubleAt(i) ?: return@mapNotNull null,
                        precipitationProbability = daily.array("precipitation_probability_max").intAt(i),
                        sunrise = daily.array("sunrise").stringAt(i),
                        sunset = daily.array("sunset").stringAt(i),
                    )
                },
        )
    }

    /** Places for a search; an answer without results (Open-Meteo leaves out the key) is an empty list. */
    fun parseSearch(body: String): List<Place> {
        val results = json.parseToJsonElement(body).jsonObject["results"] as? JsonArray ?: return emptyList()
        return results.mapNotNull { element ->
            val result = element as? JsonObject ?: return@mapNotNull null
            val name = result["name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val latitude = result["latitude"]?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
            val longitude = result["longitude"]?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
            val region =
                listOfNotNull(result.text("admin1"), result.text("country"))
                    .distinct()
                    .filter { it != name }
                    .joinToString(", ")
                    .ifEmpty { null }
            Place(name, latitude, longitude, region)
        }
    }

    /**
     * `widget.weather` at [now]: the hours from the current one on (24) and the days from today on
     * (7), so a forecast kept from earlier still starts at the present. Times carry the place's
     * offset; [label] names a condition by day or night.
     */
    fun widgetJson(forecast: Forecast, now: Instant, label: (WeatherCondition, Boolean) -> String): JsonObject {
        val offset = ZoneOffset.ofTotalSeconds(forecast.utcOffsetSeconds)
        val localNow = LocalDateTime.ofInstant(now, offset)
        val currentHour = localNow.truncatedTo(ChronoUnit.HOURS)
        val today = localNow.toLocalDate()
        val current = forecast.current
        return buildJsonObject {
            put("place", forecast.place.name)
            put("updated", iso(OffsetDateTime.ofInstant(Instant.ofEpochMilli(forecast.fetchedAt), offset)))
            put(
                "units",
                buildJsonObject {
                    put("temperature", "°C")
                    put("windSpeed", "km/h")
                },
            )
            put(
                "current",
                buildJsonObject {
                    put("temperature", current.temperature)
                    put("apparentTemperature", current.apparentTemperature)
                    put("humidity", current.humidity)
                    put("windSpeed", current.windSpeed)
                    put("precipitation", current.precipitation)
                    put("isDay", current.isDay)
                    putCondition(current.code, current.isDay, label)
                },
            )
            put(
                "hourly",
                buildJsonArray {
                    forecast.hours
                        .filter { !LocalDateTime.parse(it.time).isBefore(currentHour) }
                        .take(HOURS)
                        .forEach { hour ->
                            add(
                                buildJsonObject {
                                    put("time", iso(LocalDateTime.parse(hour.time).atOffset(offset)))
                                    put("temperature", hour.temperature)
                                    put("precipitationProbability", hour.precipitationProbability ?: 0)
                                    put("isDay", hour.isDay)
                                    putCondition(hour.code, hour.isDay, label)
                                },
                            )
                        }
                },
            )
            put(
                "daily",
                buildJsonArray {
                    forecast.days
                        .filter { !LocalDate.parse(it.date).isBefore(today) }
                        .take(FORECAST_DAYS)
                        .forEach { day ->
                            add(
                                buildJsonObject {
                                    put("date", day.date)
                                    put("min", day.min)
                                    put("max", day.max)
                                    put("precipitationProbability", day.precipitationProbability ?: 0)
                                    put("sunrise", day.sunrise?.let { localIso(it, offset) })
                                    put("sunset", day.sunset?.let { localIso(it, offset) })
                                    putCondition(day.code, isDay = true, label)
                                },
                            )
                        }
                },
            )
        }
    }

    private fun JsonObjectBuilder.putCondition(
        code: Int,
        isDay: Boolean,
        label: (WeatherCondition, Boolean) -> String,
    ) {
        val condition = WeatherCondition.of(code)
        put("code", code)
        put("condition", condition.key)
        put("label", label(condition, isDay))
    }

    private fun localIso(local: String, offset: ZoneOffset): String = iso(LocalDateTime.parse(local).atOffset(offset))

    private fun iso(time: OffsetDateTime): String =
        DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(time.truncatedTo(ChronoUnit.SECONDS))

    private fun JsonObject.obj(key: String): JsonObject =
        requireNotNull(this[key] as? JsonObject) { "Open-Meteo answer without \"$key\"" }

    private fun JsonObject.array(key: String): JsonArray = this[key]?.jsonArray ?: JsonArray(emptyList())

    private fun JsonObject.double(key: String): Double =
        requireNotNull(this[key]?.jsonPrimitive?.doubleOrNull) { "Open-Meteo answer without number \"$key\"" }

    private fun JsonObject.int(key: String): Int = double(key).roundToInt()

    private fun JsonObject.text(key: String): String? =
        this[key]?.jsonPrimitive?.contentOrNull?.takeIf(String::isNotBlank)

    private fun JsonArray.doubleAt(index: Int): Double? = (getOrNull(index) as? JsonPrimitive)?.doubleOrNull

    private fun JsonArray.intAt(index: Int): Int? = doubleAt(index)?.roundToInt()

    private fun JsonArray.stringAt(index: Int): String? = (getOrNull(index) as? JsonPrimitive)?.contentOrNull

    private const val FORECAST_DAYS = 7
    private const val HOURS = 24
    private const val SEARCH_RESULTS = 8
    private const val REQUEST_DECIMALS = 2
}
