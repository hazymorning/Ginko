package io.github.hazymorning.ginko.update

import android.app.Application
import android.os.PowerManager
import android.os.SystemClock
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.google.common.truth.Truth.assertThat
import io.github.hazymorning.ginko.graph
import io.github.hazymorning.ginko.runWithClockRunning
import io.github.hazymorning.ginko.template.TemplatePermissions
import java.time.Duration
import kotlinx.coroutines.delay
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

@RunWith(AndroidJUnit4::class)
class ValueUpdatesTest {
    private val application = ApplicationProvider.getApplicationContext<Application>()
    private val graph = application.graph
    private val element = """<b data-widget-value="values.Test"></b>"""

    private fun updates(): List<WorkInfo> =
        WorkManager.getInstance(application).getWorkInfosByTag(RenderWorker::class.java.name).get()

    private fun place(widgetId: Int, source: String, vararg permissions: String): String = runWithClockRunning {
        val template = graph.templates.create("Widget $widgetId", source).id
        graph.templates.grant(template, permissions.toSet())
        graph.widgets.bind(widgetId, template, periodic = false)
        template
    }

    private fun updatesFor(vararg names: String): Int {
        val before = updates().map { it.id }
        runWithClockRunning { graph.valuesChanged(names.toSet()) }
        return updates().count { it.id !in before }
    }

    private fun turnScreen(on: Boolean) =
        shadowOf(application.getSystemService(PowerManager::class.java)).turnScreenOn(on)

    @Test
    fun `a value updates the widgets that show it`() {
        place(1, element, TemplatePermissions.VALUES)
        assertThat(updatesFor("other")).isEqualTo(0)
        assertThat(updatesFor()).isEqualTo(0)
        assertThat(updatesFor("other", "test")).isEqualTo(1)
    }

    @Test
    fun `any value updates a widget whose script can read them all`() {
        place(1, "<script>show(widget.values)</script>", TemplatePermissions.VALUES)
        assertThat(updatesFor("other")).isEqualTo(1)
    }

    @Test
    fun `other widgets stay as they are`() {
        place(1, element)
        place(2, "<script>show(widget.sound)</script>", TemplatePermissions.VALUES)
        assertThat(updatesFor("test")).isEqualTo(0)
    }

    @Test
    fun `allowing a template to show values turns them on`() {
        val template = place(1, element)
        runWithClockRunning { graph.grant(template, setOf(TemplatePermissions.CALENDAR)) }
        assertThat(runWithClockRunning { graph.receivedValues.current() }.on).isFalse()
        runWithClockRunning { graph.grant(template, setOf(TemplatePermissions.VALUES)) }
        assertThat(runWithClockRunning { graph.receivedValues.current() }.on).isTrue()
    }

    private val failed = mutableSetOf<Int>()
    private val valueUpdates = ValueUpdates(application) { it in failed }

    /** After how many milliseconds the updates start that a new value brings. */
    private fun delaysFor(vararg widgetIds: Int): List<Long> {
        val before = updates().map { it.id }
        valueUpdates.enqueue(widgetIds)
        return updates().filterNot { it.id in before }.map { it.initialDelayMillis }
    }

    @Test
    fun `while the screen is on, widgets update at once, up to twice a second`() {
        turnScreen(on = true)
        assertThat(delaysFor(1)).containsExactly(0L)
        SystemClock.sleep(100)
        assertThat(delaysFor(1)).containsExactly(400L)
        SystemClock.sleep(100)
        // The update that is still ahead shows this one, too.
        assertThat(delaysFor(1)).isEmpty()
        assertThat(delaysFor(1, 2)).containsExactly(0L)
        SystemClock.sleep(1_000)
        assertThat(delaysFor(1, 2)).containsExactly(0L)
    }

    @Test
    fun `while the screen is off, values sent one after the other show together, then once a minute`() {
        turnScreen(on = false)
        assertThat(delaysFor(1)).containsExactly(0L)
        SystemClock.sleep(1_000)
        // The update waits two seconds for this one, too.
        assertThat(delaysFor(1)).isEmpty()
        SystemClock.sleep(9_000)
        assertThat(delaysFor(1)).containsExactly(50_000L)
        SystemClock.sleep(50_000)
        assertThat(delaysFor(1)).isEmpty()
        SystemClock.sleep(62_000)
        assertThat(delaysFor(1)).containsExactly(0L)
    }

    @Test
    fun `a page that has just failed waits a minute`() {
        turnScreen(on = true)
        delaysFor(1, 2)
        failed += 1
        SystemClock.sleep(1_000)
        assertThat(delaysFor(1, 2)).containsExactly(59_000L, 0L)
        SystemClock.sleep(1_000)
        assertThat(delaysFor(1)).isEmpty()
        failed -= 1
        assertThat(delaysFor(1)).containsExactly(0L)
    }

    private fun waitUntilFinished() = runWithClockRunning { while (updates().any { !it.state.isFinished }) delay(5) }

    @Test
    fun `an update waits for more as long as it is told to`() {
        val start = System.nanoTime()
        RenderWorker.enqueue(application, intArrayOf(), force = false, gather = Duration.ofMillis(300))
        waitUntilFinished()
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isAtLeast(Duration.ofMillis(300))
    }

    @Test
    fun `finished updates do not pile up`() {
        turnScreen(on = true)
        repeat(3) {
            valueUpdates.enqueue(intArrayOf(1))
            waitUntilFinished()
            SystemClock.sleep(1_000)
        }
        assertThat(updates()).hasSize(1)
    }

    @Test
    fun `once the screen is on, a new value does not wait for the minute`() {
        turnScreen(on = false)
        delaysFor(1)
        SystemClock.sleep(10_000)
        assertThat(delaysFor(1)).containsExactly(50_000L)
        turnScreen(on = true)
        assertThat(delaysFor(1)).containsExactly(0L)
    }
}
