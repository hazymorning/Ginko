package io.github.hazymorning.ginko.template

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.hazymorning.ginko.graph
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.LooperMode

@RunWith(AndroidJUnit4::class)
@LooperMode(LooperMode.Mode.INSTRUMENTATION_TEST)
class TemplateRepositoryTest {
    private val application: Application = ApplicationProvider.getApplicationContext()
    private val templates = application.graph.templates
    private val tiles = File("src/main/assets/templates/tiles.html").readText()
    private val oldTiles = """<div id="calendar"></div><div id="notes"></div>{% set notes_list = '' %}"""

    @Test
    fun `a template started from a built-in gets its updates`() = runBlocking {
        val info = templates.createFromBuiltIn(BuiltInTemplate.TILES)
        assertThat(info.builtIn).isEqualTo(BuiltInTemplate.TILES.assetPath)
        assertThat(info.builtInHash).isEqualTo(sha256(tiles))
        assertThat(templates.newerBuiltIn(info)).isNull()
    }

    @Test
    fun `an unchanged copy of an earlier version gets the current one`() = runBlocking {
        val copy = templates.create("Kacheln", oldTiles)
        val upgraded = templates.prepare(mapOf(sha256(oldTiles) to BuiltInTemplate.TILES))
        assertThat(upgraded).contains(copy.id)
        assertThat(templates.source(copy.id)).isEqualTo(tiles)
        assertThat(templates.info(copy.id)?.builtIn).isEqualTo(BuiltInTemplate.TILES.assetPath)
    }

    @Test
    fun `a changed copy stays as it is until it is updated`() = runBlocking {
        val changed = oldTiles + "<p>mine</p>"
        val copy = templates.create("Kacheln", changed)
        templates.prepare(mapOf(sha256(oldTiles) to BuiltInTemplate.TILES))
        assertThat(templates.source(copy.id)).isEqualTo(changed)
        assertThat(templates.newerBuiltIn(copy)).isEqualTo(BuiltInTemplate.TILES)

        templates.updateToBuiltIn(copy.id, BuiltInTemplate.TILES)
        assertThat(templates.source(copy.id)).isEqualTo(tiles)
        assertThat(templates.newerBuiltIn(templates.info(copy.id)!!)).isNull()
    }

    @Test
    fun `saving keeps what it replaces`() = runBlocking {
        val template = templates.create("Mine", "<p>1</p>")
        templates.save(template.id, "<p>1</p>")
        assertThat(templates.versions(template.id).map { it.source }).containsExactly("<p>1</p>")

        val firstSaved = templates.info(template.id)?.updatedAt
        templates.save(template.id, "<p>2</p>")
        val (current, earlier) = templates.versions(template.id)
        assertThat(current.source).isEqualTo("<p>2</p>")
        assertThat(current.savedAt).isEqualTo(templates.info(template.id)?.updatedAt)
        assertThat(earlier).isEqualTo(TemplateVersion(firstSaved!!, "<p>1</p>"))
    }

    @Test
    fun `an update keeps the edited code`() = runBlocking {
        val changed = oldTiles + "<p>mine</p>"
        val copy = templates.create("Kacheln", changed)
        templates.updateToBuiltIn(copy.id, BuiltInTemplate.TILES)
        assertThat(templates.versions(copy.id).map { it.source }).containsExactly(tiles, changed).inOrder()
    }

    @Test
    fun `a deleted template takes its versions along at the next start`() = runBlocking {
        val template = templates.create("Mine", "<p>1</p>")
        templates.save(template.id, "<p>2</p>")
        val info = templates.info(template.id)!!
        templates.delete(template.id)
        assertThat(templates.versions(template.id)).isEmpty()

        // Undo brings them back, a start of the app in between does not.
        templates.restore(info, "<p>2</p>")
        assertThat(templates.versions(template.id)).hasSize(2)
        templates.delete(template.id)
        templates.prepare()
        templates.restore(info, "<p>2</p>")
        assertThat(templates.versions(template.id)).hasSize(1)
    }

    @Test
    fun `a template reset to the original gets updates again`() = runBlocking {
        val template = templates.createFromBuiltIn(BuiltInTemplate.TILES)
        assertThat(templates.original(template.id)).isEqualTo(tiles)
        val edited = tiles + "<p>mine</p>"
        templates.save(template.id, edited)
        assertThat(templates.original(template.id)).isEqualTo(tiles)

        // Made from an earlier version that the app has replaced since.
        val old = templates.create("Kacheln", oldTiles)
        templates.save(old.id, templates.original(old.id)!!)
        assertThat(templates.info(old.id)?.builtIn).isEqualTo(BuiltInTemplate.TILES.assetPath)
        assertThat(templates.info(old.id)?.builtInHash).isEqualTo(sha256(tiles))

        assertThat(templates.original(templates.create("Mine", "<p>1</p>").id)).isNull()
    }

    @Test
    fun `a template of the user's own has no newer version`() = runBlocking {
        val own = templates.create("Mine", """<div id="status">Hello</div>""")
        assertThat(templates.newerBuiltIn(own)).isNull()
    }

    @Test
    fun `a copy of a built-in that the app no longer has stays as it is`() = runBlocking {
        val clock = "<p>12:00</p>"
        val copy = templates.create("Clock", clock)
        templates.restore(copy.copy(builtIn = "templates/clock.html", builtInHash = sha256(clock)), clock)
        assertThat(templates.prepare()).doesNotContain(copy.id)
        assertThat(templates.source(copy.id)).isEqualTo(clock)
        assertThat(templates.newerBuiltIn(templates.info(copy.id)!!)).isNull()
        assertThat(templates.original(copy.id)).isNull()
    }

    @Test
    fun `every earlier version names a built-in`() {
        val files = BuiltInTemplate.entries.map { it.assetPath.removePrefix("templates/") }
        val lines = File("src/main/assets/templates/earlier.sha256").readLines().filter { it.isNotBlank() }
        assertThat(lines).isNotEmpty()
        for (line in lines) {
            val (hash, file) = line.split(Regex("\\s+"))
            assertThat(hash).matches("[0-9a-f]{64}")
            assertThat(file).isIn(files)
        }
    }

    private fun sha256(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
}
