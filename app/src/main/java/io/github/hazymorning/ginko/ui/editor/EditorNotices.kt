package io.github.hazymorning.ginko.ui.editor

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.hazymorning.ginko.R
import io.github.hazymorning.ginko.render.PageMessage
import io.github.hazymorning.ginko.template.TemplatePermissions
import io.github.hazymorning.ginko.ui.common.CancelButton
import io.github.hazymorning.ginko.ui.common.permissionText

/** Allows what the template asks for, after Android's own question where there is one. */
@Composable
private fun allowRequested(viewModel: EditorViewModel): () -> Unit {
    val context = LocalContext.current
    val askCalendar =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
            // The template is allowed even if Android's own permission is denied.
            viewModel.allowRequested()
        }
    return {
        val calendar = Manifest.permission.READ_CALENDAR
        if (TemplatePermissions.CALENDAR in viewModel.missingPermissions &&
            context.checkSelfPermission(calendar) != PackageManager.PERMISSION_GRANTED
        ) {
            askCalendar.launch(calendar)
        } else {
            viewModel.allowRequested()
        }
    }
}

@Composable
internal fun Banners(viewModel: EditorViewModel) {
    val allow = allowRequested(viewModel)
    if (viewModel.missingPermissions.isNotEmpty()) {
        Banner(
            icon = R.drawable.ic_shield,
            title = stringResource(R.string.permission_title),
            color = MaterialTheme.colorScheme.secondaryContainer,
            body = { RequestedPermissions(viewModel.missingPermissions) },
            action = { Button(onClick = allow) { Text(stringResource(R.string.permission_allow)) } },
        )
    }
    viewModel.widgetError?.let { error ->
        Banner(
            icon = R.drawable.ic_error_circle,
            title = stringResource(R.string.editor_widget_error_title),
            color = MaterialTheme.colorScheme.errorContainer,
            body = { Text(error) },
            action = {
                TextButton(onClick = viewModel::dismissWidgetError) { Text(stringResource(R.string.action_dismiss)) }
            },
        )
    }
}

@Composable
private fun RequestedPermissions(permissions: List<String>) {
    for (permission in permissions) {
        Text(stringResource(R.string.permission_item, permissionText(permission)))
    }
    Text(
        stringResource(R.string.permission_hint),
        style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.padding(top = 4.dp),
    )
}

@Composable
private fun Banner(
    icon: Int,
    title: String,
    color: Color,
    body: @Composable ColumnScope.() -> Unit,
    action: @Composable () -> Unit,
) {
    Surface(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp),
        shape = RoundedCornerShape(24.dp),
        color = color,
    ) {
        Column(Modifier.padding(start = 20.dp, end = 16.dp, top = 16.dp, bottom = 12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(20.dp))
                Text(title, style = MaterialTheme.typography.titleSmall)
            }
            Column(
                Modifier.padding(start = 32.dp, top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                CompositionLocalProvider(LocalTextStyle provides MaterialTheme.typography.bodyMedium) { body() }
            }
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) { action() }
        }
    }
}

/** The most important notice on one line, where the code needs the room. */
@Composable
internal fun StatusLine(viewModel: EditorViewModel, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val error = viewModel.widgetError
    val notices = viewModel.notices
    when {
        viewModel.missingPermissions.isNotEmpty() ->
            StatusLine(
                R.drawable.ic_shield,
                stringResource(R.string.permission_title),
                colors.secondaryContainer,
                colors.onSecondaryContainer,
                onClick,
            )

        error != null ->
            StatusLine(R.drawable.ic_error_circle, error, colors.errorContainer, colors.onErrorContainer, onClick)

        notices.isNotEmpty() -> {
            val notice = notices.first()
            val (container, content) = notice.level.colors
            StatusLine(notice.level.icon, noticeText(notice), container, content, onClick, more = notices.size - 1)
        }
    }
}

@Composable
private fun StatusLine(icon: Int, text: String, container: Color, content: Color, onClick: () -> Unit, more: Int = 0) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(container)
            .clickable(onClick = onClick)
            .heightIn(min = 40.dp)
            .padding(start = 16.dp, end = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = content, modifier = Modifier.size(18.dp))
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = content,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (more > 0) {
            Text(
                stringResource(R.string.notices_more, more),
                style = MaterialTheme.typography.labelLarge,
                color = content,
            )
        }
        Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null, tint = content)
    }
}

@Composable
internal fun Notices(notices: List<EditorNotice>, onLine: (Int) -> Unit, modifier: Modifier = Modifier) {
    if (notices.isEmpty()) return
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for (notice in notices) {
            val (container, content) = notice.level.colors
            val open = notice.line?.let { line -> Modifier.clickable { onLine(line) } } ?: Modifier
            Surface(shape = RoundedCornerShape(16.dp), color = container, contentColor = content) {
                Row(
                    Modifier.fillMaxWidth().then(open).padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(painterResource(notice.level.icon), contentDescription = null, Modifier.size(20.dp))
                    Text(noticeText(notice), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    if (notice.line != null) {
                        Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null)
                    }
                }
            }
        }
    }
}

@Composable
private fun noticeText(notice: EditorNotice): String =
    notice.line?.let { stringResource(R.string.notice_at_line, it, notice.text) } ?: notice.text

private val PageMessage.Level.colors: Pair<Color, Color>
    @Composable
    get() =
        with(MaterialTheme.colorScheme) {
            when (this@colors) {
                PageMessage.Level.ERROR -> errorContainer to onErrorContainer
                PageMessage.Level.WARNING -> tertiaryContainer to onTertiaryContainer
                PageMessage.Level.LOG -> surfaceContainerHighest to onSurfaceVariant
            }
        }

private val PageMessage.Level.icon: Int
    get() =
        when (this) {
            PageMessage.Level.ERROR -> R.drawable.ic_error_circle
            PageMessage.Level.WARNING -> R.drawable.ic_warning
            PageMessage.Level.LOG -> R.drawable.ic_info
        }

@Composable
internal fun AllowDialog(viewModel: EditorViewModel, onDismiss: () -> Unit) {
    val asked = viewModel.missingPermissions
    val allow = allowRequested(viewModel)
    LaunchedEffect(asked.isEmpty()) { if (asked.isEmpty()) onDismiss() }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(painterResource(R.drawable.ic_shield), contentDescription = null) },
        title = { Text(stringResource(R.string.permission_title)) },
        text = { Column(verticalArrangement = Arrangement.spacedBy(4.dp)) { RequestedPermissions(asked) } },
        confirmButton = { TextButton(onClick = allow) { Text(stringResource(R.string.permission_allow)) } },
        dismissButton = { CancelButton(onDismiss) },
    )
}

@Composable
internal fun NoticesDialog(viewModel: EditorViewModel, onDismiss: () -> Unit) {
    val error = viewModel.widgetError
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(stringResource(if (error == null) R.string.notices_title else R.string.editor_widget_error_title))
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (error == null) {
                    Notices(viewModel.notices, onLine = {
                        onDismiss()
                        viewModel.goToLine(it)
                    })
                } else {
                    Text(error)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                viewModel.dismissWidgetError()
                onDismiss()
            }) { Text(stringResource(R.string.action_close)) }
        },
    )
}
