package io.github.hazymorning.ginko.update

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import android.util.SizeF
import android.view.View
import androidx.core.graphics.createBitmap
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.hazymorning.ginko.R
import io.github.hazymorning.ginko.graph
import io.github.hazymorning.ginko.render.WidgetSize
import io.github.hazymorning.ginko.runWithClockRunning
import io.github.hazymorning.ginko.template.TemplatePermissions
import io.github.hazymorning.ginko.widget.WidgetFrame
import io.github.hazymorning.ginko.widget.WidgetProvider
import java.io.File
import kotlinx.coroutines.launch
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

@RunWith(AndroidJUnit4::class)
class WidgetUpdaterTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val graph = context.graph
    private val manager = AppWidgetManager.getInstance(context)
    private val widgetId = 7

    private fun placeWidgetWithPicture(source: String = "<p>x</p>", permissions: Set<String> = emptySet()) {
        shadowOf(manager).bindAppWidgetId(widgetId, ComponentName(context, WidgetProvider::class.java))
        val options = Bundle()
        options.putParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, arrayListOf(SizeF(200f, 100f)))
        manager.updateAppWidgetOptions(widgetId, options)
        val picture = WidgetFrame(WidgetSize(200f, 100f), createBitmap(200, 100), dark = null, elements = emptyList())
        runWithClockRunning {
            val template = graph.templates.create("Clock", source).id
            graph.templates.grant(template, permissions)
            graph.widgets.bind(widgetId, template, periodic = false)
            graph.widgets.rendered(widgetId, listOf(picture), "shown", periodic = false)
        }
    }

    private fun failToUpdateForLackOfAWebView() = runWithClockRunning {
        graph.updater.update(listOf(widgetId), force = true)
    }

    private fun storedHash(): String? = runWithClockRunning { graph.widgets.record(widgetId)?.renderedHash }

    @Test
    fun `an error shows on a full disk, too, and the widget is stored as outdated once there is room`() {
        placeWidgetWithPicture()
        val blockedTemporaryFile = File(context.filesDir, "datastore/widgets.json.tmp")
        File(blockedTemporaryFile, "full").mkdirs()

        failToUpdateForLackOfAWebView()
        val errorMark = shadowOf(manager).getViewFor(widgetId).findViewById<View>(R.id.widget_error)
        assertThat(errorMark.visibility).isEqualTo(View.VISIBLE)
        assertThat(storedHash()).isEqualTo("shown")

        blockedTemporaryFile.deleteRecursively()
        failToUpdateForLackOfAWebView()
        assertThat(storedHash()).isNull()
    }

    @Test
    fun `a widget has just failed for a minute`() {
        placeWidgetWithPicture()
        assertThat(graph.updater.hasJustFailed(widgetId)).isFalse()
        val update = graph.scope.launch { graph.updater.update(listOf(widgetId), force = true) }
        // Meanwhile, the clock stands still.
        while (!update.isCompleted) shadowOf(Looper.getMainLooper()).idle()
        assertThat(graph.updater.hasJustFailed(widgetId)).isTrue()
        SystemClock.sleep(60_000)
        assertThat(graph.updater.hasJustFailed(widgetId)).isFalse()
    }

    @Test
    fun `without Home Assistant, no picture of the home stays`() {
        placeWidgetWithPicture("<p>{{ states('sensor.door') }}</p>", setOf(TemplatePermissions.HOME_ASSISTANT))
        assertThat(runWithClockRunning { graph.widgets.lastFrames(widgetId) }).isNotNull()
        runWithClockRunning { graph.updater.update(listOf(widgetId), force = true) }
        assertThat(runWithClockRunning { graph.widgets.lastFrames(widgetId) }).isNull()
    }
}
