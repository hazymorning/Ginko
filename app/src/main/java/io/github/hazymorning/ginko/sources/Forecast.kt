package io.github.hazymorning.ginko.sources

import kotlinx.serialization.Serializable

/**
 * A downloaded forecast as the app keeps it. Times are local to the place, without offset, as
 * Open-Meteo returns them ("2026-11-28T19:00"); [utcOffsetSeconds] turns them into instants.
 */
@Serializable
data class Forecast(
    val place: Place,
    /** When it was downloaded, in epoch milliseconds. */
    val fetchedAt: Long,
    val utcOffsetSeconds: Int,
    val current: Current,
    val hours: List<Hour>,
    val days: List<Day>,
) {
    @Serializable
    data class Current(
        val temperature: Double,
        val apparentTemperature: Double,
        val humidity: Int,
        val windSpeed: Double,
        val precipitation: Double,
        val code: Int,
        val isDay: Boolean,
    )

    @Serializable
    data class Hour(
        val time: String,
        val temperature: Double,
        val code: Int,
        val precipitationProbability: Int?,
        val isDay: Boolean,
    )

    @Serializable
    data class Day(
        val date: String,
        val code: Int,
        val min: Double,
        val max: Double,
        val precipitationProbability: Int?,
        val sunrise: String?,
        val sunset: String?,
    )
}
