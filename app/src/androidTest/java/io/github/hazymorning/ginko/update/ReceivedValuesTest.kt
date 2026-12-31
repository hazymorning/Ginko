package io.github.hazymorning.ginko.update

import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.graphics.Color
import android.os.ParcelFileDescriptor
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import io.github.hazymorning.ginko.graph
import io.github.hazymorning.ginko.ha.HaDocument
import io.github.hazymorning.ginko.render.RenderRequest
import io.github.hazymorning.ginko.render.WidgetSize
import io.github.hazymorning.ginko.sources.WidgetData
import io.github.hazymorning.ginko.template.TemplatePermissions
import io.github.hazymorning.ginko.template.ValueName
import io.github.hazymorning.ginko.widget.WidgetProvider
import java.io.IOException
import kotlin.math.abs
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith

/** Values on their way from another app, here Android's shell, into a widget. */
@RunWith(AndroidJUnit4::class)
class ReceivedValuesTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val graph = context.graph
    private val host = AppWidgetHost(context, HOST_ID)

    @After
    fun cleanUp(): Unit = runBlocking {
        host.deleteHost()
        graph.receivedValues.turnOff()
    }

    @Test
    fun whatAnotherAppSendsArrives(): Unit = runBlocking {
        send("--es early 1")
        graph.receivedValues.turnOn()
        send("--es Living-Room 21.5°C --ei count 3 --ez open true --ef rain 0.1 --esn nothing")
        val received = withTimeout(TIMEOUT) { graph.receivedValues.values.first { it.all.isNotEmpty() } }
        assertThat(received.all.mapValues { it.value.text })
            .containsExactly("living_room", "21.5°C", "count", "3", "open", "true", "rain", "0.1")
    }

    @Test
    fun aValueChangesTheWidgetThatShowsIt(): Unit = runBlocking {
        val source =
            "<style>html, body { margin: 0; height: 100%; }</style>" +
                "<script>document.documentElement.style.background = widget.values.color ?? 'red';</script>"
        val template = graph.templates.create("Values", source).id
        val widgetId = placeWidget()
        // While it is off, updates wait for each other.
        shell("input keyevent KEYCODE_WAKEUP")
        try {
            graph.widgets.bind(widgetId, template, periodic = false)
            // Allowing it turns the values on, too.
            graph.grant(template, setOf(TemplatePermissions.VALUES))
            waitForColor(widgetId, Color.RED)
            send("--es color lime")
            waitForColor(widgetId, Color.GREEN)
            send("--es color blue")
            waitForColor(widgetId, Color.BLUE)
            withContext(Dispatchers.Main) { graph.valuesChanged(graph.receivedValues.turnOff()) }
            waitForColor(widgetId, Color.RED)
        } finally {
            graph.widgets.remove(listOf(widgetId))
            graph.templates.delete(template)
        }
    }

    @Test
    fun aScriptFindsAValueHoweverItsNameIsWritten(): Unit = runBlocking {
        val names =
            listOf(
                "test", "Living Room", "%Battery", " a.b__c- ", "Außentemperatur 2", "Cafe\u0301", "İstanbul", "ΟΔΟΣ.Α",
                "気温", "तापमान", "½ m²", "🏠 Home", "O'Neill & \"Co\" </script>", "x".repeat(ValueName.MAX_LENGTH),
            )
        val values = buildJsonObject { names.forEach { put(checkNotNull(ValueName.of(it)), it) } }
        val script =
            """
            const missing = ${JsonArray(names.map(::JsonPrimitive)).toString().replace("</", "<\\/")}
              .filter((name) => widget.values[name] !== name);
            const { test, unknown } = widget.values;
            console.log(JSON.stringify([missing, test, unknown === undefined, Object.keys(widget.values).length]));
            """.trimIndent()
        val request =
            RenderRequest(
                HaDocument("<script>$script</script>"),
                WidgetSize(widthDp = 100f, heightDp = 100f),
                dark = false,
                async = false,
                data = WidgetData(values = values),
            )
        val result = graph.renderer.render(request)
        assertWithMessage(result.toString()).that(result.messages.map { it.text })
            .containsExactly("""[[],"test",true,${names.size}]""")
    }

    /** Android splits the command at spaces, without regard to quotes. */
    private fun send(extras: String) {
        shell("am broadcast -a ${ValuesReceiver.ACTION} -p ${context.packageName} $extras")
    }

    private fun shell(command: String): String {
        val output = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
        return ParcelFileDescriptor.AutoCloseInputStream(output).use { it.readBytes().decodeToString() }
    }

    private fun placeWidget(): Int {
        shell("appwidget grantbind --package ${context.packageName}")
        val widgetId = host.allocateAppWidgetId()
        val provider = ComponentName(context, WidgetProvider::class.java)
        assertThat(AppWidgetManager.getInstance(context).bindAppWidgetIdIfAllowed(widgetId, provider)).isTrue()
        return widgetId
    }

    private suspend fun waitForColor(widgetId: Int, expected: Int) = withTimeout(TIMEOUT) {
        while (!isNear(colorOf(widgetId), expected)) delay(50)
    }

    private suspend fun colorOf(widgetId: Int): Int {
        val frames =
            try {
                graph.widgets.lastFrames(widgetId)
            } catch (_: IOException) {
                // The app is just replacing them.
                null
            }
        val frame = frames?.firstOrNull() ?: return Color.TRANSPARENT
        val picture = checkNotNull(frame.light ?: frame.dark)
        return picture.getPixel(picture.width / 2, picture.height / 2)
    }

    private fun isNear(actual: Int, expected: Int) = Color.alpha(actual) == 255 &&
        listOf(Color::red, Color::green, Color::blue).all { abs(it(actual) - it(expected)) <= COLOR_TOLERANCE }

    private companion object {
        const val HOST_ID = 1
        const val COLOR_TOLERANCE = 8
        val TIMEOUT = 60.seconds
    }
}
