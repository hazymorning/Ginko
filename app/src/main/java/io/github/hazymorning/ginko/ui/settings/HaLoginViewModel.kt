package io.github.hazymorning.ginko.ui.settings

import android.app.Application
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.hazymorning.ginko.R
import io.github.hazymorning.ginko.graph
import io.github.hazymorning.ginko.ha.HaErrorText
import io.github.hazymorning.ginko.ha.HaLoginPage
import io.github.hazymorning.ginko.ha.HaResult
import io.github.hazymorning.ginko.ha.LocalNetwork
import io.github.hazymorning.ginko.update.RenderWorker
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

sealed interface HaLoginPhase {
    /** The Home Assistant login page is shown. */
    data object Page : HaLoginPhase

    data object Working : HaLoginPhase

    data object Done : HaLoginPhase

    data class Failed(val message: String) : HaLoginPhase
}

/** Signs in on the Home Assistant login page and stores the token it leads to. */
class HaLoginViewModel(private val application: Application, url: String) : ViewModel() {
    private val graph = application.graph
    private val baseUrl = url.toHttpUrlOrNull()?.let(HaLoginPage::root)

    /** Ties the redirect to this sign-in, so no other page can complete it. */
    private val state = UUID.randomUUID().toString()

    val loginUrl: String = baseUrl?.let { HaLoginPage.authorizeUrl(it, state).toString() }.orEmpty()

    /** The server the password goes to, shown above the page so the user can check it. */
    val server: String =
        baseUrl
            ?.let {
                if (it.port ==
                    HttpUrl.defaultPort(it.scheme)
                ) {
                    it.host
                } else {
                    "${it.host}:${it.port}"
                }
            }.orEmpty()

    var phase by mutableStateOf(
        if (baseUrl == null) {
            HaLoginPhase.Failed(application.getString(R.string.settings_ha_invalid_url))
        } else {
            HaLoginPhase.Page
        },
    )
        private set

    /**
     * True if the page must not load [target]: the end of the sign-in, and any address outside
     * the chosen server (a page elsewhere could ask for the password). [pageUrl] is where the login
     * page ended up, for example after Home Assistant redirected http to https on the same host;
     * the code belongs to that server, so it is redeemed and stored there.
     */
    fun onNavigation(target: String, pageUrl: String?): Boolean {
        val result = HaLoginPage.resultOf(target, state) ?: return !onChosenServer(target)
        when (result) {
            is HaLoginPage.Result.Code -> {
                val server = pageUrl?.toHttpUrlOrNull()?.let(HaLoginPage::root) ?: baseUrl
                if (server != null && pageUrl?.let(::onChosenServer) != false) finish(server, result.code)
            }

            HaLoginPage.Result.Cancelled -> {
                phase =
                    HaLoginPhase.Failed(application.getString(R.string.ha_login_cancelled))
            }
        }
        return true
    }

    private fun onChosenServer(url: String): Boolean = url.toHttpUrlOrNull()?.host == baseUrl?.host

    fun onPageFailed(description: String) {
        phase = HaLoginPhase.Failed(application.getString(R.string.ha_error_unreachable, description))
    }

    fun onPageGone() {
        phase = HaLoginPhase.Failed(application.getString(R.string.ha_login_page_gone))
    }

    fun retry() {
        if (baseUrl != null) phase = HaLoginPhase.Page
    }

    private fun finish(server: HttpUrl, code: String) {
        phase = HaLoginPhase.Working
        // In the app scope: pressing back must not stop the sign-in between creating the token in
        // Home Assistant and storing it here.
        graph.scope.launch {
            val insecure = withContext(Dispatchers.IO) { !server.isHttps && !LocalNetwork.isLocal(server.host) }
            if (insecure) {
                phase = HaLoginPhase.Failed(application.getString(R.string.settings_ha_sign_in_insecure))
                return@launch
            }
            val result = graph.homeAssistant.signIn(server, code, clientName())
            phase =
                when (result) {
                    is HaResult.Ok -> {
                        // Widgets that waited for Home Assistant render now.
                        RenderWorker.enqueue(application, widgetIds = null, force = true)
                        graph.scheduler.reconcile()
                        HaLoginPhase.Done
                    }

                    is HaResult.Failed -> HaLoginPhase.Failed(HaErrorText.of(application, result.error))
                }
        }
    }

    /** Names the token in the Home Assistant profile; Home Assistant requires each name only once. */
    private fun clientName(): String {
        val time = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))
        return application.getString(R.string.ha_login_token_name, Build.MODEL, time)
    }

    companion object {
        fun factory(url: String) = viewModelFactory {
            initializer { HaLoginViewModel(checkNotNull(this[APPLICATION_KEY]), url) }
        }
    }
}
