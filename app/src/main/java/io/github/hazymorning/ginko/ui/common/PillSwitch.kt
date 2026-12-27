package io.github.hazymorning.ginko.ui.common

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.hazymorning.ginko.ui.theme.AppColors

/** A few choices on one track. The pill on the chosen one slides along when another is chosen. */
@Composable
fun <T> PillSwitch(
    choices: List<T>,
    chosen: T,
    onChoose: (T) -> Unit,
    modifier: Modifier = Modifier,
    role: Role = Role.RadioButton,
    height: Dp = 40.dp,
    track: Color = AppColors.raised,
    choice: @Composable RowScope.(T) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme
    val place by animateFloatAsState(choices.indexOf(chosen).toFloat(), motion.defaultSpatialSpec())
    Row(
        modifier
            .background(track, CircleShape)
            .padding(INSET)
            .drawBehind {
                val pill = Size(size.width / choices.size, size.height)
                val start = pill.width * place
                val left = if (layoutDirection == LayoutDirection.Ltr) start else size.width - pill.width - start
                drawRoundRect(colors.primary, Offset(left, 0f), pill, CornerRadius(pill.height / 2))
            }.selectableGroup(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (option in choices) {
            val selected = option == chosen
            val content by
                animateColorAsState(if (selected) colors.onPrimary else colors.onSurface, motion.fastEffectsSpec())
            CompositionLocalProvider(
                LocalContentColor provides content,
                LocalTextStyle provides MaterialTheme.typography.labelLarge,
            ) {
                Row(
                    Modifier
                        .weight(1f)
                        .clip(CircleShape)
                        .selectable(selected, role = role) { onChoose(option) }
                        .heightIn(min = height - INSET * 2)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) { choice(option) }
            }
        }
    }
}

/** On one line, however large the text and long the word. */
@Composable
fun PillText(text: String) {
    val smallest = with(LocalDensity.current) { SMALLEST.toSp() }
    val largest = LocalTextStyle.current.fontSize
    val sizes = TextAutoSize.StepBased(minOf(smallest.value, largest.value).sp, largest)
    Text(text, maxLines = 1, autoSize = sizes)
}

private val INSET = 4.dp
private val SMALLEST = 12.dp
