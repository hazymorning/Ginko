package io.github.hazymorning.ginko.render

import android.content.Context
import android.content.res.Configuration
import com.google.common.truth.Truth.assertWithMessage
import io.github.hazymorning.ginko.graph
import io.github.hazymorning.ginko.ha.HaRender
import io.github.hazymorning.ginko.sources.Battery
import io.github.hazymorning.ginko.sources.SampleData
import io.github.hazymorning.ginko.sources.WidgetData
import io.github.hazymorning.ginko.template.BuiltInTemplate
import io.github.hazymorning.ginko.template.SourceElements
import io.github.hazymorning.ginko.template.TemplateFeatures
import io.github.hazymorning.ginko.template.TemplatePermissions
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Draws the templates that come with the app, on a device that is the same on every run. */
class BuiltInRenderer(private val context: Context, locale: Locale, private val grid: LauncherGrid) {
    private val graph = context.graph
    private val samples =
        SampleData(
            context.createConfigurationContext(
                Configuration(context.resources.configuration).apply { setLocale(locale) },
            ),
        )
    private val device =
        DeviceData(
            now = NOW.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME),
            locale = locale.toLanguageTag(),
            hourCycle = if (locale.country == "US") "h12" else "h23",
            battery = Battery(level = 80),
            nextAlarm = ALARM.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME),
            grid = grid,
        )
    private val renderer = WidgetRenderer(context, graph.appIcons, graph.homeAssistant.images) { device }

    fun source(asset: String): String = context.assets.open(asset).bufferedReader().use { it.readText() }

    /**
     * Every template in every size, with sample data and without. One size after the other, as those share a display:
     * hundreds of new displays in a row crash Android 17.
     */
    suspend fun forEachCase(check: suspend (asset: String, cells: Pair<Int, Int>, withData: Boolean) -> Unit) {
        renderer.setScreensVisible(true)
        try {
            for (cells in CELLS) {
                for (asset in ASSETS) {
                    for (withData in listOf(true, false)) check(asset, cells, withData)
                }
            }
        } finally {
            renderer.setScreensVisible(false)
        }
    }

    /** With sample data, as in the list of templates; without, as a new widget before its data arrives. */
    suspend fun render(source: String, cells: Pair<Int, Int>, withData: Boolean): RenderResult.Success {
        val features = TemplateFeatures.of(source)
        val permissions = TemplatePermissions.forRender(TemplatePermissions.requestedBy(source))
        val data =
            if (withData) {
                samples.fillIn(features, WidgetData.NONE, NOW).data.copy(texts = samples.texts(NOW))
            } else {
                WidgetData.NONE
            }
        val html = SourceElements.annotate(source).html
        val rendered = graph.homeAssistant.document(html, features, permissions.homeAssistant)
        check(rendered is HaRender.Ready) { rendered.toString() }
        val notSetUp = features.homeAssistant && !rendered.document.homeAssistant && rendered.document.problem == null
        val document = (if (withData && notSetUp) samples.smartHome(html, NOW) else null) ?: rendered.document
        val (columns, rows) = cells
        val request =
            RenderRequest(
                document,
                grid.size(columns, rows),
                dark = false,
                async = features.async,
                permissions = permissions,
                data = data,
                inspect = true,
            )
        val result = renderer.render(request)
        assertWithMessage(result.toString()).that(result).isInstanceOf(RenderResult.Success::class.java)
        assertWithMessage("script errors").that(result.messages.filter { "Uncaught" in it.text }).isEmpty()
        return result as RenderResult.Success
    }

    private companion object {
        val ASSETS = BuiltInTemplate.entries.map { it.assetPath } + "templates/skeleton.html"
        val CELLS = listOf(1 to 1, 1 to 2, 2 to 1, 2 to 2, 2 to 4, 3 to 2, 4 to 1, 4 to 2, 4 to 4)

        val NOW: ZonedDateTime = ZonedDateTime.of(2026, 12, 21, 9, 41, 0, 0, ZoneId.systemDefault())
        val ALARM: ZonedDateTime = NOW.plusDays(1).withHour(6).withMinute(30)
    }
}
