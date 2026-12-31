package io.github.hazymorning.ginko.sources

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.hazymorning.ginko.graph
import io.github.hazymorning.ginko.runWithClockRunning
import io.github.hazymorning.ginko.template.TemplateFeatures
import io.github.hazymorning.ginko.template.TemplatePermissions
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WidgetDataSourceTest {
    private val graph = ApplicationProvider.getApplicationContext<Application>().graph
    private val element = """<b data-widget-value="values.Test"></b>"""
    private val script = "<script>show(widget.values)</script>"

    @Before
    fun receiveValues() = runWithClockRunning {
        graph.receivedValues.turnOn()
        graph.receivedValues.receive(mapOf("test" to "1", "other" to "2"))
        Unit
    }

    private fun data(source: String, vararg permissions: String) = runWithClockRunning {
        graph.widgetData.forTemplate(
            TemplateFeatures.of(source),
            TemplatePermissions.forRender(permissions.toSet()),
        )
    }

    @Test
    fun `a template gets the values it names, and all of them if a script asks`() {
        assertThat(data(element, TemplatePermissions.VALUES).values.toString()).isEqualTo("""{"test":"1"}""")
        assertThat(data(script, TemplatePermissions.VALUES).values.toString())
            .isEqualTo("""{"test":"1","other":"2"}""")
        assertThat(data("<p>x</p>", TemplatePermissions.VALUES)).isEqualTo(WidgetData.NONE)
    }

    @Test
    fun `without the permission it gets none`() {
        assertThat(data(element).values).isEmpty()
        assertThat(data(script, TemplatePermissions.LOCATION, TemplatePermissions.CALENDAR).values).isEmpty()
    }

    @Test
    fun `only a value it names makes a widget with the template outdated`() {
        val before = data(element, TemplatePermissions.VALUES).version
        runWithClockRunning { graph.receivedValues.receive(mapOf("other" to "3")) }
        assertThat(data(element, TemplatePermissions.VALUES).version).isEqualTo(before)
        runWithClockRunning { graph.receivedValues.receive(mapOf("test" to "3")) }
        assertThat(data(element, TemplatePermissions.VALUES).version).isNotEqualTo(before)
    }
}
