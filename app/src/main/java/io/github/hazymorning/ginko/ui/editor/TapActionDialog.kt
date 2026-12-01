package io.github.hazymorning.ginko.ui.editor

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.hazymorning.ginko.R
import io.github.hazymorning.ginko.ha.HaEntity
import io.github.hazymorning.ginko.ha.HaResult
import io.github.hazymorning.ginko.ui.common.IconCircle

/**
 * What a tapped element of the preview does, and the choices for a new action. Each choice opens
 * its picker; the result goes to [onChoose], where null removes the action. A Home Assistant entity
 * gets its typical action, or is only shown (sensors, locks, …). Elements that Jinja or a script
 * create ([editable] false) are only explained: they change in the code.
 */
@Composable
fun TapActionDialog(
    target: PreviewTarget,
    editable: Boolean,
    /** The entity the element shows without a tap action, see [EditorViewModel.shownEntityOf]. */
    shownEntity: String?,
    homeAssistantEntities: (suspend () -> HaResult<List<HaEntity>>)?,
    onChoose: (ActionChoice?) -> Unit,
    onLarger: (PreviewTarget) -> Unit,
    onDismiss: () -> Unit,
) {
    var step by rememberSaveable { mutableStateOf(TapStep.CHOOSE) }
    val back = { step = TapStep.CHOOSE }
    val apply = stringResource(R.string.action_apply)
    when (step) {
        TapStep.CHOOSE -> {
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
                        Option(R.drawable.ic_apps, R.string.tap_app) { step = TapStep.APP }
                        Option(R.drawable.ic_link, R.string.tap_link) { step = TapStep.LINK }
                        if (homeAssistantEntities != null) {
                            Option(R.drawable.ic_home, R.string.tap_home_assistant) { step = TapStep.HOME_ASSISTANT }
                        }
                        val refreshLabel = stringResource(R.string.tap_refresh_label)
                        Option(
                            R.drawable.ic_refresh,
                            R.string.tap_refresh,
                        ) { onChoose(ActionChoice.Refresh(refreshLabel)) }
                        Option(R.drawable.ic_code, R.string.tap_intent) { step = TapStep.INTENT }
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

        TapStep.APP -> {
            AppPickerDialog(
                title = stringResource(R.string.tap_app),
                onPick = { onChoose(ActionChoice.App(it.packageName, it.label)) },
                onDismiss = back,
            )
        }

        TapStep.LINK -> {
            LinkDialog(
                title = stringResource(R.string.tap_link),
                confirmLabel = apply,
                askLabel = false,
                onConfirm = { uri, _ -> onChoose(ActionChoice.Link(uri, uri)) },
                onDismiss = back,
            )
        }

        TapStep.HOME_ASSISTANT -> {
            homeAssistantEntities?.let { load ->
                EntityPickerDialog(
                    title = stringResource(R.string.tap_home_assistant),
                    load = load,
                    onPick = { onChoose(ActionChoice.HomeAssistant(it)) },
                    onDismiss = back,
                    hint = stringResource(R.string.tap_home_assistant_hint),
                    describe = entityWithEffect(),
                )
            }
        }

        TapStep.INTENT -> {
            IntentDialog(
                title = stringResource(R.string.tap_intent),
                confirmLabel = apply,
                onConfirm = { label, values -> onChoose(ActionChoice.Intent(values, label)) },
                onDismiss = back,
            )
        }
    }
}

private enum class TapStep { CHOOSE, APP, LINK, HOME_ASSISTANT, INTENT }

@Composable
private fun Option(icon: Int, text: Int, onClick: () -> Unit) {
    ListItem(
        leadingContent = { IconCircle(icon) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(onClick = onClick),
    ) {
        Text(stringResource(text))
    }
}
