package io.github.hazymorning.ginko.render

import io.github.hazymorning.ginko.template.WidgetValue
import kotlin.math.roundToInt
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/** A template with the app's head in front, whose script runs before any of the template's. */
object PageDocument {
    private val leadingDoctype =
        Regex("""\A(?:\s+|<!--[\s\S]*?-->)*+<!doctype\s[^>]*>""", RegexOption.IGNORE_CASE)

    fun compose(request: RenderRequest, device: DeviceData, cssVariables: Map<String, String>, token: Long): String {
        val template = request.document.html.removePrefix(BYTE_ORDER_MARK)
        val html = WidgetValue.fillIn(template, request.data.texts, request.data.values)
        val source = PageGuard.markup(html)
        val doctype = leadingDoctype.find(source)?.value.orEmpty()
        return doctype.ifEmpty { "<!DOCTYPE html>" } + head(request, device, cssVariables, token) +
            source.removePrefix(doctype)
    }

    /** On one line, so that messages about a script name the line it has in the template. */
    private fun head(
        request: RenderRequest,
        device: DeviceData,
        cssVariables: Map<String, String>,
        token: Long,
    ): String {
        val policy = PageRequests.contentSecurityPolicy(request.permissions)
        val variables = cssVariables.entries.joinToString(";") { (name, value) -> "$name:$value" }
        val page =
            buildJsonObject {
                put("token", token)
                put("isAsync", request.async)
                put("inspect", request.inspect)
                putJsonObject("widget") { widget(request, device) }
            }.toString().replace("&", "\\u0026").replace("'", "\\u0027")
        return "<meta charset=\"utf-8\"><meta http-equiv=\"Content-Security-Policy\" content=\"$policy\">" +
            "<style>$FONT_FACE:root{$variables}</style><script src=\"/assets/page-bridge.js\" data-ginko-page='$page'></script>"
    }

    private fun JsonObjectBuilder.widget(request: RenderRequest, device: DeviceData) {
        put("now", device.now)
        put("locale", device.locale)
        put("hourCycle", device.hourCycle)
        put("battery", device.battery.json())
        put("nextAlarm", device.nextAlarm)
        put("dark", request.dark)
        put("width", request.size.widthDp)
        put("height", request.size.heightDp)
        putJsonObject("grid") {
            val cells = device.grid.cells(request.size)
            put("columns", cells.columns)
            put("rows", cells.rows)
            put("cellWidth", tenths(cells.cellWidth))
            put("cellHeight", tenths(cells.cellHeight))
            put("gapX", tenths(cells.gapX))
            put("gapY", tenths(cells.gapY))
        }
        put("location", request.data.location)
        put("weather", request.data.weather)
        put("events", request.data.events)
        put("bluetooth", request.data.bluetooth)
        put("storage", request.data.storage)
        put("network", request.data.network)
        put("sound", request.data.sound)
        put("values", request.data.values)
        put("homeAssistant", request.document.homeAssistant)
    }

    private fun tenths(dp: Float): Double = (dp * 10).roundToInt() / 10.0

    private const val BYTE_ORDER_MARK = "\uFEFF"

    private const val FONT_FACE =
        "@font-face{font-family:\"Google Sans Flex\";" +
            "src:url(\"/assets/fonts/google-sans-flex.woff2\") format(\"woff2\");" +
            "font-weight:1 1000;font-stretch:25% 151%;font-style:normal;font-display:block}"
}
