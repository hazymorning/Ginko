package io.github.hazymorning.ginko.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.hazymorning.ginko.R
import io.github.hazymorning.ginko.sources.ReceivedValue
import io.github.hazymorning.ginko.sources.ReceivedValues
import io.github.hazymorning.ginko.ui.common.AppSnackbarHost
import io.github.hazymorning.ginko.ui.common.BackButton
import io.github.hazymorning.ginko.ui.common.CollapsingBarScreen
import io.github.hazymorning.ginko.ui.common.ConfirmDialog
import io.github.hazymorning.ginko.ui.common.Group
import io.github.hazymorning.ginko.ui.common.GroupItem
import io.github.hazymorning.ginko.ui.common.GroupSwitchItem
import io.github.hazymorning.ginko.ui.common.GroupTitle
import io.github.hazymorning.ginko.ui.common.copy
import io.github.hazymorning.ginko.ui.common.offer
import io.github.hazymorning.ginko.ui.common.pastTime
import io.github.hazymorning.ginko.ui.common.withoutBottom
import io.github.hazymorning.ginko.update.ValuesReceiver
import kotlinx.coroutines.launch

/** What other apps have sent, and how they do it. */
@Composable
fun ValuesScreen(onBack: () -> Unit, viewModel: ValuesViewModel = viewModel(factory = ValuesViewModel.Factory)) {
    val received by viewModel.received.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val resources = LocalResources.current

    fun delete(values: Map<String, ReceivedValue>) {
        viewModel.delete(values.keys)
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            val deleted = resources.getQuantityString(R.plurals.received_deleted, values.size, values.size)
            snackbar.offer(deleted, resources.getString(R.string.action_undo)) { viewModel.restore(values) }
        }
    }
    CollapsingBarScreen(
        title = stringResource(R.string.received_title),
        navigationIcon = { BackButton(onBack) },
        snackbarHost = { AppSnackbarHost(snackbar) },
    ) { padding ->
        val current = received ?: return@CollapsingBarScreen
        val names = current.all.keys.sorted()
        LazyColumn(
            Modifier.fillMaxSize().padding(padding.withoutBottom()),
            contentPadding = PaddingValues(top = 8.dp, bottom = padding.calculateBottomPadding() + 32.dp),
            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
        ) {
            item { ReceiveSwitch(current, viewModel) }
            if (!current.on) {
                item { Explanation(stringResource(R.string.received_off_hint)) }
                return@LazyColumn
            }
            item { GroupTitle(stringResource(R.string.received_section)) }
            itemsIndexed(names, key = { _, name -> name }) { index, name ->
                val value = current.all.getValue(name)
                Group(Modifier.animateItem()) {
                    ValueItem(index, names.size, name, value, onDelete = { delete(mapOf(name to value)) })
                }
            }
            item { Notes(current, onDeleteAll = { delete(current.all) }) }
            item { Instructions(snackbar) }
        }
    }
}

@Composable
private fun ReceiveSwitch(received: ReceivedValues, viewModel: ValuesViewModel) {
    var turningOff by rememberSaveable { mutableStateOf(false) }
    Group {
        GroupSwitchItem(
            index = 0,
            count = 1,
            headline = stringResource(R.string.received_switch),
            checked = received.on,
            onCheckedChange = { on ->
                when {
                    on -> viewModel.turnOn()
                    received.all.isEmpty() -> viewModel.turnOff()
                    else -> turningOff = true
                }
            },
            icon = R.drawable.ic_extension,
            supporting = { Text(stringResource(R.string.received_switch_text)) },
        )
    }
    if (turningOff) {
        ConfirmDialog(
            text = stringResource(R.string.received_turn_off_text),
            confirm = stringResource(R.string.received_turn_off),
            onConfirm = {
                turningOff = false
                viewModel.turnOff()
            },
            onDismiss = { turningOff = false },
        )
    }
}

/** A tap shows all of a long text, and another one only its start again. */
@Composable
private fun ValueItem(index: Int, count: Int, name: String, value: ReceivedValue, onDelete: () -> Unit) {
    var whole by rememberSaveable { mutableStateOf(false) }
    var long by rememberSaveable { mutableStateOf(false) }
    GroupItem(
        index = index,
        count = count,
        headline = name,
        supportingContent = {
            Column {
                Text(
                    value.text,
                    maxLines = if (whole) Int.MAX_VALUE else LINES_OF_A_LONG_TEXT,
                    overflow = TextOverflow.Ellipsis,
                    onTextLayout = { if (!whole) long = it.hasVisualOverflow },
                )
                Text(pastTime(value.receivedAt), style = MaterialTheme.typography.bodySmall)
                if (value.cut) {
                    Text(
                        pluralStringResource(
                            R.plurals.received_cut,
                            ReceivedValues.MAX_LENGTH,
                            ReceivedValues.MAX_LENGTH,
                        ),
                        color = MaterialTheme.colorScheme.tertiary,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        onClick = if (long) ({ whole = !whole }) else null,
        trailing = {
            IconButton(onClick = onDelete) {
                Icon(painterResource(R.drawable.ic_delete), stringResource(R.string.received_delete, name))
            }
        },
    )
}

@Composable
private fun Notes(received: ReceivedValues, onDeleteAll: () -> Unit) {
    if (received.all.isEmpty()) return Explanation(stringResource(R.string.received_none))
    Column {
        if (received.full) {
            Explanation(
                stringResource(R.string.received_full, ReceivedValues.MAX_COUNT),
                color = MaterialTheme.colorScheme.tertiary,
            )
        }
        Explanation(stringResource(R.string.received_use))
        if (received.all.size > 1) {
            TextButton(onClick = onDeleteAll, modifier = Modifier.padding(horizontal = 8.dp)) {
                Text(stringResource(R.string.received_delete_all))
            }
        }
    }
}

/** What to enter in an app that sends values, in the order that Tasker asks for it. */
@Composable
private fun Instructions(snackbar: SnackbarHostState) {
    val packageName = LocalContext.current.packageName
    Column {
        GroupTitle(stringResource(R.string.send_title))
        Explanation(stringResource(R.string.send_tasker))
        Group {
            CopyItem(0, 4, stringResource(R.string.send_action), ValuesReceiver.ACTION, snackbar)
            CopyItem(1, 4, stringResource(R.string.send_extra), "$EXAMPLE_NAME:$EXAMPLE_VARIABLE", snackbar)
            CopyItem(2, 4, stringResource(R.string.send_package), packageName, snackbar)
            GroupItem(
                index = 3,
                count = 4,
                headline = stringResource(R.string.send_target),
                supporting = stringResource(R.string.send_broadcast_receiver),
            )
        }
        Explanation(stringResource(R.string.send_result, EXAMPLE_VARIABLE, EXAMPLE_NAME))
        Group {
            CopyItem(
                index = 0,
                count = 1,
                label = stringResource(R.string.settings_ha_title),
                text = homeAssistantExample(packageName),
                snackbar = snackbar,
                supporting = stringResource(R.string.send_home_assistant),
            )
        }
    }
}

@Composable
private fun CopyItem(
    index: Int,
    count: Int,
    label: String,
    text: String,
    snackbar: SnackbarHostState,
    supporting: String = text,
) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val copied = stringResource(R.string.send_copied)
    GroupItem(
        index = index,
        count = count,
        headline = label,
        supporting = supporting,
        onClick = { scope.launch { clipboard.copy(label, text, snackbar, copied) } },
        trailing = { Icon(painterResource(R.drawable.ic_content_copy), stringResource(R.string.action_copy)) },
    )
}

@Composable
private fun Explanation(text: String, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = color,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
    )
}

/** An action for an automation, which the Home Assistant app on this device carries out. */
internal fun homeAssistantExample(packageName: String) =
    """
    action: notify.mobile_app_your_phone
    data:
      message: command_broadcast_intent
      data:
        intent_package_name: $packageName
        intent_action: ${ValuesReceiver.ACTION}
        intent_extras: "$EXAMPLE_NAME:{{ states('sensor.your_sensor') | urlencode }}:String.urlencoded"
    """.trimIndent()

private const val LINES_OF_A_LONG_TEXT = 3
private const val EXAMPLE_NAME = "test"
private const val EXAMPLE_VARIABLE = "%test"
