package io.github.hazymorning.ginko.ui.common

import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.hazymorning.ginko.R
import io.github.hazymorning.ginko.render.TemplatePreview
import io.github.hazymorning.ginko.render.WidgetSize
import io.github.hazymorning.ginko.template.TemplateInfo

private val CardWindowShape = RoundedCornerShape(28.dp)

@Composable
fun TemplateCard(
    template: TemplateInfo,
    previewSize: WidgetSize,
    supportingText: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
    selected: Boolean? = null,
    trailing: @Composable (() -> Unit)? = null,
) {
    val preview by rememberTemplatePreview(template, previewSize)
    GalleryCard(
        title = template.name,
        supportingText = supportingText,
        onClick = onClick,
        modifier = modifier,
        onLongClick = onLongClick,
        onLongClickLabel = onLongClickLabel,
        selected = selected,
        windowModifier = Modifier.wallpaperWindow(CardWindowShape),
        trailing = trailing,
    ) {
        TemplateThumbnail(preview, previewSize, Modifier.padding(WINDOW_PADDING))
        if ((preview as? TemplatePreview.Image)?.sample == true) {
            // Over the lower edge of the widget, where it covers nothing that the widget shows.
            SampleBadge(Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp))
        }
        if (selected == true) SelectedBadge(Modifier.align(Alignment.TopEnd).padding(10.dp))
    }
}

@Composable
fun GalleryCard(
    title: String,
    supportingText: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
    selected: Boolean? = null,
    windowModifier: Modifier = Modifier,
    trailing: @Composable (() -> Unit)? = null,
    window: @Composable BoxScope.() -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val touch =
        if (selected == null) {
            Modifier.combinedClickable(
                interactionSource = interaction,
                indication = null,
                onLongClickLabel = onLongClickLabel,
                onLongClick = onLongClick,
                role = Role.Button,
                onClick = onClick,
            )
        } else {
            Modifier.selectable(
                selected,
                interactionSource = interaction,
                indication = null,
                role = Role.RadioButton,
                onClick = onClick,
            )
        }
    val ringColor = MaterialTheme.colorScheme.primary
    Column(modifier.then(touch)) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(4f / 3f)
                .clip(CardWindowShape)
                .then(windowModifier)
                .indication(interaction, ripple())
                .then(if (selected == true) Modifier.border(3.dp, ringColor, CardWindowShape) else Modifier),
            contentAlignment = Alignment.Center,
            content = window,
        )
        CardLabel(title, supportingText, trailing)
    }
}

@Composable
private fun CardLabel(title: String, supportingText: String?, trailing: @Composable (() -> Unit)?) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = LABEL_MIN_HEIGHT).padding(start = 8.dp, top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (supportingText != null) {
                Text(
                    supportingText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        trailing?.invoke()
    }
}

@Composable
private fun SampleBadge(modifier: Modifier = Modifier) {
    Surface(modifier, shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Text(
            stringResource(R.string.thumbnail_sample),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp),
        )
    }
}

@Composable
private fun SelectedBadge(modifier: Modifier = Modifier) {
    Surface(modifier.size(28.dp), shape = CircleShape, color = MaterialTheme.colorScheme.primary) {
        Icon(painterResource(R.drawable.ic_check), contentDescription = null, modifier = Modifier.padding(5.dp))
    }
}

private val WINDOW_PADDING = 16.dp
private val LABEL_MIN_HEIGHT = 56.dp
