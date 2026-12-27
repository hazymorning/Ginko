package io.github.hazymorning.ginko.settings

import android.content.Context
import io.github.hazymorning.ginko.data.jsonDataStore
import io.github.hazymorning.ginko.sources.Place
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable

@Serializable
data class Settings(
    val liveUpdates: Boolean = true,
    val homeAssistant: HomeAssistantSettings? = null,
    val place: Place? = null,
    val lookForUpdates: Boolean = true,
    /** Whether the editor opens with the code, as it was last left. */
    val editorShowsCode: Boolean = false,
)

@Serializable
data class HomeAssistantSettings(
    val url: String,
    val encryptedToken: String,
    /** Set only when the app created the token by signing in. */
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

    suspend fun setEditorShowsCode(code: Boolean) {
        store.updateData { it.copy(editorShowsCode = code) }
    }
}
