package io.github.hazymorning.ginko.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import io.github.hazymorning.ginko.R
import io.github.hazymorning.ginko.graph
import io.github.hazymorning.ginko.template.HaActionPolicy
import io.github.hazymorning.ginko.template.HaTargets
import io.github.hazymorning.ginko.template.HiddenCharacters
import io.github.hazymorning.ginko.template.TemplateNames
import io.github.hazymorning.ginko.ui.common.CancelButton
import io.github.hazymorning.ginko.ui.theme.GinkoTheme
import io.github.hazymorning.ginko.update.HomeAssistantActionWorker
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

class HaActionActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setHideOverlayWindows(true)
        val widgetId = intent.getIntExtra(EXTRA_WIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val templateId = intent.getStringExtra(EXTRA_TEMPLATE_ID)
        val action = WidgetAction.CallHomeAssistant.of(intent::getStringExtra)
        val targets = action?.targets
        if (templateId == null || targets == null) return finish()
        setContent {
            GinkoTheme {
                val templateName by produceState("") {
                    value = graph.templates.info(templateId)?.name?.let(TemplateNames::clean).orEmpty()
                }
                val verdict by produceState<Verdict?>(null) { value = verdictOn(action) }
                RunActionDialog(
                    action,
                    targets,
                    templateName,
                    verdict,
                    onRun = { dontAskAgain ->
                        HomeAssistantActionWorker.enqueue(this, widgetId, templateId, action, confirmed = true)
                        if (dontAskAgain) {
                            graph.scope.launch { graph.grant(templateId, setOfNotNull(action.approvalKey)) }
                        }
                        finish()
                    },
                    onDismiss = ::finish,
                )
            }
        }
    }

    private suspend fun verdictOn(action: WidgetAction.CallHomeAssistant): Verdict {
        val inspection = HaActionPolicy.inspect(action.callData, graph.homeAssistant::inspected)
        return when {
            inspection == HaActionPolicy.Inspection.Unavailable -> Verdict.UNCHECKED
            HaActionPolicy.isSecure(action.domain, action.callData, inspection) -> Verdict.SECURE
            action.approvalKey != null -> Verdict.MAY_REMEMBER
            HaActionPolicy.hasNonNumberValue(action.domain, action.service, action.callData) -> Verdict.NOT_A_NUMBER
            else -> Verdict.ALWAYS_ASKS
        }
    }

    companion object {
        private const val EXTRA_WIDGET_ID = "widgetId"
        private const val EXTRA_TEMPLATE_ID = "templateId"

        fun intent(
            context: Context,
            widgetId: Int,
            templateId: String,
            action: WidgetAction.CallHomeAssistant,
        ): Intent = Intent(context, HaActionActivity::class.java)
            .putExtra(EXTRA_WIDGET_ID, widgetId)
            .putExtra(EXTRA_TEMPLATE_ID, templateId)
            .putExtras(action.fields)
    }
}

private enum class Verdict(@param:StringRes val note: Int?) {
    MAY_REMEMBER(null),
    SECURE(R.string.ha_confirm_secure),
    ALWAYS_ASKS(R.string.ha_confirm_always),
    NOT_A_NUMBER(R.string.ha_confirm_not_a_number),
    UNCHECKED(R.string.ha_confirm_unchecked),
}

@Composable
private fun RunActionDialog(
    action: WidgetAction.CallHomeAssistant,
    targets: HaTargets,
    templateName: String,
    verdict: Verdict?,
    onRun: (dontAskAgain: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    // The second tap of a double tap on the widget must not run the action.
    val armed by produceState(false) {
        delay(ARM_DELAY_MILLIS)
        value = true
    }
    var dontAskAgain by rememberSaveable { mutableStateOf(false) }
    var ran by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ha_confirm_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "${action.domain}.${action.service}",
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.titleMedium,
                )
                // Above the details, so long data cannot push it out of sight.
                verdict?.note?.let { note ->
                    Text(
                        stringResource(note),
                        color = if (verdict == Verdict.SECURE) MaterialTheme.colorScheme.error else Color.Unspecified,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                TargetsAndData(targets, JsonObject(action.callData - HaTargets.FIELDS))
                Text(stringResource(R.string.ha_confirm_template, templateName))
                if (verdict == Verdict.MAY_REMEMBER) {
                    val anyValue = action.approvalKey?.let(HaActionPolicy::approvalOf)?.anyValue
                    DontAskAgain(dontAskAgain, onChange = { dontAskAgain = it }, anyValue)
                }
            }
        },
        confirmButton = {
            TextButton(enabled = armed && verdict != null && !ran, onClick = {
                // Two quick taps on "run" within one frame must not call twice.
                if (ran) return@TextButton
                ran = true
                onRun(dontAskAgain && verdict == Verdict.MAY_REMEMBER)
            }) { Text(stringResource(R.string.ha_confirm_run)) }
        },
        dismissButton = { CancelButton(onDismiss) },
    )
}

@Composable
private fun TargetsAndData(targets: HaTargets, data: JsonObject) {
    val all = stringResource(R.string.ha_target_all)
    val shownTargets = targets.entities.map { if (it == HaTargets.ALL) all else it } + targets.others
    Column(
        Modifier.heightIn(max = 160.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (shownTargets.isNotEmpty()) {
            Text(stringResource(R.string.ha_confirm_entity, shownTargets.joinToString(", ")))
        }
        if (data.isNotEmpty()) {
            Text(
                stringResource(R.string.ha_confirm_data, HiddenCharacters.escaped(data.toString())),
                fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun DontAskAgain(checked: Boolean, onChange: (Boolean) -> Unit, anyValue: HaActionPolicy.AnyValue?) {
    val note =
        when (anyValue) {
            HaActionPolicy.AnyValue.TEMPERATURE -> R.string.ha_confirm_any_temperature
            HaActionPolicy.AnyValue.POSITION -> R.string.ha_confirm_any_position
            null -> null
        }
    Row(
        Modifier.toggleable(checked, role = Role.Checkbox, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = null)
        Column {
            Text(stringResource(R.string.ha_confirm_remember))
            if (note != null) {
                Text(
                    stringResource(note),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

private const val ARM_DELAY_MILLIS = 500L
