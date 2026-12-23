package io.github.hazymorning.ginko.ui.common

import android.content.ClipData
import android.os.Build
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.unit.dp

@Composable
fun AppSnackbarHost(state: SnackbarHostState, modifier: Modifier = Modifier) {
    SnackbarHost(state, modifier.padding(horizontal = 16.dp)) { data ->
        Snackbar(data, shape = RoundedCornerShape(16.dp))
    }
}

suspend fun SnackbarHostState.offer(message: String, action: String, onAction: () -> Unit) {
    val result = showSnackbar(message, actionLabel = action, duration = SnackbarDuration.Long)
    if (result == SnackbarResult.ActionPerformed) onAction()
}

suspend fun Clipboard.copy(label: String, text: String, snackbar: SnackbarHostState, confirmation: String) {
    setClipEntry(ClipEntry(ClipData.newPlainText(label, text)))
    val systemConfirmsCopy = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    if (!systemConfirmsCopy) snackbar.showSnackbar(confirmation)
}
