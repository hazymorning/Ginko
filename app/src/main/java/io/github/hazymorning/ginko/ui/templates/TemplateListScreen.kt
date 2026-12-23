package io.github.hazymorning.ginko.ui.templates

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButtonMenu
import androidx.compose.material3.FloatingActionButtonMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleFloatingActionButton
import androidx.compose.material3.ToggleFloatingActionButtonDefaults.animateIcon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.hazymorning.ginko.R
import io.github.hazymorning.ginko.appupdate.UpdateMessages
import io.github.hazymorning.ginko.template.BuiltInTemplate
import io.github.hazymorning.ginko.template.TemplateInfo
import io.github.hazymorning.ginko.ui.common.AfterDelay
import io.github.hazymorning.ginko.ui.common.AppSnackbarHost
import io.github.hazymorning.ginko.ui.common.CancelButton
import io.github.hazymorning.ginko.ui.common.CollapsingBarScreen
import io.github.hazymorning.ginko.ui.common.ConfirmDialog
import io.github.hazymorning.ginko.ui.common.IconCircle
import io.github.hazymorning.ginko.ui.common.LineField
import io.github.hazymorning.ginko.ui.common.LoaderLine
import io.github.hazymorning.ginko.ui.common.PermissionsSheet
import io.github.hazymorning.ginko.ui.common.TemplateCard
import io.github.hazymorning.ginko.ui.common.TemplateGrid
import io.github.hazymorning.ginko.ui.common.WallpaperScreen
import io.github.hazymorning.ginko.ui.common.offer
import io.github.hazymorning.ginko.ui.theme.AppColors
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TemplateListScreen(
    onOpenEditor: (String) -> Unit,
    onOpenSettings: () -> Unit,
    viewModel: TemplateListViewModel = viewModel(factory = TemplateListViewModel.Factory),
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    UpdateMessages(snackbar)
    var dialog by remember { mutableStateOf<ListDialog?>(null) }
    var newMenu by rememberSaveable { mutableStateOf(false) }
    val openDocument =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            uri?.let(viewModel::importDocument)
        }
    BackHandler(enabled = newMenu) { newMenu = false }

    LaunchedEffect(viewModel) {
        viewModel.eventFlow.collect { event ->
            when (event) {
                is TemplateListEvent.OpenEditor -> onOpenEditor(event.templateId)

                is TemplateListEvent.Share -> context.startActivity(event.intent)

                is TemplateListEvent.Message -> launch { snackbar.showSnackbar(event.text) }

                is TemplateListEvent.Deleted ->
                    launch {
                        snackbar.offer(
                            resources.getString(R.string.template_deleted, event.info.name),
                            resources.getString(R.string.action_undo),
                        ) { viewModel.restore(event.info, event.source) }
                    }
            }
        }
    }

    WallpaperScreen {
        CollapsingBarScreen(
            title = stringResource(R.string.template_list_title),
            actions = {
                IconButton(onClick = onOpenSettings) {
                    Icon(painterResource(R.drawable.ic_settings), stringResource(R.string.settings_title))
                }
            },
            containerColor = Color.Transparent,
        ) { padding ->
            Box(Modifier.fillMaxSize()) {
                state?.let { current ->
                    if (current.items.isEmpty()) {
                        EmptyGallery(Modifier.padding(padding).align(Alignment.Center))
                    } else {
                        Gallery(current, viewModel, padding, onOpen = onOpenEditor, onOpenDialog = { dialog = it })
                    }
                }
                if (viewModel.importing) {
                    AfterDelay {
                        LoaderLine(
                            Modifier
                                .padding(padding)
                                .align(Alignment.TopCenter)
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp),
                        )
                    }
                }
                AnimatedVisibility(newMenu, enter = fadeIn(), exit = fadeOut()) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.background.copy(alpha = SCRIM_ALPHA))
                            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                                newMenu = false
                            },
                    )
                }
                NewTemplateMenu(
                    expanded = newMenu,
                    onExpandedChange = { newMenu = it },
                    onPick = { start ->
                        newMenu = false
                        viewModel.create(start)
                    },
                    onImport = {
                        newMenu = false
                        dialog = ListDialog.ImportChoice
                    },
                    modifier = Modifier.align(Alignment.BottomEnd).windowInsetsPadding(WindowInsets.navigationBars),
                )
                AppSnackbarHost(
                    snackbar,
                    Modifier
                        .align(Alignment.BottomCenter)
                        .windowInsetsPadding(WindowInsets.navigationBars)
                        .padding(bottom = SNACKBAR_ABOVE_FAB),
                )
            }
        }
    }

    dialog?.let { open ->
        CurrentDialog(
            open,
            viewModel,
            onPickFile = { openDocument.launch(arrayOf("text/html", "application/xhtml+xml", "text/plain")) },
            onChange = { dialog = it },
        )
    }
}

private sealed interface ListDialog {
    data object ImportChoice : ListDialog

    data object ImportUrl : ListDialog

    data class Rename(val template: TemplateInfo) : ListDialog

    data class Reload(val template: TemplateInfo) : ListDialog

    data class Update(val template: TemplateInfo, val builtIn: BuiltInTemplate) : ListDialog

    data class Permissions(val templateId: String) : ListDialog
}

@Composable
private fun CurrentDialog(
    dialog: ListDialog,
    viewModel: TemplateListViewModel,
    onPickFile: () -> Unit,
    onChange: (ListDialog?) -> Unit,
) {
    val close = { onChange(null) }
    when (dialog) {
        ListDialog.ImportChoice ->
            ImportChoiceDialog(
                onFile = {
                    close()
                    onPickFile()
                },
                onUrl = { onChange(ListDialog.ImportUrl) },
                onDismiss = close,
            )

        ListDialog.ImportUrl ->
            TextInputDialog(
                title = stringResource(R.string.import_url_title),
                label = stringResource(R.string.import_url_label),
                initial = "https://",
                confirm = stringResource(R.string.action_import),
                onConfirm = {
                    close()
                    viewModel.importUrl(it)
                },
                onDismiss = close,
            )

        is ListDialog.Rename ->
            TextInputDialog(
                title = stringResource(R.string.action_rename),
                label = stringResource(R.string.template_name_label),
                initial = dialog.template.name,
                confirm = stringResource(R.string.action_rename),
                onConfirm = {
                    close()
                    viewModel.rename(dialog.template, it)
                },
                onDismiss = close,
            )

        is ListDialog.Reload ->
            ConfirmDialog(
                text = stringResource(R.string.template_reload_confirm, dialog.template.name),
                confirm = stringResource(R.string.action_reload),
                onConfirm = {
                    close()
                    viewModel.reload(dialog.template)
                },
                onDismiss = close,
            )

        is ListDialog.Update ->
            ConfirmDialog(
                text = stringResource(R.string.template_update_confirm, dialog.template.name),
                confirm = stringResource(R.string.action_update),
                onConfirm = {
                    close()
                    viewModel.update(dialog.template, dialog.builtIn)
                },
                onDismiss = close,
            )

        is ListDialog.Permissions -> {
            val state by viewModel.state.collectAsStateWithLifecycle()
            val template = state?.items?.firstOrNull { it.info.id == dialog.templateId }?.info
            LaunchedEffect(template == null) { if (template == null) close() }
            if (template != null) {
                PermissionsSheet(
                    templateName = template.name,
                    granted = template.permissions,
                    onRevoke = { viewModel.revoke(template, it) },
                    onDismiss = close,
                )
            }
        }
    }
}

private enum class CardAction(val label: Int, val icon: Int) {
    ADD_TO_HOME(R.string.template_add_to_home, R.drawable.ic_add_to_home_screen),
    RENAME(R.string.action_rename, R.drawable.ic_rename),
    DUPLICATE(R.string.action_duplicate, R.drawable.ic_content_copy),
    SHARE(R.string.action_share, R.drawable.ic_share),
    PERMISSIONS(R.string.permissions_title, R.drawable.ic_shield),
    RELOAD(R.string.action_reload, R.drawable.ic_refresh),
    UPDATE(R.string.action_update, R.drawable.ic_refresh),
    DELETE(R.string.action_delete, R.drawable.ic_delete),
}

@Composable
private fun Gallery(
    state: TemplateListState,
    viewModel: TemplateListViewModel,
    padding: PaddingValues,
    onOpen: (String) -> Unit,
    onOpenDialog: (ListDialog) -> Unit,
) {
    TemplateGrid(padding, bottom = GALLERY_BOTTOM) {
        if (!state.hasWidgets) {
            item(span = { GridItemSpan(maxLineSpan) }) { FirstWidgetHint(viewModel.canAddToHomeScreen) }
        }
        items(state.items, key = { it.info.id }) { item ->
            var menu by remember { mutableStateOf(false) }
            val template = item.info
            TemplateCard(
                template = template,
                previewSize = item.previewSize,
                supportingText =
                    listOfNotNull(
                        usageText(item.widgetCount),
                        stringResource(R.string.template_update_available).takeIf { item.newer != null },
                    ).joinToString(" · "),
                onClick = { onOpen(template.id) },
                onLongClick = { menu = true },
                onLongClickLabel = stringResource(R.string.template_actions),
                modifier = Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null),
                trailing = {
                    CardMenu(
                        actions =
                            CardAction.entries.filter { action ->
                                when (action) {
                                    CardAction.ADD_TO_HOME -> viewModel.canAddToHomeScreen
                                    CardAction.RELOAD -> template.sourceUrl != null
                                    CardAction.UPDATE -> item.newer != null
                                    else -> true
                                }
                            },
                        expanded = menu,
                        onExpandedChange = { menu = it },
                        onAction = { action ->
                            when (action) {
                                CardAction.ADD_TO_HOME -> viewModel.addToHomeScreen(template)
                                CardAction.RENAME -> onOpenDialog(ListDialog.Rename(template))
                                CardAction.DUPLICATE -> viewModel.duplicate(template)
                                CardAction.SHARE -> viewModel.share(template)
                                CardAction.PERMISSIONS -> onOpenDialog(ListDialog.Permissions(template.id))
                                CardAction.RELOAD -> onOpenDialog(ListDialog.Reload(template))
                                CardAction.UPDATE -> item.newer?.let { onOpenDialog(ListDialog.Update(template, it)) }
                                CardAction.DELETE -> viewModel.delete(template)
                            }
                        },
                    )
                },
            )
        }
    }
}

@Composable
private fun usageText(widgetCount: Int): String = if (widgetCount == 0) {
    stringResource(R.string.template_unused)
} else {
    pluralStringResource(R.plurals.template_usage, widgetCount, widgetCount)
}

@Composable
private fun CardMenu(
    actions: List<CardAction>,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onAction: (CardAction) -> Unit,
) {
    Box {
        IconButton(onClick = { onExpandedChange(true) }) {
            Icon(painterResource(R.drawable.ic_more_vert), stringResource(R.string.template_actions))
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { onExpandedChange(false) },
            shape = RoundedCornerShape(20.dp),
            containerColor = AppColors.raised,
        ) {
            for (action in actions) {
                DropdownMenuItem(
                    text = { Text(stringResource(action.label)) },
                    leadingIcon = { Icon(painterResource(action.icon), contentDescription = null) },
                    onClick = {
                        onExpandedChange(false)
                        onAction(action)
                    },
                )
            }
        }
    }
}

@Composable
private fun FirstWidgetHint(canAddToHomeScreen: Boolean) {
    Surface(shape = RoundedCornerShape(28.dp), color = AppColors.raised) {
        Row(
            Modifier.fillMaxWidth().padding(20.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            IconCircle(R.drawable.ic_widgets_rounded)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.first_widget_title), style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(
                        if (canAddToHomeScreen) R.string.first_widget_text else R.string.first_widget_text_launcher,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun EmptyGallery(modifier: Modifier = Modifier) {
    Column(
        modifier.padding(horizontal = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        IconCircle(R.drawable.ic_widgets_rounded, size = 88.dp)
        Text(
            stringResource(R.string.templates_empty_title),
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 12.dp),
        )
        Text(
            stringResource(R.string.templates_empty),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun NewTemplateMenu(
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onPick: (BuiltInTemplate?) -> Unit,
    onImport: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val menuLabel = stringResource(R.string.new_template_title)
    val openState = stringResource(if (expanded) R.string.menu_open else R.string.menu_closed)
    FloatingActionButtonMenu(
        expanded = expanded,
        modifier = modifier,
        button = {
            ToggleFloatingActionButton(
                checked = expanded,
                onCheckedChange = onExpandedChange,
                modifier =
                    Modifier.semantics {
                        traversalIndex = -1f
                        contentDescription = menuLabel
                        stateDescription = openState
                    },
            ) {
                val icon = if (checkedProgress > 0.5f) R.drawable.ic_close else R.drawable.ic_add
                Icon(
                    painterResource(icon),
                    contentDescription = null,
                    modifier = Modifier.animateIcon({ checkedProgress }),
                )
            }
        },
    ) {
        val starts =
            listOf(Triple(null, R.string.new_template_empty, R.drawable.ic_draft)) +
                BuiltInTemplate.entries.map { Triple(it, it.nameRes, it.icon) }
        for ((start, label, icon) in starts) {
            FloatingActionButtonMenuItem(
                onClick = { onPick(start) },
                icon = { Icon(painterResource(icon), contentDescription = null) },
                text = { Text(stringResource(label)) },
            )
        }
        FloatingActionButtonMenuItem(
            onClick = onImport,
            icon = { Icon(painterResource(R.drawable.ic_download), contentDescription = null) },
            text = { Text(stringResource(R.string.action_import)) },
        )
    }
}

private val BuiltInTemplate.icon: Int
    get() =
        when (this) {
            BuiltInTemplate.CLOCK -> R.drawable.ic_schedule
            BuiltInTemplate.WEATHER -> R.drawable.ic_partly_cloudy
            BuiltInTemplate.NEXT -> R.drawable.ic_event
            BuiltInTemplate.HOME -> R.drawable.ic_home
            BuiltInTemplate.TILES -> R.drawable.ic_apps
        }

@Composable
private fun ImportChoiceDialog(onFile: () -> Unit, onUrl: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(painterResource(R.drawable.ic_download), contentDescription = null) },
        title = { Text(stringResource(R.string.action_import)) },
        text = { Text(stringResource(R.string.import_choice_text)) },
        confirmButton = { TextButton(onClick = onFile) { Text(stringResource(R.string.import_from_file)) } },
        dismissButton = { TextButton(onClick = onUrl) { Text(stringResource(R.string.import_from_url)) } },
    )
}

@Composable
private fun TextInputDialog(
    title: String,
    label: String,
    initial: String,
    confirm: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var value by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            LineField(value, { value = it }, label, Modifier.fillMaxWidth())
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(value) }, enabled = value.isNotBlank()) { Text(confirm) }
        },
        dismissButton = { CancelButton(onDismiss) },
    )
}

private val GALLERY_BOTTOM = 104.dp
private val SNACKBAR_ABOVE_FAB = 88.dp
private const val SCRIM_ALPHA = 0.8f
