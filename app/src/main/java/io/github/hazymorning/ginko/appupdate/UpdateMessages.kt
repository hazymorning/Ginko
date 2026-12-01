package io.github.hazymorning.ginko.appupdate

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hazymorning.ginko.graph

/**
 * Shows the messages about updates on [host], one at a time; while a screen without this is open,
 * they wait. Install and Try again stay long enough to read and decide.
 */
@Composable
fun UpdateMessages(host: SnackbarHostState) {
    val updates = LocalContext.current.graph.updates
    val resources = LocalResources.current
    val pending by updates.messages.collectAsStateWithLifecycle()
    val message = pending.firstOrNull() ?: return
    LaunchedEffect(message, host) {
        val action = message.action
        val result =
            host.showSnackbar(
                resources.getString(message.text, message.version),
                actionLabel = action?.let { resources.getString(it.label) },
                duration = if (action == null) SnackbarDuration.Short else SnackbarDuration.Long,
            )
        updates.seen(message)
        if (result == SnackbarResult.ActionPerformed) action?.run?.invoke()
    }
}
