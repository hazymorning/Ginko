package io.github.hazymorning.ginko.ui.editor

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.hazymorning.ginko.R
import io.github.hazymorning.ginko.ui.common.Group
import io.github.hazymorning.ginko.ui.common.GroupItem
import io.github.hazymorning.ginko.ui.common.ListSheet

/** Says what a tap on [target] does now, null for nothing, and offers what else it can do. */
@Composable
internal fun TapActionSheet(
    target: PreviewTarget,
    editable: Boolean,
    effect: String?,
    shownEntity: String?,
    entities: EntitySource?,
    onChoose: (ActionChoice?) -> Unit,
    onLarger: (PreviewTarget) -> Unit,
    onDismiss: () -> Unit,
    picture: @Composable () -> Unit,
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
    val now =
        effect
            ?: shownEntity?.let { stringResource(R.string.tap_shows_entity, it) }
            ?: stringResource(R.string.tap_does_nothing)
    ListSheet(
        stringResource(R.string.tap_title),
        listOfNotNull(target.hotspot?.name, now).joinToString(" · "),
        onDismiss,
        hint = if (editable) null else stringResource(R.string.tap_computed),
        picture = picture,
    ) {
        if (!editable) return@ListSheet
        val refresh = ActionChoice.Refresh(stringResource(R.string.tap_refresh_label))

        fun asking(icon: Int, asked: ActionKind) = Option(icon, asked.tapLabel) { kind = asked }
        val options =
            buildList {
                add(asking(R.drawable.ic_apps, ActionKind.APP))
                add(asking(R.drawable.ic_link, ActionKind.LINK))
                if (entities != null) add(asking(R.drawable.ic_home, ActionKind.HOME_ASSISTANT))
                add(Option(R.drawable.ic_refresh, R.string.tap_refresh) { onChoose(refresh) })
                add(asking(R.drawable.ic_code, ActionKind.INTENT))
                if (target.hotspot != null) {
                    add(Option(R.drawable.ic_block, R.string.tap_none) { onChoose(null) })
                } else if (shownEntity != null) {
                    add(Option(R.drawable.ic_block, R.string.tap_remove_entity) { onChoose(null) })
                }
            }
        Options(options)
        target.larger?.let { larger ->
            Options(
                listOf(Option(R.drawable.ic_open_in_full, R.string.tap_larger) { onLarger(larger) }),
                Modifier.padding(top = 12.dp),
            )
        }
    }
}

private class Option(val icon: Int, val text: Int, val onClick: () -> Unit)

@Composable
private fun Options(options: List<Option>, modifier: Modifier = Modifier) {
    Group(modifier) {
        options.forEachIndexed { index, option ->
            GroupItem(index, options.size, stringResource(option.text), icon = option.icon, onClick = option.onClick)
        }
    }
}

private val ActionKind.tapLabel: Int
    get() =
        when (this) {
            ActionKind.APP -> R.string.tap_app
            ActionKind.LINK -> R.string.tap_link
            ActionKind.INTENT -> R.string.tap_intent
            ActionKind.HOME_ASSISTANT -> R.string.tap_home_assistant
        }
