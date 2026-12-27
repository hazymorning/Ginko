package io.github.hazymorning.ginko.ui.editor

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SliderState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.hazymorning.ginko.R
import io.github.hazymorning.ginko.ui.common.GroupTitle
import io.github.hazymorning.ginko.ui.common.cellWidth
import io.github.hazymorning.ginko.ui.theme.AppColors
import kotlin.math.roundToInt

/** The colors and sizes that change without code. */
@Composable
internal fun StyleControls(viewModel: EditorViewModel) {
    val styles = viewModel.styles ?: return
    if (styles.colors.isEmpty() && styles.sizes.isEmpty()) {
        GroupTitle(stringResource(R.string.design_colors))
        Text(
            stringResource(R.string.design_only_code),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp),
        )
    }
    if (styles.colors.isNotEmpty()) {
        Section(R.string.design_colors) {
            Colors(styles, viewModel.openColor, { viewModel.openColor = it }, viewModel::setColor)
        }
    }
    if (styles.sizes.isNotEmpty()) Section(R.string.design_sizes) { Sizes(styles.sizes, viewModel::setSize) }
}

@Composable
private fun Section(title: Int, content: @Composable () -> Unit) {
    GroupTitle(stringResource(title))
    Surface(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        shape = RoundedCornerShape(24.dp),
        color = AppColors.raised,
    ) { Column { content() } }
}

/** One row to swipe through. What belongs to the chosen color opens right below it, on the same card. */
@Composable
internal fun Colors(
    styles: TemplateStyles,
    openName: String?,
    onOpen: (String?) -> Unit,
    onChoose: (String, ColorChoice) -> Unit,
) {
    val open = styles.colors.firstOrNull { it.name == openName }
    val letter = MaterialTheme.typography.labelMedium.fontSize
    val density = LocalDensity.current
    val narrowest = with(density) { letter.toDp() } * CELL_LETTERS
    val row = rememberScrollState()
    BoxWithConstraints {
        val width = cellWidth(maxWidth - ROW_PADDING * 2, narrowest, styles.colors.size, part = 0.4f)
        // In the middle, so that the next ones on both sides are in view too.
        val centered = ROW_PADDING + width * styles.colors.indexOf(open) - (maxWidth - width) / 2
        LaunchedEffect(open?.name) { if (open != null) row.animateScrollTo(with(density) { centered.roundToPx() }) }
        Row(
            Modifier
                .horizontalScroll(row)
                .padding(ROW_PADDING)
                .height(IntrinsicSize.Max)
                .selectableGroup(),
        ) {
            for (color in styles.colors) {
                ColorButton(
                    color,
                    selected = color == open,
                    onClick = { onOpen(color.name.takeIf { color != open }) },
                    Modifier.width(width).fillMaxHeight(),
                )
            }
        }
    }
    if (open != null) {
        key(open.name) {
            ColorPanel(open, styles, onChoose = { onChoose(open.name, it) }, onClose = { onOpen(null) })
        }
    }
}

@Composable
private fun ColorButton(color: TemplateColor, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val effects = MaterialTheme.motionScheme.fastEffectsSpec<Color>()
    val tile by animateColorAsState(if (selected) colors.primary else colors.primary.copy(alpha = 0f), effects)
    val label by animateColorAsState(if (selected) colors.onPrimary else colors.onSurface, effects)
    Column(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .background(tile)
            .selectable(selected, role = Role.Tab, onClick = onClick)
            .padding(horizontal = 2.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val ring = if (selected) BorderStroke(3.dp, colors.onPrimary) else BorderStroke(1.dp, colors.outline)
        ColorCircle(Color(color.choice.argb), 44.dp, ring)
        Text(
            colorLabel(color),
            style = MaterialTheme.typography.labelMedium.copy(hyphens = Hyphens.Auto),
            color = label,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun Sizes(sizes: List<TemplateSize>, onChange: (String, Int) -> Unit) {
    val lines =
        sizes.map { size ->
            key(size.name) {
                // Kept, so that the slider of a size the editor doesn't know stays put when it is moved.
                val offered = remember { size.kind?.range ?: (0..(size.dp * 2).coerceAtLeast(MIN_RANGE)) }
                val state =
                    remember(size.dp) {
                        val range = minOf(offered.first, size.dp).toFloat()..maxOf(offered.last, size.dp).toFloat()
                        SliderState(size.dp.toFloat(), trackRange = range)
                    }
                val chosen = state.value.roundToInt()
                SliderLine(
                    label = size.kind?.let { stringResource(it.label) } ?: plainName(size.name),
                    state = state,
                    text = chosen.toString(),
                    onDone = { if (state.value.roundToInt() != size.dp) onChange(size.name, state.value.roundToInt()) },
                )
            }
        }
    Sliders(lines, Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
}

@Composable
internal fun colorLabel(color: TemplateColor): String {
    val base = color.base
    return when {
        base == null -> color.kind?.let { stringResource(it.label) } ?: plainName(color.name)

        ColorKind.of(base) == ColorKind.CONTROL -> stringResource(R.string.color_on_control)

        else -> stringResource(
            R.string.color_on_other,
            ColorKind.of(base)?.let { stringResource(it.label) } ?: plainName(base),
        )
    }
}

private val ROW_PADDING = 8.dp
private const val CELL_LETTERS = 6.4f
private const val MIN_RANGE = 24
