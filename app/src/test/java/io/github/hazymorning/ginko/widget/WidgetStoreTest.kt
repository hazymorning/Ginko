package io.github.hazymorning.ginko.widget

import android.app.Application
import androidx.core.graphics.createBitmap
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.hazymorning.ginko.graph
import io.github.hazymorning.ginko.render.WidgetSize
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.LooperMode

@RunWith(AndroidJUnit4::class)
@LooperMode(LooperMode.Mode.INSTRUMENTATION_TEST)
class WidgetStoreTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val widgets = context.graph.widgets

    @Test
    fun `a restore keeps every template when new ids repeat old ones`() = runBlocking {
        widgets.bind(7, "clock", periodic = true)
        widgets.bind(8, "weather", periodic = false)
        widgets.restore(intArrayOf(7, 8), intArrayOf(8, 9))
        assertThat(widgets.records())
            .isEqualTo(mapOf(8 to WidgetRecord("clock", periodic = true), 9 to WidgetRecord("weather")))
    }

    @Test
    fun `a removed widget leaves no picture, not even one that was still being rendered or saved`() = runBlocking {
        val pictures = File(context.noBackupFilesDir, "snapshots")
        val picture = WidgetFrame(WidgetSize(20f, 10f), createBitmap(20, 10), dark = null, elements = emptyList())
        widgets.bind(7, "clock", periodic = false)
        widgets.rendered(7, listOf(picture), "hash", periodic = false)
        assertThat(widgets.lastFrames(7)).hasSize(1)

        File(pictures, "7.staging").mkdirs()
        widgets.remove(listOf(7))
        widgets.rendered(7, listOf(picture), "hash", periodic = false)
        assertThat(pictures.list()).isEmpty()
    }
}
