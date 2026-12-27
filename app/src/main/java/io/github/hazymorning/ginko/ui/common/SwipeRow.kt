package io.github.hazymorning.ginko.ui.common

import androidx.compose.foundation.ScrollState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.floor

/**
 * The width for each of [count] cells in a row to swipe through. Where not all fit in the [room], of the last one in
 * view only a [part] is, which shows that there are more.
 */
fun cellWidth(room: Dp, narrowest: Dp, count: Int, part: Float): Dp = if (narrowest * count <= room) {
    minOf(room / count, narrowest * WIDEST)
} else {
    room / (floor(room / narrowest - part).coerceAtLeast(1f) + part)
}

/** Lets what scrolls out at the ends of a row fade into the [background]. */
fun Modifier.fadeAtEnds(scroll: ScrollState, background: Color): Modifier = drawWithContent {
    drawContent()
    val clear = background.copy(alpha = 0f)
    val start = minOf(scroll.value.toFloat(), FADE_WIDTH.toPx())
    val end = minOf((scroll.maxValue - scroll.value).toFloat(), FADE_WIDTH.toPx())
    val (left, right) = if (layoutDirection == LayoutDirection.Ltr) start to end else end to start
    if (left > 0) {
        drawRect(Brush.horizontalGradient(listOf(background, clear), endX = left), size = Size(left, size.height))
    }
    if (right > 0) {
        val from = size.width - right
        drawRect(
            Brush.horizontalGradient(listOf(clear, background), startX = from),
            Offset(from, 0f),
            Size(right, size.height),
        )
    }
}

private const val WIDEST = 1.2f
private val FADE_WIDTH = 16.dp
