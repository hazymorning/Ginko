package io.github.hazymorning.ginko.ui.editor

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.hazymorning.ginko.R
import io.github.hazymorning.ginko.render.PxRect
import io.github.hazymorning.ginko.ui.common.Group
import io.github.hazymorning.ginko.ui.common.GroupItem
import io.github.hazymorning.ginko.ui.common.GroupTitle

@Composable
internal fun DesignView(
    viewModel: EditorViewModel,
    onTarget: (PreviewTarget?) -> Unit,
    highlight: PxRect?,
    modifier: Modifier = Modifier,
) {
    val scroll = rememberScrollState()
    BoxWithConstraints(modifier) {
        val keyboard =
            with(LocalDensity.current) {
                WindowInsets.ime.exclude(WindowInsets.navigationBars).getBottom(this).toDp()
            }
        val place = PreviewPlace.of(maxWidth, maxHeight, keyboard)
        val tallest = maxOf(minOf(WINDOW_HEIGHT, maxHeight * LARGEST_SHARE), maxHeight * WINDOW_SHARE)

        @Composable
        fun Window(modifier: Modifier) =
            PreviewWindow(viewModel, { x, y -> onTarget(viewModel.targetAt(x, y)) }, modifier, highlight = highlight)

        @Composable
        fun Preview() {
            Window(
                Modifier
                    .padding(start = 16.dp, end = 16.dp, top = 4.dp)
                    .heightIn(min = minOf(WINDOW_MIN_HEIGHT, tallest), max = tallest),
            )
            PreviewControls(viewModel, Modifier.padding(top = 12.dp, bottom = 4.dp))
        }
        if (place == PreviewPlace.BESIDE) {
            Row(Modifier.fillMaxSize()) {
                Window(Modifier.weight(1f).fillMaxHeight().padding(start = 16.dp, top = 4.dp, bottom = 12.dp))
                Settings(viewModel, onTarget, scroll, Modifier.weight(1f)) {
                    PreviewControls(viewModel, Modifier.padding(top = 4.dp))
                }
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                if (place == PreviewPlace.ABOVE) Preview()
                Settings(viewModel, onTarget, scroll) { if (place == PreviewPlace.LISTED) Preview() }
            }
        }
    }
}

@Composable
private fun Settings(
    viewModel: EditorViewModel,
    onTarget: (PreviewTarget?) -> Unit,
    scroll: ScrollState,
    modifier: Modifier = Modifier,
    preview: @Composable () -> Unit,
) {
    Column(modifier.fadeAtTop(scroll).verticalScroll(scroll).padding(bottom = 24.dp)) {
        Banners(viewModel)
        preview()
        Notices(
            viewModel.notices,
            viewModel::goToLine,
            Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp),
        )
        StyleControls(viewModel)
        (viewModel.preview as? PreviewState.Rendered)?.let { shown ->
            TapAreas(shown, onEdit = { onTarget(PreviewTargets.of(it.hotspot)) })
        }
    }
}

/** What scrolls out below the preview fades away instead of being cut off. */
@Composable
private fun Modifier.fadeAtTop(scroll: ScrollState): Modifier {
    val background = MaterialTheme.colorScheme.background
    return drawWithContent {
        drawContent()
        val height = minOf(scroll.value.toFloat(), FADE_HEIGHT.toPx())
        if (height > 0) {
            val fade = Brush.verticalGradient(listOf(background, background.copy(alpha = 0f)), endY = height)
            drawRect(fade, size = Size(size.width, height))
        }
    }
}

@Composable
private fun TapAreas(shown: PreviewState.Rendered, onEdit: (TapArea) -> Unit) {
    val areas = shown.areas
    GroupTitle(stringResource(R.string.tap_title))
    Text(
        stringResource(if (areas.isEmpty()) R.string.tap_nowhere else R.string.preview_tap_hint),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 12.dp),
    )
    Group {
        areas.forEachIndexed { index, area ->
            key(index) {
                GroupItem(
                    index = index,
                    count = areas.size,
                    headline = area.hotspot.name ?: stringResource(R.string.tap_area, index + 1),
                    supporting = area.effect,
                    supportingColor = if (area.works) Color.Unspecified else MaterialTheme.colorScheme.error,
                    onClick = { onEdit(area) },
                    leading = { AreaPicture(shown, area.hotspot.bounds) },
                    trailing = { Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null) },
                    verticalAlignment = Alignment.CenterVertically,
                )
            }
        }
    }
}

private val WINDOW_HEIGHT = 262.dp
private const val WINDOW_SHARE = 0.36f
private const val LARGEST_SHARE = 0.4f
private val WINDOW_MIN_HEIGHT = 168.dp
private val FADE_HEIGHT = 16.dp
