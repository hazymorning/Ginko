package io.github.hazymorning.ginko.ui.common

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.android.controller.ActivityController

/** The app's loaders, on Robolectric's Android. */
@RunWith(AndroidJUnit4::class)
class LoaderTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val loading = hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate)
    private var activity: ActivityController<ComponentActivity>? = null

    private fun show(content: @Composable () -> Unit) {
        // The loaders animate forever; the test moves the clock itself, or it would never be idle.
        compose.mainClock.autoAdvance = false
        activity =
            Robolectric.buildActivity(ComponentActivity::class.java).setup().also { it.get().setContent { content() } }
        compose.mainClock.advanceTimeByFrame()
    }

    @After
    fun close() {
        activity?.pause()?.stop()?.destroy()
    }

    @Test
    fun `a short load shows no loader, a longer one does`() {
        show { DelayedLoader() }
        compose.onNode(loading).assertDoesNotExist()
        compose.mainClock.advanceTimeBy(250)
        compose.onNode(loading).assertExists()
    }

    @Test
    fun `the ring and the line tell accessibility services that something loads`() {
        show {
            Column {
                Loader()
                LoaderLine(Modifier.width(120.dp))
            }
        }
        compose.onAllNodes(loading).assertCountEquals(2)
    }
}
