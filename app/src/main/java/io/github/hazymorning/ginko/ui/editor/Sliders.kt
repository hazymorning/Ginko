package io.github.hazymorning.ginko.ui.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** One of several sliders below each other. With [colors], its track shows where which color is. */
internal class SliderLine(
    val label: String,
    val state: SliderState,
    val text: String,
    val onDone: () -> Unit,
    val colors: List<Color> = emptyList(),
)

/** In three columns, so that the sliders are of one length whatever they are called. */
@Composable
internal fun Sliders(lines: List<SliderLine>, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val height = maxOf(LINE_HEIGHT, with(density) { LINE_TEXT_HEIGHT.toDp() })
    val valueWidth = with(density) { VALUE_WIDTH.toDp() }

    @Composable
    fun Cell(content: @Composable () -> Unit) =
        Box(Modifier.height(height), contentAlignment = Alignment.CenterStart) { content() }

    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.widthIn(max = LABEL_WIDTH).clearAndSetSemantics {}) {
            for (line in lines) {
                Cell {
                    Text(
                        line.label,
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Column(Modifier.weight(1f)) { for (line in lines) Cell { LineSlider(line) } }
        Column(Modifier.widthIn(min = valueWidth).clearAndSetSemantics {}, horizontalAlignment = Alignment.End) {
            for (line in lines) Cell { Text(line.text, style = MaterialTheme.typography.bodyLarge, maxLines = 1) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LineSlider(line: SliderLine) {
    val before = MaterialTheme.colorScheme.primary
    val after = MaterialTheme.colorScheme.secondaryContainer
    // Around a color, so that one like the card below it can be seen too.
    val edge = MaterialTheme.colorScheme.outlineVariant
    val mirror = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1f else -1f
    Slider(
        line.state,
        onValueChange = { line.state.value = it },
        Modifier.semantics {
            contentDescription = line.label
            stateDescription = line.text
        },
        onValueChangeFinished = line.onDone,
        thumb = { state ->
            Box(Modifier.size(24.dp).shadow(2.dp, CircleShape).background(Color.White, CircleShape)) {
                val dot =
                    if (line.colors.isEmpty()) {
                        Modifier.background(before, CircleShape)
                    } else {
                        Modifier
                            .background(colorAt(line.colors, state.coercedValueAsFraction), CircleShape)
                            .border(1.dp, edge, CircleShape)
                    }
                Box(Modifier.padding(4.dp).size(16.dp).then(dot))
            }
        },
        track = { state ->
            val track = Modifier.scale(mirror, 1f).fillMaxWidth().height(16.dp).clip(CircleShape)
            if (line.colors.isEmpty()) {
                Box(
                    track.drawBehind {
                        drawRect(after)
                        drawRect(before, size = Size(size.width * state.coercedValueAsFraction, size.height))
                    },
                )
            } else {
                Box(track.background(Brush.horizontalGradient(line.colors)).border(1.dp, edge, CircleShape))
            }
        },
    )
}

private val LINE_HEIGHT = 44.dp
private val LINE_TEXT_HEIGHT = 28.sp
private val LABEL_WIDTH = 148.dp
private val VALUE_WIDTH = 28.sp
