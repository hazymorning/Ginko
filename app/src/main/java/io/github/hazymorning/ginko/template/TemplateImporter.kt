package io.github.hazymorning.ginko.template

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

/** A template read from a file or downloaded from a URL, not yet stored. */
data class ImportedTemplate(val name: String, val source: String, val sourceUrl: String?)

sealed interface ImportResult {
    data class Imported(val template: ImportedTemplate) : ImportResult

    data class Failed(val error: ImportError) : ImportResult
}

sealed interface ImportError {
    data object InvalidUrl : ImportError

    data class HttpStatus(val code: Int) : ImportError

    data object TooLarge : ImportError

    data object NotText : ImportError

    data class Network(val detail: String) : ImportError

    data object Unreadable : ImportError
}

/**
 * Imports templates from a document picked in the system dialog or from an https URL. Plain http
 * would let anyone on the way swap the code; [http] must not follow redirects from https to http.
 */
class TemplateImporter(private val contentResolver: ContentResolver, private val http: OkHttpClient) {
    /** [fallbackName] is used when the document has no usable name. */
    suspend fun fromDocument(uri: Uri, fallbackName: String): ImportResult = withContext(Dispatchers.IO) {
        try {
            val bytes =
                contentResolver.openInputStream(uri)?.use(::readLimited)
                    ?: return@withContext ImportResult.Failed(ImportError.Unreadable)
            if (bytes.size > MAX_BYTES) return@withContext ImportResult.Failed(ImportError.TooLarge)
            val name = displayName(uri)?.substringBeforeLast('.')?.takeIf(String::isNotBlank) ?: fallbackName
            ImportResult.Imported(ImportedTemplate(name, bytes.decodeToString(), sourceUrl = null))
        } catch (_: IOException) {
            // Deleted meanwhile, or a cloud document that cannot be fetched right now.
            ImportResult.Failed(ImportError.Unreadable)
        } catch (_: SecurityException) {
            // The provider revoked access to the document.
            ImportResult.Failed(ImportError.Unreadable)
        }
    }

    suspend fun fromUrl(url: String): ImportResult {
        val httpUrl =
            url.trim().toHttpUrlOrNull()?.takeIf { it.isHttps } ?: return ImportResult.Failed(ImportError.InvalidUrl)
        return withContext(Dispatchers.IO) {
            try {
                http.newCall(Request.Builder().url(httpUrl).build()).execute().use { response ->
                    if (!response.isSuccessful) {
                        return@withContext ImportResult.Failed(
                            ImportError.HttpStatus(response.code),
                        )
                    }
                    val type = response.body.contentType()
                    if (type != null && type.type != "text" && type.subtype != "xhtml+xml") {
                        return@withContext ImportResult.Failed(ImportError.NotText)
                    }
                    val bytes = response.body.byteStream().use(::readLimited)
                    if (bytes.size > MAX_BYTES) return@withContext ImportResult.Failed(ImportError.TooLarge)
                    val name =
                        httpUrl.pathSegments.lastOrNull { it.isNotBlank() }?.substringBeforeLast('.') ?: httpUrl.host
                    ImportResult.Imported(ImportedTemplate(name, bytes.decodeToString(), httpUrl.toString()))
                }
            } catch (error: IOException) {
                ImportResult.Failed(ImportError.Network(error.message ?: error.javaClass.simpleName))
            }
        }
    }

    private fun displayName(uri: Uri): String? =
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }

    /** Stops reading once more than [MAX_BYTES] arrived, which is enough to reject the input. */
    private fun readLimited(input: InputStream): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(BUFFER_BYTES)
        while (output.size() <= MAX_BYTES) {
            val read = input.read(buffer)
            if (read < 0) break
            output.write(buffer, 0, read)
        }
        return output.toByteArray()
    }

    private companion object {
        /** Templates are small; anything larger is almost certainly not a widget template. */
        const val MAX_BYTES = 1024 * 1024
        const val BUFFER_BYTES = 8 * 1024
    }
}
