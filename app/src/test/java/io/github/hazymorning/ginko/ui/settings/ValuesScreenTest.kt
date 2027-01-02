package io.github.hazymorning.ginko.ui.settings

import android.app.Application
import android.content.ClipboardManager
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.hazymorning.ginko.R
import io.github.hazymorning.ginko.graph
import io.github.hazymorning.ginko.runWithClockRunning
import io.github.hazymorning.ginko.sources.ReceivedValues
import io.github.hazymorning.ginko.ui.ComposeHost
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ValuesScreenTest {
    @get:Rule(order = 0)
    val compose = createEmptyComposeRule()

    @get:Rule(order = 1)
    val host = ComposeHost()

    private val application: Application = ApplicationProvider.getApplicationContext()
    private val received = application.graph.receivedValues

    private fun text(id: Int, vararg values: Any) = application.getString(id, *values)

    private fun count(id: Int, count: Int) = application.resources.getQuantityString(id, count, count)

    private fun openWith(vararg values: Pair<String, String>) {
        runWithClockRunning {
            received.turnOn()
            received.receive(values.toMap())
        }
        open()
    }

    private fun open() {
        host.show { ValuesScreen(onBack = {}) }
        waitForText(text(R.string.received_switch))
    }

    private fun waitForText(text: String) = compose.waitUntil(5_000) {
        compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    }

    private fun waitUntilGone(text: String) = compose.waitUntil(5_000) {
        compose.onAllNodesWithText(text).fetchSemanticsNodes().isEmpty()
    }

    private fun scrollTo(text: String): SemanticsNodeInteraction {
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(text))
        return compose.onNodeWithText(text)
    }

    private fun stored(): Map<String, String> =
        runWithClockRunning { received.current() }.all.mapValues { it.value.text }

    @Test
    fun `turning it on shows how to send values`() {
        open()
        compose.onNode(isToggleable()).assertIsOff()
        compose.onNodeWithText(text(R.string.received_off_hint)).assertExists()
        compose.onNodeWithText(text(R.string.send_title)).assertDoesNotExist()
        compose.onNode(isToggleable()).performClick()
        waitForText(text(R.string.received_none))
        compose.onNodeWithText(text(R.string.received_off_hint)).assertDoesNotExist()
        compose.onNode(isToggleable()).assertIsOn()
        scrollTo(text(R.string.send_title)).assertExists()
        scrollTo("io.github.hazymorning.ginko.SET_VALUES").assertExists()
        scrollTo(application.packageName).assertExists()
        scrollTo("Broadcast Receiver").assertExists()

        // Without values, there is nothing to ask about.
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(isToggleable())
        compose.onNode(isToggleable()).performClick()
        waitUntilGone(text(R.string.received_none))
        assertThat(runWithClockRunning { received.current() }).isEqualTo(ReceivedValues())
    }

    @Test
    fun `turning it off deletes the values, but asks before`() {
        openWith("test" to "21.5 °C")
        compose.onNode(isToggleable()).performClick()
        compose.onNodeWithText(text(R.string.action_cancel)).performClick()
        assertThat(stored()).containsExactly("test", "21.5 °C")
        compose.onNode(isToggleable()).performClick()
        compose.onNodeWithText(text(R.string.received_turn_off)).performClick()
        waitUntilGone("21.5 °C")
        assertThat(runWithClockRunning { received.current() }).isEqualTo(ReceivedValues())
    }

    @Test
    fun `values can be deleted, and the deletion taken back`() {
        openWith("b" to "2", "a" to "1")
        compose.onNodeWithContentDescription(text(R.string.received_delete, "a")).performClick()
        waitUntilGone("1")
        assertThat(stored()).containsExactly("b", "2")
        // There is nothing to choose from any more.
        compose.onNodeWithText(text(R.string.received_delete_all)).assertDoesNotExist()
        waitForText(count(R.plurals.received_deleted, 1))
        compose.onNodeWithText(text(R.string.action_undo)).performClick()
        waitForText("1")
        assertThat(stored()).containsExactly("a", "1", "b", "2")

        scrollTo(text(R.string.received_delete_all)).performClick()
        waitForText(text(R.string.received_none))
        assertThat(stored()).isEmpty()
        waitForText(count(R.plurals.received_deleted, 2))
        compose.onNodeWithText(text(R.string.action_undo)).performClick()
        waitForText("2")
        assertThat(stored()).containsExactly("a", "1", "b", "2")
    }

    @Test
    fun `a value shows as soon as it comes`() {
        openWith()
        waitForText(text(R.string.received_none))
        runWithClockRunning { received.receive(mapOf("test" to "42")) }
        waitForText("42")
        compose.onNodeWithText(text(R.string.received_none)).assertDoesNotExist()
        runWithClockRunning { received.receive(mapOf("test" to "43")) }
        waitForText("43")
    }

    @Test
    fun `the screen says what did not fit`() {
        val many = (1..ReceivedValues.MAX_COUNT).map { "$it" to if (it == 1) "x".repeat(20_000) else "1" }
        openWith(*many.toTypedArray())
        scrollTo("Shortened to 10,000 characters").assertExists()
        scrollTo(text(R.string.received_full, 100)).assertExists()
    }

    @Test
    fun `what to enter in the other app can be copied`() {
        openWith("test" to "1")
        val clipboard = application.getSystemService(ClipboardManager::class.java)

        fun copied() = clipboard.primaryClip?.getItemAt(0)?.text?.toString()
        scrollTo("test:%test").performClick()
        compose.waitUntil(5_000) { copied() == "test:%test" }
        scrollTo(text(R.string.settings_ha_title)).performClick()
        compose.waitUntil(5_000) { copied() == homeAssistantExample(application.packageName) }
        assertThat(copied()).isEqualTo(
            """
            action: notify.mobile_app_your_phone
            data:
              message: command_broadcast_intent
              data:
                intent_package_name: ${application.packageName}
                intent_action: io.github.hazymorning.ginko.SET_VALUES
                intent_extras: "test:{{ states('sensor.your_sensor') | urlencode }}:String.urlencoded"
            """.trimIndent(),
        )
    }
}
