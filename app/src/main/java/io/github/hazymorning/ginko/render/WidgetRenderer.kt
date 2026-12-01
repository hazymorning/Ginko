package io.github.hazymorning.ginko.render

import android.content.Context
import io.github.hazymorning.ginko.ha.HaImages
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Renders HTML into bitmaps, one request at a time (the mutex is the render queue). Works from
 * any context, including workers and services without an activity.
 *
 * Opening a session (display, presentation, WebView) costs far more than a render. While renders
 * come often (live updates with the screen on, or an app screen in the foreground), idle sessions
 * are kept per size and theme, so a widget's sizes and themes each reuse their own.
 */
class WidgetRenderer(
    private val context: Context,
    private val appIcons: AppIcons,
    private val homeAssistantImages: HaImages,
) {
    private val queue = Mutex()
    private var liveUpdates = false
    private var screensVisible = false

    /** Idle sessions, least recently used first. Main thread only. */
    private val idle = LinkedHashMap<SessionKey, RenderSession>()
    private var nextToken = 1L

    private data class SessionKey(val widthPx: Int, val heightPx: Int, val dark: Boolean)

    suspend fun render(request: RenderRequest): RenderResult =
        queue.withLock { withContext(Dispatchers.Main) { renderOnMain(request) } }

    /** Live updates with the screen on: renders follow each other closely. */
    suspend fun setKeepSession(keep: Boolean) = queue.withLock {
        withContext(Dispatchers.Main) {
            liveUpdates = keep
            trimIdle()
        }
    }

    /** One of the app's screens is in the foreground, where previews render. */
    suspend fun setScreensVisible(visible: Boolean) = queue.withLock {
        withContext(Dispatchers.Main) {
            screensVisible = visible
            trimIdle()
        }
    }

    private val keepIdle: Boolean get() = liveUpdates || screensVisible

    private fun trimIdle() {
        val limit = if (keepIdle) MAX_IDLE_SESSIONS else 0
        while (idle.size > limit) {
            val oldest = idle.keys.first()
            idle.remove(oldest)?.release()
        }
    }

    private suspend fun renderOnMain(request: RenderRequest): RenderResult {
        val density = context.resources.displayMetrics.density
        val widthPx = PixelMapping.dpToPx(request.size.widthDp, density)
        val heightPx = PixelMapping.dpToPx(request.size.heightDp, density)
        val key = SessionKey(widthPx, heightPx, request.dark)
        val session =
            when (val opening = sessionFor(key)) {
                is RenderSession.Opening.Opened -> opening.session

                is RenderSession.Opening.Unavailable -> return RenderResult.Failure(
                    RenderError.WebViewUnavailable(opening.detail),
                    emptyList(),
                )
            }
        // Pages that completed or were cancelled leave a session fit for the next render; after a
        // timeout the page may still be busy, so that session is replaced.
        var reusable = false
        try {
            val token = nextToken++
            val html =
                PageDocument.compose(
                    template = request.html,
                    device = DeviceData.read(context),
                    size = request.size,
                    dark = request.dark,
                    async = request.async,
                    cssVariables = SystemColors.cssVariables(context, request.dark),
                    token = token,
                    permissions = request.permissions,
                    inspect = request.inspect,
                    data = request.data,
                    homeAssistant = request.homeAssistant,
                )
            val timeoutMillis = if (request.async) ASYNC_TIMEOUT_MILLIS else TIMEOUT_MILLIS
            return when (val outcome = session.render(html, token, timeoutMillis, request.permissions)) {
                is RenderSession.Outcome.Captured -> {
                    reusable = true
                    RenderResult.Success(
                        bitmap = outcome.bitmap,
                        elements = actionElements(outcome.report, density, widthPx, heightPx),
                        messages = session.pageMessages,
                        blocked = session.blocked(outcome.report),
                        nodes = sourceNodes(outcome.report, density, widthPx, heightPx),
                    )
                }

                RenderSession.Outcome.NotReady -> {
                    RenderResult.Failure(
                        RenderError.Timeout(timeoutMillis / MILLIS_PER_SECOND),
                        session.pageMessages,
                        session.blocked(report = null),
                    )
                }

                RenderSession.Outcome.NoFrame -> {
                    RenderResult.Failure(
                        RenderError.CaptureFailed,
                        session.pageMessages,
                        session.blocked(report = null),
                    )
                }

                RenderSession.Outcome.RendererGone -> RenderResult.Failure(
                    RenderError.RendererCrashed,
                    session.pageMessages,
                )
            }
        } catch (cancelled: CancellationException) {
            // The editor cancels its preview on every keystroke; the session itself is fine.
            reusable = true
            throw cancelled
        } finally {
            // Also after cancellation: the session must be idled or released either way.
            withContext(NonCancellable) {
                if (keepIdle && reusable && session.healthy && session.idle()) {
                    idle[key] = session
                    trimIdle()
                } else {
                    session.release()
                }
            }
        }
    }

    private fun sessionFor(key: SessionKey): RenderSession.Opening {
        // A renderer process that died while the session was idle leaves an unusable WebView.
        val kept = idle.remove(key)
        if (kept != null && kept.healthy) return RenderSession.Opening.Opened(kept)
        kept?.release()
        return RenderSession.open(context, key.widthPx, key.heightPx, key.dark, appIcons, homeAssistantImages)
    }

    private fun actionElements(report: ReadyReport, density: Float, widthPx: Int, heightPx: Int): List<ActionElement> =
        report.elements.mapNotNull { element ->
            PixelMapping
                .cssRectToPx(element.x, element.y, element.width, element.height, density, widthPx, heightPx)
                ?.let { bounds -> ActionElement(bounds, element.label, element.data) }
        }

    private fun sourceNodes(report: ReadyReport, density: Float, widthPx: Int, heightPx: Int): List<SourceNode> =
        report.nodes.mapNotNull { node ->
            PixelMapping
                .cssRectToPx(node.x, node.y, node.width, node.height, density, widthPx, heightPx)
                ?.let { bounds -> SourceNode(node.source, node.parent.takeIf { it >= 0 }, bounds, node.inline) }
        }

    private companion object {
        const val TIMEOUT_MILLIS = 5_000L
        const val ASYNC_TIMEOUT_MILLIS = 10_000L
        const val MILLIS_PER_SECOND = 1_000L

        /** Two sizes in two themes: everything one widget needs. */
        const val MAX_IDLE_SESSIONS = 4
    }
}
