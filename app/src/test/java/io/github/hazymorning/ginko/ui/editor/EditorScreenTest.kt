package io.github.hazymorning.ginko.ui.editor

import android.appwidget.AppWidgetManager
import android.os.Looper
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.hazymorning.ginko.R
import io.github.hazymorning.ginko.TestApp
import io.github.hazymorning.ginko.graph
import io.github.hazymorning.ginko.runWithClockRunning
import io.github.hazymorning.ginko.template.TemplatePermissions
import io.github.hazymorning.ginko.ui.ComposeHost
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
class EditorScreenTest {
    @get:Rule(order = 0)
    val compose = createEmptyComposeRule()

    @get:Rule(order = 1)
    val host = ComposeHost()

    private val application: TestApp = ApplicationProvider.getApplicationContext()
    private lateinit var editor: EditorViewModel
    private val page = "<p>one</p>\n<p>two</p>\n<p>One</p>\n"
    private var openedValues = 0

    @Before
    fun openEditor() {
        val id = runWithClockRunning { application.graph.templates.create("Clock", page) }.id
        editor = EditorViewModel(application, SavedStateHandle(), id, null, AppWidgetManager.INVALID_APPWIDGET_ID)
        application.endWithTest(editor.viewModelScope)
        val end = System.currentTimeMillis() + 10_000
        while (!editor.loaded) {
            check(System.currentTimeMillis() < end) { "Timed out" }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
        host.show { EditorScreen(editor, onBack = {}, onOpenValues = { openedValues++ }) }
    }

    private fun text(id: Int, vararg values: Any) = application.getString(id, *values)

    private fun field(hint: Int) = compose.onNode(hasSetTextAction() and hasContentDescription(text(hint)))

    private val code get() = editor.text.text.toString()

    private fun openCode() = compose.onNodeWithText(text(R.string.editor_code)).performClick()

    private fun handle(label: Int) = compose.onNode(
        SemanticsMatcher("does: ${text(label)}") {
            it.config.getOrNull(SemanticsActions.OnClick)?.label == text(label)
        },
    )

    private fun search(query: String) {
        openCode()
        compose.onNodeWithContentDescription(text(R.string.search_open)).performClick()
        field(R.string.search_hint).performTextInput(query)
    }

    @Test
    fun `the switch leads to the code and back`() {
        compose.onNodeWithContentDescription(text(R.string.search_open)).assertDoesNotExist()
        compose.onNodeWithText(text(R.string.editor_design)).assertIsSelected()
        openCode()
        compose.onNodeWithText(text(R.string.editor_design)).assertIsNotSelected()
        compose.onNodeWithText(text(R.string.editor_code)).assertIsSelected()
        compose.onNodeWithContentDescription(text(R.string.search_open)).assertExists()
        compose.onNodeWithContentDescription(text(R.string.editor_indent)).performClick()
        assertThat(code).isEqualTo("  $page")
        compose.onNodeWithText(text(R.string.editor_design)).performClick()
        compose.onNodeWithContentDescription(text(R.string.search_open)).assertDoesNotExist()
        compose.onNodeWithContentDescription(text(R.string.action_undo)).performClick()
        assertThat(code).isEqualTo(page)
    }

    @Test
    @Config(qualifiers = "ar-rEG-ldrtl")
    fun `code reads from left to right in every language`() {
        openCode()
        val shown = mutableListOf<TextLayoutResult>()
        compose.onNode(hasSetTextAction()).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(shown) }
        assertThat(shown.single().layoutInput.layoutDirection).isEqualTo(LayoutDirection.Ltr)
        val (first, second) = listOf("<", ">").map { compose.onNodeWithText(it).getUnclippedBoundsInRoot().left }
        assertThat(first).isLessThan(second)
    }

    @Test
    fun `the preview above the code goes away with a tap and comes back with a drag`() {
        openCode()
        handle(R.string.preview_hide).performClick()
        handle(R.string.preview_show).performTouchInput { swipeDown(center.y, center.y + 200f) }
        handle(R.string.preview_hide).performTouchInput { swipeUp(center.y, center.y - 200f) }
        handle(R.string.preview_show).performClick()
        handle(R.string.preview_hide).assertExists()
    }

    @Test
    fun `the search counts its hits and goes through them`() {
        search("one")
        compose.onNodeWithText(text(R.string.search_count, 1, 2)).assertExists()
        field(R.string.search_hint).performImeAction()
        compose.onNodeWithText(text(R.string.search_count, 2, 2)).assertExists()
        compose.onNodeWithContentDescription(text(R.string.search_match_case)).performClick()
        compose.onNodeWithText(text(R.string.search_count, 1, 1)).assertExists()
        field(R.string.search_hint).performTextInput("!")
        compose.onNodeWithText(text(R.string.search_none)).assertExists()
        compose.onNodeWithText(text(R.string.search_replace)).assertIsNotEnabled()
        compose.onNodeWithContentDescription(text(R.string.search_close)).performClick()
        compose.onNodeWithText("Clock").assertExists()
    }

    @Test
    fun `replacing all can be undone from the message about it`() {
        search("one")
        field(R.string.search_replacement_hint).performTextInput("1")
        compose.onNodeWithText(text(R.string.search_replace_all)).performClick()
        assertThat(code).isEqualTo("<p>1</p>\n<p>two</p>\n<p>1</p>\n")
        val replaced = application.resources.getQuantityString(R.plurals.search_replaced, 2, 2)
        compose.onNodeWithText(replaced).assertExists()
        compose.onNodeWithText(text(R.string.action_undo)).performClick()
        assertThat(code).isEqualTo(page)
    }

    @Test
    fun `going to a line puts the cursor there`() {
        openCode()
        compose.onNodeWithContentDescription(text(R.string.editor_menu)).performClick()
        compose.onNodeWithText(text(R.string.line_title)).performClick()
        compose.onNodeWithText(text(R.string.line_go)).assertIsNotEnabled()
        compose.onNode(hasSetTextAction() and hasContentDescription(text(R.string.search_hint))).assertDoesNotExist()
        compose.onNodeWithText(text(R.string.line_label, 4)).performTextInput("3")
        compose.onNodeWithText(text(R.string.line_go)).performClick()
        assertThat(editor.text.selection).isEqualTo(TextRange(page.indexOf("<p>One")))
    }

    @Test
    fun `an error of the widget has a line of its own in the code, and goes away once seen`() {
        editor.openFor(AppWidgetManager.INVALID_APPWIDGET_ID, "It broke")
        compose.onNodeWithText(text(R.string.editor_widget_error_title)).assertExists()
        openCode()
        compose.onNodeWithText("It broke").assertTextContains("It broke").performClick()
        compose.onNodeWithText(text(R.string.editor_widget_error_title)).assertExists()
        compose.onNodeWithText(text(R.string.action_close)).performClick()
        compose.onNodeWithText("It broke").assertDoesNotExist()
    }

    @Test
    fun `a value from the list asks for what it needs`() {
        compose.onNodeWithText(text(R.string.action_insert), useUnmergedTree = true).performClick()
        field(R.string.insert_search).performTextInput("EVENT")
        compose.onNodeWithText(text(R.string.value_time)).assertDoesNotExist()
        compose.onNodeWithText(text(R.string.value_event)).performClick()
        assertThat(code).contains("""<div data-widget-value="event">${text(R.string.value_event_none)}</div>""")
        compose.onNodeWithText(text(R.string.action_cancel)).performClick()
        compose.onNodeWithText(text(R.string.action_cancel)).assertDoesNotExist()
    }

    private fun inDialog(text: String) = compose.onNode(hasText(text) and hasAnyAncestor(isDialog()))

    private fun receive(vararg values: Pair<String, String>) {
        runWithClockRunning { application.graph.receivedValues.receive(values.toMap()) }
    }

    private fun openReceivedValues(vararg values: Pair<String, String>) {
        runWithClockRunning { application.graph.receivedValues.turnOn() }
        receive(*values)
        compose.onNodeWithText(text(R.string.action_insert), useUnmergedTree = true).performClick()
        field(R.string.insert_search).performTextInput("tasker")
        compose.onNodeWithText(text(R.string.insert_received)).performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText(text(R.string.insert_received_name)).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun `a value from another app is picked from those that have come, and needs a permission`() {
        openReceivedValues("Living room" to "21.5 °C", "list" to "Milk\nBread", "time" to "14:05")
        compose.onNodeWithText("21.5 °C").assertExists()
        compose.onNodeWithText(text(R.string.insert_received_none)).assertDoesNotExist()
        compose.onNodeWithText(text(R.string.insert_received_name)).performTextInput("LI")
        compose.onNodeWithText("14:05").assertDoesNotExist()
        compose.onNodeWithText("living_room").assertExists()
        compose.onNodeWithText("list").performClick()
        // As the text has lines, the element shows them.
        assertThat(code).contains(
            """<div data-widget-value="values.list" style="white-space: pre-line">–</div>""",
        )
        inDialog(text(R.string.permission_item, text(R.string.permission_values))).assertExists()
        inDialog(text(R.string.permission_allow)).performClick()
        assertThat(editor.granted).contains(TemplatePermissions.VALUES)
    }

    @Test
    fun `a value can be inserted before it has come`() {
        openReceivedValues()
        compose.onNodeWithText(text(R.string.insert_received_none)).assertExists()
        val insert = inDialog(text(R.string.action_insert))
        insert.assertIsNotEnabled()
        compose.onNodeWithText(text(R.string.insert_received_name)).performTextInput("Living room")
        insert.performClick()
        assertThat(code).contains("""<div data-widget-value="values.living_room">–</div>""")
    }

    @Test
    fun `the way to the instructions comes back to where it began, with what has come meanwhile`() {
        openReceivedValues()
        compose.onNodeWithText(text(R.string.insert_received_name)).performTextInput("te")
        compose.onNodeWithText(text(R.string.send_title)).performClick()
        assertThat(openedValues).isEqualTo(1)
        compose.onNodeWithText(text(R.string.insert_received_name)).assertDoesNotExist()
        host.whileCovered { receive("test" to "42") }
        compose.onNodeWithText("te").assertExists()
        compose.onNodeWithText("42").performClick()
        assertThat(code).contains("""<div data-widget-value="values.test">–</div>""")
    }

    @Test
    fun `the preview follows what other apps send as long as the editor is on the screen`() {
        fun renders() = application.graph.renderer.log.entries().size

        fun waitForRenders(count: Int) = runWithClockRunning {
            withTimeout(5_000) { while (renders() < count) delay(10) }
            // Time for one more, which there must not be.
            delay(200)
            assertThat(renders()).isEqualTo(count)
        }
        openReceivedValues("test" to "1")
        compose.onNodeWithText("1").performClick()
        val before = renders()
        inDialog(text(R.string.permission_allow)).performClick()
        waitForRenders(before + 1)
        receive("test" to "2")
        waitForRenders(before + 2)
        receive("other" to "3")
        waitForRenders(before + 2)
        host.whileCovered {
            receive("test" to "4")
            waitForRenders(before + 2)
        }
        waitForRenders(before + 3)
        host.whileCovered {}
        waitForRenders(before + 3)
    }

    @Test
    fun `values and buttons are on two sides of the list, and a search goes through both`() {
        compose.onNodeWithText(text(R.string.action_insert), useUnmergedTree = true).performClick()
        compose.onNodeWithText(text(R.string.value_time)).assertExists()
        compose.onNodeWithText(text(R.string.tap_app)).assertDoesNotExist()
        compose.onNodeWithText(text(R.string.insert_buttons)).performClick()
        compose.onNodeWithText(text(R.string.value_time)).assertDoesNotExist()
        compose.onNodeWithText(text(R.string.tap_app)).assertExists()
        field(R.string.insert_search).performTextInput("TIM")
        compose.onNodeWithText(text(R.string.value_time)).assertExists()
    }

    @Test
    fun `an earlier version is loaded from the menu`() {
        editor.load("<p>new</p>", R.string.editor_pasted)
        compose.onNodeWithContentDescription(text(R.string.editor_menu)).performClick()
        compose.onNodeWithText(text(R.string.versions_title)).performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText(text(R.string.versions_last_saved)).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText(text(R.string.versions_last_saved), useUnmergedTree = true).performClick()
        assertThat(code).isEqualTo(page)
        compose.onNodeWithText(text(R.string.versions_hint)).assertDoesNotExist()
    }
}
