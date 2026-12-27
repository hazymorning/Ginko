package io.github.hazymorning.ginko.render

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import io.github.hazymorning.ginko.graph
import io.github.hazymorning.ginko.ha.HaDocument
import java.util.Locale
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CutOffTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val graph = context.graph

    @Test
    fun findsTextCutAtEachEdge(): Unit = runBlocking {
        assertThat(cut("<p style='position: absolute; margin: 0; left: -30px; top: 20px'>Left edge</p>"))
            .containsExactly(Side.LEFT)
        assertThat(cut("<p style='position: absolute; margin: 0; left: 20px; top: -10px; font-size: 20px'>Top</p>"))
            .containsExactly(Side.TOP)
        assertThat(cut("<p style='margin: 20px; white-space: nowrap'>A line much too long for this widget</p>"))
            .containsExactly(Side.RIGHT)
        assertThat(cut("<p style='margin: 0'>${"Many lines of text. ".repeat(20)}</p>")).containsExactly(Side.BOTTOM)
    }

    @Test
    fun aTemplatesOwnPolicyDoesNotStopTheCheck(): Unit = runBlocking {
        val policy = "default-src 'none'; style-src 'unsafe-inline'"
        val head = "<meta http-equiv=\"Content-Security-Policy\" content=\"$policy\">"
        assertThat(cut("<p style='white-space: nowrap'>A line much too long for this widget</p>", head))
            .containsExactly(Side.RIGHT)
    }

    @Test
    fun textShortenedOnPurposeIsNotCut() = runBlocking {
        val rows = (1..20).joinToString("") { "<li>Row $it</li>" }
        listOf(
            // An ellipsis, a fade, a line clamp, and a list that hides the rows it has no room for.
            "<p style='margin: 20px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis'>" +
                "A line much too long for this widget</p>",
            "<p style='margin: 20px; white-space: nowrap; overflow: hidden; " +
                "-webkit-mask-image: linear-gradient(to right, black 80%, rgb(0 0 0 / 0.1))'>" +
                "A line much too long for this widget</p>",
            "<p style='margin: 20px; display: -webkit-box; -webkit-box-orient: vertical; -webkit-line-clamp: 2; " +
                "overflow: hidden'>${"Many lines of text. ".repeat(20)}</p>",
            "<ul style='margin: 0; padding: 0; list-style: none; line-height: 20px; height: 60px; overflow: hidden'>" +
                "$rows</ul>",
            // A label only for screen readers, and text kept out of view.
            "<span style='position: absolute; width: 1px; height: 1px; overflow: hidden; clip: rect(0 0 0 0)'>" +
                "Label</span>",
            "<p style='position: absolute; left: -9999px'>Out of view</p>",
            // Tightly set digits, whose glyph boxes reach past the widget's edge while their ink does not.
            "<p style='margin: 4px; font-size: 48px; line-height: 0.7'>12:45</p>",
        ).forEach { assertWithMessage(it).that(cut(it)).isEmpty() }
    }

    @Test
    fun builtInTemplatesShowTheirTextWhole() = runBlocking {
        for (screen in SCREENS) {
            for (locale in LOCALES) {
                val renderer = BuiltInRenderer(context, locale, LauncherGrid(screenWidthDp = screen))
                for (asset in BuiltInRenderer.ASSETS) {
                    val source = renderer.source(asset)
                    for (cells in BuiltInRenderer.CELLS) {
                        for (withData in listOf(true, false)) {
                            assertWithMessage(
                                "$asset in $cells cells on a $screen dp screen in $locale, sample data $withData",
                            )
                                .that(renderer.render(source, cells, withData).cut)
                                .isEmpty()
                        }
                    }
                }
            }
        }
    }

    private suspend fun cut(body: String, head: String = ""): Set<Side> {
        val html =
            "<!DOCTYPE html><html><head>$head</head><body style='margin: 0; font: 16px sans-serif'>$body</body></html>"
        val request = RenderRequest(HaDocument(html), SIZE, dark = false, async = false, inspect = true)
        return success(graph.renderer.render(request)).cut
    }

    private fun success(result: RenderResult): RenderResult.Success {
        assertWithMessage(result.toString()).that(result).isInstanceOf(RenderResult.Success::class.java)
        return result as RenderResult.Success
    }

    private companion object {
        val SIZE = WidgetSize(160f, 100f)

        /** A small phone and a common one. */
        val SCREENS = listOf(360f, 412f)

        /** English, and German with its longer words. */
        val LOCALES = listOf(Locale.US, Locale.GERMANY)
    }
}
