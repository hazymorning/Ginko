package io.github.hazymorning.ginko.ui.editor

import android.app.Application
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.hazymorning.ginko.R
import io.github.hazymorning.ginko.render.PxRect
import io.github.hazymorning.ginko.ui.ComposeHost
import io.github.hazymorning.ginko.widget.ActionParser
import io.github.hazymorning.ginko.widget.Hotspot
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TapActionSheetTest {
    @get:Rule(order = 0)
    val compose = createEmptyComposeRule()

    @get:Rule(order = 1)
    val host = ComposeHost()

    private val application: Application = ApplicationProvider.getApplicationContext()
    private val bounds = PxRect(0, 0, 40, 20)
    private val clock =
        PreviewTarget(bounds, 1, Hotspot(bounds, ActionParser.parse(mapOf("action" to "refresh")), "Clock"), null)
    private val plain = PreviewTarget(bounds, 2, hotspot = null, larger = PreviewTarget(bounds, 1, null, null))
    private val choices = mutableListOf<ActionChoice?>()
    private val larger = mutableListOf<PreviewTarget>()

    private fun show(target: PreviewTarget, editable: Boolean = true, effect: String? = null) = host.show {
        TapActionSheet(
            target,
            editable,
            effect,
            shownEntity = null,
            entities = null,
            onChoose = choices::add,
            onLarger = larger::add,
            onDismiss = {},
            picture = {},
        )
    }

    private fun node(id: Int) = compose.onNodeWithText(application.getString(id))

    @Test
    fun `an area is named with what a tap on it does, which can be taken away`() {
        show(clock, effect = "Refreshes the widget")
        compose.onNodeWithText("Clock · Refreshes the widget").assertExists()
        node(R.string.tap_larger).assertDoesNotExist()
        node(R.string.tap_home_assistant).assertDoesNotExist()
        node(R.string.tap_none).performScrollTo().performClick()
        assertThat(choices).containsExactly(null)
    }

    @Test
    fun `a place that does nothing yet can be given an action, or a larger one be selected`() {
        show(plain)
        node(R.string.tap_does_nothing).assertExists()
        node(R.string.tap_none).assertDoesNotExist()
        node(R.string.tap_larger).performScrollTo().performClick()
        assertThat(larger).containsExactly(plain.larger)
        node(R.string.tap_refresh).performScrollTo().performClick()
        assertThat(choices.single()).isInstanceOf(ActionChoice.Refresh::class.java)
    }

    @Test
    fun `an area made by a script is explained instead`() {
        show(clock, editable = false, effect = "Refreshes the widget")
        node(R.string.tap_computed).assertExists()
        node(R.string.tap_app).assertDoesNotExist()
    }
}
