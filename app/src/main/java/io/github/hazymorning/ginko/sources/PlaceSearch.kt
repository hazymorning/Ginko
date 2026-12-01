package io.github.hazymorning.ginko.sources

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import io.github.hazymorning.ginko.R
import java.io.IOException
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

/** Finds places by name (Open-Meteo geocoding) or from the phone's location, for the weather. */
class PlaceSearch(private val http: OkHttpClient) {
    sealed interface Result {
        data class Found(val places: List<Place>) : Result

        data object Offline : Result

        data class Failed(val status: Int) : Result
    }

    suspend fun search(query: String, language: String = Locale.getDefault().language): Result =
        withContext(Dispatchers.IO) {
            try {
                val request = Request.Builder().url(OpenMeteo.searchUrl(query, language)).build()
                http.newCall(request).execute().use { response ->
                    if (response.isSuccessful) {
                        Result.Found(OpenMeteo.parseSearch(response.body.string()))
                    } else {
                        Result.Failed(response.code)
                    }
                }
            } catch (_: IOException) {
                Result.Offline
            } catch (_: IllegalArgumentException) {
                // An answer of another shape (this includes unreadable JSON).
                Result.Failed(0)
            }
        }

    /**
     * The phone's current coarse location as a place, rounded to about a kilometre; null without the
     * permission or a location in time. Asked once, when the user taps the button, never in the background.
     */
    suspend fun currentPlace(context: Context): Place? {
        if (context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return null
        }
        val manager = context.getSystemService(LocationManager::class.java)
        val provider =
            listOf(LocationManager.FUSED_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
                .firstOrNull { manager.isProviderEnabled(it) } ?: return null
        val location =
            withTimeoutOrNull(LOCATION_TIMEOUT_MILLIS) {
                suspendCancellableCoroutine<Location?> { continuation ->
                    val signal = CancellationSignal()
                    continuation.invokeOnCancellation { signal.cancel() }
                    try {
                        manager.getCurrentLocation(provider, signal, context.mainExecutor) { continuation.resume(it) }
                    } catch (_: SecurityException) {
                        // The permission was withdrawn since the check above.
                        continuation.resume(null)
                    }
                }
            } ?: return null
        val latitude = rounded(location.latitude)
        val longitude = rounded(location.longitude)
        // The system's geocoder may ask an online service; it gets the rounded point as well.
        val name = placeName(context, latitude, longitude) ?: context.getString(R.string.place_current)
        return Place(name, latitude, longitude)
    }

    /** The town at a point (Android 13 and later have a non-blocking geocoder); null if unknown. */
    private suspend fun placeName(context: Context, latitude: Double, longitude: Double): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || !Geocoder.isPresent()) return null
        val geocoder = Geocoder(context, Locale.getDefault())
        return withTimeoutOrNull(GEOCODER_TIMEOUT_MILLIS) {
            suspendCancellableCoroutine<String?> { continuation ->
                geocoder.getFromLocation(
                    latitude,
                    longitude,
                    1,
                    object : Geocoder.GeocodeListener {
                        override fun onGeocode(addresses: MutableList<Address>) {
                            val address = addresses.firstOrNull()
                            continuation.resume(address?.locality ?: address?.subAdminArea ?: address?.adminArea)
                        }

                        override fun onError(errorMessage: String?) {
                            continuation.resume(null)
                        }
                    },
                )
            }
        }
    }

    private fun rounded(value: Double): Double = (value * COORDINATE_FACTOR).roundToInt() / COORDINATE_FACTOR

    private companion object {
        const val LOCATION_TIMEOUT_MILLIS = 15_000L
        const val GEOCODER_TIMEOUT_MILLIS = 5_000L

        /** Two decimals: about a kilometre, enough for a forecast. */
        const val COORDINATE_FACTOR = 100.0
    }
}
