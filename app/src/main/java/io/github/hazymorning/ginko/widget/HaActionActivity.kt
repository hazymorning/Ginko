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
import io.github.hazymorning.ginko.ui.theme.GinkoTheme
import io.github.hazymorning.ginko.update.HomeAssistantActionWorker
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

/**
 * Asks before a widget tap runs a Home Assistant action that the template may not run on its
 * own, so a template cannot hide, say, an unlock behind a harmless-looking button. Where the
 * policy allows it ([HaActionPolicy]), the user can allow this call from now on (a stepper's for any value); secure
 * ones come with a warning. Other apps' overlays are hidden while it shows. Started only by the
 * app's own PendingIntents; not exported.
 */
class HaActionActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setHideOverlayWindows(true)
        val widgetId = intent.getIntExtra(EXTRA_WIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val templateId = intent.getStringExtra(EXTRA_TEMPLATE_ID)
        val action =
            WidgetAction.CallHomeAssistant.of(
                intent.getStringExtra(EXTRA_DOMAIN).orEmpty(),
                intent.getStringExtra(EXTRA_SERVICE).orEmpty(),
                intent.getStringExtra(EXTRA_ENTITY),
                intent.getStringExtra(EXTRA_DATA) ?: EMPTY_DATA,
            )
        if (templateId == null || action == null || action.domain.isEmpty() || action.service.isEmpty()) {
            finish()
            return
        }
        val graph = graph
        val targets = action.targets ?: return finish()
        val shownTargets =
            targets.entities.map { if (it == HaTargets.ALL) getString(R.string.ha_target_all) else it } + targets.others
        val details = JsonObject(action.callData - HaTargets.FIELDS)
        val shownData = details.takeIf { it.isNotEmpty() }?.let { HiddenCharacters.escaped(it.toString()) }
        // A stepper's approval holds for every number it sets, not only the one shown here.
        val anyValueNote =
            when (action.approvalKey?.let(HaActionPolicy::approvalOf)?.anyValue) {
                HaActionPolicy.AnyValue.TEMPERATURE -> R.string.ha_confirm_any_temperature
                HaActionPolicy.AnyValue.POSITION -> R.string.ha_confirm_any_position
                null -> null
            }
        setContent {
            GinkoTheme {
                val templateName by produceState("") {
                    value = graph.templates.info(templateId)?.name?.let(TemplateNames::clean).orEmpty()
                }
                // Null while covers and scenes are looked up; until then the action cannot run.
                val verdict by produceState<Verdict?>(null) {
                    val inspection = HaActionPolicy.inspect(action.callData, graph.homeAssistant::inspected)
                    value =
                        when {
                            inspection == HaActionPolicy.Inspection.Unavailable -> Verdict.UNCHECKED

                            HaActionPolicy.isSecure(action.domain, action.callData, inspection) -> Verdict.SECURE

                            action.approvalKey != null -> Verdict.MAY_REMEMBER

                            HaActionPolicy.hasNonNumberValue(action.domain, action.service, action.callData) ->
                                Verdict.NOT_A_NUMBER

                            else -> Verdict.ALWAYS_ASKS
                        }
                }
                // The second tap of a double tap on the widget must not run the action.
                val armed by produceState(false) {
                    delay(ARM_DELAY_MILLIS)
                    value = true
                }
                var dontAskAgain by rememberSaveable { mutableStateOf(false) }
                var ran by remember { mutableStateOf(false) }
                AlertDialog(
                    onDismissRequest = ::finish,
                    title = { Text(stringResource(R.string.ha_confirm_title)) },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                "${action.domain}.${action.service}",
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.titleMedium,
                            )
                            // Right below the action, where no amount of data can push it out of sight.
                            verdict?.note?.let { note ->
                                val warning = verdict == Verdict.SECURE
                                Text(
                                    stringResource(note),
                                    color = if (warning) MaterialTheme.colorScheme.error else Color.Unspecified,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            // Targets and data can be long; they scroll in a box of their own.
                            Column(
                                Modifier.heightIn(max = DETAILS_MAX_HEIGHT).verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                if (shownTargets.isNotEmpty()) {
                                    Text(stringResource(R.string.ha_confirm_entity, shownTargets.joinToString(", ")))
                                }
                                if (shownData != null) {
                                    Text(
                                        stringResource(R.string.ha_confirm_data, shownData),
                                        fontFamily = FontFamily.Monospace,
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                            }
                            Text(stringResource(R.string.ha_confirm_template, templateName))
                            if (verdict == Verdict.MAY_REMEMBER) {
                                Row(
                                    Modifier.toggleable(dontAskAgain, role = Role.Checkbox) { dontAskAgain = it },
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Checkbox(checked = dontAskAgain, onCheckedChange = null)
                                    Column {
                                        Text(stringResource(R.string.ha_confirm_remember))
                                        anyValueNote?.let { note ->
                                            Text(
                                                stringResource(note),
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                style = MaterialTheme.typography.bodySmall,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    },
                    confirmButton = {
                        TextButton(enabled = armed && verdict != null && !ran, onClick = {
                            // Two quick taps on "run" within one frame must not call twice.
                            if (ran) return@TextButton
                            ran = true
                            HomeAssistantActionWorker.enqueue(this, widgetId, templateId, action, confirmed = true)
                            val key = action.approvalKey
                            if (dontAskAgain && verdict == Verdict.MAY_REMEMBER && key != null) allow(templateId, key)
                            finish()
                        }) { Text(stringResource(R.string.ha_confirm_run)) }
                    },
                    dismissButton = {
                        TextButton(onClick = ::finish) { Text(stringResource(R.string.action_cancel)) }
                    },
                )
            }
        }
    }

    /** What the policy says about the call, and the note the question shows for it. */
    private enum class Verdict(@param:StringRes val note: Int?) {
        MAY_REMEMBER(null),
        SECURE(R.string.ha_confirm_secure),
        ALWAYS_ASKS(R.string.ha_confirm_always),
        NOT_A_NUMBER(R.string.ha_confirm_not_a_number),
        UNCHECKED(R.string.ha_confirm_unchecked),
    }

    /** From now on this template runs this action without asking; its widgets get direct taps. */
    private fun allow(templateId: String, approvalKey: String) {
        val graph = graph
        graph.scope.launch { graph.grant(templateId, setOf(approvalKey)) }
    }

    companion object {
        private const val EXTRA_WIDGET_ID = "widgetId"
        private const val EXTRA_TEMPLATE_ID = "templateId"
        private const val EXTRA_DOMAIN = "domain"
        private const val EXTRA_SERVICE = "service"
        private const val EXTRA_ENTITY = "entity"
        private const val EXTRA_DATA = "data"
        private const val EMPTY_DATA = "{}"
        private const val ARM_DELAY_MILLIS = 500L
        private val DETAILS_MAX_HEIGHT = 160.dp

        fun intent(
            context: Context,
            widgetId: Int,
            templateId: String,
            action: WidgetAction.CallHomeAssistant,
        ): Intent = Intent(context, HaActionActivity::class.java)
            .putExtra(EXTRA_WIDGET_ID, widgetId)
            .putExtra(EXTRA_TEMPLATE_ID, templateId)
            .putExtra(EXTRA_DOMAIN, action.domain)
            .putExtra(EXTRA_SERVICE, action.service)
            .putExtra(EXTRA_ENTITY, action.entityId)
            .putExtra(EXTRA_DATA, action.data.toString())
    }
}
