package io.github.hazymorning.ginko.ui.settings

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.hazymorning.ginko.R
import io.github.hazymorning.ginko.ui.common.BackButton
import io.github.hazymorning.ginko.ui.common.IconCircle
import io.github.hazymorning.ginko.ui.common.Loader
import io.github.hazymorning.ginko.ui.common.screenBarColors

/** The Home Assistant login page; signing in there connects the app without copying a token. */
@Composable
fun HaLoginScreen(
    url: String,
    onDone: () -> Unit,
    onBack: () -> Unit,
    viewModel: HaLoginViewModel = viewModel(factory = HaLoginViewModel.factory(url)),
) {
    val background = MaterialTheme.colorScheme.background
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.ha_login_title)) },
                // The server the password goes to, so the user can check it.
                subtitle = { Text(viewModel.server) },
                navigationIcon = { BackButton(onBack) },
                colors = screenBarColors(background),
            )
        },
    ) { padding ->
        val modifier = Modifier.fillMaxSize().padding(padding)
        when (val phase = viewModel.phase) {
            HaLoginPhase.Page -> LoginPage(viewModel, modifier)

            HaLoginPhase.Working -> Working(modifier)

            HaLoginPhase.Done -> LaunchedEffect(Unit) { onDone() }

            is HaLoginPhase.Failed -> {
                Column(
                    modifier.padding(horizontal = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    IconCircle(R.drawable.ic_error_circle, size = 64.dp)
                    Text(
                        phase.message,
                        style = MaterialTheme.typography.bodyLarge,
                        textAlign = TextAlign.Center,
                    )
                    Button(onClick = viewModel::retry) { Text(stringResource(R.string.ha_login_retry)) }
                }
            }
        }
    }
}

@Composable
private fun Working(modifier: Modifier) {
    Column(
        modifier,
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Loader(size = 36.dp)
        Text(
            stringResource(R.string.ha_login_working),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun LoginPage(viewModel: HaLoginViewModel, modifier: Modifier) {
    AndroidView(
        factory = { context -> loginWebView(context, viewModel) },
        // destroy() after the view left the hierarchy, as WebView#destroy requires.
        onRelease = WebView::destroy,
        modifier = modifier,
    )
}

// The Home Assistant login page is a web app and needs JavaScript; it gets no bridge into the app.
@SuppressLint("SetJavaScriptEnabled")
private fun loginWebView(context: Context, viewModel: HaLoginViewModel): WebView = WebView(context).apply {
    settings.javaScriptEnabled = true
    settings.domStorageEnabled = true
    settings.allowFileAccess = false
    settings.allowContentAccess = false
    webViewClient =
        object : WebViewClient() {
            // The page ends the sign-in by navigating to the redirect address with the code.
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                viewModel.onNavigation(request.url.toString(), view.url)

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame) viewModel.onPageFailed(error.description.toString())
            }

            // Without this, a crashed or killed page process would end the whole app.
            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                viewModel.onPageGone()
                return true
            }
        }
    loadUrl(viewModel.loginUrl)
}
