package io.github.hazymorning.ginko.ui.configure

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hazymorning.ginko.R
import io.github.hazymorning.ginko.template.TemplateInfo
import io.github.hazymorning.ginko.ui.common.CollapsingBarScreen
import io.github.hazymorning.ginko.ui.common.GalleryCard
import io.github.hazymorning.ginko.ui.common.TemplateCard
import io.github.hazymorning.ginko.ui.common.TemplateGrid
import io.github.hazymorning.ginko.ui.common.WallpaperScreen
import io.github.hazymorning.ginko.ui.theme.AppColors

@Composable
fun ConfigureScreen(
    viewModel: ConfigureViewModel,
    onOpenEditor: (String) -> Unit,
    onApplied: (liveUpdates: Boolean) -> Unit,
    onClose: () -> Unit,
) {
    val templates by viewModel.templates.collectAsStateWithLifecycle()
    val otherUses by viewModel.otherUses.collectAsStateWithLifecycle()
    val selected = templates.firstOrNull { it.id == viewModel.selected }

    LaunchedEffect(viewModel) {
        viewModel.eventFlow.collect { event ->
            when (event) {
                is ConfigureEvent.OpenEditor -> onOpenEditor(event.templateId)
                is ConfigureEvent.Applied -> onApplied(event.liveUpdates)
            }
        }
    }

    WallpaperScreen {
        CollapsingBarScreen(
            title =
                stringResource(
                    if (viewModel.configured) R.string.configure_title_edit else R.string.configure_title_new,
                ),
            subtitle = stringResource(R.string.configure_choose_hint),
            navigationIcon = {
                IconButton(onClick = onClose) {
                    Icon(painterResource(R.drawable.ic_close), stringResource(R.string.action_close))
                }
            },
            containerColor = Color.Transparent,
            bottomBar = {
                ConfirmBar(
                    template = selected,
                    otherUses = selected?.let { otherUses[it.id] } ?: 0,
                    applying = viewModel.applying,
                    onEdit = viewModel::edit,
                    onEditCopy = viewModel::editCopy,
                    onDone = viewModel::apply,
                )
            },
        ) { padding ->
            TemplateGrid(padding) {
                items(templates, key = TemplateInfo::id) { template ->
                    TemplateCard(
                        template = template,
                        previewSize = viewModel.size,
                        supportingText = null,
                        selected = template.id == viewModel.selected,
                        onClick = { viewModel.select(template.id) },
                    )
                }
                item {
                    NewTemplateCard(onClick = viewModel::createTemplate)
                }
            }
        }
    }
}

@Composable
private fun ConfirmBar(
    template: TemplateInfo?,
    otherUses: Int,
    applying: Boolean,
    onEdit: () -> Unit,
    onEditCopy: () -> Unit,
    onDone: () -> Unit,
) {
    Surface(
        color = AppColors.raised,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val shared = template != null && otherUses > 0
            if (shared) {
                Text(
                    pluralStringResource(R.plurals.configure_shared, otherUses, otherUses),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            // Large text wraps a button to the next row instead of breaking its words.
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                maxItemsInEachRow = 2,
            ) {
                val share = Modifier.weight(1f)
                if (template != null) BarButton(R.string.configure_edit, R.drawable.ic_edit, onEdit, share)
                if (shared) BarButton(R.string.configure_edit_copy, R.drawable.ic_content_copy, onEditCopy, share)
                BarButton(
                    R.string.action_done,
                    R.drawable.ic_check,
                    onDone,
                    share,
                    main = true,
                    enabled = template != null && !applying,
                )
            }
        }
    }
}

@Composable
private fun BarButton(
    label: Int,
    icon: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    main: Boolean = false,
    enabled: Boolean = true,
) {
    val height = ButtonDefaults.MediumContainerHeight
    Button(
        onClick = onClick,
        enabled = enabled,
        colors = if (main) ButtonDefaults.buttonColors() else ButtonDefaults.filledTonalButtonColors(),
        contentPadding = PaddingValues(horizontal = 16.dp),
        modifier = modifier.heightIn(min = height),
    ) {
        Icon(
            painterResource(icon),
            contentDescription = null,
            modifier = Modifier.size(ButtonDefaults.iconSizeFor(height)),
        )
        Text(
            stringResource(label),
            style = ButtonDefaults.textStyleFor(height),
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(start = ButtonDefaults.iconSpacingFor(height)),
        )
    }
}

@Composable
private fun NewTemplateCard(onClick: () -> Unit) {
    GalleryCard(
        title = stringResource(R.string.template_new_name),
        supportingText = null,
        onClick = onClick,
        windowModifier = Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Icon(
            painterResource(R.drawable.ic_add),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(32.dp),
        )
    }
}
