package io.github.hazymorning.ginko.template

import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Shares a template as an HTML file through the system share sheet. */
object TemplateSharing {
    private val unsafeFileNameCharacters = Regex("""[^\p{L}\p{N} ._-]""")

    suspend fun shareIntent(context: Context, name: String, source: String, chooserTitle: String): Intent {
        val file =
            withContext(Dispatchers.IO) {
                val directory = File(context.cacheDir, "shared").apply { mkdirs() }
                val fileName = name.replace(unsafeFileNameCharacters, "_").ifBlank { "template" } + ".html"
                File(directory, fileName).apply { writeText(source) }
            }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        // The read grant is explicit; Android 18 stops granting it implicitly for ACTION_SEND.
        val send =
            Intent(Intent.ACTION_SEND)
                .setType("text/html")
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = ClipData.newRawUri(name, uri)
        return Intent.createChooser(send, chooserTitle)
    }
}
