package io.github.hazymorning.ginko.ui.editor

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.input.UndoState
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.hazymorning.ginko.R

/** What both views have at the same place. With [keys] in between, there is only room for the sign of the insert button. */
@Composable
internal fun EditBar(undo: UndoState, onInsert: () -> Unit, keys: (@Composable () -> Unit)? = null) {
    val insert = stringResource(R.string.action_insert)
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(
            Modifier.fillMaxWidth().navigationBarsPadding().height(48.dp).padding(start = 4.dp, end = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = undo::undo, modifier = Modifier.size(KEY_SIZE), enabled = undo.canUndo) {
                Icon(painterResource(R.drawable.ic_undo), stringResource(R.string.action_undo))
            }
            IconButton(onClick = undo::redo, modifier = Modifier.size(KEY_SIZE), enabled = undo.canRedo) {
                Icon(painterResource(R.drawable.ic_redo), stringResource(R.string.action_redo))
            }
            Box(Modifier.weight(1f).padding(end = 8.dp)) { keys?.invoke() }
            FilledTonalButton(
                onClick = onInsert,
                modifier = Modifier.height(36.dp),
                contentPadding = PaddingValues(start = 12.dp, end = if (keys == null) 16.dp else 12.dp),
            ) {
                val name = if (keys == null) null else insert
                Icon(painterResource(R.drawable.ic_add), contentDescription = name, Modifier.size(18.dp))
                if (keys == null) Text(insert, Modifier.padding(start = 4.dp), maxLines = 1)
            }
        }
    }
}

internal val KEY_SIZE = 42.dp
