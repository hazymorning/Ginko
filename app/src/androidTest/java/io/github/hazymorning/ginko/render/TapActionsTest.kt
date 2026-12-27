package io.github.hazymorning.ginko.render

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertWithMessage
import io.github.hazymorning.ginko.template.SourceElements
import io.github.hazymorning.ginko.widget.Hotspot
import io.github.hazymorning.ginko.widget.ParsedAction
import io.github.hazymorning.ginko.widget.WidgetAction
import java.util.Locale
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith

/** In every built-in template, a tap does what was picked for it in the editor, whatever the script fills in. */
@RunWith(AndroidJUnit4::class)
class TapActionsTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val renderer = BuiltInRenderer(context, Locale.US, LauncherGrid(screenWidthDp = 412f))

    @Test
    fun everyAreaKeepsTheActionPickedForIt() = everyArea { source, where, areas ->
        val picked = source.withAction(areas, "data-action" to "app:$PICKED")
        assertWithMessage(where).that(picked.actions()).containsExactlyEntriesIn(
            areas.associateWith { ParsedAction.Valid(WidgetAction.OpenApp(PICKED)) },
        )
    }

    @Test
    fun noAreaGetsItsActionBack() = everyArea { source, where, areas ->
        assertWithMessage(where).that(source.withAction(areas).actions()).isEmpty()
    }

    private fun everyArea(check: suspend Case.(source: String, where: String, areas: Set<Int>) -> Unit) = runBlocking {
        for (asset in BuiltInRenderer.ASSETS) {
            val source = renderer.source(asset)
            for (cells in BuiltInRenderer.CELLS) {
                for (withData in listOf(true, false)) {
                    val case = Case(cells, withData)
                    val where = "$asset in $cells cells, sample data $withData"
                    case.check(source, where, case.run { source.actions() }.keys)
                }
            }
        }
    }

    private inner class Case(private val cells: Pair<Int, Int>, private val withData: Boolean) {
        /** What a tap does, by the tags in the source that the editor can change. */
        suspend fun String.actions(): Map<Int, ParsedAction> =
            Hotspot.from(renderer.render(this, cells, withData).elements)
                .mapNotNull { area -> area.tagIndex?.let { it to area.action } }
                .toMap()
    }

    private fun String.withAction(areas: Set<Int>, vararg action: Pair<String, String>): String {
        val tags = SourceElements.tags(this)
        return areas.sortedDescending().fold(this) { source, area ->
            val tag = tags[area]
            source.replaceRange(tag.start, tag.end, SourceElements.retag(tag, action.toList(), label = null))
        }
    }

    private companion object {
        const val PICKED = "com.example.picked"
    }
}
