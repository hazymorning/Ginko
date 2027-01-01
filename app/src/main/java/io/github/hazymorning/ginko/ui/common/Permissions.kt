package io.github.hazymorning.ginko.ui.common

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import io.github.hazymorning.ginko.R
import io.github.hazymorning.ginko.template.HaActionPolicy
import io.github.hazymorning.ginko.template.HaTargets
import io.github.hazymorning.ginko.template.TemplatePermissions

@Composable
fun permissionText(permission: String): String = when (val kind = TemplatePermissions.kindOf(permission)) {
    TemplatePermissions.Kind.HomeAssistant -> stringResource(R.string.permission_home_assistant)
    is TemplatePermissions.Kind.Internet -> stringResource(R.string.permission_internet, kind.host)
    is HaActionPolicy.Approval -> actionText(kind)
    TemplatePermissions.Kind.Location -> stringResource(R.string.permission_location)
    TemplatePermissions.Kind.Calendar -> stringResource(R.string.permission_calendar)
    TemplatePermissions.Kind.Bluetooth -> stringResource(R.string.permission_bluetooth)
    TemplatePermissions.Kind.Values -> stringResource(R.string.permission_values)
    null -> permission
}

@Composable
private fun actionText(action: HaActionPolicy.Approval): String {
    val all = stringResource(R.string.ha_target_all)
    val targets = action.entities.joinToString(", ") { if (it == HaTargets.ALL) all else it }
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

private fun permissionIcon(permission: String): Int = when (TemplatePermissions.kindOf(permission)) {
    TemplatePermissions.Kind.HomeAssistant -> R.drawable.ic_home
    is TemplatePermissions.Kind.Internet -> R.drawable.ic_language
    is HaActionPolicy.Approval -> R.drawable.ic_touch_app
    TemplatePermissions.Kind.Location -> R.drawable.ic_location
    TemplatePermissions.Kind.Calendar -> R.drawable.ic_event
    TemplatePermissions.Kind.Bluetooth -> R.drawable.ic_bluetooth
    TemplatePermissions.Kind.Values -> R.drawable.ic_extension
    null -> R.drawable.ic_shield
}

@Composable
fun PermissionsSheet(templateName: String, granted: Set<String>, onRevoke: (String) -> Unit, onDismiss: () -> Unit) {
    val listed = TemplatePermissions.ordered(granted)
    ListSheet(
        stringResource(R.string.permissions_title),
        templateName,
        onDismiss,
        hint = if (listed.isEmpty()) null else stringResource(R.string.permissions_hint),
    ) {
        if (listed.isEmpty()) NothingListed(stringResource(R.string.permissions_none))
        Group {
            listed.forEachIndexed { index, permission ->
                val label = permissionText(permission)
                val revokeLabel = stringResource(R.string.permissions_revoke_one, label)
                GroupItem(
                    index = index,
                    count = listed.size,
                    headline = label,
                    supporting =
                        if (TemplatePermissions.kindOf(permission) is HaActionPolicy.Approval) {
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
    }
}
