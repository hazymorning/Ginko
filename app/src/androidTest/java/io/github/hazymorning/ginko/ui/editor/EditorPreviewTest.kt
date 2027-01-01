package io.github.hazymorning.ginko.ui.editor

import android.app.Application
import android.appwidget.AppWidgetManager
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.hazymorning.ginko.R
import io.github.hazymorning.ginko.graph
import io.github.hazymorning.ginko.template.TemplatePermissions
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EditorPreviewTest {
    private val application = ApplicationProvider.getApplicationContext<Application>()
    private val graph = application.graph

    @Test
    fun thePreviewFollowsWhatOtherAppsSend() = runBlocking {
        val template = graph.templates.create("Values", """<p data-widget-value="values.test">-</p>""").id
        graph.templates.grant(template, setOf(TemplatePermissions.VALUES))
        val editor =
            withContext(Dispatchers.Main) {
                EditorViewModel(application, SavedStateHandle(), template, null, AppWidgetManager.INVALID_APPWIDGET_ID)
                    .apply { shown.value = true }
            }
        try {
            editor.waitForNotices(application.getString(R.string.warning_values_off))
            graph.receivedValues.turnOn()
            editor.waitForNotices(application.getString(R.string.warning_value_not_sent, "test"))
            graph.receivedValues.receive(mapOf("test" to "1"))
            editor.waitForNotices()
        } finally {
            editor.viewModelScope.cancel()
            graph.receivedValues.turnOff()
            graph.templates.delete(template)
        }
    }

    private suspend fun EditorViewModel.waitForNotices(vararg expected: String) = withTimeout(60.seconds) {
        while (preview !is PreviewState.Rendered || notices.map { it.text } != expected.toList()) delay(50)
    }
}
