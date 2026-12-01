package io.github.hazymorning.ginko.sources

import com.google.common.truth.Truth.assertThat
import java.time.OffsetDateTime
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertThrows
import org.junit.Test

class OpenMeteoTest {
    private val berlin = Place("Berlin", 52.52, 13.41, "Berlin, Germany")

    /** An answer in the shape Open-Meteo documents, local times without offset (timezone=auto). */
    private val answer: String by lazy {
        val hours =
            (0 until 48).map {
                "2026-11-28T%02d:00".format(it % 24).let { time -> if (it < 24) time else time.replace("28T", "29T") }
            }
        val temperatures = (0 until 48).map { 1.0 + it * 0.1 }
        val codes = (0 until 48).map { if (it in 10..13) 61 else 3 }
        val isDay = (0 until 48).map { if (it % 24 in 8..15) 1 else 0 }
        val days = (28..30).map { "2026-11-%02d".format(it) } + (1..4).map { "2026-12-%02d".format(it) }
        """
        {
          "latitude": 52.52, "longitude": 13.419998, "generationtime_ms": 0.08, "utc_offset_seconds": 3600,
          "timezone": "Europe/Berlin", "timezone_abbreviation": "GMT+1", "elevation": 38.0,
          "current_units": {"time": "iso8601", "interval": "seconds", "temperature_2m": "°C"},
          "current": {"time": "2026-11-28T19:00", "interval": 900, "temperature_2m": 4.3, "apparent_temperature": 0.9,
                      "relative_humidity_2m": 84, "weather_code": 2, "is_day": 0, "wind_speed_10m": 14.4, "precipitation": 0.0},
          "hourly_units": {"time": "iso8601", "temperature_2m": "°C"},
          "hourly": {"time": ${hours.json()}, "temperature_2m": $temperatures, "weather_code": $codes,
                     "precipitation_probability": ${List(48) { 10 }}, "is_day": $isDay},
          "daily_units": {"time": "iso8601"},
          "daily": {"time": ${days.json()}, "weather_code": [3, 61, 3, 71, 2, 0, 80],
                    "temperature_2m_max": [6.8, 6.9, 5.1, 2.3, 1.9, 2.8, 6.3], "temperature_2m_min": [1.2, 1.2, 0.4, -1.8, -3.4, -4.1, 0.2],
                    "precipitation_probability_max": [20, 70, 15, 65, 10, 0, null],
                    "sunrise": ${days.map { "${it}T07:52" }.json()}, "sunset": ${days.map { "${it}T15:56" }.json()}}
        }
        """.trimIndent()
    }

    private fun List<String>.json() = joinToString(",", "[", "]") { "\"$it\"" }

    private fun label(condition: WeatherCondition, isDay: Boolean) = "${condition.key}/${if (isDay) "day" else "night"}"

    @Test
    fun `the request asks for what the widgets show, with coordinates rounded to two decimals`() {
        val url = OpenMeteo.forecastUrl(Place("Berlin", 52.520008, 13.404954)).toString()
        assertThat(url).startsWith("https://api.open-meteo.com/v1/forecast?latitude=52.52&longitude=13.40&")
        assertThat(url).contains("timezone=auto")
        assertThat(url).contains("forecast_days=7")
        assertThat(OpenMeteo.searchUrl("São Paulo", "en").toString())
            .isEqualTo(
                "https://geocoding-api.open-meteo.com/v1/search?name=S%C3%A3o%20Paulo&count=8&language=en&format=json",
            )
    }

    @Test
    fun `no request carries more than two decimals of the place, whatever its precision`() {
        val places =
            mapOf(
                Place("Munich", 48.137154, 11.576124) to "latitude=48.14&longitude=11.58",
                Place("Sydney", -33.868820, 151.209290) to "latitude=-33.87&longitude=151.21",
                Place("Quito", -0.180653, -78.467834) to "latitude=-0.18&longitude=-78.47",
                Place("My location", 52.52, 13.4) to "latitude=52.52&longitude=13.40",
            )
        places.forEach { (place, query) ->
            val url = OpenMeteo.forecastUrl(place)
            assertThat(url.encodedQuery).startsWith(query)
            assertThat(url.queryParameter("latitude")).matches("""-?\d+\.\d{2}""")
            assertThat(url.queryParameter("longitude")).matches("""-?\d+\.\d{2}""")
        }
    }

    @Test
    fun `the place keeps its precision, only the request is rounded`() {
        val place = Place("Munich", 48.137154, 11.576124)
        val forecast = OpenMeteo.parseForecast(answer, place, fetchedAt = 0)
        assertThat(forecast.place).isEqualTo(place)
        assertThat(forecast.place.latitude).isEqualTo(48.137154)
    }

    @Test
    fun `a forecast is read with local times and the place's offset`() {
        val forecast = OpenMeteo.parseForecast(answer, berlin, fetchedAt = 1_800_000_000_000)
        assertThat(forecast.utcOffsetSeconds).isEqualTo(3600)
        assertThat(forecast.current.temperature).isEqualTo(4.3)
        assertThat(forecast.current.isDay).isFalse()
        assertThat(forecast.hours).hasSize(48)
        assertThat(forecast.days).hasSize(7)
        assertThat(forecast.days[6].precipitationProbability).isNull()
    }

    @Test
    fun `templates get the hours from the current one on and today's days, with offsets and labels`() {
        val forecast =
            OpenMeteo.parseForecast(
                answer,
                berlin,
                fetchedAt = OffsetDateTime.parse("2026-11-28T18:45:00+01:00").toInstant().toEpochMilli(),
            )
        val now = OffsetDateTime.parse("2026-11-28T19:04:00+01:00").toInstant()
        val weather = OpenMeteo.widgetJson(forecast, now, ::label)
        assertThat(weather["place"]!!.jsonPrimitive.content).isEqualTo("Berlin")
        assertThat(weather["updated"]!!.jsonPrimitive.content).isEqualTo("2026-11-28T18:45:00+01:00")
        val current = weather["current"]!!.jsonObject
        assertThat(current["condition"]!!.jsonPrimitive.content).isEqualTo("partly-cloudy")
        assertThat(current["label"]!!.jsonPrimitive.content).isEqualTo("partly-cloudy/night")
        val hourly = weather["hourly"]!!.jsonArray
        assertThat(hourly).hasSize(24)
        val first = hourly[0].jsonObject
        assertThat(first["time"]!!.jsonPrimitive.content).isEqualTo("2026-11-28T19:00:00+01:00")
        assertThat(first["temperature"]!!.jsonPrimitive.double).isWithin(1e-9).of(2.9)
        assertThat(hourly[23].jsonObject["time"]!!.jsonPrimitive.content).isEqualTo("2026-11-29T18:00:00+01:00")
        val daily = weather["daily"]!!.jsonArray
        assertThat(daily).hasSize(7)
        val tomorrow = daily[1].jsonObject
        assertThat(tomorrow["date"]!!.jsonPrimitive.content).isEqualTo("2026-11-29")
        assertThat(tomorrow["condition"]!!.jsonPrimitive.content).isEqualTo("rain")
        assertThat(tomorrow["label"]!!.jsonPrimitive.content).isEqualTo("rain/day")
        assertThat(tomorrow["sunset"]!!.jsonPrimitive.content).isEqualTo("2026-11-29T15:56:00+01:00")
        assertThat(daily[6].jsonObject["precipitationProbability"]!!.jsonPrimitive.int).isEqualTo(0)
    }

    @Test
    fun `a kept forecast still starts at the present hour and day`() {
        val forecast = OpenMeteo.parseForecast(answer, berlin, fetchedAt = 0)
        val weather: JsonObject =
            OpenMeteo.widgetJson(
                forecast,
                OffsetDateTime.parse("2026-11-29T09:30:00+01:00").toInstant(),
                ::label,
            )
        val hourly = weather["hourly"]!!.jsonArray
        assertThat(
            hourly
                .first()
                .jsonObject["time"]!!
                .jsonPrimitive.content,
        ).isEqualTo("2026-11-29T09:00:00+01:00")
        // Only the downloaded hours remain (until the end of the 29th).
        assertThat(hourly).hasSize(15)
        assertThat(
            hourly
                .first()
                .jsonObject["isDay"]!!
                .jsonPrimitive.boolean,
        ).isTrue()
        assertThat(
            weather["daily"]!!
                .jsonArray
                .first()
                .jsonObject["date"]!!
                .jsonPrimitive.content,
        ).isEqualTo("2026-11-29")
    }

    @Test
    fun `an answer of another shape is refused`() {
        assertThrows(IllegalArgumentException::class.java) { OpenMeteo.parseForecast("""{"error": true}""", berlin, 0) }
        assertThrows(IllegalArgumentException::class.java) { OpenMeteo.parseForecast("<html>", berlin, 0) }
    }

    @Test
    fun `search results carry region and country, an empty answer is no result`() {
        val body =
            """
            {"results": [
              {"id": 2950159, "name": "Berlin", "latitude": 52.52437, "longitude": 13.41053, "country_code": "DE",
               "timezone": "Europe/Berlin", "country": "Germany", "admin1": "Berlin"},
              {"id": 4500546, "name": "Berlin", "latitude": 39.79123, "longitude": -74.92905, "country": "United States",
               "admin1": "New Jersey", "admin2": "Camden"},
              {"id": 1, "name": "Nowhere"}
            ], "generationtime_ms": 0.6}
            """.trimIndent()
        val places = OpenMeteo.parseSearch(body)
        assertThat(places)
            .containsExactly(
                Place("Berlin", 52.52437, 13.41053, "Germany"),
                Place("Berlin", 39.79123, -74.92905, "New Jersey, United States"),
            ).inOrder()
        assertThat(OpenMeteo.parseSearch("""{"generationtime_ms": 0.2}""")).isEmpty()
    }

    @Test
    fun `weather codes map to the documented conditions`() {
        val expected =
            mapOf(
                0 to "clear",
                1 to "mostly-clear",
                2 to "partly-cloudy",
                3 to "overcast",
                45 to "fog",
                48 to "fog",
                51 to "drizzle",
                56 to "freezing-rain",
                61 to "rain",
                65 to "heavy-rain",
                66 to "freezing-rain",
                71 to "snow",
                75 to "heavy-snow",
                77 to "snow",
                80 to "showers",
                82 to "heavy-rain",
                85 to "snow-showers",
                95 to "thunderstorm",
                99 to "thunderstorm",
                42 to "overcast",
            )
        expected.forEach { (code, condition) -> assertThat(WeatherCondition.of(code).key).isEqualTo(condition) }
    }
}
