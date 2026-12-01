package io.github.hazymorning.ginko.ui.common

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.progressSemantics
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.floor
import kotlinx.coroutines.delay

/**
 * The app's loading indicator: a thin ring on a faint track. Its arc turns steadily and breathes
 * between short and long; the tail catches up with the head, so both ends only ever move forward.
 */
@Composable
fun Loader(modifier: Modifier = Modifier, size: Dp = LOADER_SIZE) {
    val transition = rememberInfiniteTransition(label = "loader")
    val turn =
        transition.animateFloat(
            initialValue = 0f,
            targetValue = FULL_TURN,
            animationSpec = infiniteRepeatable(tween(TURN_MILLIS, easing = LinearEasing)),
            label = "turn",
        )
    // Counts breaths; the arc moves on by the breath's range with each, and the count wraps
    // after a whole number of turns, so the wrap does not show.
    val breaths =
        transition.animateFloat(
            initialValue = 0f,
            targetValue = BREATHS_PER_WRAP.toFloat(),
            animationSpec = infiniteRepeatable(tween(BREATH_MILLIS * BREATHS_PER_WRAP, easing = LinearEasing)),
            label = "breaths",
        )
    val arc = MaterialTheme.colorScheme.primary
    val track = MaterialTheme.colorScheme.onSurface.copy(alpha = TRACK_ALPHA)
    // The animated values are read while drawing only, so the ring redraws without recomposing.
    Canvas(modifier.progressSemantics().size(size)) {
        val width = (this.size.minDimension / STROKE_PARTS).coerceAtMost(MAX_STROKE.toPx())
        // Inset by half the stroke, so the round caps stay inside the bounds.
        val diameter = this.size.minDimension - width
        drawCircle(track, radius = diameter / 2, style = Stroke(width))
        // The head runs ahead in the first half of a breath, the tail catches up in the second.
        val count = floor(breaths.value)
        val phase = breaths.value - count
        val head = SOFT_EASING.transform((phase * 2).coerceAtMost(1f))
        val tail = SOFT_EASING.transform((phase * 2 - 1).coerceAtLeast(0f))
        drawArc(
            arc,
            startAngle = TOP + turn.value + (count + tail) * BREATH_RANGE,
            sweepAngle = MIN_SWEEP + (head - tail) * BREATH_RANGE,
            useCenter = false,
            topLeft = center - Offset(diameter / 2, diameter / 2),
            size = Size(diameter, diameter),
            style = Stroke(width, cap = StrokeCap.Round),
        )
    }
}

/**
 * A [Loader] on a plain circle once loading takes longer than a moment, so fast loads do not
 * flash it. Meant for windows onto the wallpaper: the circle keeps the ring readable on any picture.
 */
@Composable
fun DelayedLoader(modifier: Modifier = Modifier, size: Dp = LOADER_SIZE) {
    val visible by produceState(false) {
        delay(LOADING_DELAY_MILLIS)
        value = true
    }
    if (visible) {
        Box(
            modifier
                .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = BACKDROP_ALPHA), CircleShape)
                .padding(BACKDROP_PADDING),
        ) {
            Loader(size = size)
        }
    }
}

/** A thin line on a faint track, as wide as the caller makes it; a short segment glides across it. */
@Composable
fun LoaderLine(modifier: Modifier = Modifier) {
    val glide =
        rememberInfiniteTransition(label = "loader line").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(GLIDE_MILLIS, easing = SOFT_EASING)),
            label = "glide",
        )
    val segment = MaterialTheme.colorScheme.primary
    val track = MaterialTheme.colorScheme.onSurface.copy(alpha = TRACK_ALPHA)
    Canvas(modifier.progressSemantics().height(LINE_HEIGHT)) {
        val radius = CornerRadius(size.height / 2)
        drawRoundRect(track, cornerRadius = radius)
        // From just off the start to just off the end, so the segment slides in and out.
        val length = size.width * SEGMENT_FRACTION
        val left = -length + (size.width + length) * glide.value
        val start = left.coerceAtLeast(0f)
        val end = (left + length).coerceAtMost(size.width)
        if (end > start) drawRoundRect(segment, Offset(start, 0f), Size(end - start, size.height), radius)
    }
}

private val LOADER_SIZE = 28.dp
private val MAX_STROKE = 3.dp
private val BACKDROP_PADDING = 8.dp
private val LINE_HEIGHT = 2.dp

/** The stroke is this part of the diameter. */
private const val STROKE_PARTS = 12f
private const val TRACK_ALPHA = 0.1f
private const val BACKDROP_ALPHA = 0.85f

private const val FULL_TURN = 360f
private const val TOP = -90f
private const val TURN_MILLIS = 2000
private const val BREATH_MILLIS = 1500
private const val MIN_SWEEP = 25f
private const val MAX_SWEEP = 250f
private const val BREATH_RANGE = MAX_SWEEP - MIN_SWEEP

/** Eight breaths of 225° are five whole turns. */
private const val BREATHS_PER_WRAP = 8

private const val GLIDE_MILLIS = 1500
private const val SEGMENT_FRACTION = 0.3f

/** A soft curve: it starts like Material's standard one and slows down gently towards the end. */
private val SOFT_EASING = CubicBezierEasing(0.4f, 0f, 0.4f, 1f)

/** Shorter loads show no indicator at all. */
private const val LOADING_DELAY_MILLIS = 200L
