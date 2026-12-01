package io.github.hazymorning.ginko.render

import android.graphics.Bitmap
import io.github.hazymorning.ginko.sources.WidgetData
import kotlinx.serialization.Serializable

/** Widget size in dp, as reported by the launcher in `OPTION_APPWIDGET_SIZES`. */
data class WidgetSize(val widthDp: Float, val heightDp: Float)

/** What the page may reach beyond its own origin, as the user allowed it for the template. */
data class RenderPermissions(
    /** Hosts (optionally with ":port") the page may load from and connect to, over https and wss. */
    val internetHosts: Set<String> = emptySet(),
    /** `/ha/` images through the app's Home Assistant connection. */
    val homeAssistant: Boolean = false,
    /** `widget.location` and `widget.weather`. */
    val location: Boolean = false,
    /** `widget.events`. */
    val calendar: Boolean = false,
)

/** One image to render: the final HTML (after Home Assistant templating) at one size in one theme. */
data class RenderRequest(
    val html: String,
    val size: WidgetSize,
    val dark: Boolean,
    val async: Boolean,
    val permissions: RenderPermissions = RenderPermissions(),
    /** Editor previews: report where the elements marked by `SourceElements` ended up. */
    val inspect: Boolean = false,
    /** Place, weather and events for `window.widget`, as far as the template uses and may see them. */
    val data: WidgetData = WidgetData.NONE,
    /** [html] went through Home Assistant (`widget.homeAssistant`). */
    val homeAssistant: Boolean = false,
)

sealed interface RenderResult {
    val messages: List<PageMessage>

    /** Permissions (keys of `TemplatePermissions`) the page tried to use without having them. */
    val blocked: Set<String>

    data class Success(
        val bitmap: Bitmap,
        val elements: List<ActionElement>,
        override val messages: List<PageMessage>,
        override val blocked: Set<String> = emptySet(),
        /** With [RenderRequest.inspect]: the marked elements of the source. */
        val nodes: List<SourceNode> = emptyList(),
    ) : RenderResult

    data class Failure(
        val error: RenderError,
        override val messages: List<PageMessage>,
        override val blocked: Set<String> = emptySet(),
    ) : RenderResult
}

sealed interface RenderError {
    /** The page did not signal completion in time (load, fonts and images, or `widget.done()`). */
    data class Timeout(val seconds: Long) : RenderError

    /** The page was ready, but no frame arrived from the virtual display. */
    data object CaptureFailed : RenderError

    /** The WebView renderer process crashed or was killed by the system. */
    data object RendererCrashed : RenderError

    /** No usable system WebView: none installed, or it lacks a feature the renderer needs. */
    data class WebViewUnavailable(val detail: String) : RenderError
}

/** A console message or load error reported by the page; shown in the editor. */
data class PageMessage(val level: Level, val text: String, val source: String, val line: Int) {
    enum class Level { LOG, WARNING, ERROR }
}

/** An element with `data-action`, measured after rendering, with its bounds in bitmap pixels. */
data class ActionElement(val bounds: PxRect, val label: String?, val data: Map<String, String>)

/** An element of the template source in an editor preview, with its bounds in bitmap pixels. */
data class SourceNode(
    /** The element's tag: its index in `SourceElements.Annotated.tags`. */
    val source: Int,
    /** The tag of the nearest marked element around it, if any. */
    val parent: Int?,
    val bounds: PxRect,
    /** Laid out as part of a line of text (`display: inline`), such as a plain span or image. */
    val inline: Boolean,
)

/** Integer pixel rectangle; a plain class so the conversion logic stays testable on the JVM. */
data class PxRect(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
    val area: Long get() = width.toLong() * height

    fun contains(x: Int, y: Int): Boolean = x in left until right && y in top until bottom

    fun contains(other: PxRect): Boolean =
        other.left >= left && other.top >= top && other.right <= right && other.bottom <= bottom
}

/** What the page's bootstrap reports when it is ready: its token and the measured action elements. */
@Serializable
internal data class ReadyReport(
    val token: Long,
    val elements: List<MeasuredElement>,
    /** URLs the content security policy refused, as reported by the page. */
    val blocked: List<String> = emptyList(),
    /** Editor previews: the elements marked by `SourceElements`. */
    val nodes: List<MeasuredNode> = emptyList(),
    /** innerWidth and innerHeight when the document started, before any template script ran. */
    val viewport: MeasuredViewport = MeasuredViewport(),
)

@Serializable
internal data class MeasuredViewport(val width: Float = 0f, val height: Float = 0f)

/** A marked element of the source as measured in the page, in CSS pixels. */
@Serializable
internal data class MeasuredNode(
    val source: Int,
    /** The nearest marked ancestor's number, or -1. */
    val parent: Int = -1,
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
    val inline: Boolean = false,
)

/** An element with `data-action` as measured in the page, in CSS pixels. */
@Serializable
internal data class MeasuredElement(
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
    val label: String? = null,
    val data: Map<String, String> = emptyMap(),
)
