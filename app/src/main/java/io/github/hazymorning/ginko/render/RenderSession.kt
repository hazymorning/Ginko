package io.github.hazymorning.ginko.render

import android.annotation.SuppressLint
import android.app.Presentation
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.AndroidRuntimeException
import android.view.Display
import android.view.Surface
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.WindowManager
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.annotation.VisibleForTesting
import androidx.core.graphics.applyCanvas
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.toDrawable
import androidx.core.net.toUri
import androidx.core.view.doOnNextLayout
import androidx.webkit.WebMessageCompat
import androidx.webkit.WebViewAssetLoader
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import io.github.hazymorning.ginko.R
import io.github.hazymorning.ginko.data.ForwardCompatibleJson
import io.github.hazymorning.ginko.ha.HaImages
import io.github.hazymorning.ginko.template.TemplatePermissions
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerializationException

internal class RenderSession private constructor(
    private val widthPx: Int,
    private val heightPx: Int,
    private val density: Float,
    private val frames: Frames,
    @get:VisibleForTesting internal val virtualDisplay: VirtualDisplay,
    private val displayEvents: DisplayEvents,
    private val presentation: Presentation,
    private val webView: WebView,
) {
    @Volatile
    private var page = PageRequests.Page()

    private val refused: MutableSet<String> = ConcurrentHashMap.newKeySet()

    private var unloaded: CompletableDeferred<Unit>? = null
    private val messages = mutableListOf<PageMessage>()
    private var ready: CompletableDeferred<ReadyReport?>? = null
    private var currentToken = 0L
    private var windowDraws = 0

    var healthy = true
        private set

    var trace = Trace()
        private set

    data class Trace(
        val readyMillis: Long? = null,
        val captureMillis: Long? = null,
        val windowDraws: Int = 0,
        val frames: Int = 0,
        val displayState: Int = Display.STATE_UNKNOWN,
        val displayPaused: Boolean = false,
        val displayStopped: Boolean = false,
    )

    sealed interface Outcome {
        data class Captured(val bitmap: Bitmap, val report: ReadyReport, val direct: Boolean) : Outcome

        data class Failed(val error: RenderError) : Outcome
    }

    sealed interface Opening {
        data class Opened(val session: RenderSession) : Opening

        data class Unavailable(val detail: String) : Opening
    }

    val pageMessages: List<PageMessage> get() = messages.toList()

    fun blocked(report: ReadyReport?): Set<String> = refused +
        report
            ?.blocked
            .orEmpty()
            .mapNotNull { TemplatePermissions.hostOf(it.toUri())?.let(TemplatePermissions::internet) }

    suspend fun render(
        html: String,
        token: Long,
        readyTimeoutMillis: Long,
        pagePermissions: RenderPermissions,
    ): Outcome {
        trace = Trace()
        if (!healthy) return Outcome.Failed(RenderError.RendererCrashed)
        currentToken = token
        val loading = SystemClock.uptimeMillis()
        var report = load(html, pagePermissions, readyTimeoutMillis)
        if (report != null && !startedAtSize(report)) report = load(html, pagePermissions, readyTimeoutMillis)
        if (!healthy) return Outcome.Failed(RenderError.RendererCrashed)
        if (report == null) return Outcome.Failed(RenderError.Timeout(readyTimeoutMillis / MILLIS_PER_SECOND))
        trace = Trace(readyMillis = SystemClock.uptimeMillis() - loading)
        return capture(report)
    }

    private suspend fun load(html: String, permissions: RenderPermissions, timeoutMillis: Long): ReadyReport? {
        messages.clear()
        refused.clear()
        forgetPreviousTemplate()
        awaitSize()
        val reported = CompletableDeferred<ReadyReport?>()
        ready = reported
        page = PageRequests.Page(html, permissions, AppIconTargets.of(html), SystemClock.uptimeMillis() + timeoutMillis)
        webView.loadUrl(PageRequests.DOCUMENT_URL)
        return withTimeoutOrNull(timeoutMillis) { reported.await() }
    }

    /** All templates share one origin, but none may read what another one stored. */
    private fun forgetPreviousTemplate() {
        WebStorage.getInstance().deleteOrigin(PageRequests.ORIGIN)
        val cookies = CookieManager.getInstance()
        for (cookie in cookies.getCookie(PageRequests.DOCUMENT_URL)?.split(';').orEmpty()) {
            for (path in COOKIE_PATHS) cookies.setCookie(PageRequests.ORIGIN, "$cookie; Max-Age=0; Path=$path; Secure")
        }
    }

    private suspend fun awaitSize() {
        withTimeoutOrNull(LAYOUT_TIMEOUT_MILLIS) {
            while (webView.width == 0 || webView.height == 0) {
                suspendCancellableCoroutine { continuation -> webView.doOnNextLayout { continuation.resume(Unit) } }
            }
        }
    }

    private fun startedAtSize(report: ReadyReport): Boolean =
        PixelMapping.viewportFits(report.viewport.width, report.viewport.height, widthPx, heightPx, density)

    suspend fun idle(): Boolean {
        ready?.cancel()
        page = PageRequests.Page()
        val done = CompletableDeferred<Unit>()
        unloaded = done
        webView.loadUrl(BLANK_PAGE)
        return withTimeoutOrNull(UNLOAD_TIMEOUT_MILLIS) { done.await() } != null
    }

    suspend fun endSharedRendererIfStuck(): Boolean {
        if (!healthy) return false
        val answered =
            withTimeoutOrNull(PROBE_TIMEOUT_MILLIS) {
                suspendCancellableCoroutine { continuation ->
                    webView.evaluateJavascript("0") { continuation.resume(Unit) }
                }
            }
        return answered == null && webView.webViewRenderProcess?.terminate() == true
    }

    fun release() {
        ready?.cancel()
        close(presentation, webView, virtualDisplay, frames)
    }

    @OptIn(FlowPreview::class)
    @SuppressLint("RequiresFeature")
    private suspend fun capture(report: ReadyReport): Outcome {
        val started = SystemClock.uptimeMillis()
        val drawsBefore = windowDraws
        val framesBefore = frames.received.value
        var visible = false
        var framesWhenDrawn = Long.MAX_VALUE
        withTimeoutOrNull(CAPTURE_TIMEOUT_MILLIS) {
            suspendCancellableCoroutine { continuation ->
                WebViewCompat.postVisualStateCallback(webView, currentToken) { continuation.resume(Unit) }
            }
            visible = true
            redraw()
            framesWhenDrawn = frames.received.value
            while (withTimeoutOrNull(REDRAW_MILLIS) { frames.received.first { it > framesWhenDrawn } } == null) redraw()
            withTimeoutOrNull(SETTLE_LIMIT_MILLIS) { frames.received.debounce(SETTLE_MILLIS).first() }
        }
        val image = frames.latest?.takeIf { frames.received.value > framesWhenDrawn }
        val outcome =
            when {
                !healthy -> Outcome.Failed(RenderError.RendererCrashed)

                image != null -> Outcome.Captured(image.toBitmap(), report, direct = false)

                !visible -> Outcome.Failed(RenderError.NotDrawn)

                else ->
                    drawDirectly()?.let { Outcome.Captured(it, report, direct = true) }
                        ?: Outcome.Failed(RenderError.CaptureFailed)
            }
        trace =
            trace.copy(
                captureMillis = SystemClock.uptimeMillis() - started,
                windowDraws = windowDraws - drawsBefore,
                frames = (frames.received.value - framesBefore).toInt(),
                displayState = virtualDisplay.display.state,
                displayPaused = displayEvents.paused,
                displayStopped = displayEvents.stopped,
            )
        return outcome
    }

    private fun drawDirectly(): Bitmap? {
        if (!webView.isLaidOut) return null
        return createBitmap(widthPx, heightPx).applyCanvas {
            translate(-webView.scrollX.toFloat(), -webView.scrollY.toFloat())
            webView.draw(this)
        }
    }

    private suspend fun redraw() {
        suspendCancellableCoroutine { continuation ->
            webView.invalidate()
            webView.postOnAnimation { continuation.resume(Unit) }
        }
    }

    private fun Image.toBitmap(): Bitmap {
        val plane = planes.single()
        val padded = createBitmap(plane.rowStride / plane.pixelStride, height)
        padded.copyPixelsFromBuffer(plane.buffer)
        return if (padded.width == width) padded else Bitmap.createBitmap(padded, 0, 0, width, height)
    }

    private fun onReady(json: String) {
        val report =
            try {
                ForwardCompatibleJson.decodeFromString<ReadyReport>(json)
            } catch (_: SerializationException) {
                return
            }
        if (report.token == currentToken) ready?.complete(report)
    }

    private fun addMessage(level: PageMessage.Level, text: String, line: Int = 0) {
        if (messages.size < MAX_MESSAGES) messages += PageMessage(level, text, line)
    }

    @SuppressLint("SetJavaScriptEnabled", "RequiresFeature")
    private suspend fun prepare(context: Context, appIcons: AppIcons, homeAssistantImages: HaImages) {
        webView.setBackgroundColor(Color.TRANSPARENT)
        webView.isVerticalScrollBarEnabled = false
        webView.isHorizontalScrollBarEnabled = false
        webView.overScrollMode = View.OVER_SCROLL_NEVER
        webView.settings.apply {
            javaScriptEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            // 1 CSS px is 1 dp, whatever the font scale and the template's viewport meta tag say.
            textZoom = FULL_TEXT_ZOOM
            useWideViewPort = false
            loadWithOverviewMode = false
            setSupportZoom(false)
            setGeolocationEnabled(false)
            offscreenPreRaster = true
        }
        webView.webViewClient =
            PageClient(
                PageRequests(
                    appIcons,
                    WebViewAssetLoader.AssetsPathHandler(context),
                    homeAssistantImages,
                    page = ::page,
                    onBlocked = { refused += it },
                ),
            )
        webView.webChromeClient = PageChromeClient()
        val ownPages = setOf(PageRequests.ORIGIN)
        WebViewCompat.addDocumentStartJavaScript(webView, PageGuard.script(context), ownPages)
        WebViewCompat.addWebMessageListener(webView, BRIDGE_NAME, ownPages) { _, message, _, isMainFrame, _ ->
            if (isMainFrame && message.type == WebMessageCompat.TYPE_STRING) message.data?.let(::onReady)
        }
        webView.viewTreeObserver.addOnDrawListener { windowDraws++ }
        presentation.setContentView(webView)
        presentation.show()
        warmUpWithBlankPage()
    }

    private suspend fun warmUpWithBlankPage() {
        idle()
        withTimeoutOrNull(REDRAW_MILLIS) { redraw() }
    }

    private inner class PageClient(private val requests: PageRequests) : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = true

        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
            requests.intercept(request)

        override fun onPageFinished(view: WebView, url: String) {
            if (url == BLANK_PAGE) unloaded?.complete(Unit)
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) =
            addFailedRequest(error.description, request)

        override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) =
            addFailedRequest("HTTP ${response.statusCode}", request)

        private fun addFailedRequest(reason: CharSequence, request: WebResourceRequest) =
            addMessage(PageMessage.Level.ERROR, "$reason: ${request.url}")

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            healthy = false
            ready?.complete(null)
            return KEEP_APP_RUNNING
        }
    }

    private inner class PageChromeClient : WebChromeClient() {
        override fun onConsoleMessage(consoleMessage: ConsoleMessage): Boolean {
            val level =
                when (consoleMessage.messageLevel()) {
                    ConsoleMessage.MessageLevel.ERROR -> PageMessage.Level.ERROR
                    ConsoleMessage.MessageLevel.WARNING -> PageMessage.Level.WARNING
                    else -> PageMessage.Level.LOG
                }
            val fromTemplate = consoleMessage.sourceId() == PageRequests.DOCUMENT_URL
            addMessage(level, consoleMessage.message(), if (fromTemplate) consoleMessage.lineNumber() else 0)
            return true
        }
    }

    private class Frames(private val reader: ImageReader, handler: Handler) {
        val surface: Surface get() = reader.surface
        var latest: Image? = null
            private set
        val received = MutableStateFlow(0L)

        init {
            reader.setOnImageAvailableListener({ take() }, handler)
        }

        private fun take() {
            val image = reader.acquireLatestImage() ?: return
            latest?.close()
            latest = image
            received.value += 1
        }

        fun close() {
            reader.setOnImageAvailableListener(null, null)
            latest?.close()
            latest = null
            reader.close()
        }
    }

    private class DisplayEvents : VirtualDisplay.Callback() {
        var paused = false
        var stopped = false

        override fun onPaused() {
            paused = true
        }

        override fun onResumed() {
            paused = false
        }

        override fun onStopped() {
            stopped = true
        }
    }

    companion object {
        private const val DISPLAY_NAME = "ginko-render"
        private const val BRIDGE_NAME = "ginkoBridge"
        private val REQUIRED_FEATURES =
            listOf(
                WebViewFeature.WEB_MESSAGE_LISTENER,
                WebViewFeature.VISUAL_STATE_CALLBACK,
                WebViewFeature.DOCUMENT_START_SCRIPT,
            )

        private const val MAX_IMAGES = 3
        private const val CAPTURE_TIMEOUT_MILLIS = 3_000L
        private const val REDRAW_MILLIS = 250L
        private const val LAYOUT_TIMEOUT_MILLIS = 1_000L
        private const val SETTLE_MILLIS = 80L
        private const val SETTLE_LIMIT_MILLIS = 250L
        private const val BLANK_PAGE = "about:blank"
        private const val UNLOAD_TIMEOUT_MILLIS = 1_000L
        private const val PROBE_TIMEOUT_MILLIS = 1_000L
        private const val MILLIS_PER_SECOND = 1_000L
        private val COOKIE_PATHS = listOf("/", "/widget", "/widget/", "/widget/index.html")
        private const val MAX_MESSAGES = 100
        private const val FULL_TEXT_ZOOM = 100
        private const val KEEP_APP_RUNNING = true

        suspend fun open(
            context: Context,
            widthPx: Int,
            heightPx: Int,
            dark: Boolean,
            appIcons: AppIcons,
            homeAssistantImages: HaImages,
        ): Opening {
            val main = Handler(Looper.getMainLooper())
            val frames = Frames(ImageReader.newInstance(widthPx, heightPx, PixelFormat.RGBA_8888, MAX_IMAGES), main)
            val displayEvents = DisplayEvents()
            val metrics = context.resources.displayMetrics
            var virtualDisplay: VirtualDisplay? = null
            var presentation: Presentation? = null
            var webView: WebView? = null
            var opened = false
            try {
                // No flags: a private display that no other app can see.
                virtualDisplay =
                    context.getSystemService(DisplayManager::class.java).createVirtualDisplay(
                        DISPLAY_NAME,
                        widthPx,
                        heightPx,
                        metrics.densityDpi,
                        frames.surface,
                        0,
                        displayEvents,
                        main,
                    )
                presentation = transparentPresentation(context, virtualDisplay.display, dark)
                webView =
                    try {
                        WebView(presentation.context)
                    } catch (missing: AndroidRuntimeException) {
                        return Opening.Unavailable(missing.message.orEmpty())
                    }
                val missing = REQUIRED_FEATURES.firstOrNull { !WebViewFeature.isFeatureSupported(it) }
                if (missing != null) return Opening.Unavailable(missing)
                val session =
                    RenderSession(
                        widthPx,
                        heightPx,
                        metrics.density,
                        frames,
                        virtualDisplay,
                        displayEvents,
                        presentation,
                        webView,
                    )
                session.prepare(context, appIcons, homeAssistantImages)
                opened = true
                return Opening.Opened(session)
            } finally {
                if (!opened) close(presentation, webView, virtualDisplay, frames)
            }
        }

        private fun transparentPresentation(context: Context, display: Display, dark: Boolean): Presentation {
            val theme = if (dark) R.style.Theme_Ginko_Render_Dark else R.style.Theme_Ginko_Render_Light
            return Presentation(context, display, theme).apply {
                checkNotNull(window).apply {
                    setBackgroundDrawable(Color.TRANSPARENT.toDrawable())
                    setFormat(PixelFormat.TRANSLUCENT)
                    clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                    addFlags(WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED)
                    setLayout(MATCH_PARENT, MATCH_PARENT)
                }
            }
        }

        private fun close(
            presentation: Presentation?,
            webView: WebView?,
            virtualDisplay: VirtualDisplay?,
            frames: Frames,
        ) {
            presentation?.dismiss()
            webView?.destroy()
            virtualDisplay?.release()
            frames.close()
        }
    }
}
