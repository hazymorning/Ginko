package io.github.hazymorning.ginko.template

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.BufferedSource
import okio.buffer
import okio.source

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

/** [http] must not follow redirects from https to http. */
class TemplateImporter(private val contentResolver: ContentResolver, private val http: OkHttpClient) {
    suspend fun fromDocument(uri: Uri, fallbackName: String): ImportResult = withContext(Dispatchers.IO) {
        try {
            val document =
                contentResolver.openInputStream(uri)
                    ?: return@withContext ImportResult.Failed(ImportError.Unreadable)
            val source =
                document.source().buffer().use(::readLimited)
                    ?: return@withContext ImportResult.Failed(ImportError.TooLarge)
            val name = displayName(uri)?.substringBeforeLast('.')?.takeIf(String::isNotBlank) ?: fallbackName
            ImportResult.Imported(ImportedTemplate(name, source, sourceUrl = null))
        } catch (_: IOException) {
            ImportResult.Failed(ImportError.Unreadable)
        } catch (_: SecurityException) {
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
                        return@withContext ImportResult.Failed(ImportError.HttpStatus(response.code))
                    }
                    val type = response.body.contentType()
                    if (type != null && type.type != "text" && type.subtype != "xhtml+xml") {
                        return@withContext ImportResult.Failed(ImportError.NotText)
                    }
                    val source =
                        readLimited(response.body.source())
                            ?: return@withContext ImportResult.Failed(ImportError.TooLarge)
                    val name =
                        httpUrl.pathSegments.lastOrNull { it.isNotBlank() }?.substringBeforeLast('.') ?: httpUrl.host
                    ImportResult.Imported(ImportedTemplate(name, source, httpUrl.toString()))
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

    private fun readLimited(source: BufferedSource): String? =
        if (source.request(MAX_BYTES + 1)) null else source.readUtf8()

    private companion object {
        const val MAX_BYTES = 1024 * 1024L
    }
}
