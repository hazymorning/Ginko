package io.github.hazymorning.ginko.sources

import android.content.Context
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * The forecast for the chosen place, downloaded at most every [FRESH_MILLIS] for all widgets
 * together and kept on disk, so widgets still show the last forecast offline or after a restart.
 */
class WeatherRepository(context: Context, private val http: OkHttpClient) {
    private val file = File(context.filesDir, "weather.json")
    private val mutex = Mutex()
    private var kept: Forecast? = null
    private var loaded = false

    /** When the last download was tried; a failed one is not repeated on every render. */
    private var lastAttempt = 0L

    /**
     * The forecast for [place]: a new one if the kept one is older than half an hour, else the kept
     * one. After a failed download the next try waits a few minutes, unless [retryNow] (the user
     * asked, for example with a refresh tap).
     */
    suspend fun forecast(place: Place, retryNow: Boolean = false): Forecast? = mutex.withLock {
        val now = System.currentTimeMillis()
        val previous = kept()?.takeIf { it.place == place && now - it.fetchedAt < MAX_AGE_MILLIS }
        if (previous != null && now - previous.fetchedAt < FRESH_MILLIS) return previous
        // After a failed attempt for this place, wait a while; a new place is tried at once.
        if (!retryNow && kept()?.place == place && now - lastAttempt < RETRY_MILLIS) return previous
        lastAttempt = now
        download(place, now)?.also { fresh ->
            kept = fresh
            write(fresh)
        } ?: previous
    }

    private suspend fun download(place: Place, now: Long): Forecast? = withContext(Dispatchers.IO) {
        try {
            http.newCall(Request.Builder().url(OpenMeteo.forecastUrl(place)).build()).execute().use { response ->
                if (!response.isSuccessful) return@use null
                OpenMeteo.parseForecast(response.body.string(), place, now)
            }
        } catch (_: IOException) {
            // Offline or the server did not answer: the kept forecast stays in use.
            null
        } catch (_: IllegalArgumentException) {
            // An answer of another shape (this includes unreadable JSON): treated like no answer.
            null
        }
    }

    private suspend fun kept(): Forecast? {
        if (!loaded) {
            loaded = true
            kept = read()
        }
        return kept
    }

    private suspend fun read(): Forecast? = withContext(Dispatchers.IO) {
        try {
            file.takeIf(File::isFile)?.readText()?.let { JSON.decodeFromString(Forecast.serializer(), it) }
        } catch (_: IOException) {
            null
        } catch (_: SerializationException) {
            // Not a forecast this version can read; the next download replaces it.
            null
        }
    }

    private suspend fun write(forecast: Forecast) = withContext(Dispatchers.IO) {
        val temporary = File(file.parentFile, "${file.name}.tmp")
        try {
            temporary.writeText(JSON.encodeToString(Forecast.serializer(), forecast))
            temporary.renameTo(file)
        } catch (_: IOException) {
            // Storage full or unavailable: the forecast still works from memory until the app ends.
            temporary.delete()
        }
    }

    private companion object {
        val JSON = Json { ignoreUnknownKeys = true }
        const val FRESH_MILLIS = 30 * 60 * 1000L
        const val RETRY_MILLIS = 5 * 60 * 1000L

        /** Older forecasts are not shown at all. */
        const val MAX_AGE_MILLIS = 24 * 60 * 60 * 1000L
    }
}
