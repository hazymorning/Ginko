package io.github.hazymorning.ginko.sources

import android.app.NotificationManager
import android.app.usage.StorageStatsManager
import android.content.Context
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.storage.StorageManager
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** What Android tells every app about the phone. */
class PhoneState(private val context: Context) {
    /** In bytes, counted like Android's settings do: what the system can clear at any time is free. */
    suspend fun storage(): JsonObject? = withContext(Dispatchers.IO) {
        val storage = context.getSystemService(StorageStatsManager::class.java)
        try {
            buildJsonObject {
                put("free", storage.getFreeBytes(StorageManager.UUID_DEFAULT) / FREE_STEP * FREE_STEP)
                put("total", storage.getTotalBytes(StorageManager.UUID_DEFAULT))
            }
        } catch (_: IOException) {
            null
        }
    }

    fun network(): JsonObject {
        val network = activeNetwork()
        return buildJsonObject {
            put("type", network?.let { typeOf(it)?.key ?: OTHER })
            put("online", network?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true)
        }
    }

    fun sound(): JsonObject {
        val audio = context.getSystemService(AudioManager::class.java)
        val interruptions = context.getSystemService(NotificationManager::class.java).currentInterruptionFilter
        return buildJsonObject {
            put(
                "mode",
                when (audio.ringerMode) {
                    AudioManager.RINGER_MODE_SILENT -> "silent"
                    AudioManager.RINGER_MODE_VIBRATE -> "vibrate"
                    else -> "normal"
                },
            )
            put(
                "doNotDisturb",
                interruptions != NotificationManager.INTERRUPTION_FILTER_ALL &&
                    interruptions != NotificationManager.INTERRUPTION_FILTER_UNKNOWN,
            )
        }
    }

    /** Android names no active network to an app it keeps from the network, as with the battery saver on. */
    @Suppress("DEPRECATION")
    private fun activeNetwork(): NetworkCapabilities? {
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        return connectivity.getNetworkCapabilities(connectivity.activeNetwork)
            ?: connectivity.allNetworks
                .mapNotNull(connectivity::getNetworkCapabilities)
                .filter { it.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) }
                .minByOrNull { typeOf(it)?.ordinal ?: NetworkType.entries.size }
    }

    private fun typeOf(network: NetworkCapabilities): NetworkType? =
        NetworkType.entries.firstOrNull { network.hasTransport(it.transport) }

    /** The one Android prefers first. */
    private enum class NetworkType(val key: String, val transport: Int) {
        ETHERNET("ethernet", NetworkCapabilities.TRANSPORT_ETHERNET),
        WIFI("wifi", NetworkCapabilities.TRANSPORT_WIFI),
        MOBILE("mobile", NetworkCapabilities.TRANSPORT_CELLULAR),
    }

    private companion object {
        const val OTHER = "other"

        /** So that a widget is not drawn again for every file. */
        const val FREE_STEP = 100_000_000L
    }
}
