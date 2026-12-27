package io.github.hazymorning.ginko.ui.editor

import android.content.Context
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.os.Process
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import io.github.hazymorning.ginko.R
import io.github.hazymorning.ginko.ha.HaEntity
import io.github.hazymorning.ginko.ha.HaErrorText
import io.github.hazymorning.ginko.ha.HaResult
import io.github.hazymorning.ginko.ui.common.CancelButton
import io.github.hazymorning.ginko.ui.common.DialogListItem
import io.github.hazymorning.ginko.ui.common.FieldShape
import io.github.hazymorning.ginko.ui.common.LineField
import io.github.hazymorning.ginko.ui.common.LoaderLine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal typealias EntitySource = suspend () -> HaResult<List<HaEntity>>

internal enum class ActionKind { APP, LINK, INTENT, HOME_ASSISTANT }

@Composable
internal fun ActionDialog(
    kind: ActionKind,
    title: String,
    confirmLabel: String,
    askLinkLabel: Boolean,
    entities: EntitySource?,
    onChoose: (ActionChoice) -> Unit,
    onDismiss: () -> Unit,
    entityHint: String? = null,
) {
    when (kind) {
        ActionKind.APP -> AppPickerDialog(title, onChoose, onDismiss)

        ActionKind.LINK -> LinkDialog(title, confirmLabel, askLinkLabel, onChoose, onDismiss)

        ActionKind.INTENT -> IntentDialog(title, confirmLabel, onChoose, onDismiss)

        ActionKind.HOME_ASSISTANT ->
            if (entities != null) {
                EntityPickerDialog(
                    title,
                    entities,
                    onPick = { onChoose(ActionChoice.HomeAssistant(it)) },
                    onDismiss = onDismiss,
                    hint = entityHint,
                    describe = { entityWithEffect(it) },
                )
            }
    }
}

internal data class LaunchableApp(val label: String, val packageName: String)

@Composable
private fun AppPickerDialog(title: String, onChoose: (ActionChoice) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val apps by produceState(emptyList<LaunchableApp>()) { value = launchableApps(context) }
    PickerDialog(title, onDismiss) {
        Column {
            SearchList(apps, R.string.app_search, id = { it.packageName }, name = { it.label }) { app ->
                DialogListItem(
                    text = app.label,
                    onClick = { onChoose(ActionChoice.App(app.packageName, app.label)) },
                    supporting = app.packageName,
                    leading = { AppIcon(app.packageName) },
                )
            }
        }
    }
}

@Composable
internal fun AppIcon(packageName: String, size: Dp = 40.dp) {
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
                    null
                }
            }
    }
    icon?.let { Image(it, contentDescription = null, modifier = Modifier.size(size)) }
}

internal suspend fun launchableApps(context: Context): List<LaunchableApp> = withContext(Dispatchers.IO) {
    context
        .getSystemService(LauncherApps::class.java)
        .getActivityList(null, Process.myUserHandle())
        .map { LaunchableApp(it.label.toString(), it.componentName.packageName) }
        .distinctBy { it.packageName }
        .sortedBy { it.label.lowercase() }
}

@Composable
private fun LinkDialog(
    title: String,
    confirmLabel: String,
    askLabel: Boolean,
    onChoose: (ActionChoice) -> Unit,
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
                LineField(input, { input = it }, stringResource(R.string.link_input_label), Modifier.fillMaxWidth()) {
                    Text(
                        if (uri == null || uri == input.trim()) {
                            stringResource(R.string.insert_link_hint)
                        } else {
                            stringResource(R.string.hotspot_opens, uri)
                        },
                    )
                }
                if (askLabel) {
                    LineField(label, { label = it }, stringResource(R.string.insert_label), Modifier.fillMaxWidth())
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { uri?.let { onChoose(ActionChoice.Link(it, label.trim().ifEmpty { it })) } },
                enabled = uri != null,
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = { CancelButton(onDismiss) },
    )
}

@Composable
private fun IntentDialog(
    title: String,
    confirmLabel: String,
    onChoose: (ActionChoice) -> Unit,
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
                val wide = Modifier.fillMaxWidth()
                LineField(action, { action = it }, stringResource(R.string.intent_attribute_action), wide)
                LineField(data, { data = it }, stringResource(R.string.intent_attribute_data), wide)
                LineField(packageName, { packageName = it }, stringResource(R.string.intent_attribute_package), wide)
                LineField(className, { className = it }, stringResource(R.string.intent_attribute_class), wide)
                OutlinedTextField(
                    extras,
                    { extras = it },
                    wide,
                    label = { Text(stringResource(R.string.intent_attribute_extras)) },
                    shape = FieldShape,
                )
                LineField(label, { label = it }, stringResource(R.string.insert_label), wide)
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val values =
                        listOf(
                            "data-intent-action" to action.trim(),
                            "data-intent-data" to data.trim(),
                            "data-intent-package" to packageName.trim(),
                            "data-intent-class" to className.trim(),
                            "data-intent-extras" to extras.trim(),
                        )
                    onChoose(ActionChoice.Intent(values, label.ifBlank { action }.trim()))
                },
                enabled = action.isNotBlank(),
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = { CancelButton(onDismiss) },
    )
}

@Composable
internal fun EntityPickerDialog(
    title: String,
    load: EntitySource,
    onPick: (HaEntity) -> Unit,
    onDismiss: () -> Unit,
    hint: String? = null,
    describe: @Composable (HaEntity) -> String = { it.entityId },
) {
    val context = LocalContext.current
    val result by produceState<HaResult<List<HaEntity>>?>(null) { value = load() }
    PickerDialog(title, onDismiss) {
        when (val loaded = result) {
            null -> LoaderLine(Modifier.fillMaxWidth())

            is HaResult.Failed -> Text(HaErrorText.of(context, loaded.error))

            is HaResult.Ok ->
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    hint?.let { Hint(it) }
                    SearchList(
                        loaded.value,
                        R.string.insert_ha_search,
                        id = { it.entityId },
                        name = { it.name },
                    ) { entity ->
                        DialogListItem(entity.name, onClick = { onPick(entity) }, supporting = describe(entity))
                    }
                }
        }
    }
}

@Composable
private fun entityWithEffect(entity: HaEntity): String {
    val effect =
        when (ActionChoice.HomeAssistant(entity).effect) {
            ActionChoice.HomeAssistant.Effect.TOGGLE -> R.string.ha_effect_toggle
            ActionChoice.HomeAssistant.Effect.RUN -> R.string.ha_effect_run
            ActionChoice.HomeAssistant.Effect.PRESS -> R.string.ha_effect_press
            ActionChoice.HomeAssistant.Effect.SHOW -> R.string.ha_effect_show
        }
    return stringResource(R.string.ha_entity_effect, entity.entityId, stringResource(effect))
}

@Composable
private fun PickerDialog(title: String, onDismiss: () -> Unit, content: @Composable () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = content,
        confirmButton = {},
        dismissButton = { CancelButton(onDismiss) },
    )
}

@Composable
private fun <T> SearchList(
    entries: List<T>,
    @StringRes label: Int,
    id: (T) -> String,
    name: (T) -> String,
    row: @Composable (T) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val shown =
        entries.filter {
            query.isBlank() || id(it).contains(query, ignoreCase = true) || name(it).contains(query, ignoreCase = true)
        }
    LineField(query, { query = it }, stringResource(label), Modifier.fillMaxWidth(), icon = R.drawable.ic_search)
    LazyColumn(Modifier.height(360.dp)) {
        items(shown, key = id) { row(it) }
    }
}

@Composable
private fun Hint(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

private const val ICON_PX = 96
