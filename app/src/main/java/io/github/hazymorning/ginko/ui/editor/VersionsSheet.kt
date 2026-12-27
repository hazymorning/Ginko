package io.github.hazymorning.ginko.ui.editor

import android.graphics.Bitmap
import android.text.format.DateUtils
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.hazymorning.ginko.R
import io.github.hazymorning.ginko.template.TemplateVersion
import io.github.hazymorning.ginko.ui.common.Group
import io.github.hazymorning.ginko.ui.common.GroupItem
import io.github.hazymorning.ginko.ui.common.ListSheet
import io.github.hazymorning.ginko.ui.common.NothingListed
import io.github.hazymorning.ginko.ui.common.wallpaperBackdrop

/** What was saved before; a tap puts it into the editor, where it can be looked at, saved or undone. */
@Composable
internal fun VersionsSheet(viewModel: EditorViewModel, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val versions by produceState<List<TemplateVersion>?>(null) { value = viewModel.versions() }
    val listed = versions ?: return
    ListSheet(
        stringResource(R.string.versions_title),
        viewModel.name,
        onDismiss,
        hint = stringResource(R.string.versions_hint),
    ) {
        if (listed.isEmpty()) NothingListed(stringResource(R.string.versions_none))
        Group {
            listed.forEachIndexed { index, version ->
                GroupItem(
                    index = index,
                    count = listed.size,
                    headline =
                        DateUtils
                            .getRelativeDateTimeString(
                                context,
                                version.savedAt,
                                DateUtils.DAY_IN_MILLIS,
                                DateUtils.WEEK_IN_MILLIS,
                                0,
                            ).toString(),
                    supporting =
                        if (viewModel.isSaved(version)) stringResource(R.string.versions_last_saved) else null,
                    leading = { Picture(viewModel, version) },
                    verticalAlignment = Alignment.CenterVertically,
                    onClick = {
                        onDismiss()
                        viewModel.load(version.source, R.string.versions_loaded)
                    },
                )
            }
        }
    }
}

@Composable
private fun Picture(viewModel: EditorViewModel, version: TemplateVersion) {
    val picture by produceState<Bitmap?>(null) { value = viewModel.picture(version) }
    Box(Modifier.size(80.dp, 60.dp).wallpaperBackdrop(RoundedCornerShape(12.dp)).padding(6.dp)) {
        picture?.let { Image(it.asImageBitmap(), contentDescription = null, Modifier.fillMaxSize()) }
    }
}
