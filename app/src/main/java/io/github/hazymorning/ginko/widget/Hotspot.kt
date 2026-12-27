package io.github.hazymorning.ginko.widget

import io.github.hazymorning.ginko.render.ActionElement
import io.github.hazymorning.ginko.render.PxRect
import io.github.hazymorning.ginko.template.SourceElements

data class Hotspot(
    val bounds: PxRect,
    val action: ParsedAction,
    val label: String?,
    val tagIndex: Int? = null,
    val text: String? = null,
) {
    /** What the template calls it, else what it says. */
    val name: String? get() = label ?: text

    companion object {
        val MAX_PER_WIDGET = WidgetViews.HOTSPOT_IDS.size

        fun from(elements: List<ActionElement>): List<Hotspot> = elements.take(MAX_PER_WIDGET).map { element ->
            Hotspot(
                element.bounds,
                ActionParser.parse(element.data),
                element.label?.takeIf(String::isNotBlank),
                element.data[SourceElements.MARKER_KEY]?.toIntOrNull(),
                element.text?.takeIf(String::isNotBlank),
            )
        }
    }
}
