package io.github.hazymorning.ginko.ui.editor

import android.appwidget.AppWidgetManager
import android.os.Looper
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.ui.text.TextRange
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.hazymorning.ginko.R
import io.github.hazymorning.ginko.TestApp
import io.github.hazymorning.ginko.graph
import io.github.hazymorning.ginko.runWithClockRunning
import io.github.hazymorning.ginko.template.BuiltInTemplate
import io.github.hazymorning.ginko.template.TemplatePermissions
import io.github.hazymorning.ginko.template.WidgetValue
import java.time.Duration
import java.util.concurrent.CompletableFuture
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

@RunWith(AndroidJUnit4::class)
class EditorViewModelTest {
    private val application: TestApp = ApplicationProvider.getApplicationContext()

    private fun waitWithClockStopped(condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!condition()) {
            check(System.currentTimeMillis() < end) { "Timed out" }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
    }

    private fun template(source: String): String =
        runWithClockRunning { application.graph.templates.create("Clock", source) }.id

    private fun editor(templateId: String, state: SavedStateHandle) =
        EditorViewModel(application, state, templateId, null, AppWidgetManager.INVALID_APPWIDGET_ID).also { editor ->
            application.endWithTest(editor.viewModelScope)
            waitWithClockStopped { editor.loaded }
        }

    private fun afterProcessDeath(state: SavedStateHandle): SavedStateHandle =
        SavedStateHandle.createHandle(state.savedStateProvider().saveState(), null)

    @Test
    fun `unsaved code comes back after Android ended the app`() {
        val id = template("<p>saved</p>")
        val state = SavedStateHandle()
        editor(id, state).text.setTextAndPlaceCursorAtEnd("<p>changed</p>")
        val restored = editor(id, afterProcessDeath(state))
        assertThat(restored.text.text.toString()).isEqualTo("<p>changed</p>")
        assertThat(restored.hasChanges).isTrue()
    }

    @Test
    fun `saved code, or code too long to keep, opens as stored`() {
        val id = template("<p>saved</p>")
        val unchanged = SavedStateHandle()
        editor(id, unchanged)
        assertThat(editor(id, afterProcessDeath(unchanged)).text.text.toString()).isEqualTo("<p>saved</p>")
        val tooLong = SavedStateHandle()
        editor(id, tooLong).text.setTextAndPlaceCursorAtEnd("x".repeat(100_001))
        val restored = editor(id, afterProcessDeath(tooLong))
        assertThat(restored.text.text.toString()).isEqualTo("<p>saved</p>")
        assertThat(restored.hasChanges).isFalse()
    }

    @Test
    fun `allowing what a template needs sticks, also when the editor reads the template again right after`() {
        val id = template("<script>show(widget.weather)</script>")
        val editor = editor(id, SavedStateHandle())
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600))
        waitWithClockStopped { editor.missingPermissions.isNotEmpty() }
        editor.allowRequested()
        editor.refresh()
        waitWithClockStopped { stored(id).contains(TemplatePermissions.LOCATION) }
        shadowOf(Looper.getMainLooper()).idle()
        assertThat(editor.missingPermissions).isEmpty()
    }

    @Test
    fun `the preview opens at a new widget's size, and a size picked stays after Android ended the app`() {
        val id = template("<p>saved</p>")
        val state = SavedStateHandle()
        val editor = editor(id, state)
        waitWithClockStopped { editor.size != null }
        assertThat(editor.size?.kind).isEqualTo(PreviewSize.Kind.NEW_WIDGET)
        assertThat(editor.size?.let { it.columns to it.rows }).isEqualTo(2 to 2)
        // No widget shows the grid turned sideways, so there are no sizes for it.
        assertThat(editor.landscape).isNull()

        editor.selectSize(editor.sizes.first { it.columns == 4 && it.rows == 1 })
        val restored = editor(id, afterProcessDeath(state))
        waitWithClockStopped { restored.size != null }
        assertThat(restored.size?.let { it.columns to it.rows }).isEqualTo(4 to 1)
    }

    @Test
    fun `a new element lands in the page, not where the file begins or ends`() {
        val editor = editor(template("<html><body>\n  <p>1</p>\n</body></html>\n"), SavedStateHandle())
        editor.insert("<b>2</b>")
        assertThat(editor.text.text.toString()).isEqualTo("<html><body>\n  <p>1</p>\n  <b>2</b>\n</body></html>\n")
        editor.undo()
        assertThat(editor.hasChanges).isFalse()

        editor.goToLine(2)
        assertThat(editor.view).isEqualTo(EditorView.CODE)
        editor.insert("<i>0</i>")
        assertThat(editor.text.text.toString()).isEqualTo("<html><body>\n  <i>0</i><p>1</p>\n</body></html>\n")
    }

    @Test
    fun `a line outside the file means the nearest one`() {
        val editor = editor(template("<p>\n  1\n</p>"), SavedStateHandle())
        assertThat(editor.lineCount).isEqualTo(3)
        assertThat(editor.text.selection).isEqualTo(TextRange(0))
        for ((line, offset) in listOf(0 to 0, 2 to 6, 99 to 8)) {
            editor.goToLine(line)
            assertThat(editor.text.selection).isEqualTo(TextRange(offset))
            assertThat(editor.place?.offset).isEqualTo(offset)
        }
    }

    @Test
    fun `symbols go where the cursor is, in the code or in the search`() {
        val editor = editor(template("<p>1</p>"), SavedStateHandle())
        editor.search.open()
        editor.search.focused = editor.search.query
        editor.type("{")
        assertThat(editor.search.query.text.toString()).isEqualTo("{")
        assertThat(editor.hasChanges).isFalse()
        editor.search.close()
        editor.type("{")
        assertThat(editor.text.text.toString()).isEqualTo("{<p>1</p>")
    }

    @Test
    fun `an earlier version is a change like any other`() {
        val editor = editor(template("<p>1</p>"), SavedStateHandle())
        assertThat(read { editor.versions() }).isEmpty()
        editor.text.setTextAndPlaceCursorAtEnd("<p>2</p>")
        editor.save()
        waitWithClockStopped { !editor.hasChanges }

        val first = read { editor.versions() }.single()
        assertThat(first.source).isEqualTo("<p>1</p>")
        assertThat(editor.isSaved(first)).isFalse()
        editor.load(first.source, R.string.versions_loaded)
        assertThat(editor.hasChanges).isTrue()
        // Now the saved one is another one.
        assertThat(editor.isSaved(read { editor.versions() }.single())).isTrue()

        editor.undo()
        assertThat(editor.text.text.toString()).isEqualTo("<p>2</p>")
        assertThat(editor.canReset).isFalse()
    }

    @Test
    fun `a template of the app can be reset`() {
        val id = read { application.graph.templates.createFromBuiltIn(BuiltInTemplate.TILES) }.id
        val editor = editor(id, SavedStateHandle())
        assertThat(editor.canReset).isFalse()
        editor.load("<p>1</p>", R.string.editor_pasted)
        assertThat(editor.canReset).isTrue()
        editor.reset()
        assertThat(editor.hasChanges).isFalse()
        assertThat(editor.canReset).isFalse()
    }

    @Test
    fun `a new value can need a permission`() {
        val editor = editor(template("<p>1</p>"), SavedStateHandle())
        assertThat(editor.insert(Snippets.value(WidgetValue.TIME, "12:00"))).isFalse()
        assertThat(editor.insert(Snippets.value(WidgetValue.EVENT, "None"))).isTrue()
        assertThat(editor.missingPermissions).containsExactly(TemplatePermissions.CALENDAR)
        // Asked for already.
        assertThat(editor.insert(Snippets.value(WidgetValue.EVENT_TITLE, "None"))).isFalse()
    }

    @Test
    fun `the editor opens with the view used last`() {
        val id = template("<p>1</p>")
        val editor = editor(id, SavedStateHandle())
        assertThat(editor.view).isEqualTo(EditorView.DESIGN)
        editor.show(EditorView.CODE)
        waitWithClockStopped { showsCodeNextTime() }
        assertThat(editor(id, SavedStateHandle()).view).isEqualTo(EditorView.CODE)
    }

    private fun stored(id: String): Set<String> = read { application.graph.templates.info(id) }?.permissions.orEmpty()

    private fun showsCodeNextTime(): Boolean = read { application.graph.settings.current() }.editorShowsCode

    private fun <T> read(block: suspend () -> T): T {
        val result = CompletableFuture.supplyAsync { runBlocking { block() } }
        waitWithClockStopped { result.isDone }
        return result.get()
    }
}
