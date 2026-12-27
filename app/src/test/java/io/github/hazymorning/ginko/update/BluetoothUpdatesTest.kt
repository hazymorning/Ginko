package io.github.hazymorning.ginko.update

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.google.common.truth.Truth.assertThat
import io.github.hazymorning.ginko.graph
import io.github.hazymorning.ginko.runWithClockRunning
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BluetoothUpdatesTest {
    private val application = ApplicationProvider.getApplicationContext<Application>()
    private val graph = application.graph

    private fun place(widgetId: Int, source: String) = runWithClockRunning {
        graph.widgets.bind(widgetId, graph.templates.create("Widget $widgetId", source).id, periodic = true)
    }

    private fun updates(): List<WorkInfo> =
        WorkManager.getInstance(application).getWorkInfosByTag(RenderWorker::class.java.name).get()

    @Test
    fun `a device updates the widgets that show devices, once more when its battery level is known`() {
        place(1, "<script>show(widget.bluetooth)</script>")
        val before = updates().size
        runWithClockRunning { graph.bluetoothChanged(connected = false) }
        assertThat(updates()).hasSize(before + 1)
        runWithClockRunning { graph.bluetoothChanged(connected = true) }
        assertThat(updates()).hasSize(before + 3)
        assertThat(updates().filter { it.initialDelayMillis > 0 }).hasSize(1)
    }

    @Test
    fun `other widgets stay as they are`() {
        place(1, "<script>show(widget.events)</script>")
        val before = updates().size
        runWithClockRunning { graph.bluetoothChanged(connected = true) }
        assertThat(updates()).hasSize(before)
    }
}
