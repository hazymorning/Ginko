package io.github.hazymorning.ginko.ui.settings

import android.app.Application
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.hazymorning.ginko.graph
import io.github.hazymorning.ginko.runWithClockRunning
import io.github.hazymorning.ginko.ui.ComposeHost
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SettingsScreenTest {
    @get:Rule(order = 0)
    val compose = createEmptyComposeRule()

    @get:Rule(order = 1)
    val host = ComposeHost()

    private val received = ApplicationProvider.getApplicationContext<Application>().graph.receivedValues

    private fun waitForText(text: String) = compose.waitUntil(5_000) {
        compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    }

    @Test
    fun `the settings say whether other apps have sent values, and lead to them`() {
        var opened = 0
        host.show { SettingsScreen(onBack = {}, onSignIn = {}, onOpenValues = { opened++ }, onOpenPrivacy = {}) }
        waitForText("Off")
        runWithClockRunning { received.turnOn() }
        waitForText("On, nothing received yet")
        runWithClockRunning { received.receive(mapOf("a" to "1")) }
        waitForText("On, 1 value received")
        runWithClockRunning { received.receive(mapOf("b" to "2")) }
        waitForText("On, 2 values received")
        compose.onNodeWithText("Values from other apps").performScrollTo().performClick()
        assertThat(opened).isEqualTo(1)
    }
}
