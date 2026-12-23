package io.github.hazymorning.ginko.ui.editor

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.hazymorning.ginko.R
import io.github.hazymorning.ginko.ui.common.DialogListItem
import io.github.hazymorning.ginko.ui.common.IconCircle

@Composable
internal fun TapActionDialog(
    target: PreviewTarget,
    editable: Boolean,
    shownEntity: String?,
    entities: EntitySource?,
    onChoose: (ActionChoice?) -> Unit,
    onLarger: (PreviewTarget) -> Unit,
    onDismiss: () -> Unit,
) {
    var kind by rememberSaveable { mutableStateOf<ActionKind?>(null) }
    kind?.let { chosen ->
        ActionDialog(
            kind = chosen,
            title = stringResource(chosen.tapLabel),
            confirmLabel = stringResource(R.string.action_apply),
            askLinkLabel = false,
            entities = entities,
            onChoose = onChoose,
            onDismiss = { kind = null },
            entityHint = stringResource(R.string.tap_home_assistant_hint),
        )
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.tap_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    target.hotspot?.let { stringResource(R.string.tap_current, actionText(it.action)) }
                        ?: shownEntity?.let { stringResource(R.string.tap_current_entity, it) }
                        ?: stringResource(R.string.tap_current_none),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                if (!editable) {
                    Text(stringResource(R.string.tap_computed), style = MaterialTheme.typography.bodyMedium)
                    return@Column
                }
                Option(R.drawable.ic_apps, ActionKind.APP.tapLabel) { kind = ActionKind.APP }
                Option(R.drawable.ic_link, ActionKind.LINK.tapLabel) { kind = ActionKind.LINK }
                if (entities != null) {
                    Option(R.drawable.ic_home, ActionKind.HOME_ASSISTANT.tapLabel) { kind = ActionKind.HOME_ASSISTANT }
                }
                val refresh = ActionChoice.Refresh(stringResource(R.string.tap_refresh_label))
                Option(R.drawable.ic_refresh, R.string.tap_refresh) { onChoose(refresh) }
                Option(R.drawable.ic_code, ActionKind.INTENT.tapLabel) { kind = ActionKind.INTENT }
                if (target.hotspot != null) {
                    Option(R.drawable.ic_block, R.string.tap_none) { onChoose(null) }
                } else if (shownEntity != null) {
                    Option(R.drawable.ic_block, R.string.tap_remove_entity) { onChoose(null) }
                }
                target.larger?.let { larger ->
                    Option(R.drawable.ic_open_in_full, R.string.tap_larger) { onLarger(larger) }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(if (editable) R.string.action_cancel else R.string.action_close))
            }
        },
    )
}

private val ActionKind.tapLabel: Int
    get() =
        when (this) {
            ActionKind.APP -> R.string.tap_app
            ActionKind.LINK -> R.string.tap_link
            ActionKind.INTENT -> R.string.tap_intent
            ActionKind.HOME_ASSISTANT -> R.string.tap_home_assistant
        }

@Composable
private fun Option(icon: Int, text: Int, onClick: () -> Unit) {
    DialogListItem(stringResource(text), onClick, leading = { IconCircle(icon) })
}
