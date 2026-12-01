package io.github.hazymorning.ginko.ui.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ShapeDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonColors
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.ToggleButtonShapes
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.hazymorning.ginko.R
import io.github.hazymorning.ginko.render.PageMessage
import io.github.hazymorning.ginko.render.PxRect
import io.github.hazymorning.ginko.render.WidgetSize
import io.github.hazymorning.ginko.ui.common.DelayedLoader
import io.github.hazymorning.ginko.ui.common.Group
import io.github.hazymorning.ginko.ui.common.GroupItem
import io.github.hazymorning.ginko.ui.common.WindowNotice
import io.github.hazymorning.ginko.ui.common.wallpaperWindow
import io.github.hazymorning.ginko.ui.theme.AppColors
import io.github.hazymorning.ginko.widget.Hotspot
import io.github.hazymorning.ginko.widget.ParsedAction
import io.github.hazymorning.ginko.widget.WidgetAction

/**
 * Live preview on the wallpaper, with size and light or dark choice below, then what the tap areas
 * do and the page's warnings and messages. A tap on the preview reports the point in bitmap pixels
 * ([onTap]); a tap on a tap area of the list reports its index ([onEditHotspot]). [highlight]
 * marks the element being changed.
 */
@Composable
fun PreviewPane(
    state: PreviewState,
    rendering: Boolean,
    sizes: List<WidgetSize>,
    selected: WidgetSize,
    onSelect: (WidgetSize) -> Unit,
    dark: Boolean?,
    onDarkChange: (Boolean) -> Unit,
    onTap: (x: Int, y: Int) -> Unit,
    onEditHotspot: (Int) -> Unit,
    highlight: PxRect?,
    /** The pane reaches the bottom edge, under the floating toolbar and the navigation bar. */
    reachesBottom: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(
        // No overscroll stretch: it would cover the window onto the wallpaper.
        modifier.verticalScroll(rememberScrollState(), overscrollEffect = null),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        PreviewWindow(state, rendering, selected, highlight, onTap, Modifier.padding(horizontal = 16.dp))
        Controls(sizes, selected, onSelect, dark, onDarkChange)
        when (state) {
            PreviewState.Waiting, PreviewState.NeedsHomeAssistant, PreviewState.NeedsPermission -> {}

            is PreviewState.Failed -> {
                Notes {
                    Note(R.drawable.ic_error_circle, state.error, MaterialTheme.colorScheme.error)
                    Messages(state.messages)
                }
            }

            is PreviewState.Rendered -> {
                Notes {
                    Note(R.drawable.ic_touch_app, stringResource(R.string.preview_tap_hint))
                    state.warnings.forEach { Note(R.drawable.ic_warning, it, MaterialTheme.colorScheme.tertiary) }
                    Messages(state.messages)
                }
                Hotspots(state.hotspots, onEditHotspot)
            }
        }
        Spacer(if (reachesBottom) Modifier.navigationBarsPadding().height(TOOLBAR_SPACE) else Modifier.height(8.dp))
    }
}

/** The preview at its size (smaller if the screen is narrower) in a window onto the wallpaper. */
@Composable
private fun PreviewWindow(
    state: PreviewState,
    rendering: Boolean,
    size: WidgetSize,
    highlight: PxRect?,
    onTap: (x: Int, y: Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(28.dp)
    Box(
        modifier
            .fillMaxWidth()
            .heightIn(min = WINDOW_MIN_HEIGHT)
            .wallpaperWindow(shape)
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        when (state) {
            PreviewState.Waiting -> DelayedLoader()

            PreviewState.NeedsHomeAssistant -> WindowNotice(
                R.drawable.ic_info,
                stringResource(R.string.needs_home_assistant),
            )

            PreviewState.NeedsPermission -> WindowNotice(
                R.drawable.ic_info,
                stringResource(R.string.preview_needs_permission),
            )

            is PreviewState.Failed -> WindowNotice(
                R.drawable.ic_error_circle,
                stringResource(R.string.thumbnail_failed),
            )

            is PreviewState.Rendered -> Rendered(state, size, highlight, onTap)
        }
        // A new image is on its way; the old one stays until then.
        if (rendering && state !is PreviewState.Waiting) {
            DelayedLoader(Modifier.align(Alignment.TopEnd), size = CORNER_LOADER_SIZE)
        }
    }
}

@Composable
private fun Rendered(
    state: PreviewState.Rendered,
    size: WidgetSize,
    highlight: PxRect?,
    onTap: (x: Int, y: Int) -> Unit,
) {
    val outline = MaterialTheme.colorScheme.primary
    Box(
        Modifier
            .widthIn(max = size.widthDp.dp)
            .fillMaxWidth()
            .aspectRatio(size.widthDp / size.heightDp)
            .pointerInput(state) {
                detectTapGestures { offset ->
                    val scale = this.size.width.toFloat() / state.bitmap.width
                    onTap((offset.x / scale).toInt(), (offset.y / scale).toInt())
                }
            },
    ) {
        Image(
            bitmap = state.bitmap.asImageBitmap(),
            contentDescription = stringResource(R.string.preview_description),
            modifier = Modifier.fillMaxSize(),
        )
        Canvas(Modifier.fillMaxSize()) {
            val scale = this.size.width / state.bitmap.width
            val radius = CornerRadius(AREA_RADIUS.toPx())

            fun PxRect.topLeft() = Offset(left * scale, top * scale)

            fun PxRect.size() = Size(width * scale, height * scale)
            for (hotspot in state.hotspots) {
                drawRoundRect(
                    outline,
                    hotspot.bounds.topLeft(),
                    hotspot.bounds.size(),
                    radius,
                    style = Stroke(2.dp.toPx()),
                )
            }
            highlight?.let { bounds ->
                drawRoundRect(outline.copy(alpha = HIGHLIGHT_ALPHA), bounds.topLeft(), bounds.size(), radius)
                drawRoundRect(outline, bounds.topLeft(), bounds.size(), radius, style = Stroke(3.dp.toPx()))
            }
        }
    }
}

/** Size, and light or dark for templates that follow the theme, as connected button groups. */
@Composable
private fun Controls(
    sizes: List<WidgetSize>,
    selected: WidgetSize,
    onSelect: (WidgetSize) -> Unit,
    dark: Boolean?,
    onDarkChange: (Boolean) -> Unit,
) {
    Row(
        Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
            sizes.forEachIndexed { index, size ->
                ToggleButton(
                    checked = size == selected,
                    onCheckedChange = { onSelect(size) },
                    shapes = connectedShapes(index, sizes.size),
                    colors = connectedColors(),
                    modifier = Modifier.semantics { role = Role.RadioButton },
                ) {
                    Text(stringResource(R.string.preview_size, size.widthDp.toInt(), size.heightDp.toInt()))
                }
            }
        }
        // Null: the template does not follow the theme, so there is no dark variant to show.
        if (dark != null) {
            val themes = listOf(false to R.drawable.ic_light_mode, true to R.drawable.ic_dark_mode)
            Row(horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
                themes.forEachIndexed { index, (value, icon) ->
                    val label = stringResource(if (value) R.string.preview_dark else R.string.preview_light)
                    ToggleButton(
                        checked = dark == value,
                        onCheckedChange = { if (dark != value) onDarkChange(value) },
                        shapes = connectedShapes(index, themes.size),
                        colors = connectedColors(),
                        modifier =
                            Modifier.semantics {
                                role = Role.RadioButton
                                contentDescription = label
                            },
                    ) {
                        Icon(
                            painterResource(icon),
                            contentDescription = null,
                            Modifier.size(ToggleButtonDefaults.IconSize),
                        )
                    }
                }
            }
        }
    }
}

/** Each button keeps its place's shape when pressed or checked; corners that morph would feel restless. */
@Composable
private fun connectedShapes(index: Int, count: Int): ToggleButtonShapes {
    val shape =
        when (index) {
            0 -> ButtonGroupDefaults.connectedLeadingButtonShape
            count - 1 -> ButtonGroupDefaults.connectedTrailingButtonShape
            else -> ShapeDefaults.Small
        }
    return ToggleButtonShapes(shape, pressedShape = shape, checkedShape = shape)
}

/** Tonal: the screen's accent stays with the preview's tap areas. */
@Composable
private fun connectedColors(): ToggleButtonColors = ToggleButtonDefaults.colors(
    containerColor = AppColors.raised,
    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    checkedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
    checkedContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
)

/** Short notes under the controls, each with its symbol. */
@Composable
private fun Notes(content: @Composable () -> Unit) {
    Column(
        Modifier.padding(horizontal = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) { content() }
}

/** What each outlined area does when tapped, so no action stays hidden behind a harmless look. */
@Composable
private fun Hotspots(hotspots: List<Hotspot>, onEdit: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            stringResource(R.string.preview_hotspots, hotspots.size, Hotspot.MAX_PER_WIDGET),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 4.dp),
        )
        if (hotspots.isEmpty()) return@Column
        Group {
            hotspots.forEachIndexed { index, hotspot ->
                GroupItem(
                    index = index,
                    count = hotspots.size,
                    headline = actionText(hotspot.action),
                    onClick = { onEdit(index) },
                    leading = { AreaNumber(index + 1) },
                    trailing = {
                        Icon(
                            painterResource(R.drawable.ic_edit),
                            contentDescription = stringResource(R.string.tap_edit),
                        )
                    },
                )
            }
        }
    }
}

/** The number of a tap area, as in its outline's order. */
@Composable
private fun AreaNumber(number: Int) {
    Surface(Modifier.size(32.dp), shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer) {
        Box(contentAlignment = Alignment.Center) {
            Text(number.toString(), style = MaterialTheme.typography.labelLarge)
        }
    }
}

private val WINDOW_MIN_HEIGHT = 168.dp

/** Smaller than the loader in the middle, as the previous image stays in view beside it. */
private val CORNER_LOADER_SIZE = 20.dp
private val AREA_RADIUS = 6.dp
private const val HIGHLIGHT_ALPHA = 0.3f

@Composable
internal fun actionText(action: ParsedAction): String = when (action) {
    is ParsedAction.Invalid -> stringResource(R.string.hotspot_invalid, action.raw)

    is ParsedAction.Valid -> {
        when (val valid = action.action) {
            is WidgetAction.OpenApp -> stringResource(R.string.hotspot_app, valid.packageName)

            is WidgetAction.OpenDefaultApp -> stringResource(
                R.string.hotspot_default_app,
                stringResource(valid.role.label),
            )

            is WidgetAction.OpenUri -> stringResource(R.string.hotspot_link, valid.uri)

            is WidgetAction.SendIntent -> stringResource(R.string.hotspot_intent, valid.action)

            WidgetAction.Refresh -> stringResource(R.string.hotspot_refresh)

            is WidgetAction.CallHomeAssistant -> {
                val service = "${valid.domain}.${valid.service}"
                valid.entityId?.let { stringResource(R.string.hotspot_home_assistant_entity, service, it) }
                    ?: stringResource(R.string.hotspot_home_assistant, service)
            }
        }
    }
}

@Composable
private fun Messages(messages: List<PageMessage>) {
    for (message in messages) {
        val (icon, color) =
            when (message.level) {
                PageMessage.Level.ERROR -> R.drawable.ic_error_circle to MaterialTheme.colorScheme.error
                PageMessage.Level.WARNING -> R.drawable.ic_warning to MaterialTheme.colorScheme.tertiary
                PageMessage.Level.LOG -> R.drawable.ic_info to MaterialTheme.colorScheme.onSurfaceVariant
            }
        val text =
            if (message.line > 0) {
                stringResource(R.string.preview_message_line, message.text, message.line)
            } else {
                message.text
            }
        Note(icon, text, color)
    }
}

@Composable
private fun Note(icon: Int, text: String, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
        Icon(painterResource(icon), contentDescription = null, tint = color, modifier = Modifier.size(20.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = color)
    }
}
