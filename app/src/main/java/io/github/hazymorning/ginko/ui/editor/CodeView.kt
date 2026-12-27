package io.github.hazymorning.ginko.ui.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.hazymorning.ginko.R
import io.github.hazymorning.ginko.ui.common.cellWidth
import io.github.hazymorning.ginko.ui.common.fadeAtEnds
import io.github.hazymorning.ginko.ui.theme.AppColors

@Composable
internal fun CodeView(viewModel: EditorViewModel, onStatus: () -> Unit, modifier: Modifier = Modifier) {
    val search = viewModel.search
    BoxWithConstraints(modifier) {
        val room = maxHeight - HANDLE_HEIGHT - CODE_MIN_HEIGHT
        Column(Modifier.fillMaxSize()) {
            if (!search.open && room >= STRIP_MIN_HEIGHT) PreviewStrip(viewModel, room)
            LeftToRight {
                CodeEditor(
                    state = viewModel.text,
                    search = search,
                    place = viewModel.place,
                    onPlaceShown = viewModel::placeShown,
                    onFocusChange = { focused ->
                        if (focused) {
                            viewModel.onCodeFocused()
                            search.focused = null
                        }
                    },
                    modifier = Modifier.weight(1f).fillMaxWidth().background(AppColors.raised),
                )
            }
            StatusLine(viewModel, onStatus)
        }
    }
}

/** The preview while writing code: dragging makes it larger, smaller or takes it away. */
@Composable
private fun PreviewStrip(viewModel: EditorViewModel, room: Dp) {
    var height by rememberSaveable { mutableFloatStateOf(STRIP_HEIGHT.value) }
    val limit = room.value
    val shown = height.coerceAtMost(limit)
    val hidden = shown < STRIP_MIN_HEIGHT.value
    val handleHeight = maxOf(HANDLE_HEIGHT, BARE_HANDLE_HEIGHT - shown.dp)
    val density = LocalDensity.current
    val dragging =
        rememberDraggableState { delta ->
            height = (height.coerceAtMost(limit) + delta / density.density).coerceIn(0f, limit)
        }
    Column(
        Modifier.draggable(
            dragging,
            Orientation.Vertical,
            onDragStopped = { if (height < STRIP_MIN_HEIGHT.value) height = 0f },
        ),
    ) {
        if (!hidden) {
            PreviewWindow(
                viewModel,
                onTap = viewModel::showCodeAt,
                modifier = Modifier.padding(horizontal = 16.dp).height(shown.dp),
                corner = 20.dp,
                padding = 6.dp,
            )
        } else {
            Spacer(Modifier.height(shown.dp))
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(handleHeight)
                .clickable(
                    onClickLabel = stringResource(if (hidden) R.string.preview_show else R.string.preview_hide),
                    role = Role.Button,
                    onClick = { height = if (hidden) STRIP_HEIGHT.value else 0f },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(32.dp, 4.dp).background(MaterialTheme.colorScheme.outline, CircleShape))
        }
    }
}

/** The keys that phone keyboards hide, right above the keyboard. */
@Composable
internal fun CodeKeys(onType: (String) -> Unit) = LeftToRight {
    val scroll = rememberScrollState()
    BoxWithConstraints {
        val size = Modifier.size(cellWidth(maxWidth, KEY_WIDTH, SYMBOLS.size + 1, part = 0.7f), KEY_SIZE)
        Row(Modifier.fadeAtEnds(scroll, MaterialTheme.colorScheme.surfaceContainerHigh).horizontalScroll(scroll)) {
            IconButton(onClick = { onType(INDENT) }, modifier = size) {
                Icon(painterResource(R.drawable.ic_keyboard_tab), stringResource(R.string.editor_indent))
            }
            for (symbol in SYMBOLS) {
                TextButton(onClick = { onType(symbol) }, modifier = size, contentPadding = PaddingValues(0.dp)) {
                    Text(symbol, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}

private const val INDENT = "  "
private val SYMBOLS =
    listOf("<", ">", "/", "\"", "=", "'", "{", "}", "(", ")", "[", "]", ";", ":", "#", ".", "-", "$", "`")
private val KEY_WIDTH = 36.dp

private val HANDLE_HEIGHT = 14.dp

/** While the preview is hidden: the handle is all that is left to bring it back. */
private val BARE_HANDLE_HEIGHT = 24.dp
private val STRIP_HEIGHT = 92.dp
private val STRIP_MIN_HEIGHT = 56.dp
private val CODE_MIN_HEIGHT = 120.dp
