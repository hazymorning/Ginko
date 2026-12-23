package io.github.hazymorning.ginko.ui.editor

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hazymorning.ginko.R
import io.github.hazymorning.ginko.template.TemplatePermissions
import io.github.hazymorning.ginko.ui.common.AppSnackbarHost
import io.github.hazymorning.ginko.ui.common.BackButton
import io.github.hazymorning.ginko.ui.common.ConfirmDialog
import io.github.hazymorning.ginko.ui.common.PermissionsSheet
import io.github.hazymorning.ginko.ui.common.WallpaperScreen
import io.github.hazymorning.ginko.ui.common.copy
import io.github.hazymorning.ginko.ui.common.offer
import io.github.hazymorning.ginko.ui.common.permissionText
import io.github.hazymorning.ginko.ui.common.screenBarColors
import io.github.hazymorning.ginko.ui.common.withoutBottom
import io.github.hazymorning.ginko.ui.theme.AppColors
import kotlinx.coroutines.launch

@Composable
fun EditorScreen(viewModel: EditorViewModel, onBack: () -> Unit, canAddToHomeScreen: Boolean = false) {
    val snackbar = remember { SnackbarHostState() }
    var confirmLeave by rememberSaveable { mutableStateOf(false) }
    var permissionsOpen by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(viewModel.closeRequested) {
        if (viewModel.closeRequested) onBack()
    }
    LifecycleResumeEffect(viewModel) {
        viewModel.refresh()
        onPauseOrDispose {}
    }
    EditorMessages(viewModel, snackbar)
    BackHandler(enabled = viewModel.hasChanges) { confirmLeave = true }

    WallpaperScreen {
        Scaffold(
            containerColor = Color.Transparent,
            topBar = {
                EditorBar(
                    viewModel = viewModel,
                    snackbar = snackbar,
                    canAddToHomeScreen = canAddToHomeScreen,
                    onBack = { if (viewModel.hasChanges) confirmLeave = true else onBack() },
                    onOpenPermissions = { permissionsOpen = true },
                )
            },
        ) { padding ->
            if (viewModel.missing) {
                Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                    Text(
                        stringResource(R.string.template_missing),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                Workspace(viewModel, snackbar, Modifier.fillMaxSize().padding(padding.withoutBottom()).imePadding())
            }
        }
    }

    if (permissionsOpen) {
        PermissionsSheet(
            templateName = viewModel.name,
            granted = viewModel.granted,
            onRevoke = viewModel::revoke,
            onDismiss = { permissionsOpen = false },
        )
    }
    if (confirmLeave) {
        LeaveDialog(
            onSave = {
                confirmLeave = false
                viewModel.save(close = true)
            },
            onDiscard = {
                confirmLeave = false
                onBack()
            },
            onDismiss = { confirmLeave = false },
        )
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
private fun EditorMessages(viewModel: EditorViewModel, snackbar: SnackbarHostState) {
    val resources = LocalResources.current
    LaunchedEffect(viewModel) {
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
    onOpenPermissions: () -> Unit,
) {
    TopAppBar(
        title = { Text(viewModel.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        subtitle = {
            val changed = viewModel.hasChanges
            Text(stringResource(if (changed) R.string.editor_unsaved_short else R.string.editor_saved_short))
        },
        navigationIcon = { BackButton(onBack) },
        actions = {
            if (viewModel.missing) return@TopAppBar
            ClipboardActions(viewModel, snackbar)
            IconButton(onClick = onOpenPermissions) {
                Icon(painterResource(R.drawable.ic_shield), stringResource(R.string.permissions_title))
            }
            if (canAddToHomeScreen) {
                IconButton(onClick = viewModel::addToHomeScreen) {
                    Icon(
                        painterResource(R.drawable.ic_add_to_home_screen),
                        stringResource(R.string.template_add_to_home),
                    )
                }
            }
        },
        colors = screenBarColors(),
    )
}

@Composable
private fun Workspace(viewModel: EditorViewModel, snackbar: SnackbarHostState, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    val resources = LocalResources.current
    val homeAssistantReady by viewModel.homeAssistantReady.collectAsStateWithLifecycle()
    val entities: EntitySource? = if (homeAssistantReady) viewModel::entities else null
    var largePreview by rememberSaveable { mutableStateOf(false) }
    var target by remember { mutableStateOf<PreviewTarget?>(null) }
    Box(modifier) {
        val ime = WindowInsets.ime
        val density = LocalDensity.current
        val typing by remember(ime, density) { derivedStateOf { ime.getBottom(density) > 0 } }
        val previewWeight = if (typing) TYPING_PREVIEW_WEIGHT else PREVIEW_WEIGHT
        Column(Modifier.fillMaxSize()) {
            Banners(viewModel)
            PreviewPane(
                viewModel = viewModel,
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
                typing = typing,
                reachesBottom = largePreview,
                modifier =
                    Modifier
                        .weight(if (largePreview) 1f else previewWeight)
                        .fillMaxWidth()
                        .padding(top = 8.dp),
            )
            if (!largePreview) CodeSheet(viewModel, entities, Modifier.weight(1f - previewWeight).fillMaxWidth())
        }
        EditorToolbar(
            viewModel = viewModel,
            largePreview = largePreview,
            onLargePreviewChange = { largePreview = it },
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 16.dp),
        )
        AppSnackbarHost(
            snackbar,
            Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = TOOLBAR_SPACE),
        )
    }
    target?.let { current ->
        TapActionDialog(
            target = current,
            editable = viewModel.statusOf(current) == TargetStatus.EDITABLE,
            shownEntity = viewModel.shownEntityOf(current),
            entities = entities,
            onChoose = { choice ->
                target = null
                viewModel.assignAction(current, choice)
            },
            onLarger = { target = it },
            onDismiss = { target = null },
        )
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
private fun Banners(viewModel: EditorViewModel) {
    val context = LocalContext.current
    val askCalendar =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
            // The template is allowed even if Android's own permission is denied.
            viewModel.allowRequested()
        }
    val missing = viewModel.missingPermissions
    if (missing.isNotEmpty()) {
        Banner(
            icon = R.drawable.ic_shield,
            title = stringResource(R.string.permission_title),
            color = MaterialTheme.colorScheme.secondaryContainer,
            body = {
                for (permission in missing) {
                    Text(stringResource(R.string.permission_item, permissionText(permission)))
                }
                Text(
                    stringResource(R.string.permission_hint),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 4.dp),
                )
            },
            action = {
                Button(
                    onClick = {
                        val calendar = Manifest.permission.READ_CALENDAR
                        if (TemplatePermissions.CALENDAR in missing &&
                            context.checkSelfPermission(calendar) != PackageManager.PERMISSION_GRANTED
                        ) {
                            askCalendar.launch(calendar)
                        } else {
                            viewModel.allowRequested()
                        }
                    },
                ) { Text(stringResource(R.string.permission_allow)) }
            },
        )
    }
    viewModel.widgetError?.let { error ->
        Banner(
            icon = R.drawable.ic_error_circle,
            title = stringResource(R.string.editor_widget_error_title),
            color = MaterialTheme.colorScheme.errorContainer,
            body = { Text(error) },
            action = {
                TextButton(onClick = viewModel::dismissWidgetError) { Text(stringResource(R.string.action_dismiss)) }
            },
        )
    }
}

@Composable
private fun Banner(
    icon: Int,
    title: String,
    color: Color,
    body: @Composable () -> Unit,
    action: @Composable () -> Unit,
) {
    Surface(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp),
        shape = RoundedCornerShape(24.dp),
        color = color,
    ) {
        Column(Modifier.padding(start = 20.dp, end = 12.dp, top = 16.dp, bottom = 8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(20.dp))
                Text(title, style = MaterialTheme.typography.titleSmall)
            }
            Column(
                Modifier.padding(start = 32.dp, end = 8.dp, top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                CompositionLocalProvider(LocalTextStyle provides MaterialTheme.typography.bodyMedium) { body() }
            }
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.End) { action() }
        }
    }
}

@Composable
private fun CodeSheet(viewModel: EditorViewModel, entities: EntitySource?, modifier: Modifier = Modifier) {
    Surface(
        modifier,
        shape = RoundedCornerShape(topStart = SHEET_CORNER, topEnd = SHEET_CORNER),
        color = AppColors.raised,
    ) {
        Column {
            InsertBar(
                onInsert = viewModel::insert,
                entities = entities,
                modifier = Modifier.padding(top = 16.dp, bottom = 4.dp),
            )
            SymbolKeys(onInsert = viewModel::insert)
            CodeEditor(viewModel.text, Modifier.weight(1f).fillMaxWidth())
            Spacer(Modifier.navigationBarsPadding().height(TOOLBAR_SPACE))
        }
    }
}

@Composable
private fun ClipboardActions(viewModel: EditorViewModel, snackbar: SnackbarHostState) {
    val clipboard = LocalClipboard.current
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    IconButton(onClick = {
        scope.launch {
            val code = viewModel.text.text.toString()
            clipboard.copy(viewModel.name, code, snackbar, resources.getString(R.string.editor_copied))
        }
    }) {
        Icon(painterResource(R.drawable.ic_content_copy), stringResource(R.string.editor_copy))
    }
    IconButton(onClick = {
        scope.launch {
            val clip = clipboard.getClipEntry()?.clipData
            val code = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
            if (code.isNullOrBlank()) {
                snackbar.showSnackbar(resources.getString(R.string.editor_paste_empty))
                return@launch
            }
            viewModel.replaceAll(code)
            snackbar.offer(resources.getString(R.string.editor_pasted), resources.getString(R.string.action_undo)) {
                viewModel.text.undoState.undo()
            }
        }
    }) {
        Icon(painterResource(R.drawable.ic_content_paste), stringResource(R.string.editor_paste))
    }
}

@Composable
private fun SymbolKeys(onInsert: (String) -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        IconButton(onClick = { onInsert("  ") }, modifier = Modifier.size(KEY_WIDTH, KEY_HEIGHT)) {
            Icon(painterResource(R.drawable.ic_keyboard_tab), stringResource(R.string.editor_indent))
        }
        for (symbol in SYMBOLS) {
            TextButton(
                onClick = { onInsert(symbol) },
                modifier = Modifier.size(KEY_WIDTH, KEY_HEIGHT),
                contentPadding = PaddingValues(0.dp),
            ) {
                Text(symbol, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

private val SYMBOLS =
    listOf("<", ">", "/", "\"", "'", "=", "{", "}", "(", ")", "[", "]", ";", ":", "#", ".", "-", "$", "`")
private val KEY_WIDTH = 40.dp
private val KEY_HEIGHT = 40.dp

@Composable
private fun EditorToolbar(
    viewModel: EditorViewModel,
    largePreview: Boolean,
    onLargePreviewChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val undo = viewModel.text.undoState
    HorizontalFloatingToolbar(
        expanded = true,
        modifier = modifier,
        colors =
            FloatingToolbarDefaults.standardFloatingToolbarColors(
                toolbarContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            ),
        expandedShadowElevation = 3.dp,
    ) {
        IconButton(onClick = undo::undo, enabled = undo.canUndo) {
            Icon(painterResource(R.drawable.ic_undo), stringResource(R.string.action_undo))
        }
        IconButton(onClick = undo::redo, enabled = undo.canRedo) {
            Icon(painterResource(R.drawable.ic_redo), stringResource(R.string.action_redo))
        }
        IconToggleButton(checked = largePreview, onCheckedChange = onLargePreviewChange) {
            Icon(
                painterResource(if (largePreview) R.drawable.ic_close_fullscreen else R.drawable.ic_open_in_full),
                stringResource(R.string.preview_large),
            )
        }
        Spacer(Modifier.width(8.dp))
        Button(
            onClick = { viewModel.save() },
            enabled = viewModel.hasChanges,
            contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
        ) {
            Icon(
                painterResource(R.drawable.ic_save),
                contentDescription = null,
                modifier = Modifier.size(ButtonDefaults.IconSize),
            )
            Spacer(Modifier.width(ButtonDefaults.IconSpacing))
            Text(stringResource(R.string.action_save))
        }
    }
}

private const val PREVIEW_WEIGHT = 0.5f
private const val TYPING_PREVIEW_WEIGHT = 0.35f
private val SHEET_CORNER = 28.dp

internal val TOOLBAR_SPACE = 88.dp
