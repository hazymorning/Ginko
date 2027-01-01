package io.github.hazymorning.ginko.ui.settings

import android.content.Intent
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.hazymorning.ginko.R
import io.github.hazymorning.ginko.appupdate.UpdateMessages
import io.github.hazymorning.ginko.appupdate.UpdateState
import io.github.hazymorning.ginko.settings.HomeAssistantSettings
import io.github.hazymorning.ginko.sources.ReceivedValues
import io.github.hazymorning.ginko.ui.common.AppSnackbarHost
import io.github.hazymorning.ginko.ui.common.BackButton
import io.github.hazymorning.ginko.ui.common.CollapsingBarScreen
import io.github.hazymorning.ginko.ui.common.FieldShape
import io.github.hazymorning.ginko.ui.common.Group
import io.github.hazymorning.ginko.ui.common.GroupCard
import io.github.hazymorning.ginko.ui.common.GroupItem
import io.github.hazymorning.ginko.ui.common.GroupSwitchItem
import io.github.hazymorning.ginko.ui.common.GroupTitle
import io.github.hazymorning.ginko.ui.common.LineField
import io.github.hazymorning.ginko.ui.common.Loader
import io.github.hazymorning.ginko.ui.common.copy
import io.github.hazymorning.ginko.ui.common.withoutBottom
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onSignIn: (String) -> Unit,
    onOpenValues: () -> Unit,
    onOpenPrivacy: () -> Unit,
    openPlace: Boolean = false,
    viewModel: SettingsViewModel = viewModel(factory = SettingsViewModel.Factory),
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val blocked by viewModel.liveServiceBlocked.collectAsStateWithLifecycle()
    val received by viewModel.received.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    UpdateMessages(snackbar)
    CollapsingBarScreen(
        title = stringResource(R.string.settings_title),
        navigationIcon = { BackButton(onBack) },
        snackbarHost = { AppSnackbarHost(snackbar) },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding.withoutBottom())
                .verticalScroll(rememberScrollState())
                .padding(bottom = padding.calculateBottomPadding() + 32.dp),
        ) {
            GroupTitle(stringResource(R.string.settings_section_weather))
            PlaceSection(viewModel, settings.place, openPlace)
            GroupTitle(stringResource(R.string.settings_ha_title))
            HomeAssistantSection(viewModel, settings.homeAssistant, onSignIn)
            GroupTitle(stringResource(R.string.settings_section_updates))
            Group {
                GroupSwitchItem(
                    index = 0,
                    count = 3,
                    headline = stringResource(R.string.settings_live_updates),
                    checked = settings.liveUpdates,
                    onCheckedChange = viewModel::setLiveUpdates,
                    icon = R.drawable.ic_update,
                    supporting = {
                        if (blocked && settings.liveUpdates) {
                            Text(
                                stringResource(R.string.settings_live_updates_blocked),
                                color = MaterialTheme.colorScheme.tertiary,
                            )
                        } else {
                            Text(stringResource(R.string.settings_live_updates_text))
                        }
                    },
                )
                BatteryOptimization(index = 1, count = 3)
                GroupItem(
                    index = 2,
                    count = 3,
                    headline = stringResource(R.string.received_title),
                    supporting = summary(received),
                    icon = R.drawable.ic_extension,
                    onClick = onOpenValues,
                    trailing = { Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null) },
                )
            }
            GroupTitle(stringResource(R.string.updates_title))
            UpdatesSection(viewModel, settings.lookForUpdates)
            GroupTitle(stringResource(R.string.settings_section_about))
            About(viewModel, snackbar, onOpenPrivacy)
        }
    }
}

@Composable
private fun summary(received: ReceivedValues): String {
    val count = received.all.size
    return when {
        !received.on -> stringResource(R.string.received_off)
        count == 0 -> stringResource(R.string.received_on_empty)
        else -> pluralStringResource(R.plurals.received_on, count, count)
    }
}

@Composable
private fun UpdatesSection(viewModel: SettingsViewModel, lookAtStart: Boolean) {
    val state = viewModel.update.collectAsStateWithLifecycle().value
    val version = stringResource(R.string.app_version)
    val busy = state == UpdateState.Checking || state is UpdateState.Downloading
    val (headline, supporting) =
        when (state) {
            UpdateState.Unknown ->
                stringResource(R.string.updates_look) to stringResource(R.string.updates_version, version)

            UpdateState.Checking ->
                stringResource(R.string.updates_looking) to stringResource(R.string.updates_version, version)

            UpdateState.Newest ->
                stringResource(R.string.updates_look) to stringResource(R.string.updates_version_newest, version)

            UpdateState.Failed ->
                stringResource(R.string.updates_look) to stringResource(R.string.updates_failed)

            is UpdateState.Available ->
                stringResource(R.string.updates_install) to stringResource(R.string.updates_available, state.version)

            is UpdateState.Downloading ->
                stringResource(R.string.updates_downloading, state.update.version) to
                    stringResource(R.string.updates_downloading_percent, state.percent)
        }
    Group {
        GroupItem(
            index = 0,
            count = 2,
            headline = headline,
            supporting = supporting,
            supportingColor = if (state == UpdateState.Failed) MaterialTheme.colorScheme.error else Color.Unspecified,
            icon = R.drawable.ic_download,
            onClick =
                when {
                    busy -> null
                    state is UpdateState.Available -> ({ viewModel.installUpdate(state) })
                    else -> viewModel::checkForUpdate
                },
            trailing = if (busy) ({ Loader(size = 20.dp) }) else null,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
        GroupSwitchItem(
            index = 1,
            count = 2,
            headline = stringResource(R.string.updates_at_start),
            checked = lookAtStart,
            onCheckedChange = viewModel::setLookForUpdates,
        )
    }
}

@Composable
private fun About(viewModel: SettingsViewModel, snackbar: SnackbarHostState, onOpenPrivacy: () -> Unit) {
    var licenses by rememberSaveable { mutableStateOf(false) }
    val clipboard = LocalClipboard.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    Group {
        GroupItem(
            index = 0,
            count = 3,
            headline = stringResource(R.string.privacy_title),
            icon = R.drawable.ic_privacy,
            onClick = onOpenPrivacy,
            trailing = { Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null) },
        )
        GroupItem(
            index = 1,
            count = 3,
            headline = stringResource(R.string.settings_about_licenses),
            icon = R.drawable.ic_license,
            onClick = { licenses = true },
        )
        GroupItem(
            index = 2,
            count = 3,
            headline = stringResource(R.string.settings_diagnostics),
            supporting = stringResource(R.string.settings_diagnostics_text),
            icon = R.drawable.ic_content_copy,
            onClick = {
                scope.launch {
                    val label = resources.getString(R.string.settings_diagnostics_label)
                    val copied = resources.getString(R.string.settings_diagnostics_copied)
                    clipboard.copy(label, viewModel.diagnosticInfo(), snackbar, copied)
                }
            },
        )
    }
    if (licenses) {
        AlertDialog(
            onDismissRequest = { licenses = false },
            title = { Text(stringResource(R.string.settings_about_licenses)) },
            text = { Text(stringResource(R.string.settings_about_credits)) },
            confirmButton = {
                TextButton(onClick = { licenses = false }) { Text(stringResource(R.string.action_close)) }
            },
        )
    }
}

@Composable
private fun BatteryOptimization(index: Int, count: Int) {
    val context = LocalContext.current
    var exempt by remember { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        exempt = context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)
    }
    GroupItem(
        index = index,
        count = count,
        headline = stringResource(R.string.settings_battery),
        supporting =
            stringResource(
                if (exempt) R.string.settings_battery_exempt else R.string.settings_battery_optimized,
            ),
        supportingColor = if (exempt) Color.Unspecified else MaterialTheme.colorScheme.tertiary,
        icon = R.drawable.ic_energy,
        onClick = { context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) },
        trailing = { Icon(painterResource(R.drawable.ic_open_in_new), contentDescription = null) },
    )
}

@Composable
private fun HomeAssistantSection(
    viewModel: SettingsViewModel,
    stored: HomeAssistantSettings?,
    onSignIn: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var pending by rememberSaveable { mutableStateOf<NetworkAction?>(null) }
    // Runs either way; a denial shows up as a network error.
    val localNetwork =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
            pending?.start(viewModel)
            pending = null
        }
    val run: (NetworkAction) -> Unit = { action ->
        scope.launch {
            if (viewModel.needsLocalNetworkPermission(action)) {
                pending = action
                localNetwork.launch(LOCAL_NETWORK_PERMISSION)
            } else {
                action.start(viewModel)
            }
        }
    }
    LaunchedEffect(viewModel.signInTarget) {
        viewModel.signInTarget?.let { target ->
            viewModel.signInOpened()
            onSignIn(target)
        }
    }
    Group { if (stored == null) ConnectItems(viewModel, run) else ConnectedItems(stored, viewModel::signOut) }
    Status(viewModel.status)
}

@Composable
private fun ConnectedItems(stored: HomeAssistantSettings, onSignOut: () -> Unit) {
    GroupItem(
        index = 0,
        count = 2,
        headline =
            if (stored.userName.isNullOrBlank()) {
                stringResource(R.string.settings_ha_connected, stored.url)
            } else {
                stringResource(R.string.settings_ha_connected_as, stored.url, stored.userName)
            },
        icon = R.drawable.ic_home,
    )
    GroupItem(
        index = 1,
        count = 2,
        headline = stringResource(R.string.settings_ha_sign_out),
        icon = R.drawable.ic_logout,
        onClick = onSignOut,
    )
}

@Composable
private fun ConnectItems(viewModel: SettingsViewModel, run: (NetworkAction) -> Unit) {
    val servers = viewModel.servers
    val count = servers.size + 3
    GroupItem(
        index = 0,
        count = count,
        headline = stringResource(R.string.settings_ha_not_connected),
        supporting = stringResource(R.string.settings_ha_text),
        icon = R.drawable.ic_home,
    )
    servers.forEachIndexed { index, server ->
        GroupItem(
            index = index + 1,
            count = count,
            headline = server.name,
            supporting = server.url,
            icon = R.drawable.ic_dns,
            onClick = { viewModel.select(server) },
            trailing =
                if (viewModel.url.trim() == server.url) {
                    { Icon(painterResource(R.drawable.ic_check), contentDescription = null) }
                } else {
                    null
                },
        )
    }
    DiscoveryItem(viewModel, index = servers.size + 1, count = count) { run(NetworkAction.DISCOVER) }
    GroupCard(index = count - 1, count = count) {
        LineField(
            value = viewModel.url,
            onValueChange = { viewModel.url = it },
            label = stringResource(R.string.settings_ha_url),
            modifier = Modifier.fillMaxWidth(),
            keyboardType = KeyboardType.Uri,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { run(NetworkAction.SIGN_IN) }) {
                Text(stringResource(R.string.settings_ha_sign_in))
            }
            TextButton(onClick = { viewModel.tokenEntry = !viewModel.tokenEntry }) {
                Text(stringResource(R.string.settings_ha_with_token))
            }
        }
        if (viewModel.tokenEntry) TokenEntry(viewModel, run)
    }
}

@Composable
private fun DiscoveryItem(viewModel: SettingsViewModel, index: Int, count: Int, onDiscover: () -> Unit) {
    val state = viewModel.discoveryState
    val searching = state == SettingsViewModel.DiscoveryState.Running
    val headline =
        when (state) {
            SettingsViewModel.DiscoveryState.Idle -> R.string.settings_ha_search
            SettingsViewModel.DiscoveryState.Running -> R.string.settings_ha_searching
            SettingsViewModel.DiscoveryState.Done -> R.string.settings_ha_search_again
            SettingsViewModel.DiscoveryState.Failed -> R.string.settings_ha_search_again
        }
    val nothingFound =
        when (state) {
            SettingsViewModel.DiscoveryState.Done -> R.string.settings_ha_none_found
            SettingsViewModel.DiscoveryState.Failed -> R.string.settings_ha_search_failed
            else -> null
        }.takeIf { viewModel.servers.isEmpty() }
    GroupItem(
        index = index,
        count = count,
        headline = stringResource(headline),
        supporting = nothingFound?.let { stringResource(it) },
        icon = R.drawable.ic_wifi_find,
        onClick = onDiscover.takeUnless { searching },
        trailing = if (searching) ({ Loader(size = 20.dp) }) else null,
    )
}

@Composable
private fun Status(status: HomeAssistantStatus) {
    val (text, color) =
        when (status) {
            HomeAssistantStatus.Idle -> return

            HomeAssistantStatus.Working -> {
                stringResource(R.string.settings_ha_testing) to
                    MaterialTheme.colorScheme.onSurfaceVariant
            }

            is HomeAssistantStatus.Done -> status.message to MaterialTheme.colorScheme.primary

            is HomeAssistantStatus.Failed -> status.message to MaterialTheme.colorScheme.error
        }
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = color,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp),
    )
}

@Composable
private fun TokenEntry(viewModel: SettingsViewModel, run: (NetworkAction) -> Unit) {
    OutlinedSecureTextField(
        state = viewModel.token,
        label = { Text(stringResource(R.string.settings_ha_token)) },
        supportingText = {
            if (viewModel.storedTokenUnreadable) Text(stringResource(R.string.settings_ha_token_unreadable))
        },
        shape = FieldShape,
        modifier = Modifier.fillMaxWidth(),
    )
    if (viewModel.insecure) {
        Text(
            stringResource(R.string.settings_ha_insecure),
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodySmall,
        )
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { run(NetworkAction.TEST) }) { Text(stringResource(R.string.settings_ha_test)) }
        Button(onClick = { run(NetworkAction.SAVE) }) { Text(stringResource(R.string.settings_ha_save)) }
    }
}

private const val LOCAL_NETWORK_PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK"
