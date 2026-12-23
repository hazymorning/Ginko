package io.github.hazymorning.ginko

import android.content.Context
import android.graphics.Color
import android.widget.FrameLayout
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.CoroutineWorker
import androidx.work.ListenableWorker
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import io.github.hazymorning.ginko.ha.HaDocument
import io.github.hazymorning.ginko.render.PageMessage
import io.github.hazymorning.ginko.render.PxRect
import io.github.hazymorning.ginko.render.RenderRequest
import io.github.hazymorning.ginko.render.RenderResult
import io.github.hazymorning.ginko.render.WidgetSize
import io.github.hazymorning.ginko.template.SourceElements
import io.github.hazymorning.ginko.widget.ActionIntents
import io.github.hazymorning.ginko.widget.DefaultApps
import io.github.hazymorning.ginko.widget.Hotspot
import io.github.hazymorning.ginko.widget.TapContext
import io.github.hazymorning.ginko.widget.WidgetFrame
import io.github.hazymorning.ginko.widget.WidgetViews
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RenderSmokeTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val density = context.resources.displayMetrics.density

    @Test
    fun rendersTemplateFromWorkerWithoutActivity() {
        val worker = TestListenableWorkerBuilder<SmokeRenderWorker>(context).build()
        val outcome = runBlocking { worker.doWork() }
        assertThat(outcome).isEqualTo(ListenableWorker.Result.success())
        val result = SmokeRenderWorker.result
        assertThat(result).isInstanceOf(RenderResult.Success::class.java)
        val success = result as RenderResult.Success
        val bitmap = success.bitmap
        val entry = context.graph.renderer.log.entries().last()
        assertWithMessage(entry.toString()).that(entry.direct).isFalse()

        assertThat(bitmap.width).isEqualTo(px(WIDTH_DP))
        assertThat(bitmap.height).isEqualTo(px(HEIGHT_DP))
        val greenOnceTheScriptSawTheWidgetsData = Color.rgb(0, 128, 0)
        assertColor(bitmap.getPixel(px(35f), px(35f)), greenOnceTheScriptSawTheWidgetsData)
        assertColor(bitmap.getPixel(px(90f), px(40f)), Color.rgb(0, 0, 255))
        assertColor(bitmap.getPixel(bitmap.width / 2, bitmap.height - 2), Color.WHITE)
        val roundedCorner = bitmap.getPixel(1, bitmap.height - 2)
        assertThat(Color.alpha(roundedCorner)).isEqualTo(0)

        val hotspots = Hotspot.from(success.elements)
        assertThat(hotspots).hasSize(2)
        assertBounds(hotspots.first().bounds, left = 10f, top = 20f, right = 60f, bottom = 50f)

        val intents = ActionIntents(context, DefaultApps(context))
        val taps = TapContext(templateId = "smoke", homeAssistantReady = false, permissions = emptySet())
        val appTap = intents.forHotspot(SMOKE_WIDGET_ID, 1, hotspots[1].action, taps)
        assertThat(appTap.isActivity).isTrue()

        val frame = WidgetFrame(WidgetSize(WIDTH_DP, HEIGHT_DP), bitmap, null, success.elements)
        val views =
            WidgetViews(context, intents).content(
                SMOKE_WIDGET_ID,
                listOf(frame),
                errorTap = null,
                taps = taps,
            )
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            views.apply(context, FrameLayout(context))
        }
    }

    @Test
    fun theEditorLearnsWhereEachElementOfTheSourceIs() = runBlocking {
        val box = "position: absolute; left: 10px; top: 20px; width: 50px; height: 30px"
        val annotated = SourceElements.annotate("<!DOCTYPE html><body><div style='$box'><b>Bold</b></div></body>")
        val request =
            RenderRequest(
                HaDocument(annotated.html),
                WidgetSize(WIDTH_DP, HEIGHT_DP),
                dark = false,
                async = false,
                inspect = true,
            )
        val result = context.graph.renderer.render(request)
        assertWithMessage(result.toString()).that(result).isInstanceOf(RenderResult.Success::class.java)

        val nodes = (result as RenderResult.Success).nodes.associateBy { annotated.tags[it.tagIndex].name }
        assertThat(nodes.keys).containsExactly("div", "b")
        val div = nodes.getValue("div")
        assertBounds(div.bounds, left = 10f, top = 20f, right = 60f, bottom = 50f)
        assertThat(div.inline).isFalse()
        assertThat(nodes.getValue("b").inline).isTrue()
        assertThat(nodes.getValue("b").parentTagIndex).isEqualTo(div.tagIndex)
    }

    @Test
    fun aScriptErrorNamesItsLineInTheTemplate() = runBlocking {
        val request =
            RenderRequest(
                HaDocument("<!DOCTYPE html>\n<body>\n<script>\nmissing();\n</script>\n</body>"),
                WidgetSize(WIDTH_DP, HEIGHT_DP),
                dark = false,
                async = false,
            )
        val error = context.graph.renderer.render(request).messages.single()
        assertThat(error.level).isEqualTo(PageMessage.Level.ERROR)
        assertThat(error.line).isEqualTo(4)
    }

    private fun px(dp: Float) = (dp * density).roundToInt()

    private fun assertBounds(actual: PxRect, left: Float, top: Float, right: Float, bottom: Float) {
        assertThat(abs(actual.left - px(left))).isAtMost(1)
        assertThat(abs(actual.top - px(top))).isAtMost(1)
        assertThat(abs(actual.right - px(right))).isAtMost(1)
        assertThat(abs(actual.bottom - px(bottom))).isAtMost(1)
    }

    private fun assertColor(actual: Int, expected: Int) {
        assertThat(Color.alpha(actual)).isEqualTo(255)
        assertThat(abs(Color.red(actual) - Color.red(expected))).isAtMost(COLOR_TOLERANCE)
        assertThat(abs(Color.green(actual) - Color.green(expected))).isAtMost(COLOR_TOLERANCE)
        assertThat(abs(Color.blue(actual) - Color.blue(expected))).isAtMost(COLOR_TOLERANCE)
    }

    class SmokeRenderWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
        override suspend fun doWork(): Result {
            result =
                applicationContext.graph.renderer.render(
                    RenderRequest(
                        HaDocument(template(applicationContext.packageName)),
                        WidgetSize(WIDTH_DP, HEIGHT_DP),
                        dark = false,
                        async = false,
                    ),
                )
            return Result.success()
        }

        companion object {
            @Volatile
            var result: RenderResult? = null
        }
    }

    private companion object {
        const val WIDTH_DP = 120f
        const val HEIGHT_DP = 80f
        const val SMOKE_WIDGET_ID = 4711
        const val COLOR_TOLERANCE = 8

        fun template(installedPackage: String) =
            """
            <!DOCTYPE html>
            <html><head><style>
              html, body { margin: 0; height: 100%; }
              body { background: white; border-radius: 16px; }
              div { position: absolute; }
              #box { left: 10px; top: 20px; width: 50px; height: 30px; background: rgb(255, 0, 0); }
              #app { left: 70px; top: 20px; width: 40px; height: 40px; background: rgb(0, 0, 255); }
            </style></head><body>
              <div id="box" data-action="refresh" aria-label="Box"></div>
              <div id="app" data-action="app:$installedPackage" aria-label="App"></div>
              <script>
                if (widget.width === 120 && Math.abs(innerWidth - widget.width) <= 1 && widget.battery.level >= 0) {
                  document.getElementById('box').style.background = 'rgb(0, 128, 0)';
                }
              </script>
            </body></html>
            """.trimIndent()
    }
}
