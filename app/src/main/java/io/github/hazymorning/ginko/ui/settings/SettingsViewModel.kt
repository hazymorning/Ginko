package io.github.hazymorning.ginko.ui.settings

import android.app.Application
import androidx.annotation.StringRes
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.hazymorning.ginko.R
import io.github.hazymorning.ginko.appupdate.UpdateState
import io.github.hazymorning.ginko.graph
import io.github.hazymorning.ginko.ha.DiscoveredServer
import io.github.hazymorning.ginko.ha.HaConnection
import io.github.hazymorning.ginko.ha.HaDiscovery
import io.github.hazymorning.ginko.ha.HaErrorText
import io.github.hazymorning.ginko.ha.HaHttp
import io.github.hazymorning.ginko.ha.HaLoginPage
import io.github.hazymorning.ginko.ha.HaResult
import io.github.hazymorning.ginko.ha.TokenCipher
import io.github.hazymorning.ginko.render.forgetBrowsingData
import io.github.hazymorning.ginko.settings.Settings
import io.github.hazymorning.ginko.sources.Place
import io.github.hazymorning.ginko.sources.PlaceSearch
import io.github.hazymorning.ginko.sources.ReceivedValues
import io.github.hazymorning.ginko.ui.common.whileShown
import io.github.hazymorning.ginko.update.RenderWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

sealed interface PlaceSearchState {
    data object Idle : PlaceSearchState

    data object Searching : PlaceSearchState

    data class Found(val places: List<Place>) : PlaceSearchState

    data class Failed(val message: String) : PlaceSearchState
}

sealed interface HomeAssistantStatus {
    data object Idle : HomeAssistantStatus

    data object Working : HomeAssistantStatus

    data class Done(val message: String) : HomeAssistantStatus

    data class Failed(val message: String) : HomeAssistantStatus
}

enum class NetworkAction(val start: (SettingsViewModel) -> Unit) {
    DISCOVER(SettingsViewModel::discover),
    SIGN_IN(SettingsViewModel::prepareSignIn),
    TEST(SettingsViewModel::test),
    SAVE(SettingsViewModel::save),
}

class SettingsViewModel(private val application: Application) : ViewModel() {
    private val graph = application.graph

    val settings: StateFlow<Settings> =
        graph.settings.settings.whileShown(viewModelScope, Settings())

    val liveServiceBlocked: StateFlow<Boolean> = graph.scheduler.liveServiceBlocked

    val received: StateFlow<ReceivedValues> = graph.receivedValues.values.whileShown(viewModelScope, ReceivedValues())

    val update: StateFlow<UpdateState> = graph.updates.state

    fun diagnosticInfo(): String = DiagnosticInfo.text(application, received.value, graph.renderer.log.entries())

    var url by mutableStateOf("")

    val token = TextFieldState()
    var status by mutableStateOf<HomeAssistantStatus>(HomeAssistantStatus.Idle)
        private set

    var insecure by mutableStateOf(false)
        private set
    var storedTokenUnreadable by mutableStateOf(false)
        private set

    var servers by mutableStateOf<List<DiscoveredServer>>(emptyList())
        private set
    var discoveryState by mutableStateOf(DiscoveryState.Idle)
        private set
    private var searchJob: Job? = null

    var tokenEntry by mutableStateOf(false)

    var signInTarget by mutableStateOf<String?>(null)
        private set

    var placeQuery by mutableStateOf("")
        private set
    var placeSearch by mutableStateOf<PlaceSearchState>(PlaceSearchState.Idle)
        private set

    var locating by mutableStateOf(false)
        private set
    private var placeJob: Job? = null

    init {
        viewModelScope.launch {
            val stored = graph.settings.current().homeAssistant
            if (stored == null) {
                if (!needsLocalNetworkPermission(NetworkAction.DISCOVER)) discover()
                return@launch
            }
            url = stored.url
            storedTokenUnreadable = decrypt(stored.encryptedToken) == null
        }
    }

    fun searchPlace(query: String) {
        placeQuery = query
        placeJob?.cancel()
        val text = query.trim()
        if (text.length < MIN_PLACE_QUERY) {
            placeSearch = PlaceSearchState.Idle
            return
        }
        placeJob =
            viewModelScope.launch {
                delay(PLACE_SEARCH_DELAY_MILLIS)
                placeSearch = PlaceSearchState.Searching
                placeSearch =
                    when (val result = graph.placeSearch.search(text)) {
                        is PlaceSearch.Result.Found -> PlaceSearchState.Found(result.places)
                        PlaceSearch.Result.Offline -> placeFailed(R.string.place_offline)
                        is PlaceSearch.Result.Failed -> placeFailed(R.string.place_failed)
                    }
            }
    }

    fun choosePlace(place: Place?) {
        placeJob?.cancel()
        placeQuery = ""
        placeSearch = PlaceSearchState.Idle
        graph.scope.launch {
            graph.settings.setPlace(place)
            RenderWorker.enqueue(application, widgetIds = null, force = false)
            graph.weather.forgetAllBut(place)
        }
    }

    fun useCurrentLocation(onFound: () -> Unit) {
        if (locating) return
        locating = true
        viewModelScope.launch {
            val place = graph.placeSearch.currentPlace(application)
            locating = false
            if (place == null) {
                placeSearch = placeFailed(R.string.place_location_failed)
            } else {
                choosePlace(place)
                onFound()
            }
        }
    }

    fun locationDenied() {
        placeSearch = placeFailed(R.string.place_location_denied)
    }

    private fun placeFailed(@StringRes reason: Int) = PlaceSearchState.Failed(application.getString(reason))

    fun setLiveUpdates(enabled: Boolean) {
        graph.scope.launch {
            graph.settings.setLiveUpdates(enabled)
            graph.scheduler.reconcile()
        }
    }

    fun setLookForUpdates(enabled: Boolean) {
        graph.scope.launch { graph.settings.setLookForUpdates(enabled) }
    }

    fun checkForUpdate() = graph.updates.checkNow()

    fun installUpdate(update: UpdateState.Available) = graph.updates.install(update)

    suspend fun needsLocalNetworkPermission(action: NetworkAction): Boolean {
        if (action == NetworkAction.DISCOVER) return !graph.localNetwork.permitted()
        val host = url.trim().toHttpUrlOrNull()?.host ?: return false
        return withContext(Dispatchers.IO) { graph.localNetwork.isBlocked(host) }
    }

    fun test() {
        viewModelScope.launch {
            val connection = connectionOrReport() ?: return@launch
            status = HomeAssistantStatus.Working
            status =
                when (val result = graph.homeAssistant.check(connection)) {
                    is HaResult.Ok -> HomeAssistantStatus.Done(application.getString(R.string.settings_ha_ok))
                    is HaResult.Failed -> HomeAssistantStatus.Failed(HaErrorText.of(application, result.error))
                }
        }
    }

    fun save() {
        viewModelScope.launch {
            val connection = connectionOrReport() ?: return@launch
            graph.homeAssistant.store(HaLoginPage.root(connection.baseUrl), connection.token, userName = null)
            token.clearText()
            storedTokenUnreadable = false
            status = HomeAssistantStatus.Done(application.getString(R.string.settings_ha_saved))
            graph.homeAssistantConfigured()
        }
    }

    fun signOut() {
        graph.scope.launch {
            status = HomeAssistantStatus.Working
            val revoked = graph.homeAssistant.signOut()
            forgetBrowsingData(application)
            token.clearText()
            insecure = false
            tokenEntry = false
            if (revoked) status = HomeAssistantStatus.Idle else fail(R.string.settings_ha_not_revoked)
            graph.homeAssistantConfigured()
        }
    }

    fun prepareSignIn() {
        val server = enteredUrl() ?: return
        viewModelScope.launch {
            if (HaHttp.isInsecure(server)) {
                fail(R.string.settings_ha_sign_in_insecure)
            } else {
                status = HomeAssistantStatus.Idle
                signInTarget = HaLoginPage.root(server).toString()
            }
        }
    }

    fun signInOpened() {
        signInTarget = null
    }

    fun select(server: DiscoveredServer) {
        url = server.url
        status = HomeAssistantStatus.Idle
    }

    fun discover() {
        if (searchJob?.isActive == true) return
        searchJob =
            viewModelScope.launch {
                discoveryState = DiscoveryState.Running
                var failed = false
                withTimeoutOrNull(SEARCH_MILLIS) {
                    graph.homeAssistantDiscovery
                        .servers()
                        .catch { error ->
                            if (error !is HaDiscovery.DiscoveryFailed) throw error
                            failed = true
                        }.collect { found ->
                            servers = found
                            if (url.isBlank() && found.size == 1) url = found.single().url
                        }
                }
                discoveryState = if (failed) DiscoveryState.Failed else DiscoveryState.Done
            }
    }

    private suspend fun connectionOrReport(): HaConnection? {
        val baseUrl = enteredUrl() ?: return null
        insecure = HaHttp.isInsecure(baseUrl)
        if (insecure) return fail(R.string.settings_ha_insecure)
        val stored = graph.settings.current().homeAssistant
        val secret =
            token.text.toString().trim().ifEmpty { stored?.let { decrypt(it.encryptedToken) }.orEmpty() }
        return when {
            secret.isEmpty() -> fail(R.string.settings_ha_token_missing)
            secret.any { it !in VISIBLE_ASCII } -> fail(R.string.settings_ha_token_invalid)
            else -> HaConnection(baseUrl, secret)
        }
    }

    private fun enteredUrl(): HttpUrl? = url.trim().toHttpUrlOrNull() ?: fail(R.string.settings_ha_invalid_url)

    private fun fail(@StringRes reason: Int): Nothing? {
        status = HomeAssistantStatus.Failed(application.getString(reason))
        return null
    }

    private suspend fun decrypt(encrypted: String): String? =
        withContext(Dispatchers.IO) { TokenCipher.decrypt(encrypted) }

    enum class DiscoveryState { Idle, Running, Done, Failed }

    companion object {
        private const val PLACE_SEARCH_DELAY_MILLIS = 400L
        private const val MIN_PLACE_QUERY = 2
        private const val SEARCH_MILLIS = 15_000L
        private val VISIBLE_ASCII = '!'..'~'

        val Factory = viewModelFactory { initializer { SettingsViewModel(checkNotNull(this[APPLICATION_KEY])) } }
    }
}
