package io.github.hazymorning.ginko.sources

import io.github.hazymorning.ginko.data.double
import io.github.hazymorning.ginko.data.jsonObjectOrNull
import io.github.hazymorning.ginko.data.obj
import io.github.hazymorning.ginko.data.text
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

object OpenMeteo {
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

    /** Rounded: Open-Meteo may log coordinates with the IP address. */
    private fun coordinate(value: Double): String = String.format(Locale.ROOT, "%.${REQUEST_DECIMALS}f", value)

    fun parseForecast(body: String, place: Place, fetchedAt: Long): Forecast {
        val root = requireNotNull(jsonObjectOrNull(body)) { "Open-Meteo answer is no object" }
        val current = root.section("current")
        val hourly = root.section("hourly")
        val daily = root.section("daily")
        return Forecast(
            place = place,
            fetchedAt = fetchedAt,
            utcOffsetSeconds = root.whole("utc_offset_seconds"),
            current =
                Forecast.Current(
                    temperature = current.number("temperature_2m"),
                    apparentTemperature = current.number("apparent_temperature"),
                    humidity = current.whole("relative_humidity_2m"),
                    windSpeed = current.number("wind_speed_10m"),
                    precipitation = current.number("precipitation"),
                    code = current.whole("weather_code"),
                    isDay = current.whole("is_day") == 1,
                ),
            hours =
                hourly.column("time").mapIndexedNotNull { i, time ->
                    Forecast.Hour(
                        time = time.jsonPrimitive.content,
                        temperature = hourly.column("temperature_2m").numberAt(i) ?: return@mapIndexedNotNull null,
                        code = hourly.column("weather_code").wholeAt(i) ?: return@mapIndexedNotNull null,
                        precipitationProbability = hourly.column("precipitation_probability").wholeAt(i),
                        isDay = hourly.column("is_day").wholeAt(i) == 1,
                    )
                },
            days =
                daily.column("time").mapIndexedNotNull { i, date ->
                    Forecast.Day(
                        date = date.jsonPrimitive.content,
                        code = daily.column("weather_code").wholeAt(i) ?: return@mapIndexedNotNull null,
                        min = daily.column("temperature_2m_min").numberAt(i) ?: return@mapIndexedNotNull null,
                        max = daily.column("temperature_2m_max").numberAt(i) ?: return@mapIndexedNotNull null,
                        precipitationProbability = daily.column("precipitation_probability_max").wholeAt(i),
                        sunrise = daily.column("sunrise").textAt(i),
                        sunset = daily.column("sunset").textAt(i),
                    )
                },
        )
    }

    fun parseSearch(body: String): List<Place> {
        val root = requireNotNull(jsonObjectOrNull(body)) { "Open-Meteo answer is no object" }
        return root.column("results").mapNotNull { element ->
            val result = element as? JsonObject ?: return@mapNotNull null
            val name = result.text("name") ?: return@mapNotNull null
            val latitude = result.double("latitude") ?: return@mapNotNull null
            val longitude = result.double("longitude") ?: return@mapNotNull null
            val region =
                listOfNotNull(result.text("admin1"), result.text("country"))
                    .distinct()
                    .filter { it.isNotBlank() && it != name }
                    .joinToString(", ")
                    .ifEmpty { null }
            Place(name, latitude, longitude, region)
        }
    }

    fun widgetJson(forecast: Forecast, now: Instant, label: (WeatherCondition, Boolean) -> String): JsonObject {
        val offset = ZoneOffset.ofTotalSeconds(forecast.utcOffsetSeconds)
        val localNow = LocalDateTime.ofInstant(now, offset)
        val currentHour = localNow.truncatedTo(ChronoUnit.HOURS)
        val today = localNow.toLocalDate()

        fun time(local: String): String = isoTime(LocalDateTime.parse(local).atZone(offset))

        fun JsonObjectBuilder.putCondition(code: Int, isDay: Boolean) {
            val condition = WeatherCondition.of(code)
            put("code", code)
            put("condition", condition.key)
            put("label", label(condition, isDay))
        }

        return buildJsonObject {
            put("place", forecast.place.name)
            put("updated", isoTime(Instant.ofEpochMilli(forecast.fetchedAt).atZone(offset)))
            putJsonObject("units") {
                put("temperature", "°C")
                put("windSpeed", "km/h")
            }
            putJsonObject("current") {
                val current = forecast.current
                put("temperature", current.temperature)
                put("apparentTemperature", current.apparentTemperature)
                put("humidity", current.humidity)
                put("windSpeed", current.windSpeed)
                put("precipitation", current.precipitation)
                put("isDay", current.isDay)
                putCondition(current.code, current.isDay)
            }
            putJsonArray("hourly") {
                forecast.hours
                    .filter { !LocalDateTime.parse(it.time).isBefore(currentHour) }
                    .take(HOURS)
                    .forEach { hour ->
                        addJsonObject {
                            put("time", time(hour.time))
                            put("temperature", hour.temperature)
                            put("precipitationProbability", hour.precipitationProbability ?: 0)
                            put("isDay", hour.isDay)
                            putCondition(hour.code, hour.isDay)
                        }
                    }
            }
            putJsonArray("daily") {
                forecast.days
                    .filter { !LocalDate.parse(it.date).isBefore(today) }
                    .take(FORECAST_DAYS)
                    .forEach { day ->
                        addJsonObject {
                            put("date", day.date)
                            put("min", day.min)
                            put("max", day.max)
                            put("precipitationProbability", day.precipitationProbability ?: 0)
                            put("sunrise", day.sunrise?.let(::time))
                            put("sunset", day.sunset?.let(::time))
                            putCondition(day.code, isDay = true)
                        }
                    }
            }
        }
    }

    private fun JsonObject.section(key: String): JsonObject =
        requireNotNull(obj(key)) { "Open-Meteo answer without \"$key\"" }

    private fun JsonObject.number(key: String): Double =
        requireNotNull(double(key)) { "Open-Meteo answer without number \"$key\"" }

    private fun JsonObject.whole(key: String): Int = number(key).roundToInt()

    private fun JsonObject.column(key: String): JsonArray = get(key)?.jsonArray ?: JsonArray(emptyList())

    private fun JsonArray.numberAt(index: Int): Double? = (getOrNull(index) as? JsonPrimitive)?.doubleOrNull

    private fun JsonArray.wholeAt(index: Int): Int? = numberAt(index)?.roundToInt()

    private fun JsonArray.textAt(index: Int): String? = (getOrNull(index) as? JsonPrimitive)?.contentOrNull

    private const val FORECAST_DAYS = 7
    private const val HOURS = 24
    private const val SEARCH_RESULTS = 8
    private const val REQUEST_DECIMALS = 2
}
