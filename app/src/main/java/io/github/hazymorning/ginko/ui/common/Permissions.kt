package io.github.hazymorning.ginko.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.hazymorning.ginko.R
import io.github.hazymorning.ginko.template.HaActionPolicy
import io.github.hazymorning.ginko.template.HaTargets
import io.github.hazymorning.ginko.template.TemplatePermissions

/** What a permission of a template allows, in words. */
@Composable
fun permissionText(permission: String): String = when (val kind = TemplatePermissions.kindOf(permission)) {
    TemplatePermissions.Kind.HomeAssistant -> stringResource(R.string.permission_home_assistant)
    is TemplatePermissions.Kind.Internet -> stringResource(R.string.permission_internet, kind.host)
    is TemplatePermissions.Kind.Action -> actionText(kind)
    TemplatePermissions.Kind.Location -> stringResource(R.string.permission_location)
    TemplatePermissions.Kind.Calendar -> stringResource(R.string.permission_calendar)
    null -> permission
}

@Composable
private fun actionText(action: TemplatePermissions.Kind.Action): String {
    val all = stringResource(R.string.ha_target_all)
    val targets = action.entities.joinToString(", ") { if (it == HaTargets.ALL) all else it }
    // A stepper's number is held as "*" in the key; in words it is "any temperature".
    val anyValue =
        when (action.anyValue) {
            HaActionPolicy.AnyValue.TEMPERATURE -> stringResource(R.string.permission_any_temperature)
            HaActionPolicy.AnyValue.POSITION -> stringResource(R.string.permission_any_position)
            null -> null
        }
    val data =
        when {
            anyValue == null -> action.data
            action.data == null -> anyValue
            else -> stringResource(R.string.permission_any_value_and_data, anyValue, action.data)
        }
    return data?.let { stringResource(R.string.permission_action_data, action.service, targets, it) }
        ?: stringResource(R.string.permission_action_target, action.service, targets)
}

/** The symbol of a permission's kind. */
fun permissionIcon(permission: String): Int = when (TemplatePermissions.kindOf(permission)) {
    TemplatePermissions.Kind.HomeAssistant -> R.drawable.ic_home
    is TemplatePermissions.Kind.Internet -> R.drawable.ic_language
    is TemplatePermissions.Kind.Action -> R.drawable.ic_touch_app
    TemplatePermissions.Kind.Location -> R.drawable.ic_location
    TemplatePermissions.Kind.Calendar -> R.drawable.ic_event
    null -> R.drawable.ic_shield
}

/**
 * What a template is allowed, each with a way to take it back ([onRevoke]). Actions of Home
 * Assistant here run on a tap without asking first.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PermissionsSheet(templateName: String, granted: Set<String>, onRevoke: (String) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState =
            rememberBottomSheetState(
                SheetValue.Hidden,
                enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
            ),
        containerColor = MaterialTheme.colorScheme.background,
    ) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp),
        ) {
            Column(Modifier.padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.permissions_title), style = MaterialTheme.typography.headlineSmall)
                Text(
                    templateName,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            val listed = TemplatePermissions.ordered(granted)
            if (listed.isEmpty()) {
                Text(
                    stringResource(R.string.permissions_none),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 24.dp),
                )
                return@Column
            }
            Group(Modifier.padding(top = 20.dp)) {
                listed.forEachIndexed { index, permission ->
                    val label = permissionText(permission)
                    val revokeLabel = stringResource(R.string.permissions_revoke_one, label)
                    GroupItem(
                        index = index,
                        count = listed.size,
                        headline = label,
                        supporting =
                            if (TemplatePermissions.kindOf(permission) is TemplatePermissions.Kind.Action) {
                                stringResource(R.string.permissions_action_direct)
                            } else {
                                null
                            },
                        icon = permissionIcon(permission),
                        trailing = {
                            TextButton(
                                onClick = { onRevoke(permission) },
                                modifier = Modifier.semantics { contentDescription = revokeLabel },
                            ) { Text(stringResource(R.string.permissions_revoke)) }
                        },
                    )
                }
            }
            Text(
                stringResource(R.string.permissions_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 16.dp),
            )
        }
    }
}
