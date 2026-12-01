package io.github.hazymorning.ginko.appupdate

import androidx.annotation.StringRes
import io.github.hazymorning.ginko.R
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.ResponseBody

sealed interface UpdateState {
    data object Unknown : UpdateState

    data object Checking : UpdateState

    data object Newest : UpdateState

    /** [url] is the APK's download address; [size] is 0 where GitHub does not say. */
    data class Available(val version: String, val url: String, val size: Long = 0) : UpdateState

    /** [progress] runs from 0 to 1. */
    data class Downloading(val update: Available, val progress: Float) : UpdateState

    data object Failed : UpdateState
}

/** A snackbar about Ginko [version], with [action] as its button: Install, or Try again. */
class UpdateMessage(@StringRes val text: Int, val version: String, val action: UpdateAction? = null)

class UpdateAction(@StringRes val label: Int, val run: () -> Unit)

/**
 * Ginko's own updates, from its GitHub releases. Never in the background: only when asked in
 * Settings, and once at the app's start if turned on.
 */
class UpdateController(
    private val http: OkHttpClient,
    private val current: String,
    private val scope: CoroutineScope,
    private val folder: File,
    private val isOurs: (File) -> Boolean,
    private val installApk: (File, String) -> Unit,
) {
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Unknown)
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    private val inFront = MutableStateFlow(false)
    private val _messages = MutableStateFlow<List<UpdateMessage>>(emptyList())

    /** Oldest first. Each stays until [seen], so one cut short by a rotation shows again. */
    val messages: StateFlow<List<UpdateMessage>> = _messages.asStateFlow()

    private val checkedAtStart = AtomicBoolean(false)

    // Lets a second tap open the installer without downloading again.
    @Volatile private var downloaded: Pair<String, File>? = null

    /**
     * Whether one of Ginko's screens is in front. Messages show only then: unread ones go when it
     * leaves, or they would show hours later with a Try again that replays an old attempt.
     */
    fun setInFront(front: Boolean) = synchronized(this) {
        inFront.value = front
        if (!front) _messages.value = emptyList()
    }

    fun seen(message: UpdateMessage) = _messages.update { it - message }

    /**
     * Once per run of the app. A download a previous run left behind is deleted then: it is
     * installed by now, or was not wanted.
     */
    fun checkAtStart(enabled: suspend () -> Boolean) {
        if (!checkedAtStart.compareAndSet(false, true)) return
        scope.launch {
            withContext(Dispatchers.IO) { folder.deleteRecursively() }
            if (!enabled()) return@launch
            val found = fetchLatest()
            if (found is UpdateState.Available) {
                show(
                    R.string.update_out,
                    found.version,
                    UpdateAction(R.string.update_install) {
                        show(R.string.updates_downloading, found.version)
                        install(found)
                    },
                )
            }
        }
    }

    fun checkNow() {
        if (_state.value == UpdateState.Checking || _state.value is UpdateState.Downloading) return
        scope.launch { fetchLatest() }
    }

    fun install(update: UpdateState.Available) {
        if (_state.value is UpdateState.Downloading) return
        _state.value = UpdateState.Downloading(update, 0f)
        scope.launch {
            val apk =
                downloaded?.takeIf { (version, file) -> version == update.version && file.isFile }?.second
                    ?: try {
                        download(update).also { downloaded = update.version to it }
                    } catch (_: IOException) {
                        null
                    }
            _state.value = update
            if (apk == null) {
                show(R.string.update_not_downloaded, update.version, retry(update))
            } else if (!withContext(Dispatchers.IO) { isOurs(apk) }) {
                // Another app's name or another key: Android would install it beside Ginko, or refuse it.
                downloaded = null
                withContext(Dispatchers.IO) { folder.deleteRecursively() }
                show(R.string.update_not_ours, update.version)
            } else {
                inFront.first { it }
                try {
                    withContext(Dispatchers.IO) { installApk(apk, update.version) }
                } catch (_: IOException) {
                    show(R.string.update_not_installed, update.version, retry(update))
                }
            }
        }
    }

    /** Opens Android's confirmation once Ginko is in front, where Android lets it start an activity. */
    fun confirm(version: String, open: () -> Boolean) {
        scope.launch {
            inFront.first { it }
            if (!open()) show(R.string.update_no_installer, version)
        }
    }

    fun notInstalled(version: String) {
        val update = (_state.value as? UpdateState.Available)?.takeIf { it.version == version }
        show(R.string.update_not_installed, version, update?.let(::retry))
    }

    private fun retry(update: UpdateState.Available) = UpdateAction(R.string.update_try_again) { install(update) }

    private fun show(@StringRes text: Int, version: String, action: UpdateAction? = null) = synchronized(this) {
        if (inFront.value) _messages.update { (it + UpdateMessage(text, version, action)).takeLast(MAX_MESSAGES) }
    }

    private suspend fun download(update: UpdateState.Available): File = withContext(Dispatchers.IO) {
        if (!isRelease(update.url)) throw IOException("Not one of Ginko's releases: ${update.url}")
        folder.deleteRecursively()
        if (!folder.isDirectory && !folder.mkdirs()) throw IOException("No room for the update in the cache")
        val part = File(folder, "ginko.apk.part")
        try {
            http.newCall(Request.Builder().url(update.url).build()).execute().use { response ->
                if (!response.isSuccessful) throw IOException("GitHub answered ${response.code}")
                val done = save(response.body, part, update)
                if (update.size > 0 && done != update.size) {
                    throw IOException("Cut short at $done of ${update.size} bytes")
                }
            }
            File(folder, "ginko.apk").also { if (!part.renameTo(it)) throw IOException("The update could not be kept") }
        } catch (e: IOException) {
            // Part of an APK is of no use: another try starts over.
            folder.deleteRecursively()
            throw e
        }
    }

    /** Writes [body] to [file], telling the progress; returns the number of bytes. */
    private fun CoroutineScope.save(body: ResponseBody, file: File, update: UpdateState.Available): Long {
        val total = body.contentLength().takeIf { it > 0 } ?: update.size
        var done = 0L
        var told = 0f
        body.byteStream().use { input ->
            file.outputStream().use { output ->
                val buffer = ByteArray(BUFFER_BYTES)
                while (true) {
                    ensureActive()
                    val read = input.read(buffer)
                    if (read < 0) break
                    output.write(buffer, 0, read)
                    done += read
                    if (done > MAX_BYTES) throw IOException("The update is larger than Ginko can be")
                    val progress = if (total > 0) (done.toFloat() / total).coerceAtMost(1f) else 0f
                    if (progress - told >= PROGRESS_STEP) {
                        told = progress
                        _state.value = UpdateState.Downloading(update, progress)
                    }
                }
            }
        }
        return done
    }

    private suspend fun fetchLatest(): UpdateState {
        _state.value = UpdateState.Checking
        val found =
            try {
                latest()
            } catch (_: IOException) {
                UpdateState.Failed
            } catch (_: SerializationException) {
                UpdateState.Failed
            }
        // A download started meanwhile keeps its state, so its button stays disabled.
        _state.update { if (it is UpdateState.Downloading) it else found }
        return found
    }

    private suspend fun latest(): UpdateState = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(LATEST).header("Accept", "application/vnd.github+json").build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("GitHub answered ${response.code}")
            val release = json.decodeFromString(Release.serializer(), response.body.string())
            val version = release.tag.removePrefix("v")
            val apk = release.assets.firstOrNull { it.name.endsWith(".apk") }
            if (apk != null && isNewer(version, current)) {
                UpdateState.Available(version, apk.url, apk.size)
            } else {
                UpdateState.Newest
            }
        }
    }

    @Serializable
    private data class Release(@SerialName("tag_name") val tag: String, val assets: List<Asset> = emptyList())

    @Serializable
    private data class Asset(val name: String, @SerialName("browser_download_url") val url: String, val size: Long = 0)

    private companion object {
        // Releases are published as regular releases, so the latest is the newest.
        const val LATEST = "https://api.github.com/repos/hazymorning/Ginko/releases/latest"

        // Asset downloads start here; GitHub redirects them to its file host.
        val RELEASE_PATH = listOf("hazymorning", "Ginko", "releases", "download")

        // Compares the parsed path, with dot segments resolved, not the URL text.
        fun isRelease(url: String): Boolean {
            val parsed = url.toHttpUrlOrNull() ?: return false
            return parsed.isHttps &&
                parsed.host == "github.com" &&
                parsed.pathSegments.take(RELEASE_PATH.size) == RELEASE_PATH
        }

        /** Far over the size of Ginko's APK: what is larger is not Ginko. */
        const val MAX_BYTES = 64L * 1024 * 1024
        const val BUFFER_BYTES = 64 * 1024
        const val PROGRESS_STEP = 0.02f
        const val MAX_MESSAGES = 4
        val json = Json { ignoreUnknownKeys = true }
    }
}

/** Numeric SemVer precedence: 0.10.0 comes after 0.9.0. A version of another form is never newer. */
internal fun isNewer(candidate: String, current: String): Boolean {
    val new = numbers(candidate) ?: return false
    val old = numbers(current) ?: return false
    for (i in 0 until maxOf(new.size, old.size)) {
        val order = new.getOrElse(i) { 0 }.compareTo(old.getOrElse(i) { 0 })
        if (order != 0) return order > 0
    }
    return false
}

private fun numbers(version: String): List<Int>? = version.split('.').map { it.toIntOrNull() ?: return null }
