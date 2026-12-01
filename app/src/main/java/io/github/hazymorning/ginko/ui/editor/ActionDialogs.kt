package io.github.hazymorning.ginko.ui.editor

import android.content.Context
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.os.Process
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import io.github.hazymorning.ginko.R
import io.github.hazymorning.ginko.ha.HaEntity
import io.github.hazymorning.ginko.ha.HaErrorText
import io.github.hazymorning.ginko.ha.HaResult
import io.github.hazymorning.ginko.ui.common.FieldShape
import io.github.hazymorning.ginko.ui.common.LoaderLine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Pickers for what a tap does: used when inserting an element and when changing one in the preview.

/** An app with a launcher entry, as [AppPickerDialog] offers it. */
internal data class LaunchableApp(val label: String, val packageName: String)

@Composable
internal fun AppPickerDialog(title: String, onPick: (LaunchableApp) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var query by rememberSaveable { mutableStateOf("") }
    val apps by produceState(emptyList<LaunchableApp>()) { value = launchableApps(context) }
    val shown =
        apps.filter {
            query.isBlank() || it.label.contains(query, ignoreCase = true) ||
                it.packageName.contains(query)
        }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    leadingIcon = { Icon(painterResource(R.drawable.ic_search), null) },
                    label = { Text(stringResource(R.string.app_search)) },
                    singleLine = true,
                    shape = FieldShape,
                    modifier = Modifier.fillMaxWidth(),
                )
                LazyColumn(Modifier.height(360.dp)) {
                    items(shown, key = LaunchableApp::packageName) { app ->
                        ListItem(
                            modifier = Modifier.clickable { onPick(app) },
                            leadingContent = { AppIcon(app.packageName) },
                            supportingContent = { Text(app.packageName) },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        ) {
                            Text(app.label)
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
private fun AppIcon(packageName: String) {
    val context = LocalContext.current
    val icon by produceState<ImageBitmap?>(null, packageName) {
        value =
            withContext(Dispatchers.IO) {
                try {
                    context.packageManager
                        .getApplicationIcon(packageName)
                        .toBitmap(ICON_PX, ICON_PX)
                        .asImageBitmap()
                } catch (_: PackageManager.NameNotFoundException) {
                    // Uninstalled while the list was open; the row stays without an icon.
                    null
                }
            }
    }
    icon?.let { Image(it, contentDescription = null, modifier = Modifier.size(40.dp)) }
}

private suspend fun launchableApps(context: Context): List<LaunchableApp> = withContext(Dispatchers.IO) {
    context
        .getSystemService(LauncherApps::class.java)
        .getActivityList(null, Process.myUserHandle())
        .map { LaunchableApp(it.label.toString(), it.componentName.packageName) }
        .distinctBy { it.packageName }
        .sortedBy { it.label.lowercase() }
}

/**
 * A link, phone number or e-mail address (see [LinkInput]). With [askLabel] also a visible label,
 * for inserted elements that show it.
 */
@Composable
internal fun LinkDialog(
    title: String,
    confirmLabel: String,
    askLabel: Boolean,
    onConfirm: (uri: String, label: String) -> Unit,
    onDismiss: () -> Unit,
) {
    var input by rememberSaveable { mutableStateOf("") }
    var label by rememberSaveable { mutableStateOf("") }
    val uri = LinkInput.normalize(input)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    input,
                    { input = it },
                    label = { Text(stringResource(R.string.link_input_label)) },
                    supportingText = {
                        // Shows what the input becomes, for example "tel:+49170…" for a phone number.
                        if (uri != null && uri != input.trim()) Text(stringResource(R.string.link_input_result, uri))
                    },
                    singleLine = true,
                    shape = FieldShape,
                )
                if (askLabel) {
                    OutlinedTextField(
                        label,
                        { label = it },
                        label = { Text(stringResource(R.string.insert_label)) },
                        singleLine = true,
                        shape = FieldShape,
                    )
                }
                Text(
                    stringResource(R.string.insert_link_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { uri?.let { onConfirm(it, label.trim()) } }, enabled = uri != null) {
                Text(confirmLabel)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

/** The `data-intent-*` attributes and a label; [onConfirm] gets them with blank values included. */
@Composable
internal fun IntentDialog(
    title: String,
    confirmLabel: String,
    onConfirm: (label: String, values: List<Pair<String, String>>) -> Unit,
    onDismiss: () -> Unit,
) {
    var action by rememberSaveable { mutableStateOf("") }
    var data by rememberSaveable { mutableStateOf("") }
    var packageName by rememberSaveable { mutableStateOf("") }
    var className by rememberSaveable { mutableStateOf("") }
    var extras by rememberSaveable { mutableStateOf("") }
    var label by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Field(action, { action = it }, R.string.intent_attribute_action)
                Field(data, { data = it }, R.string.intent_attribute_data)
                Field(packageName, { packageName = it }, R.string.intent_attribute_package)
                Field(className, { className = it }, R.string.intent_attribute_class)
                OutlinedTextField(
                    extras,
                    { extras = it },
                    label = { Text(stringResource(R.string.intent_attribute_extras)) },
                    shape = FieldShape,
                )
                OutlinedTextField(
                    label,
                    { label = it },
                    label = { Text(stringResource(R.string.insert_label)) },
                    singleLine = true,
                    shape = FieldShape,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onConfirm(
                        label.ifBlank { action }.trim(),
                        listOf(
                            "data-intent-action" to action.trim(),
                            "data-intent-data" to data.trim(),
                            "data-intent-package" to packageName.trim(),
                            "data-intent-class" to className.trim(),
                            "data-intent-extras" to extras.trim(),
                        ),
                    )
                },
                enabled = action.isNotBlank(),
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

/** Home Assistant entities to pick from; [hint] stands above the list, [describe] is each one's second line. */
@Composable
internal fun EntityPickerDialog(
    title: String,
    load: suspend () -> HaResult<List<HaEntity>>,
    onPick: (HaEntity) -> Unit,
    onDismiss: () -> Unit,
    hint: String? = null,
    describe: (HaEntity) -> String = HaEntity::entityId,
) {
    val context = LocalContext.current
    var query by rememberSaveable { mutableStateOf("") }
    val result by produceState<HaResult<List<HaEntity>>?>(null) { value = load() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            when (val loaded = result) {
                null -> LoaderLine(Modifier.fillMaxWidth())

                is HaResult.Failed -> Text(HaErrorText.of(context, loaded.error))

                is HaResult.Ok -> {
                    val shown =
                        loaded.value.filter {
                            query.isBlank() ||
                                it.entityId.contains(query, ignoreCase = true) ||
                                it.name.contains(query, ignoreCase = true)
                        }
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        hint?.let {
                            Text(
                                it,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it },
                            leadingIcon = { Icon(painterResource(R.drawable.ic_search), null) },
                            label = { Text(stringResource(R.string.insert_ha_search)) },
                            singleLine = true,
                            shape = FieldShape,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        LazyColumn(Modifier.height(360.dp)) {
                            items(shown, key = HaEntity::entityId) { entity ->
                                ListItem(
                                    modifier = Modifier.clickable { onPick(entity) },
                                    supportingContent = { Text(describe(entity)) },
                                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                                ) {
                                    Text(entity.name)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

/** The entity's id and what a tap on an element with it does, for [EntityPickerDialog]. */
@Composable
internal fun entityWithEffect(): (HaEntity) -> String {
    val resources = LocalResources.current
    return { entity ->
        val effect =
            when (ActionChoice.HomeAssistant(entity).effect) {
                ActionChoice.HomeAssistant.Effect.TOGGLE -> R.string.ha_effect_toggle
                ActionChoice.HomeAssistant.Effect.RUN -> R.string.ha_effect_run
                ActionChoice.HomeAssistant.Effect.PRESS -> R.string.ha_effect_press
                ActionChoice.HomeAssistant.Effect.SHOW -> R.string.ha_effect_show
            }
        resources.getString(R.string.ha_entity_effect, entity.entityId, resources.getString(effect))
    }
}

@Composable
private fun Field(value: String, onValueChange: (String) -> Unit, label: Int) {
    OutlinedTextField(
        value,
        onValueChange,
        label = { Text(stringResource(label)) },
        singleLine = true,
        shape = FieldShape,
    )
}

private const val ICON_PX = 96
