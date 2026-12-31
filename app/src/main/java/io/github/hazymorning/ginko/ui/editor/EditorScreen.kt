package io.github.hazymorning.ginko.ui.editor

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hazymorning.ginko.R
import io.github.hazymorning.ginko.ui.common.AppSnackbarHost
import io.github.hazymorning.ginko.ui.common.BackButton
import io.github.hazymorning.ginko.ui.common.CancelButton
import io.github.hazymorning.ginko.ui.common.ConfirmDialog
import io.github.hazymorning.ginko.ui.common.DelayedLoader
import io.github.hazymorning.ginko.ui.common.LineField
import io.github.hazymorning.ginko.ui.common.PermissionsSheet
import io.github.hazymorning.ginko.ui.common.PillSwitch
import io.github.hazymorning.ginko.ui.common.PillText
import io.github.hazymorning.ginko.ui.common.WallpaperScreen
import io.github.hazymorning.ginko.ui.common.copy
import io.github.hazymorning.ginko.ui.common.offer
import io.github.hazymorning.ginko.ui.common.screenBarColors
import io.github.hazymorning.ginko.ui.theme.AppColors
import kotlinx.coroutines.launch

private enum class EditorDialog { LEAVE, PERMISSIONS, ALLOW, NOTICES, LINE, INSERT, VERSIONS }

@Composable
fun EditorScreen(
    viewModel: EditorViewModel,
    onBack: () -> Unit,
    onOpenValues: () -> Unit,
    canAddToHomeScreen: Boolean = false,
) {
    val snackbar = remember { SnackbarHostState() }
    var dialog by rememberSaveable { mutableStateOf<EditorDialog?>(null) }
    LaunchedEffect(viewModel.closeRequested) {
        if (viewModel.closeRequested) onBack()
    }
    LifecycleResumeEffect(viewModel) {
        viewModel.refresh()
        onPauseOrDispose {}
    }
    LifecycleStartEffect(viewModel) {
        viewModel.shown.value = true
        onStopOrDispose { viewModel.shown.value = false }
    }
    EditorMessages(viewModel, snackbar)
    val search = viewModel.search
    BackHandler(enabled = viewModel.hasChanges) { dialog = EditorDialog.LEAVE }
    BackHandler(enabled = search.open, onBack = search::close)

    val homeAssistantReady by viewModel.homeAssistantReady.collectAsStateWithLifecycle()
    val entities: EntitySource? = if (homeAssistantReady) viewModel::entities else null
    val ready = viewModel.loaded && !viewModel.missing
    val showsCode = ready && viewModel.view == EditorView.CODE
    WallpaperScreen {
        Scaffold(
            modifier = Modifier.imePadding(),
            containerColor = Color.Transparent,
            topBar = {
                if (search.open) {
                    SearchBar(search, onReplacedAll = viewModel::reportReplaced)
                } else {
                    Column {
                        EditorBar(
                            viewModel = viewModel,
                            snackbar = snackbar,
                            canAddToHomeScreen = canAddToHomeScreen,
                            onBack = { if (viewModel.hasChanges) dialog = EditorDialog.LEAVE else onBack() },
                            onOpen = { dialog = it },
                        )
                        if (ready && !(showsCode && typing())) ViewSwitch(viewModel.view, viewModel::show)
                    }
                }
            },
            bottomBar = {
                val keys = @Composable { CodeKeys(viewModel::type) }
                if (ready) {
                    EditBar(
                        viewModel.text.undoState,
                        onInsert = { dialog = EditorDialog.INSERT },
                        keys = keys.takeIf { showsCode },
                    )
                }
            },
            snackbarHost = { AppSnackbarHost(snackbar) },
        ) { padding ->
            Workspace(
                viewModel,
                snackbar,
                entities,
                onStatus = {
                    val only = viewModel.notices.singleOrNull()?.line
                    when {
                        viewModel.missingPermissions.isNotEmpty() -> dialog = EditorDialog.ALLOW
                        viewModel.widgetError == null && only != null -> viewModel.goToLine(only)
                        else -> dialog = EditorDialog.NOTICES
                    }
                },
                padding,
            )
        }
    }
    dialog?.let { open ->
        Dialog(open, viewModel, entities, onLeave = onBack, onOpenValues = onOpenValues, onOpen = { dialog = it })
    }
    if (viewModel.conflict != null) {
        ConfirmDialog(
            text = stringResource(R.string.editor_conflict),
            confirm = stringResource(R.string.action_overwrite),
            onConfirm = viewModel::overwrite,
            onDismiss = viewModel::keepEditing,
        )
    }
}

@Composable
private fun typing(): Boolean {
    val ime = WindowInsets.ime
    val density = LocalDensity.current
    val typing by remember(ime, density) { derivedStateOf { ime.getBottom(density) > 0 } }
    return typing
}

@Composable
private fun Dialog(
    open: EditorDialog,
    viewModel: EditorViewModel,
    entities: EntitySource?,
    onLeave: () -> Unit,
    onOpenValues: () -> Unit,
    onOpen: (EditorDialog?) -> Unit,
) {
    val onDismiss = { onOpen(null) }
    when (open) {
        EditorDialog.LEAVE ->
            LeaveDialog(
                onSave = {
                    onDismiss()
                    viewModel.save(close = true)
                },
                onDiscard = {
                    onDismiss()
                    onLeave()
                },
                onDismiss = onDismiss,
            )

        EditorDialog.PERMISSIONS ->
            PermissionsSheet(
                templateName = viewModel.name,
                granted = viewModel.granted,
                onRevoke = viewModel::revoke,
                onDismiss = onDismiss,
            )

        EditorDialog.ALLOW -> AllowDialog(viewModel, onDismiss)

        EditorDialog.NOTICES -> NoticesDialog(viewModel, onDismiss)

        EditorDialog.LINE ->
            LineDialog(
                lineCount = viewModel.lineCount,
                onGo = {
                    onDismiss()
                    viewModel.goToLine(it)
                },
                onDismiss = onDismiss,
            )

        EditorDialog.INSERT ->
            InsertSheet(
                values = viewModel::values,
                received = viewModel.received,
                entities = entities,
                onInsert = { onOpen(if (viewModel.insert(it)) EditorDialog.ALLOW else null) },
                onOpenValues = onOpenValues,
                onDismiss = onDismiss,
            )

        EditorDialog.VERSIONS -> VersionsSheet(viewModel, onDismiss)
    }
}

@Composable
private fun EditorMessages(viewModel: EditorViewModel, snackbar: SnackbarHostState) {
    val resources = LocalResources.current
    LaunchedEffect(viewModel) {
        val undo = resources.getString(R.string.action_undo)
        viewModel.eventFlow.collect { event ->
            launch {
                when (event) {
                    is EditorEvent.Saved -> {
                        val count = event.widgetCount
                        snackbar.showSnackbar(
                            if (count == 0) {
                                resources.getString(R.string.editor_saved)
                            } else {
                                resources.getQuantityString(R.plurals.editor_saved_widgets, count, count)
                            },
                        )
                    }

                    is EditorEvent.Assigned ->
                        snackbar.offer(
                            event.shownEntity?.let { resources.getString(R.string.tap_assigned_entity, it) }
                                ?: resources.getString(R.string.tap_assigned),
                            resources.getString(R.string.action_save),
                        ) { viewModel.save() }

                    is EditorEvent.SetByScript -> {
                        snackbar.currentSnackbarData?.dismiss()
                        val code = resources.getString(R.string.editor_code)
                        snackbar.offer(resources.getString(R.string.tap_set_by_script), code) {
                            viewModel.goTo(event.start)
                        }
                    }

                    EditorEvent.Inserted ->
                        snackbar.offer(resources.getString(R.string.editor_inserted), undo, viewModel::undo)

                    is EditorEvent.Loaded ->
                        snackbar.offer(resources.getString(event.message), undo, viewModel::undo)

                    is EditorEvent.Replaced -> {
                        val count = event.count
                        val text = resources.getQuantityString(R.plurals.search_replaced, count, count)
                        snackbar.offer(text, undo, viewModel::undo)
                    }

                    EditorEvent.PinUnsupported -> snackbar.showSnackbar(resources.getString(R.string.pin_unsupported))

                    EditorEvent.PreviewOutdated -> snackbar.showSnackbar(resources.getString(R.string.tap_outdated))
                }
            }
        }
    }
}

@Composable
private fun EditorBar(
    viewModel: EditorViewModel,
    snackbar: SnackbarHostState,
    canAddToHomeScreen: Boolean,
    onBack: () -> Unit,
    onOpen: (EditorDialog) -> Unit,
) {
    val changed = viewModel.hasChanges
    TopAppBar(
        title = { Text(viewModel.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        subtitle = {
            Text(
                stringResource(if (changed) R.string.editor_unsaved_short else R.string.editor_saved_short),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        navigationIcon = { BackButton(onBack) },
        actions = {
            if (viewModel.missing || !viewModel.loaded) return@TopAppBar
            if (viewModel.view == EditorView.CODE) {
                IconButton(onClick = viewModel.search::open) {
                    Icon(painterResource(R.drawable.ic_search), stringResource(R.string.search_open))
                }
            }
            Button(
                onClick = { viewModel.save() },
                enabled = changed,
                contentPadding = PaddingValues(horizontal = 16.dp),
            ) { Text(stringResource(R.string.action_save), maxLines = 1) }
            EditorMenu(viewModel, snackbar, canAddToHomeScreen, onOpen)
        },
        colors = screenBarColors(),
    )
}

@Composable
private fun EditorMenu(
    viewModel: EditorViewModel,
    snackbar: SnackbarHostState,
    canAddToHomeScreen: Boolean,
    onOpen: (EditorDialog) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val clipboard = LocalClipboard.current
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()

    @Composable
    fun Entry(label: Int, icon: Int, onClick: () -> Unit) = DropdownMenuItem(
        text = { Text(stringResource(label)) },
        leadingIcon = { Icon(painterResource(icon), contentDescription = null) },
        onClick = {
            expanded = false
            onClick()
        },
    )
    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(painterResource(R.drawable.ic_more_vert), stringResource(R.string.editor_menu))
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            shape = RoundedCornerShape(20.dp),
            containerColor = AppColors.raised,
        ) {
            if (canAddToHomeScreen) {
                Entry(R.string.template_add_to_home, R.drawable.ic_add_to_home_screen, viewModel::addToHomeScreen)
            }
            Entry(R.string.permissions_title, R.drawable.ic_shield) { onOpen(EditorDialog.PERMISSIONS) }
            if (viewModel.view == EditorView.CODE) {
                Entry(R.string.line_title, R.drawable.ic_format_list_numbered) { onOpen(EditorDialog.LINE) }
            }
            Entry(R.string.versions_title, R.drawable.ic_history) { onOpen(EditorDialog.VERSIONS) }
            if (viewModel.canReset) Entry(R.string.editor_reset, R.drawable.ic_restore, viewModel::reset)
            Entry(R.string.editor_copy, R.drawable.ic_content_copy) {
                scope.launch {
                    val code = viewModel.text.text.toString()
                    clipboard.copy(viewModel.name, code, snackbar, resources.getString(R.string.editor_copied))
                }
            }
            Entry(R.string.editor_paste, R.drawable.ic_content_paste) {
                scope.launch {
                    val clip = clipboard.getClipEntry()?.clipData
                    val code = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
                    if (code.isNullOrBlank()) {
                        snackbar.showSnackbar(resources.getString(R.string.editor_paste_empty))
                    } else {
                        viewModel.load(code, R.string.editor_pasted)
                    }
                }
            }
        }
    }
}

@Composable
private fun ViewSwitch(view: EditorView, onSelect: (EditorView) -> Unit) {
    PillSwitch(
        EditorView.entries,
        view,
        onSelect,
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp),
        role = Role.Tab,
        height = 48.dp,
    ) { option ->
        val (label, icon) =
            when (option) {
                EditorView.DESIGN -> R.string.editor_design to R.drawable.ic_palette
                EditorView.CODE -> R.string.editor_code to R.drawable.ic_code
            }
        Icon(painterResource(icon), contentDescription = null, Modifier.size(20.dp))
        PillText(stringResource(label))
    }
}

@Composable
private fun Workspace(
    viewModel: EditorViewModel,
    snackbar: SnackbarHostState,
    entities: EntitySource?,
    onStatus: () -> Unit,
    padding: PaddingValues,
) {
    val scope = rememberCoroutineScope()
    val resources = LocalResources.current
    val views = rememberSaveableStateHolder()
    var target by remember { mutableStateOf<PreviewTarget?>(null) }
    when {
        viewModel.missing ->
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Text(
                    stringResource(R.string.template_missing),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

        !viewModel.loaded ->
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) { DelayedLoader() }

        viewModel.view == EditorView.CODE ->
            views.SaveableStateProvider(EditorView.CODE) {
                CodeView(viewModel, onStatus, Modifier.fillMaxSize().padding(padding))
            }

        else ->
            views.SaveableStateProvider(EditorView.DESIGN) {
                DesignView(
                    viewModel,
                    onTarget = { found ->
                        val problem =
                            when {
                                found == null -> R.string.tap_nothing
                                viewModel.statusOf(found) == TargetStatus.OUTDATED -> R.string.tap_outdated
                                else -> null
                            }
                        if (problem == null) {
                            target = found
                        } else {
                            scope.launch { snackbar.showSnackbar(resources.getString(problem)) }
                        }
                    },
                    highlight = target?.bounds,
                    modifier = Modifier.fillMaxSize().padding(padding),
                )
            }
    }
    target?.let { current ->
        TapActionSheet(
            target = current,
            editable = viewModel.statusOf(current) == TargetStatus.EDITABLE,
            effect = remember(current) { viewModel.effectOf(current) },
            shownEntity = viewModel.shownEntityOf(current),
            entities = entities,
            onChoose = { choice ->
                target = null
                viewModel.assignAction(current, choice)
            },
            onLarger = { target = it },
            onDismiss = { target = null },
        ) { (viewModel.preview as? PreviewState.Rendered)?.let { AreaPicture(it, current.bounds) } }
    }
}

@Composable
private fun LeaveDialog(onSave: () -> Unit, onDiscard: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        text = { Text(stringResource(R.string.editor_unsaved)) },
        confirmButton = { TextButton(onClick = onSave) { Text(stringResource(R.string.action_save)) } },
        dismissButton = { TextButton(onClick = onDiscard) { Text(stringResource(R.string.action_discard)) } },
    )
}

@Composable
private fun LineDialog(lineCount: Int, onGo: (Int) -> Unit, onDismiss: () -> Unit) {
    var input by rememberSaveable { mutableStateOf("") }
    val line = input.toIntOrNull()?.takeIf { it in 1..lineCount }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.line_title)) },
        text = {
            LineField(
                input,
                { input = it.filter(Char::isDigit) },
                stringResource(R.string.line_label, lineCount),
                keyboardType = KeyboardType.Number,
            )
        },
        confirmButton = {
            TextButton(onClick = { line?.let(onGo) }, enabled = line != null) {
                Text(stringResource(R.string.line_go))
            }
        },
        dismissButton = { CancelButton(onDismiss) },
    )
}
