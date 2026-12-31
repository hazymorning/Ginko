package io.github.hazymorning.ginko.sources

import android.content.Context
import android.util.AtomicFile
import androidx.core.util.writeText
import io.github.hazymorning.ginko.data.ForwardCompatibleJson
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import okhttp3.OkHttpClient
import okhttp3.Request

class WeatherRepository(context: Context, private val http: OkHttpClient) {
    private val file = File(context.filesDir, "weather.json")
    private val oneDownload = Mutex()
    private val reading = Mutex()

    @Volatile
    private var kept: Forecast? = null
    private var loaded = false

    private var lastAttempt = 0L

    suspend fun forecast(place: Place, retryNow: Boolean = false): Forecast? = oneDownload.withLock {
        val now = System.currentTimeMillis()
        val previous = usable(place, now)
        if (previous != null && now - previous.fetchedAt < FRESH_MILLIS) return previous
        if (!retryNow && kept()?.place == place && now - lastAttempt < RETRY_MILLIS) return previous
        lastAttempt = now
        download(place, now)?.also { fresh ->
            kept = fresh
            write(fresh)
        } ?: previous
    }

    /** What [forecast] returns when there is nothing to download. Does not wait for a running download. */
    suspend fun known(place: Place): Forecast? = usable(place, System.currentTimeMillis())

    /** A forecast names its place, so it does not stay longer than that. */
    suspend fun forgetAllBut(place: Place?) {
        oneDownload.withLock {
            val current = kept()
            if (place != null && current?.place == place) return
            kept = null
            withContext(Dispatchers.IO) { AtomicFile(file).delete() }
        }
    }

    private suspend fun usable(place: Place, now: Long): Forecast? =
        kept()?.takeIf { it.place == place && now - it.fetchedAt < MAX_AGE_MILLIS }

    private suspend fun download(place: Place, now: Long): Forecast? = withContext(Dispatchers.IO) {
        try {
            http.newCall(Request(OpenMeteo.forecastUrl(place))).execute().use { response ->
                if (!response.isSuccessful) return@use null
                OpenMeteo.parseForecast(response.body.string(), place, now)
            }
        } catch (_: IOException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private suspend fun kept(): Forecast? = reading.withLock {
        if (!loaded) {
            kept = read()
            loaded = true
        }
        kept
    }

    private suspend fun read(): Forecast? = withContext(Dispatchers.IO) {
        try {
            file.takeIf(File::isFile)?.readText()?.let {
                ForwardCompatibleJson.decodeFromString(Forecast.serializer(), it)
            }
        } catch (_: IOException) {
            null
        } catch (_: SerializationException) {
            null
        }
    }

    private suspend fun write(forecast: Forecast) = withContext(Dispatchers.IO) {
        try {
            AtomicFile(file).writeText(ForwardCompatibleJson.encodeToString(Forecast.serializer(), forecast))
        } catch (_: IOException) {
            // Only the next start misses it.
        }
    }

    private companion object {
        const val FRESH_MILLIS = 30 * 60 * 1000L
        const val RETRY_MILLIS = 5 * 60 * 1000L
        const val MAX_AGE_MILLIS = 24 * 60 * 60 * 1000L
    }
}
