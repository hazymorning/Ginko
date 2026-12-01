package io.github.hazymorning.ginko.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.hazymorning.ginko.ui.theme.AppColors

// Connected groups as in the system settings: items 2 dp apart, the group rounded on the outside
// and only slightly on the inside, on the raised surface color.

/** The title above a group. */
@Composable
fun GroupTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 10.dp),
    )
}

/** Items of one group, [ListItemDefaults.SegmentedGap] apart. */
@Composable
fun Group(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
        content = content,
    )
}

/** The shape of item [index] of [count]: large outer, small inner corners. */
private fun groupShape(index: Int, count: Int): RoundedCornerShape {
    val top = if (index == 0) OUTER_CORNER else INNER_CORNER
    val bottom = if (index == count - 1) OUTER_CORNER else INNER_CORNER
    return RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
}

@Composable
private fun groupShapes(index: Int, count: Int): ListItemShapes {
    val shape = groupShape(index, count)
    // A pressed item rounds all its corners, as items of the system settings do.
    return ListItemDefaults.shapes(
        shape = shape,
        selectedShape = shape,
        pressedShape = RoundedCornerShape(OUTER_CORNER),
    )
}

@Composable
private fun groupColors(): ListItemColors = ListItemDefaults.segmentedColors(
    containerColor = AppColors.raised,
    selectedContainerColor = AppColors.raised,
    supportingContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
)

/**
 * Item [index] of [count] in a group: an icon in a tonal circle (or other [leading] content), a
 * headline, a short supporting text and trailing content. With [onClick] the item is one button.
 */
@Composable
fun GroupItem(
    index: Int,
    count: Int,
    headline: String,
    modifier: Modifier = Modifier,
    supporting: String? = null,
    supportingColor: Color = Color.Unspecified,
    icon: Int? = null,
    leading: (@Composable () -> Unit)? = icon?.let { { IconCircle(it) } },
    onClick: (() -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = null,
) {
    val supportingContent: (@Composable () -> Unit)? = supporting?.let { { Text(it, color = supportingColor) } }
    if (onClick != null) {
        SegmentedListItem(
            onClick = onClick,
            shapes = groupShapes(index, count),
            modifier = modifier,
            leadingContent = leading,
            trailingContent = trailing,
            supportingContent = supportingContent,
            colors = groupColors(),
        ) { Text(headline) }
    } else {
        SegmentedListItem(
            shapes = groupShapes(index, count),
            modifier = modifier,
            leadingContent = leading,
            trailingContent = trailing,
            supportingContent = supportingContent,
            colors = groupColors(),
        ) { Text(headline) }
    }
}

/** An item that switches something on and off; the whole item toggles the switch. */
@Composable
fun GroupSwitchItem(
    index: Int,
    count: Int,
    headline: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    supporting: @Composable (() -> Unit)? = null,
    icon: Int? = null,
) {
    SegmentedListItem(
        onClick = { onCheckedChange(!checked) },
        shapes = groupShapes(index, count),
        modifier =
            modifier.semantics {
                role = Role.Switch
                toggleableState = ToggleableState(checked)
            },
        leadingContent = icon?.let { { IconCircle(it) } },
        trailingContent = { Switch(checked = checked, onCheckedChange = null) },
        supportingContent = supporting,
        colors = groupColors(),
    ) { Text(headline) }
}

/** Free content as item [index] of [count], for forms inside a group. */
@Composable
fun GroupCard(index: Int, count: Int, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier.fillMaxWidth(), shape = groupShape(index, count), color = AppColors.raised) {
        Column(
            Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }
}

/** An icon in a tonal circle, the leading element of group items. */
@Composable
fun IconCircle(icon: Int, modifier: Modifier = Modifier, size: Dp = 40.dp) {
    Surface(modifier.size(size), shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                painterResource(icon),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(size * ICON_RATIO),
            )
        }
    }
}

private val OUTER_CORNER = 24.dp
private val INNER_CORNER = 4.dp
private const val ICON_RATIO = 0.55f
