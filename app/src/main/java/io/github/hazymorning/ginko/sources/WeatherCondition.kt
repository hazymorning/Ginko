package io.github.hazymorning.ginko.sources

import androidx.annotation.StringRes
import io.github.hazymorning.ginko.R

/** The conditions templates see (`condition`), from WMO weather codes as Open-Meteo reports them. */
enum class WeatherCondition(
    val key: String,
    @param:StringRes val dayLabel: Int,
    @param:StringRes val nightLabel: Int,
) {
    CLEAR("clear", R.string.weather_clear_day, R.string.weather_clear_night),
    MOSTLY_CLEAR("mostly-clear", R.string.weather_mostly_clear_day, R.string.weather_mostly_clear_night),
    PARTLY_CLOUDY("partly-cloudy", R.string.weather_partly_cloudy, R.string.weather_partly_cloudy),
    OVERCAST("overcast", R.string.weather_overcast, R.string.weather_overcast),
    FOG("fog", R.string.weather_fog, R.string.weather_fog),
    DRIZZLE("drizzle", R.string.weather_drizzle, R.string.weather_drizzle),
    RAIN("rain", R.string.weather_rain, R.string.weather_rain),
    HEAVY_RAIN("heavy-rain", R.string.weather_heavy_rain, R.string.weather_heavy_rain),
    FREEZING_RAIN("freezing-rain", R.string.weather_freezing_rain, R.string.weather_freezing_rain),
    SNOW("snow", R.string.weather_snow, R.string.weather_snow),
    HEAVY_SNOW("heavy-snow", R.string.weather_heavy_snow, R.string.weather_heavy_snow),
    SHOWERS("showers", R.string.weather_showers, R.string.weather_showers),
    SNOW_SHOWERS("snow-showers", R.string.weather_snow_showers, R.string.weather_snow_showers),
    THUNDERSTORM("thunderstorm", R.string.weather_thunderstorm, R.string.weather_thunderstorm),
    ;

    companion object {
        /** https://open-meteo.com/en/docs (WMO weather interpretation codes); unknown codes read as overcast. */
        fun of(code: Int): WeatherCondition = when (code) {
            0 -> CLEAR
            1 -> MOSTLY_CLEAR
            2 -> PARTLY_CLOUDY
            45, 48 -> FOG
            51, 53, 55 -> DRIZZLE
            56, 57, 66, 67 -> FREEZING_RAIN
            61, 63 -> RAIN
            65, 82 -> HEAVY_RAIN
            71, 73, 77 -> SNOW
            75 -> HEAVY_SNOW
            80, 81 -> SHOWERS
            85, 86 -> SNOW_SHOWERS
            95, 96, 99 -> THUNDERSTORM
            else -> OVERCAST
        }
    }
}
