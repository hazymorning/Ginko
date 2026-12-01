package io.github.hazymorning.ginko.ui.settings

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.hazymorning.ginko.R
import io.github.hazymorning.ginko.sources.Place
import io.github.hazymorning.ginko.ui.common.FieldShape
import io.github.hazymorning.ginko.ui.common.Group
import io.github.hazymorning.ginko.ui.common.GroupItem
import io.github.hazymorning.ginko.ui.common.LoaderLine

/** The place weather widgets show, with a dialog to search one or use the current location. */
@Composable
fun PlaceSection(viewModel: SettingsViewModel, place: Place?, openInitially: Boolean) {
    var open by rememberSaveable { mutableStateOf(openInitially) }
    Group {
        GroupItem(
            index = 0,
            count = 1,
            headline = stringResource(R.string.settings_place_title),
            supporting =
                place?.let { listOfNotNull(it.name, it.region).joinToString(", ") }
                    ?: stringResource(R.string.settings_place_none),
            icon = R.drawable.ic_location,
            onClick = { open = true },
            trailing = { Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null) },
        )
    }
    if (open) PlaceDialog(viewModel, place, onDismiss = { open = false })
}

@Composable
private fun PlaceDialog(viewModel: SettingsViewModel, current: Place?, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val askLocation =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) viewModel.useCurrentLocation(onFound = onDismiss) else viewModel.locationDenied()
        }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(painterResource(R.drawable.ic_location), contentDescription = null) },
        title = { Text(stringResource(R.string.settings_place_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = viewModel.placeQuery,
                    onValueChange = viewModel::searchPlace,
                    label = { Text(stringResource(R.string.place_search)) },
                    leadingIcon = { Icon(painterResource(R.drawable.ic_search), null) },
                    singleLine = true,
                    shape = FieldShape,
                    modifier = Modifier.fillMaxWidth(),
                )
                when (val search = viewModel.placeSearch) {
                    PlaceSearchState.Idle -> {}

                    PlaceSearchState.Searching -> LoaderLine(Modifier.fillMaxWidth())

                    is PlaceSearchState.Failed -> {
                        Text(
                            search.message,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }

                    is PlaceSearchState.Found -> {
                        if (search.places.isEmpty()) {
                            Text(
                                stringResource(R.string.place_nothing_found),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        LazyColumn(Modifier.heightIn(max = 280.dp)) {
                            items(search.places) { place ->
                                ListItem(
                                    supportingContent = place.region?.let { region -> { Text(region) } },
                                    leadingContent = {
                                        Icon(painterResource(R.drawable.ic_location), contentDescription = null)
                                    },
                                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                                    modifier =
                                        Modifier.clickable {
                                            viewModel.choosePlace(place)
                                            onDismiss()
                                        },
                                ) {
                                    Text(place.name)
                                }
                            }
                        }
                    }
                }
                FilledTonalButton(
                    onClick = {
                        val permission = Manifest.permission.ACCESS_COARSE_LOCATION
                        if (context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) {
                            viewModel.useCurrentLocation(onFound = onDismiss)
                        } else {
                            askLocation.launch(permission)
                        }
                    },
                    enabled = !viewModel.locating,
                    contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(painterResource(R.drawable.ic_my_location), null, Modifier.size(ButtonDefaults.IconSize))
                    Text(
                        stringResource(if (viewModel.locating) R.string.place_locating else R.string.place_use_current),
                        Modifier.padding(start = ButtonDefaults.IconSpacing),
                    )
                }
                Text(
                    stringResource(R.string.place_attribution),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            if (current != null) {
                TextButton(onClick = {
                    viewModel.choosePlace(null)
                    onDismiss()
                }) { Text(stringResource(R.string.place_remove)) }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) } },
    )
}
