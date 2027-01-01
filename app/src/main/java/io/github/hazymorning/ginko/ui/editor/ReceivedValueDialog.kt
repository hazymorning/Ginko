package io.github.hazymorning.ginko.ui.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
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
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hazymorning.ginko.R
import io.github.hazymorning.ginko.sources.ReceivedValues
import io.github.hazymorning.ginko.template.ValueName
import io.github.hazymorning.ginko.ui.common.CancelButton
import io.github.hazymorning.ginko.ui.common.DialogListItem
import io.github.hazymorning.ginko.ui.common.LineField
import kotlinx.coroutines.flow.Flow

/** Offers what other apps have sent, and by its name what one is still to send. */
@Composable
internal fun ReceivedValueDialog(
    title: String,
    received: Flow<ReceivedValues>,
    onInsert: (String) -> Unit,
    onOpenValues: () -> Unit,
    onDismiss: () -> Unit,
) {
    var typed by rememberSaveable { mutableStateOf("") }
    // While the screen with the instructions is on top, and back with the one underneath.
    var aside by rememberSaveable { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        aside = false
        onPauseOrDispose {}
    }
    val all = received.collectAsStateWithLifecycle(null).value?.all
    if (aside || all == null) return
    val name = ValueName.of(typed)

    fun insert(name: String) = onInsert(Snippets.received(name, all[name]?.text))
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (all.isEmpty()) Text(stringResource(R.string.insert_received_none))
                LineField(typed, { typed = it }, stringResource(R.string.insert_received_name), Modifier.fillMaxWidth())
                LazyColumn(Modifier.weight(1f, fill = false)) {
                    items(all.keys.filter { name == null || name in it }.sorted(), key = { it }) { offered ->
                        DialogListItem(
                            offered,
                            onClick = { insert(offered) },
                            supporting = all.getValue(offered).text,
                            supportingLines = 2,
                        )
                    }
                }
                TextButton(
                    onClick = {
                        aside = true
                        onOpenValues()
                    },
                ) { Text(stringResource(R.string.send_title)) }
            }
        },
        confirmButton = {
            TextButton(onClick = { name?.let(::insert) }, enabled = name != null) {
                Text(stringResource(R.string.action_insert))
            }
        },
        dismissButton = { CancelButton(onDismiss) },
    )
}
