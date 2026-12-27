package io.github.hazymorning.ginko.template

/** What an element with `data-widget-value` can show, without any JavaScript. */
enum class WidgetValue(val key: String) {
    TIME("time"),
    DATE("date"),
    BATTERY("battery"),
    ALARM("alarm"),
    WEATHER("weather"),
    WEATHER_TEMPERATURE("weather.temperature"),
    WEATHER_CONDITION("weather.condition"),
    EVENT("event"),
    EVENT_TITLE("event.title"),
    EVENT_TIME("event.time"),
    ;

    val usesLocation: Boolean get() = this == WEATHER || this == WEATHER_TEMPERATURE || this == WEATHER_CONDITION
    val usesCalendar: Boolean get() = this == EVENT || this == EVENT_TITLE || this == EVENT_TIME

    companion object {
        const val ATTRIBUTE = "data-widget-value"

        fun of(key: String): WidgetValue? = key.trim().let { name -> entries.firstOrNull { it.key == name } }

        /** The page with [texts] in its elements. An element whose text is not known keeps what it has in it. */
        fun fillIn(html: String, texts: Map<WidgetValue, String>): String {
            if (texts.isEmpty()) return html
            val result = StringBuilder()
            var copied = 0
            for (tag in SourceElements.tags(html)) {
                if (tag.start < copied || ATTRIBUTE !in tag.text) continue
                val text = SourceElements.attributesOf(tag.text)[ATTRIBUTE]?.let(::of)?.let(texts::get) ?: continue
                val end = SourceElements.contentEnd(html, tag) ?: continue
                // As many lines as before, so that messages name the line they have in the template.
                val lines = html.substring(tag.end, end).count { it == '\n' }
                result.append(html, copied, tag.end).append(SourceElements.escape(text)).append("\n".repeat(lines))
                copied = end
            }
            return result.append(html, copied, html.length).toString()
        }
    }
}
