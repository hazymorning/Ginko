package io.github.hazymorning.ginko.ui.editor

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.hazymorning.ginko.R
import io.github.hazymorning.ginko.ha.HaEntity
import io.github.hazymorning.ginko.ha.HaResult
import io.github.hazymorning.ginko.template.SourceElements

/**
 * Buttons that insert ready-made tappable elements at the cursor. [homeAssistantEntities] is null
 * without Home Assistant, which hides the "HA action" button.
 */
@Composable
fun InsertBar(
    onInsert: (String) -> Unit,
    homeAssistantEntities: (suspend () -> HaResult<List<HaEntity>>)?,
    modifier: Modifier = Modifier,
) {
    var dialog by remember { mutableStateOf<InsertDialog?>(null) }
    Row(
        modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        InsertChip(R.string.insert_app, R.drawable.ic_apps) { dialog = InsertDialog.APP }
        InsertChip(R.string.insert_link, R.drawable.ic_link) { dialog = InsertDialog.LINK }
        InsertChip(R.string.insert_intent, R.drawable.ic_code) { dialog = InsertDialog.INTENT }
        if (homeAssistantEntities != null) {
            InsertChip(R.string.insert_ha_value, R.drawable.ic_home) { dialog = InsertDialog.HOME_ASSISTANT_VALUE }
            InsertChip(R.string.insert_ha, R.drawable.ic_touch_app) { dialog = InsertDialog.HOME_ASSISTANT }
        }
    }
    val close = { dialog = null }
    val insert = { snippet: String ->
        dialog = null
        onInsert(snippet)
    }
    when (dialog) {
        null -> {}

        InsertDialog.APP -> {
            AppPickerDialog(
                title = stringResource(R.string.insert_app),
                onPick = { insert(Snippets.app(it.packageName, it.label)) },
                onDismiss = close,
            )
        }

        InsertDialog.LINK -> {
            LinkDialog(
                title = stringResource(R.string.insert_link),
                confirmLabel = stringResource(R.string.action_insert),
                askLabel = true,
                onConfirm = { uri, label -> insert(Snippets.link(uri, label.ifBlank { uri })) },
                onDismiss = close,
            )
        }

        InsertDialog.INTENT -> {
            IntentDialog(
                title = stringResource(R.string.insert_intent),
                confirmLabel = stringResource(R.string.action_insert),
                onConfirm = { label, values -> insert(Snippets.intent(label, values)) },
                onDismiss = close,
            )
        }

        InsertDialog.HOME_ASSISTANT -> {
            homeAssistantEntities?.let { load ->
                EntityPickerDialog(
                    title = stringResource(R.string.insert_ha),
                    load = load,
                    onPick = { insert(Snippets.homeAssistant(it)) },
                    onDismiss = close,
                    describe = entityWithEffect(),
                )
            }
        }

        InsertDialog.HOME_ASSISTANT_VALUE -> {
            homeAssistantEntities?.let { load ->
                EntityPickerDialog(
                    title = stringResource(R.string.insert_ha_value),
                    load = load,
                    onPick = { insert(Snippets.homeAssistantValue(it)) },
                    onDismiss = close,
                )
            }
        }
    }
}

private enum class InsertDialog { APP, LINK, INTENT, HOME_ASSISTANT, HOME_ASSISTANT_VALUE }

@Composable
private fun InsertChip(label: Int, icon: Int, onClick: () -> Unit) {
    AssistChip(
        onClick = onClick,
        label = { Text(stringResource(label)) },
        leadingIcon = {
            Icon(
                painterResource(icon),
                contentDescription = null,
                Modifier.size(AssistChipDefaults.IconSize),
            )
        },
    )
}

/** HTML for inserted elements; attribute values are escaped. */
object Snippets {
    fun app(packageName: String, label: String): String =
        """<div data-action="app:${escape(packageName)}" aria-label="${escape(label)}">""" +
            """<img src="/app-icon/${escape(packageName)}" alt="" width="48" height="48"></div>"""

    fun link(uri: String, label: String): String =
        """<div data-action="url:${escape(uri)}" aria-label="${escape(label)}">${escape(label)}</div>"""

    fun intent(label: String, attributes: List<Pair<String, String>>): String {
        val data =
            attributes
                .filter {
                    it.second.isNotBlank()
                }.joinToString("") { (name, value) -> """ $name="${escape(value)}"""" }
        return """<div data-action="intent"$data aria-label="${escape(label)}">${escape(label)}</div>"""
    }

    /**
     * An element that shows the entity's state; a tap runs its typical action, except for entities
     * that are only shown (sensors, locks, …), which get no action.
     */
    fun homeAssistant(entity: HaEntity): String {
        val choice = ActionChoice.HomeAssistant(entity)
        val attributes = choice.attributes.joinToString("") { (name, value) -> """ $name="${escape(value)}"""" }
        val name = escape(entity.name)
        return """<div$attributes aria-label="$name">$name: {{ states('${escape(entity.entityId)}') }}</div>"""
    }

    /** The entity's state with its unit, for example "21.5 °C", rendered by Home Assistant. */
    fun homeAssistantValue(entity: HaEntity): String =
        "<div>${escape(entity.name)}: {{ states('${escape(entity.entityId)}', with_unit=True) }}</div>"

    fun escape(value: String): String = SourceElements.escape(value)
}
