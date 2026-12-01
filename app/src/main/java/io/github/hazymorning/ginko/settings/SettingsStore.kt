package io.github.hazymorning.ginko.settings

import android.content.Context
import io.github.hazymorning.ginko.data.jsonDataStore
import io.github.hazymorning.ginko.sources.Place
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable

@Serializable
data class Settings(
    /** Live updates through the foreground service while the screen is on. */
    val liveUpdates: Boolean = true,
    val homeAssistant: HomeAssistantSettings? = null,
    /** The place weather widgets show. */
    val place: Place? = null,
    /** Asks GitHub for a newer Ginko once at each start of the app (appupdate.UpdateController). */
    val lookForUpdates: Boolean = true,
)

/** The access token is stored encrypted with a key from the Android Keystore. */
@Serializable
data class HomeAssistantSettings(
    val url: String,
    val encryptedToken: String,
    /** The Home Assistant account, when the app signed in itself instead of using an entered token. */
    val userName: String? = null,
)

class SettingsStore(context: Context) {
    private val store = jsonDataStore(context, "settings.json", Settings.serializer(), Settings())

    val settings: Flow<Settings> = store.data

    suspend fun current(): Settings = store.data.first()

    suspend fun setLiveUpdates(enabled: Boolean) {
        store.updateData { it.copy(liveUpdates = enabled) }
    }

    suspend fun setHomeAssistant(homeAssistant: HomeAssistantSettings?) {
        store.updateData { it.copy(homeAssistant = homeAssistant) }
    }

    suspend fun setPlace(place: Place?) {
        store.updateData { it.copy(place = place) }
    }

    suspend fun setLookForUpdates(enabled: Boolean) {
        store.updateData { it.copy(lookForUpdates = enabled) }
    }
}
