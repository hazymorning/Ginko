package io.github.hazymorning.ginko.render

import android.graphics.Bitmap
import io.github.hazymorning.ginko.ha.HaDocument
import io.github.hazymorning.ginko.sources.WidgetData
import io.github.hazymorning.ginko.template.DataKind
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class WidgetSize(val widthDp: Float, val heightDp: Float) {
    val area: Float get() = widthDp * heightDp
}

data class RenderPermissions(
    val internetHosts: Set<String> = emptySet(),
    val homeAssistant: Boolean = false,
    val data: Set<DataKind> = emptySet(),
)

data class RenderRequest(
    val document: HaDocument,
    val size: WidgetSize,
    val dark: Boolean,
    val async: Boolean,
    val permissions: RenderPermissions = RenderPermissions(),
    val data: WidgetData = WidgetData.NONE,
    val inspect: Boolean = false,
)

sealed interface RenderResult {
    val messages: List<PageMessage>

    val blocked: Set<String>

    data class Success(
        val bitmap: Bitmap,
        val elements: List<ActionElement>,
        override val messages: List<PageMessage>,
        override val blocked: Set<String> = emptySet(),
        val nodes: List<SourceNode> = emptyList(),
        val styles: List<PageStyle> = emptyList(),
        val cut: Set<Side> = emptySet(),
    ) : RenderResult

    data class Failure(
        val error: RenderError,
        override val messages: List<PageMessage>,
        override val blocked: Set<String> = emptySet(),
    ) : RenderResult
}

sealed interface RenderError {
    data class Timeout(val seconds: Long) : RenderError

    data object NotDrawn : RenderError

    data object CaptureFailed : RenderError

    data object RendererCrashed : RenderError

    data class WebViewUnavailable(val detail: String) : RenderError
}

@Serializable
enum class Side {
    @SerialName("left")
    LEFT,

    @SerialName("top")
    TOP,

    @SerialName("right")
    RIGHT,

    @SerialName("bottom")
    BOTTOM,
}

data class PageMessage(val level: Level, val text: String, val line: Int) {
    enum class Level { LOG, WARNING, ERROR }
}

/** [text] is what the element shows, only known when the editor inspects the page. */
data class ActionElement(
    val bounds: PxRect,
    val label: String?,
    val data: Map<String, String>,
    val text: String? = null,
)

/** What a CSS variable of the page's root element comes to: a [color] as `#rrggbbaa` or a [length] in dp. */
@Serializable
data class PageStyle(val name: String, val color: String? = null, val length: Float? = null)

/** An element of the template as drawn; it [holds] others that are there now, whether of the source or not. */
data class SourceNode(
    val tagIndex: Int,
    val parentTagIndex: Int?,
    val bounds: PxRect,
    val inline: Boolean,
    val holds: Boolean = false,
)

data class PxRect(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
    val area: Long get() = width.toLong() * height

    fun contains(x: Int, y: Int): Boolean = x in left until right && y in top until bottom

    fun contains(other: PxRect): Boolean =
        other.left >= left && other.top >= top && other.right <= right && other.bottom <= bottom
}

@Serializable
internal data class ReadyReport(
    val token: Long,
    val elements: List<MeasuredElement>,
    val blocked: List<String> = emptyList(),
    val nodes: List<MeasuredNode> = emptyList(),
    val styles: List<PageStyle> = emptyList(),
    val viewport: MeasuredViewport = MeasuredViewport(),
    val cut: Set<Side> = emptySet(),
)

@Serializable
internal data class MeasuredViewport(val width: Float = 0f, val height: Float = 0f)

@Serializable
internal data class MeasuredNode(
    val tagIndex: Int,
    val parentTagIndex: Int?,
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
    val inline: Boolean = false,
    val holds: Boolean = false,
)

@Serializable
internal data class MeasuredElement(
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
    val label: String? = null,
    val text: String? = null,
    val data: Map<String, String> = emptyMap(),
)
