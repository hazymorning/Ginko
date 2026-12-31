package io.github.hazymorning.ginko.ui.editor

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import io.github.hazymorning.ginko.R
import io.github.hazymorning.ginko.ha.HaEntity
import io.github.hazymorning.ginko.sources.ReceivedValues
import io.github.hazymorning.ginko.template.SourceElements.escape
import io.github.hazymorning.ginko.template.ValueName
import io.github.hazymorning.ginko.template.WidgetValue
import io.github.hazymorning.ginko.ui.common.Group
import io.github.hazymorning.ginko.ui.common.GroupItem
import io.github.hazymorning.ginko.ui.common.GroupTitle
import io.github.hazymorning.ginko.ui.common.PillSwitch
import io.github.hazymorning.ginko.ui.common.PillText
import kotlinx.coroutines.flow.Flow

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun InsertSheet(
    values: suspend () -> Map<WidgetValue, ValueShown>,
    received: Flow<ReceivedValues>,
    entities: EntitySource?,
    onInsert: (String) -> Unit,
    onOpenValues: () -> Unit,
    onDismiss: () -> Unit,
) {
    var chosen by rememberSaveable { mutableStateOf<Insertable?>(null) }
    var showsButtons by rememberSaveable { mutableStateOf(false) }
    val query = rememberTextFieldState()
    val shown by produceState(emptyMap<WidgetValue, ValueShown>()) { value = values() }
    chosen?.let { insertable ->
        InsertDialog(insertable, received, entities, onInsert, onOpenValues, onDismiss = { chosen = null })
        return
    }
    val resources = LocalResources.current
    val searched = query.text.trim()
    val offered =
        Insertable.entries.filter {
            (entities != null || !it.needsHomeAssistant) &&
                listOfNotNull(it.label, it.hint).any { text ->
                    resources.getString(text).contains(searched, ignoreCase = true)
                }
        }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState =
            rememberBottomSheetState(
                SheetValue.Hidden,
                enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
            ),
        containerColor = MaterialTheme.colorScheme.background,
    ) {
        val focus = LocalFocusManager.current
        val (offeredValues, buttons) = offered.partition { it.action == null }

        fun choose(insertable: Insertable) {
            if (insertable.value == null) {
                chosen = insertable
            } else {
                val fallback = insertable.fallback?.let(resources::getString) ?: shown[insertable.value]?.text.orEmpty()
                onInsert(Snippets.value(insertable.value, fallback))
            }
        }
        Text(
            stringResource(R.string.action_insert),
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 16.dp),
        )
        PillField(
            query,
            stringResource(R.string.insert_search),
            ImeAction.Search,
            onAction = focus::clearFocus,
            modifier = Modifier.padding(horizontal = 16.dp),
        ) {
            Icon(
                painterResource(R.drawable.ic_search),
                contentDescription = null,
                modifier = Modifier.padding(end = 8.dp),
            )
        }
        if (searched.isEmpty()) {
            PillSwitch(
                listOf(false, true),
                showsButtons,
                { showsButtons = it },
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp),
                role = Role.Tab,
            ) { PillText(stringResource(if (it) R.string.insert_buttons else R.string.insert_values)) }
        }
        key(showsButtons, searched.isEmpty()) {
            // Of one height, so that nothing moves away from the finger.
            Column(
                Modifier
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState())
                    .imePadding()
                    .padding(top = 12.dp, bottom = 24.dp),
            ) {
                when {
                    searched.isNotEmpty() -> {
                        Offers(offeredValues, shown, ::choose, title = R.string.insert_values)
                        Offers(buttons, shown, ::choose, title = R.string.insert_buttons)
                        Apps(searched, nothingElse = offered.isEmpty(), onInsert)
                    }

                    showsButtons -> Offers(buttons, shown, ::choose)

                    else -> Offers(offeredValues, shown, ::choose)
                }
            }
        }
    }
}

@Composable
private fun Offers(
    offered: List<Insertable>,
    shown: Map<WidgetValue, ValueShown>,
    onChoose: (Insertable) -> Unit,
    title: Int? = null,
) {
    if (offered.isEmpty()) return
    if (title != null) GroupTitle(stringResource(title))
    Group {
        offered.forEachIndexed { index, insertable ->
            key(insertable) {
                GroupItem(
                    index = index,
                    count = offered.size,
                    headline = stringResource(insertable.label),
                    // A blank until the values are there, so that the rows keep their height.
                    supporting =
                        insertable.value?.let { shown[it]?.let { value -> shownText(value) } ?: " " }
                            ?: insertable.hint?.let { stringResource(it) },
                    icon = insertable.icon,
                    onClick = { onChoose(insertable) },
                    verticalAlignment = Alignment.CenterVertically,
                )
            }
        }
    }
}

@Composable
private fun shownText(value: ValueShown): String =
    if (value.example) stringResource(R.string.value_example, value.text) else value.text

/** The apps whose names have [searched] in them, for a button that opens one. */
@Composable
private fun Apps(searched: CharSequence, nothingElse: Boolean, onInsert: (String) -> Unit) {
    val context = LocalContext.current
    val apps by produceState<List<LaunchableApp>?>(null) { value = launchableApps(context) }
    val found = (apps ?: return).filter { it.label.contains(searched, ignoreCase = true) }
    when {
        found.isNotEmpty() -> GroupTitle(stringResource(R.string.tap_app))

        nothingElse ->
            Text(
                stringResource(R.string.search_none),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 24.dp),
            )
    }
    Group {
        found.forEachIndexed { index, app ->
            key(app.packageName) {
                GroupItem(
                    index = index,
                    count = found.size,
                    headline = app.label,
                    leading = { AppIcon(app.packageName) },
                    onClick = { onInsert(Snippets.element(ActionChoice.App(app.packageName, app.label))) },
                )
            }
        }
    }
}

@Composable
private fun InsertDialog(
    insertable: Insertable,
    received: Flow<ReceivedValues>,
    entities: EntitySource?,
    onInsert: (String) -> Unit,
    onOpenValues: () -> Unit,
    onDismiss: () -> Unit,
) {
    val title = stringResource(insertable.label)
    if (insertable.action != null) {
        ActionDialog(
            kind = insertable.action,
            title = title,
            confirmLabel = stringResource(R.string.action_insert),
            askLinkLabel = true,
            entities = entities,
            onChoose = { onInsert(Snippets.element(it)) },
            onDismiss = onDismiss,
        )
    } else if (insertable == Insertable.RECEIVED_VALUE) {
        ReceivedValueDialog(title, received, onInsert, onOpenValues, onDismiss)
    } else if (entities != null) {
        EntityPickerDialog(title, entities, onPick = { onInsert(Snippets.value(it)) }, onDismiss = onDismiss)
    }
}

/** What a value shows now, or as an [example] where it shows nothing yet. */
data class ValueShown(val text: String, val example: Boolean)

/** Values show something, which can be nothing at times: then the [fallback] stands there. Buttons have an [action]. */
private enum class Insertable(
    val label: Int,
    val icon: Int,
    val value: WidgetValue? = null,
    val fallback: Int? = null,
    val action: ActionKind? = null,
    val hint: Int? = null,
) {
    TIME(R.string.value_time, R.drawable.ic_schedule, WidgetValue.TIME),
    DATE(R.string.value_date, R.drawable.ic_calendar_month, WidgetValue.DATE),
    BATTERY(R.string.value_battery, R.drawable.ic_battery, WidgetValue.BATTERY),
    WEATHER(R.string.value_weather, R.drawable.ic_partly_cloudy, WidgetValue.WEATHER, R.string.value_weather_none),
    EVENT(R.string.value_event, R.drawable.ic_event, WidgetValue.EVENT, R.string.value_event_none),
    BLUETOOTH(R.string.value_bluetooth, R.drawable.ic_bluetooth, WidgetValue.BLUETOOTH, R.string.value_bluetooth_none),
    ALARM(R.string.value_alarm, R.drawable.ic_alarm, WidgetValue.ALARM, R.string.value_alarm_none),
    CHARGING(R.string.value_charging, R.drawable.ic_bolt, WidgetValue.BATTERY_CHARGING, R.string.value_charging_none),
    STORAGE(R.string.value_storage, R.drawable.ic_hard_drive, WidgetValue.STORAGE),
    NETWORK(R.string.value_network, R.drawable.ic_wifi, WidgetValue.NETWORK),
    SOUND(R.string.value_sound, R.drawable.ic_notifications, WidgetValue.SOUND),
    HOME_ASSISTANT_VALUE(R.string.insert_ha_value, R.drawable.ic_home),
    RECEIVED_VALUE(R.string.insert_received, R.drawable.ic_extension, hint = R.string.insert_received_hint),
    APP(R.string.tap_app, R.drawable.ic_apps, action = ActionKind.APP),
    LINK(R.string.tap_link, R.drawable.ic_link, action = ActionKind.LINK),
    HOME_ASSISTANT(R.string.tap_home_assistant, R.drawable.ic_home, action = ActionKind.HOME_ASSISTANT),
    INTENT(R.string.tap_intent, R.drawable.ic_code, action = ActionKind.INTENT),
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

    /** [fallback] stands there while the value is not known. */
    fun value(value: WidgetValue, fallback: String): String =
        """<div ${WidgetValue.ATTRIBUTE}="${value.key}">${escape(fallback)}</div>"""

    /** A value from another app. What it is now, or null, only says whether there are several lines to show. */
    fun received(name: String, now: String?): String {
        val style = if (now != null && '\n' in now) """ style="white-space: pre-line"""" else ""
        return """<div ${WidgetValue.ATTRIBUTE}="${ValueName.PREFIX}$name"$style>–</div>"""
    }

    fun value(entity: HaEntity): String =
        "<div>${escape(entity.name)}: {{ states('${escape(entity.entityId)}', with_unit=True) }}</div>"
}
