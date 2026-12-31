package io.github.hazymorning.ginko.render

import android.content.Context
import io.github.hazymorning.ginko.ha.HaImages
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class WidgetRenderer(
    private val context: Context,
    private val appIcons: AppIcons,
    private val homeAssistantImages: HaImages,
    private val device: () -> DeviceData = { DeviceData.read(context) },
) {
    private val queue = Mutex()
    private var liveUpdates = false
    private var screensVisible = false

    private val idle = LinkedHashMap<SessionKey, RenderSession>()
    private var nextToken = 1L

    internal val log = RenderLog()

    private data class SessionKey(val widthPx: Int, val heightPx: Int, val dark: Boolean)

    suspend fun render(request: RenderRequest): RenderResult = queue.withLock {
        val token = nextToken++
        val html =
            withContext(Dispatchers.Default) {
                PageDocument.compose(request, device(), SystemColors.cssVariables(context, request.dark), token)
            }
        withContext(Dispatchers.Main) { renderOnMain(request, token, html) }
    }

    suspend fun setLiveUpdates(running: Boolean) = keepIdleSessions { liveUpdates = running }

    suspend fun setScreensVisible(visible: Boolean) = keepIdleSessions { screensVisible = visible }

    private suspend fun keepIdleSessions(change: () -> Unit) = queue.withLock {
        withContext(Dispatchers.Main) {
            change()
            trimIdle()
        }
    }

    private val keepIdle: Boolean get() = liveUpdates || screensVisible

    private fun trimIdle(limit: Int = if (keepIdle) MAX_IDLE_SESSIONS else 0) {
        while (idle.size > limit) idle.remove(idle.keys.first())?.release()
    }

    private suspend fun renderOnMain(request: RenderRequest, token: Long, html: String): RenderResult {
        val density = context.resources.displayMetrics.density
        val key =
            SessionKey(
                PixelMapping.dpToPx(request.size.widthDp, density),
                PixelMapping.dpToPx(request.size.heightDp, density),
                request.dark,
            )
        val reused = idle[key]?.healthy == true
        var session: RenderSession? = null
        var reusable = false

        fun record(direct: Boolean = false, error: RenderError? = null, unexpected: RuntimeException? = null) = log.add(
            RenderLog.Entry(
                System.currentTimeMillis(),
                key.widthPx,
                key.heightPx,
                key.dark,
                reused,
                session?.trace ?: RenderSession.Trace(),
                direct,
                error,
                unexpected?.javaClass?.name,
            ),
        )
        try {
            session =
                when (val opening = sessionFor(key)) {
                    is RenderSession.Opening.Opened -> opening.session

                    is RenderSession.Opening.Unavailable -> {
                        val error = RenderError.WebViewUnavailable(opening.detail)
                        record(error = error)
                        return RenderResult.Failure(error, emptyList())
                    }
                }
            val timeoutMillis = if (request.async) ASYNC_TIMEOUT_MILLIS else TIMEOUT_MILLIS
            val outcome = session.render(html, token, timeoutMillis, request.permissions)
            val messages = session.pageMessages.map { it.copy(line = request.document.lineInTemplate(it.line)) }
            return when (outcome) {
                is RenderSession.Outcome.Captured -> {
                    record(direct = outcome.direct)
                    reusable = true
                    success(outcome, session, messages, density)
                }

                is RenderSession.Outcome.Failed -> {
                    record(error = outcome.error)
                    RenderResult.Failure(outcome.error, messages, session.blocked(report = null))
                }
            }
        } catch (cancelled: CancellationException) {
            reusable = true
            throw cancelled
        } catch (unexpected: RuntimeException) {
            record(unexpected = unexpected)
            throw unexpected
        } finally {
            session?.let { used -> withContext(NonCancellable) { putBack(key, used, reusable) } }
        }
    }

    private suspend fun sessionFor(key: SessionKey): RenderSession.Opening {
        val kept = idle.remove(key)
        if (kept != null && kept.healthy) return RenderSession.Opening.Opened(kept)
        kept?.release()
        val opening = open(key)
        if (opening !is RenderSession.Opening.Opened || opening.session.healthy) return opening
        // Between two sessions nothing holds the shared renderer, and Android may end it while the next one opens.
        opening.session.release()
        return open(key)
    }

    private suspend fun open(key: SessionKey) =
        RenderSession.open(context, key.widthPx, key.heightPx, key.dark, appIcons, homeAssistantImages)

    private suspend fun putBack(key: SessionKey, session: RenderSession, reusable: Boolean) {
        if (keepIdle && reusable && session.healthy && session.idle()) {
            idle[key] = session
            trimIdle()
        } else {
            val everySessionEnded = session.endSharedRendererIfStuck()
            if (everySessionEnded) trimIdle(limit = 0)
            session.release()
        }
    }

    private fun success(
        captured: RenderSession.Outcome.Captured,
        session: RenderSession,
        messages: List<PageMessage>,
        density: Float,
    ): RenderResult.Success {
        val (bitmap, report) = captured

        fun bounds(x: Float, y: Float, width: Float, height: Float) =
            PixelMapping.cssRectToPx(x, y, width, height, density, bitmap.width, bitmap.height)
        return RenderResult.Success(
            bitmap = bitmap,
            elements =
                report.elements.mapNotNull { element ->
                    bounds(element.x, element.y, element.width, element.height)
                        ?.let { ActionElement(it, element.label, element.data, element.text) }
                },
            messages = messages,
            blocked = session.blocked(report),
            nodes =
                report.nodes.mapNotNull { node ->
                    bounds(node.x, node.y, node.width, node.height)
                        ?.let { SourceNode(node.tagIndex, node.parentTagIndex, it, node.inline, node.holds) }
                },
            styles = report.styles,
            cut = report.cut,
        )
    }

    private companion object {
        const val TIMEOUT_MILLIS = 5_000L
        const val ASYNC_TIMEOUT_MILLIS = 10_000L

        /** Two sizes in two themes. */
        const val MAX_IDLE_SESSIONS = 4
    }
}
