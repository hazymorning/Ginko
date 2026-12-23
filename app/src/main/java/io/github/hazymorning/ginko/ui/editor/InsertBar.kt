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
import io.github.hazymorning.ginko.template.SourceElements.escape

@Composable
internal fun InsertBar(onInsert: (String) -> Unit, entities: EntitySource?, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf<Insertion?>(null) }
    Row(
        modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for (insertion in Insertion.entries) {
            if (entities == null && insertion.needsHomeAssistant) continue
            AssistChip(
                onClick = { open = insertion },
                label = { Text(stringResource(insertion.label)) },
                leadingIcon = {
                    Icon(
                        painterResource(insertion.icon),
                        contentDescription = null,
                        Modifier.size(AssistChipDefaults.IconSize),
                    )
                },
            )
        }
    }
    val insertion = open ?: return
    val title = stringResource(insertion.label)
    val close = { open = null }
    if (insertion.action != null) {
        ActionDialog(
            kind = insertion.action,
            title = title,
            confirmLabel = stringResource(R.string.action_insert),
            askLinkLabel = true,
            entities = entities,
            onChoose = {
                close()
                onInsert(Snippets.element(it))
            },
            onDismiss = close,
        )
    } else if (entities != null) {
        EntityPickerDialog(
            title,
            entities,
            onPick = {
                close()
                onInsert(Snippets.value(it))
            },
            onDismiss = close,
        )
    }
}

private enum class Insertion(val label: Int, val icon: Int, val action: ActionKind?) {
    APP(R.string.insert_app, R.drawable.ic_apps, ActionKind.APP),
    LINK(R.string.insert_link, R.drawable.ic_link, ActionKind.LINK),
    INTENT(R.string.insert_intent, R.drawable.ic_code, ActionKind.INTENT),
    HOME_ASSISTANT_VALUE(R.string.insert_ha_value, R.drawable.ic_home, action = null),
    HOME_ASSISTANT(R.string.insert_ha, R.drawable.ic_touch_app, ActionKind.HOME_ASSISTANT),
    ;

    val needsHomeAssistant: Boolean get() = this == HOME_ASSISTANT || this == HOME_ASSISTANT_VALUE
}

object Snippets {
    fun element(choice: ActionChoice): String {
        val attributes =
            (choice.attributes + ("aria-label" to choice.label))
                .joinToString("") { (name, value) -> """ $name="${escape(value)}"""" }
        val label = escape(choice.label)
        val content =
            when (choice) {
                is ActionChoice.App ->
                    """<img src="/app-icon/${escape(choice.packageName)}" alt="" width="48" height="48">"""

                is ActionChoice.HomeAssistant -> "$label: {{ states('${escape(choice.entity.entityId)}') }}"

                is ActionChoice.Link, is ActionChoice.Intent, is ActionChoice.Refresh -> label
            }
        return "<div$attributes>$content</div>"
    }

    fun value(entity: HaEntity): String =
        "<div>${escape(entity.name)}: {{ states('${escape(entity.entityId)}', with_unit=True) }}</div>"
}
