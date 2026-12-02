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
import android.util.AndroidRuntimeException
import android.view.View
import android.view.ViewGroup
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
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.toDrawable
import androidx.core.net.toUri
import androidx.webkit.WebViewAssetLoader
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import io.github.hazymorning.ginko.R
import io.github.hazymorning.ginko.ha.HaImages
import io.github.hazymorning.ginko.template.TemplatePermissions
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** VirtualDisplay rendering; WebView.draw(Canvas) is deprecated. */
internal class RenderSession private constructor(
    val widthPx: Int,
    val heightPx: Int,
    val dark: Boolean,
    private val density: Float,
    private val imageReader: ImageReader,
    private val virtualDisplay: VirtualDisplay,
    private val presentation: Presentation,
    private val webView: WebView,
) {
    @Volatile
    private var document = ""

    @Volatile
    private var permissions = RenderPermissions()

    @Volatile
    private var appIconTargets = emptySet<String>()

    private val refused: MutableSet<String> = ConcurrentHashMap.newKeySet()

    private var unloaded: CompletableDeferred<Unit>? = null
    private val messages = mutableListOf<PageMessage>()
    private var readySignal: CompletableDeferred<ReadySignal>? = null
    private var currentToken = 0L
    private var latestImage: Image? = null
    private val imagesReceived = MutableStateFlow(0L)

    var healthy = true
        private set

    sealed interface Outcome {
        data class Captured(val bitmap: Bitmap, val report: ReadyReport) : Outcome

        data object NotReady : Outcome

        data object NoFrame : Outcome

        data object RendererGone : Outcome
    }

    sealed interface Opening {
        data class Opened(val session: RenderSession) : Opening

        data class Unavailable(val detail: String) : Opening
    }

    private sealed interface ReadySignal {
        data class Ready(val report: ReadyReport) : ReadySignal

        data object RendererGone : ReadySignal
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
        document = html
        appIconTargets = AppIconTargets.of(html)
        permissions = pagePermissions
        currentToken = token
        var signal = load(readyTimeoutMillis)
        if (signal is ReadySignal.Ready && !startedAtSize(signal.report)) signal = load(readyTimeoutMillis)
        val report =
            when (signal) {
                null -> return Outcome.NotReady
                is ReadySignal.Ready -> signal.report
                ReadySignal.RendererGone -> return Outcome.RendererGone
            }
        val bitmap = withTimeoutOrNull(CAPTURE_TIMEOUT_MILLIS) { captureFrame() } ?: return Outcome.NoFrame
        return Outcome.Captured(bitmap, report)
    }

    private suspend fun load(readyTimeoutMillis: Long): ReadySignal? {
        messages.clear()
        refused.clear()
        // All templates share one origin.
        WebStorage.getInstance().deleteOrigin(PageRequests.ORIGIN)
        clearCookies()
        awaitSize()
        val ready = CompletableDeferred<ReadySignal>()
        readySignal = ready
        webView.loadUrl(PageRequests.DOCUMENT_URL)
        return withTimeoutOrNull(readyTimeoutMillis) { ready.await() }
    }

    /** Pages loaded before the first layout see an empty viewport. */
    private suspend fun awaitSize() {
        if (webView.isLaidOut && webView.width > 0 && webView.height > 0) return
        withTimeoutOrNull(LAYOUT_TIMEOUT_MILLIS) {
            suspendCancellableCoroutine { continuation ->
                // isLaidOut is still false while listeners run.
                val listener =
                    object : View.OnLayoutChangeListener {
                        override fun onLayoutChange(
                            view: View,
                            left: Int,
                            top: Int,
                            right: Int,
                            bottom: Int,
                            oldLeft: Int,
                            oldTop: Int,
                            oldRight: Int,
                            oldBottom: Int,
                        ) {
                            if (right <= left || bottom <= top) return
                            view.removeOnLayoutChangeListener(this)
                            continuation.resume(Unit)
                        }
                    }
                webView.addOnLayoutChangeListener(listener)
                continuation.invokeOnCancellation { webView.removeOnLayoutChangeListener(listener) }
            }
        }
    }

    private fun startedAtSize(report: ReadyReport): Boolean =
        PixelMapping.viewportFits(report.viewport.width, report.viewport.height, widthPx, heightPx, density)

    suspend fun idle(): Boolean {
        readySignal?.cancel()
        permissions = RenderPermissions()
        appIconTargets = emptySet()
        val done = CompletableDeferred<Unit>()
        unloaded = done
        webView.loadUrl(BLANK_PAGE)
        return withTimeoutOrNull(UNLOAD_TIMEOUT_MILLIS) { done.await() } != null
    }

    private fun clearCookies() {
        val cookies = CookieManager.getInstance()
        val names =
            cookies
                .getCookie(PageRequests.DOCUMENT_URL)
                ?.split(';')
                ?.map { it.substringBefore('=').trim() }
                ?.filter(String::isNotEmpty)
                .orEmpty()
        // Secure is needed to expire __Host- cookies.
        for (name in names) {
            for (path in COOKIE_PATHS) cookies.setCookie(PageRequests.ORIGIN, "$name=; Max-Age=0; Path=$path; Secure")
        }
    }

    fun release() {
        readySignal?.cancel()
        imageReader.setOnImageAvailableListener(null, null)
        presentation.dismiss()
        // destroy() only after removal from the view hierarchy.
        webView.destroy()
        virtualDisplay.release()
        latestImage?.close()
        latestImage = null
        imageReader.close()
    }

    // VISUAL_STATE_CALLBACK is checked in open().
    @SuppressLint("RequiresFeature")
    private suspend fun captureFrame(): Bitmap {
        suspendCancellableCoroutine { continuation ->
            WebViewCompat.postVisualStateCallback(webView, currentToken) { continuation.resume(Unit) }
        }
        val imagesBeforeCommit =
            suspendCancellableCoroutine { continuation ->
                val callback = Runnable { continuation.resume(imagesReceived.value) }
                webView.viewTreeObserver.registerFrameCommitCallback(callback)
                continuation.invokeOnCancellation { webView.viewTreeObserver.unregisterFrameCommitCallback(callback) }
                webView.invalidate()
            }
        imagesReceived.first { it > imagesBeforeCommit }
        // An older frame may arrive first; wait for the display to settle.
        withTimeoutOrNull(SETTLE_LIMIT_MILLIS) {
            while (true) {
                val seen = imagesReceived.value
                withTimeoutOrNull(SETTLE_MILLIS) { imagesReceived.first { it > seen } } ?: break
            }
        }
        return checkNotNull(latestImage).toBitmap()
    }

    private var packed: ByteBuffer? = null

    private fun Image.toBitmap(): Bitmap {
        val plane = planes[0]
        val rowBytes = width * BYTES_PER_PIXEL
        val source = plane.buffer
        val pixels =
            if (plane.rowStride == rowBytes) {
                source
            } else {
                val target =
                    packed?.takeIf { it.capacity() == rowBytes * height }
                        ?: ByteBuffer.allocateDirect(rowBytes * height).also { packed = it }
                target.clear()
                for (row in 0 until height) {
                    source.limit(row * plane.rowStride + rowBytes)
                    source.position(row * plane.rowStride)
                    target.put(source)
                }
                target.rewind()
                target
            }
        return createBitmap(width, height).apply { copyPixelsFromBuffer(pixels) }
    }

    // WEB_MESSAGE_LISTENER is checked in open().
    @SuppressLint("RequiresFeature")
    private fun listenForReady() {
        WebViewCompat.addWebMessageListener(webView, PageDocument.BRIDGE_NAME, setOf(PageRequests.ORIGIN)) {
                _,
                message,
                _,
                isMainFrame,
                _,
            ->
            val data = message.data
            if (isMainFrame && data != null) onReady(data)
        }
    }

    // DOCUMENT_START_SCRIPT is checked in open().
    @SuppressLint("RequiresFeature")
    private fun guardPages(script: String) {
        WebViewCompat.addDocumentStartJavaScript(webView, script, setOf(PageRequests.ORIGIN))
    }

    private fun onImageAvailable(reader: ImageReader) {
        val image = reader.acquireLatestImage() ?: return
        latestImage?.close()
        latestImage = image
        imagesReceived.value += 1
    }

    private fun onReady(json: String) {
        val report =
            try {
                JSON.decodeFromString<ReadyReport>(json)
            } catch (_: SerializationException) {
                // Templates can post to the bridge too.
                return
            }
        if (report.token == currentToken) readySignal?.complete(ReadySignal.Ready(report))
    }

    private fun addMessage(message: PageMessage) {
        if (messages.size < MAX_MESSAGES) messages += message
    }

    private inner class PageClient(private val requests: PageRequests) : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = true

        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
            requests.intercept(request)

        override fun onPageFinished(view: WebView, url: String) {
            if (url == BLANK_PAGE) unloaded?.complete(Unit)
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            addMessage(
                PageMessage(PageMessage.Level.ERROR, "${error.description}: ${request.url}", request.url.toString(), 0),
            )
        }

        override fun onReceivedHttpError(
            view: WebView,
            request: WebResourceRequest,
            errorResponse: WebResourceResponse,
        ) {
            addMessage(
                PageMessage(
                    PageMessage.Level.ERROR,
                    "HTTP ${errorResponse.statusCode}: ${request.url}",
                    request.url.toString(),
                    0,
                ),
            )
        }

        // Returning false would kill the app process with the renderer.
        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            healthy = false
            readySignal?.complete(ReadySignal.RendererGone)
            return true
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
            addMessage(
                PageMessage(level, consoleMessage.message(), consoleMessage.sourceId(), consoleMessage.lineNumber()),
            )
            return true
        }
    }

    companion object {
        private const val DISPLAY_NAME = "ginko-render"

        private const val MAX_IMAGES = 3
        private const val CAPTURE_TIMEOUT_MILLIS = 3_000L
        private const val LAYOUT_TIMEOUT_MILLIS = 1_000L
        private const val SETTLE_MILLIS = 80L
        private const val SETTLE_LIMIT_MILLIS = 250L
        private const val BLANK_PAGE = "about:blank"
        private const val UNLOAD_TIMEOUT_MILLIS = 1_000L
        private val COOKIE_PATHS = listOf("/", "/widget", "/widget/", "/widget/index.html")
        private const val MAX_MESSAGES = 100
        private const val BYTES_PER_PIXEL = 4
        private val JSON = Json { ignoreUnknownKeys = true }

        @SuppressLint("SetJavaScriptEnabled") // Templates need JS; sandboxed below.
        fun open(
            context: Context,
            widthPx: Int,
            heightPx: Int,
            dark: Boolean,
            appIcons: AppIcons,
            homeAssistantImages: HaImages,
        ): Opening {
            val imageReader = ImageReader.newInstance(widthPx, heightPx, PixelFormat.RGBA_8888, MAX_IMAGES)
            var virtualDisplay: VirtualDisplay? = null
            var presentation: Presentation? = null
            var webView: WebView? = null

            fun discard() {
                presentation?.dismiss()
                webView?.destroy()
                virtualDisplay?.release()
                imageReader.close()
            }
            try {
                // No flags: a private display, which needs no MediaProjection.
                virtualDisplay =
                    context.getSystemService(DisplayManager::class.java).createVirtualDisplay(
                        DISPLAY_NAME,
                        widthPx,
                        heightPx,
                        context.resources.displayMetrics.densityDpi,
                        imageReader.surface,
                        0,
                    )
                // The theme's isLightTheme sets prefers-color-scheme.
                val theme =
                    if (dark) R.style.Theme_Ginko_Render_Dark else R.style.Theme_Ginko_Render_Light
                presentation = Presentation(context, virtualDisplay.display, theme)
                val window = checkNotNull(presentation.window)
                window.setBackgroundDrawable(Color.TRANSPARENT.toDrawable())
                window.setFormat(PixelFormat.TRANSLUCENT)
                window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                window.addFlags(WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED)
                window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)

                val view =
                    try {
                        WebView(presentation.context)
                    } catch (missing: AndroidRuntimeException) {
                        discard()
                        return Opening.Unavailable(missing.message.orEmpty())
                    }
                webView = view
                if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
                    discard()
                    return Opening.Unavailable(WebViewFeature.WEB_MESSAGE_LISTENER)
                }
                if (!WebViewFeature.isFeatureSupported(WebViewFeature.VISUAL_STATE_CALLBACK)) {
                    discard()
                    return Opening.Unavailable(WebViewFeature.VISUAL_STATE_CALLBACK)
                }
                if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                    discard()
                    return Opening.Unavailable(WebViewFeature.DOCUMENT_START_SCRIPT)
                }
                val session =
                    RenderSession(
                        widthPx,
                        heightPx,
                        dark,
                        context.resources.displayMetrics.density,
                        imageReader,
                        virtualDisplay,
                        presentation,
                        view,
                    )
                view.setBackgroundColor(Color.TRANSPARENT)
                view.isVerticalScrollBarEnabled = false
                view.isHorizontalScrollBarEnabled = false
                view.overScrollMode = View.OVER_SCROLL_NEVER
                view.settings.apply {
                    javaScriptEnabled = true
                    allowFileAccess = false
                    allowContentAccess = false
                    // 1 CSS px = 1 dp, ignoring font scale and viewport meta tags.
                    textZoom = FULL_TEXT_ZOOM
                    useWideViewPort = false
                    loadWithOverviewMode = false
                    setSupportZoom(false)
                    setGeolocationEnabled(false)
                }
                val requests =
                    PageRequests(
                        appIcons,
                        WebViewAssetLoader.AssetsPathHandler(context),
                        homeAssistantImages,
                        page = { PageRequests.Page(session.document, session.permissions, session.appIconTargets) },
                        onBlocked = { session.refused += it },
                    )
                view.webViewClient = session.PageClient(requests)
                session.guardPages(PageGuard.script(context))
                view.webChromeClient = session.PageChromeClient()
                session.listenForReady()
                imageReader.setOnImageAvailableListener(session::onImageAvailable, Handler(Looper.getMainLooper()))
                presentation.setContentView(
                    view,
                    ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
                )
                presentation.show()
                return Opening.Opened(session)
            } catch (failure: Throwable) {
                discard()
                throw failure
            }
        }

        private const val FULL_TEXT_ZOOM = 100
    }
}
