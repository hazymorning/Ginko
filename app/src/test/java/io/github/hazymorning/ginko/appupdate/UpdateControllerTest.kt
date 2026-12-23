package io.github.hazymorning.ginko.appupdate

import com.google.common.truth.Truth.assertThat
import io.github.hazymorning.ginko.R
import java.io.File
import java.util.Collections
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class UpdateControllerTest {
    @get:Rule val temp = TemporaryFolder()

    private val apk = ByteArray(200_000) { (it % 251).toByte() }
    private val folder get() = temp.root.resolve("update")

    @Test
    fun `only a higher version is an update, compared as numbers`() {
        assertThat(isNewer("0.2.0", "0.1.0")).isTrue()
        assertThat(isNewer("0.10.0", "0.9.0")).isTrue()
        assertThat(isNewer("1.0.0", "0.10.0")).isTrue()
        assertThat(isNewer("0.1.0", "0.1.0")).isFalse()
        assertThat(isNewer("0.9.0", "0.10.0")).isFalse()
    }

    @Test
    fun `an update downloads and goes to the installer`() = updating {
        val found = find()
        updates.install(found)
        assertThat(installed.receive().readBytes()).isEqualTo(apk)
        assertThat(updates.state.value).isEqualTo(found)
    }

    @Test
    fun `at start the last run's download goes, and the offer installs at a tap`() = updating {
        val left = folder.resolve("ginko.apk").apply {
            parentFile?.mkdirs()
            writeBytes(apk)
        }
        updates.checkAtStart { true }
        val offer = updates.messages.first { it.isNotEmpty() }.single()
        assertThat(left.exists()).isFalse()
        assertThat(offer.text).isEqualTo(R.string.update_out)
        updates.seen(offer)
        checkNotNull(offer.action).run()
        assertThat(updates.messages.value.single().text).isEqualTo(R.string.updates_downloading)
        assertThat(installed.receive().readBytes()).isEqualTo(apk)
    }

    @Test
    fun `a download that cannot be one of Ginko's releases is never fetched`() {
        val elsewhere =
            listOf(
                "https://example.com/ginko.apk",
                "http://github.com/hazymorning/Ginko/releases/download/v0.2.0/ginko-0.2.0.apk",
                "$RELEASES../../../../evil/r/releases/download/v1/x.apk",
            )
        val tooLarge = release(size = 65 * 1024 * 1024)
        for (release in elsewhere.map { release(it) } + tooLarge) {
            updating(release) {
                updates.install(find())
                assertThat(updates.messages.first { it.isNotEmpty() }.single().text)
                    .isEqualTo(R.string.update_not_downloaded)
                assertThat(asked).containsExactly(LATEST)
                assertThat(installed.tryReceive().isFailure).isTrue()
            }
        }
    }

    @Test
    fun `a download of another size than GitHub names offers another try and leaves no file`() {
        for (size in listOf(1_000, apk.size + 1)) {
            updating(file = apk.copyOf(size)) {
                updates.install(find())
                val said = updates.messages.first { it.isNotEmpty() }.single()
                assertThat(said.text).isEqualTo(R.string.update_not_downloaded)
                assertThat(folder.walk().filter(File::isFile).toList()).isEmpty()
                updates.seen(said)
                checkNotNull(said.action).run()
                updates.messages.first { it.isNotEmpty() }
                assertThat(asked.count { it == ASSET }).isEqualTo(2)
                assertThat(installed.tryReceive().isFailure).isTrue()
            }
        }
    }

    @Test
    fun `an update not signed as Ginko is never installed`() = updating(ours = false) {
        updates.install(find())
        assertThat(updates.messages.first { it.isNotEmpty() }.single().text).isEqualTo(R.string.update_not_ours)
        assertThat(installed.tryReceive().isFailure).isTrue()
        assertThat(folder.walk().filter(File::isFile).toList()).isEmpty()
    }

    @Test
    fun `after Android refused, another try installs the kept download`() = updating {
        val found = find()
        updates.install(found)
        installed.receive()
        updates.notInstalled(found.version)
        val said = updates.messages.first { it.isNotEmpty() }.single()
        assertThat(said.text).isEqualTo(R.string.update_not_installed)
        checkNotNull(said.action).run()
        assertThat(installed.receive().readBytes()).isEqualTo(apk)
        assertThat(asked.count { it == ASSET }).isEqualTo(1)
    }

    @Test
    fun `the installer waits until Ginko is in front`() = updating(inFront = false) {
        val found = find()
        updates.install(found)
        updates.state.first { it == found }
        assertThat(withTimeoutOrNull(50) { installed.receive() }).isNull()
        updates.setInFront(true)
        assertThat(installed.receive().readBytes()).isEqualTo(apk)
    }

    private class Run(val updates: UpdateController, val installed: Channel<File>, val asked: List<String>) {
        suspend fun find(): UpdateState.Available {
            updates.checkNow()
            return updates.state.first { it is UpdateState.Available } as UpdateState.Available
        }
    }

    private fun updating(
        release: String = release(),
        file: ByteArray = apk,
        ours: Boolean = true,
        inFront: Boolean = true,
        block: suspend Run.() -> Unit,
    ) = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val asked = Collections.synchronizedList(mutableListOf<String>())
        val installed = Channel<File>(Channel.UNLIMITED)
        val updates =
            UpdateController(github(release, file, asked), "0.1.0", scope, folder, { ours }) { apk, _ ->
                installed.trySend(apk)
            }
        updates.setInFront(inFront)
        try {
            withTimeout(5_000) { Run(updates, installed, asked).block() }
        } finally {
            scope.cancel()
        }
    }

    private fun github(release: String, file: ByteArray, asked: MutableList<String>): OkHttpClient = OkHttpClient
        .Builder()
        .addInterceptor { chain ->
            val url = chain.request().url.toString()
            asked += url
            val answer = Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
            when (url) {
                LATEST -> answer.code(200).message("OK").body(release.toResponseBody(JSON))
                ASSET -> answer.code(200).message("OK").body(file.toResponseBody(APK))
                else -> answer.code(404).message("Not Found")
            }.build()
        }.build()

    private fun release(url: String = ASSET, size: Int = apk.size) =
        """{"tag_name":"v0.2.0","assets":[{"name":"ginko-0.2.0.apk","browser_download_url":"$url",""" +
            """"size":$size}]}"""

    private companion object {
        const val LATEST = "https://api.github.com/repos/hazymorning/Ginko/releases/latest"
        const val RELEASES = "https://github.com/hazymorning/Ginko/releases/download/"
        const val ASSET = "${RELEASES}v0.2.0/ginko-0.2.0.apk"
        val APK = "application/vnd.android.package-archive".toMediaType()
        val JSON = "application/json".toMediaType()
    }
}
