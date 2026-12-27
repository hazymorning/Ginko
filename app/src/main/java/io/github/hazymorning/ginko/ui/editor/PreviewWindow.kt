package io.github.hazymorning.ginko.ui.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CheckableDropdownMenuItem
import androidx.compose.material3.DropdownMenuGroup
import androidx.compose.material3.DropdownMenuPopup
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.SelectableDropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import io.github.hazymorning.ginko.R
import io.github.hazymorning.ginko.render.PxRect
import io.github.hazymorning.ginko.ui.common.DelayedLoader
import io.github.hazymorning.ginko.ui.common.PillSwitch
import io.github.hazymorning.ginko.ui.common.WindowNotice
import io.github.hazymorning.ginko.ui.common.wallpaperBackdrop
import io.github.hazymorning.ginko.ui.common.wallpaperWindow
import io.github.hazymorning.ginko.ui.theme.AppColors
import kotlin.math.roundToInt

@Composable
internal fun PreviewWindow(
    viewModel: EditorViewModel,
    onTap: (x: Int, y: Int) -> Unit,
    modifier: Modifier = Modifier,
    corner: Dp = 28.dp,
    padding: Dp = 20.dp,
    highlight: PxRect? = null,
) {
    val state = viewModel.preview
    Box(
        modifier.fillMaxWidth().wallpaperWindow(RoundedCornerShape(corner)).padding(padding),
        contentAlignment = Alignment.Center,
    ) {
        when (state) {
            PreviewState.Waiting -> DelayedLoader()

            PreviewState.NeedsHomeAssistant -> WindowNotice(
                R.drawable.ic_info,
                stringResource(R.string.needs_home_assistant),
            )

            PreviewState.NeedsPermission -> WindowNotice(
                R.drawable.ic_shield,
                stringResource(R.string.preview_once_allowed),
            )

            is PreviewState.Failed -> WindowNotice(
                R.drawable.ic_error_circle,
                stringResource(R.string.thumbnail_failed),
            )

            is PreviewState.Rendered -> Rendered(state, highlight, onTap)
        }
        if (viewModel.rendering && state !is PreviewState.Waiting) {
            DelayedLoader(Modifier.align(Alignment.TopEnd), size = CORNER_LOADER_SIZE)
        }
    }
}

/** At the size it was rendered at, real size where it fits, else scaled down. */
@Composable
private fun Rendered(state: PreviewState.Rendered, highlight: PxRect?, onTap: (x: Int, y: Int) -> Unit) {
    val color = MaterialTheme.colorScheme.primary
    val halo = MaterialTheme.colorScheme.onPrimary
    val currentOnTap by rememberUpdatedState(onTap)
    Box(
        Modifier
            .widthIn(max = state.size.widthDp.dp)
            .aspectRatio(state.size.widthDp / state.size.heightDp)
            .pointerInput(state) {
                detectTapGestures { offset ->
                    val scale = this.size.width.toFloat() / state.bitmap.width
                    currentOnTap((offset.x / scale).toInt(), (offset.y / scale).toInt())
                }
            },
    ) {
        Image(
            bitmap = state.bitmap.asImageBitmap(),
            contentDescription = stringResource(R.string.preview_description),
            modifier = Modifier.fillMaxSize(),
        )
        if (highlight != null) {
            Canvas(Modifier.fillMaxSize()) {
                val scale = size.width / state.bitmap.width
                val topLeft = Offset(highlight.left * scale, highlight.top * scale)
                val area = Size(highlight.width * scale, highlight.height * scale)
                val corners = CornerRadius(8.dp.toPx())
                drawRoundRect(color.copy(alpha = HIGHLIGHT_ALPHA), topLeft, area, corners)
                // Both, so that it stands out from any widget and wallpaper.
                drawRoundRect(halo, topLeft, area, corners, style = Stroke(6.dp.toPx()))
                drawRoundRect(color, topLeft, area, corners, style = Stroke(3.dp.toPx()))
            }
        }
    }
}

/** What stands at [bounds] of the preview, in small. */
@Composable
internal fun AreaPicture(preview: PreviewState.Rendered, bounds: PxRect) {
    val image = remember(preview) { preview.bitmap.asImageBitmap() }
    val left = bounds.left.coerceIn(0, image.width)
    val top = bounds.top.coerceIn(0, image.height)
    val part = IntSize(bounds.right.coerceAtMost(image.width) - left, bounds.bottom.coerceAtMost(image.height) - top)
    Box(
        Modifier.size(72.dp, 48.dp).wallpaperBackdrop(RoundedCornerShape(12.dp)).padding(4.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (part.width <= 0 || part.height <= 0) return@Box
        Image(
            BitmapPainter(image, IntOffset(left, top), part, FilterQuality.Medium),
            contentDescription = null,
            Modifier.clip(RoundedCornerShape(6.dp)),
            contentScale = ContentScale.Inside,
        )
    }
}

@Composable
internal fun PreviewControls(viewModel: EditorViewModel, modifier: Modifier = Modifier) {
    // Where the size and the theme buttons don't fit side by side, as with large text, the buttons go below it.
    FlowRow(
        modifier.fillMaxWidth().padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        viewModel.size?.let { SizeMenu(viewModel, it) }
        if (viewModel.themed) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) { ThemeSwitch(viewModel) }
        }
    }
}

@Composable
private fun ThemeSwitch(viewModel: EditorViewModel) {
    PillSwitch(
        listOf(false, true),
        viewModel.previewDark,
        { viewModel.previewDark = it },
        Modifier.width(104.dp),
    ) { dark ->
        Icon(
            painterResource(if (dark) R.drawable.ic_dark_mode else R.drawable.ic_light_mode),
            stringResource(if (dark) R.string.preview_dark else R.string.preview_light),
            Modifier.size(20.dp),
        )
    }
}

@Composable
private fun SizeMenu(viewModel: EditorViewModel, selected: PreviewSize) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Box {
        Button(
            onClick = { expanded = true },
            colors =
                ButtonDefaults.buttonColors(
                    containerColor = AppColors.raised,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ),
            contentPadding = ButtonDefaults.contentPaddingFor(ButtonDefaults.MinHeight, hasEndIcon = true),
            modifier = Modifier.semantics { role = Role.DropdownList },
        ) {
            val cells = if (viewModel.landscape == true) R.string.preview_cells_landscape else R.string.preview_cells
            Text(
                listOfNotNull(stringResource(cells, selected.columns, selected.rows), caption(selected))
                    .joinToString(" · "),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Icon(
                painterResource(R.drawable.ic_expand_more),
                contentDescription = null,
                modifier = Modifier.padding(start = ButtonDefaults.IconSpacing).size(ButtonDefaults.IconSize),
            )
        }
        DropdownMenuPopup(expanded = expanded, onDismissRequest = { expanded = false }) {
            SizeChoices(viewModel, selected, onChosen = { expanded = false })
        }
    }
}

@Composable
private fun SizeChoices(viewModel: EditorViewModel, selected: PreviewSize, onChosen: () -> Unit) {
    val sizes = viewModel.sizes
    val landscape = viewModel.landscape
    val itemColors =
        MenuDefaults.selectableItemColors(
            containerColor = Color.Transparent,
            selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
            selectedTextColor = MaterialTheme.colorScheme.onSecondaryContainer,
            selectedLeadingIconColor = MaterialTheme.colorScheme.onSecondaryContainer,
        )
    val check: @Composable () -> Unit = {
        Icon(painterResource(R.drawable.ic_check), contentDescription = null)
    }
    val groups = if (landscape == null) 1 else 2
    Column(
        Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(MenuDefaults.GroupSpacing),
    ) {
        DropdownMenuGroup(shapes = MenuDefaults.groupShape(0, groups), containerColor = AppColors.raised) {
            sizes.forEachIndexed { index, size ->
                SelectableDropdownMenuItem(
                    selected = size == selected,
                    onClick = {
                        onChosen()
                        viewModel.selectSize(size)
                    },
                    text = { Text(stringResource(R.string.preview_cells, size.columns, size.rows)) },
                    shapes = MenuDefaults.itemShape(index, sizes.size),
                    colors = itemColors,
                    selectedLeadingIcon = check,
                    supportingText = {
                        val dp =
                            stringResource(
                                R.string.preview_size_dp,
                                size.size.widthDp.roundToInt(),
                                size.size.heightDp.roundToInt(),
                            )
                        Text(listOfNotNull(caption(size), dp).joinToString(" · "))
                    },
                )
            }
        }
        if (landscape != null) {
            DropdownMenuGroup(shapes = MenuDefaults.groupShape(1, groups), containerColor = AppColors.raised) {
                CheckableDropdownMenuItem(
                    checked = landscape,
                    onCheckedChange = {
                        onChosen()
                        viewModel.selectLandscape(it)
                    },
                    text = { Text(stringResource(R.string.preview_landscape)) },
                    shapes = MenuDefaults.itemShape(0, 1),
                    colors = itemColors,
                    checkedLeadingIcon = check,
                )
            }
        }
    }
}

@Composable
private fun caption(size: PreviewSize): String? = when (size.kind) {
    PreviewSize.Kind.THIS_WIDGET -> stringResource(R.string.preview_size_this)
    PreviewSize.Kind.YOUR_WIDGET -> stringResource(R.string.preview_size_yours)
    PreviewSize.Kind.NEW_WIDGET -> stringResource(R.string.preview_size_new)
    PreviewSize.Kind.OTHER -> null
}

private val CORNER_LOADER_SIZE = 20.dp
private const val HIGHLIGHT_ALPHA = 0.3f
