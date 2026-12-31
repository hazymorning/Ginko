package io.github.hazymorning.ginko.template

import io.github.hazymorning.ginko.data.text
import kotlinx.serialization.json.JsonObject

/**
 * What an element with `data-widget-value` can show, without any JavaScript, and the [data] it takes. It can also show
 * a value that another app has sent, see [ValueName].
 */
enum class WidgetValue(val key: String, val data: DataKind? = null) {
    TIME("time"),
    DATE("date"),
    BATTERY("battery"),
    BATTERY_CHARGING("battery.charging"),
    ALARM("alarm"),
    WEATHER("weather", DataKind.LOCATION),
    WEATHER_TEMPERATURE("weather.temperature", DataKind.LOCATION),
    WEATHER_CONDITION("weather.condition", DataKind.LOCATION),
    EVENT("event", DataKind.CALENDAR),
    EVENT_TITLE("event.title", DataKind.CALENDAR),
    EVENT_TIME("event.time", DataKind.CALENDAR),
    BLUETOOTH("bluetooth", DataKind.BLUETOOTH),
    BLUETOOTH_NAME("bluetooth.name", DataKind.BLUETOOTH),
    BLUETOOTH_BATTERY("bluetooth.battery", DataKind.BLUETOOTH),
    STORAGE("storage", DataKind.STORAGE),
    NETWORK("network", DataKind.NETWORK),
    SOUND("sound", DataKind.SOUND),
    ;

    companion object {
        const val ATTRIBUTE = "data-widget-value"

        fun of(key: String): WidgetValue? = key.trim().let { name -> entries.firstOrNull { it.key == name } }

        /**
         * The page with [texts] in its elements, and with what other apps have sent from [received]. An element whose
         * text is not known keeps what it has in it.
         */
        fun fillIn(
            html: String,
            texts: Map<WidgetValue, String>,
            received: JsonObject = JsonObject(emptyMap()),
        ): String {
            if (texts.isEmpty() && received.isEmpty()) return html
            val result = StringBuilder()
            val contentEnds by lazy { SourceElements.contentEnds(html) }
            var copied = 0
            for (tag in SourceElements.tags(html)) {
                if (tag.start < copied || ATTRIBUTE !in tag.text) continue
                val key = SourceElements.attributesOf(tag.text)[ATTRIBUTE] ?: continue
                val text = of(key)?.let(texts::get) ?: ValueName.inKey(key)?.let(received::text) ?: continue
                val end = contentEnds[tag.start] ?: continue
                // As many lines as before, so that messages name the line they have in the template.
                val lines = html.substring(tag.end, end).count { it == '\n' }
                val content = SourceElements.escape(text).replace("\n", "&#10;")
                result.append(html, copied, tag.end).append(content).append("\n".repeat(lines))
                copied = end
            }
            return result.append(html, copied, html.length).toString()
        }
    }
}
