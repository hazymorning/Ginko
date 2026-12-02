package io.github.hazymorning.ginko.widget

import io.github.hazymorning.ginko.render.ActionElement
import io.github.hazymorning.ginko.render.PxRect

data class Hotspot(val bounds: PxRect, val action: ParsedAction, val label: String?) {
    companion object {
        /** Number of hotspot views in layout/widget.xml. */
        const val MAX_PER_WIDGET = 24

        fun from(elements: List<ActionElement>): List<Hotspot> = elements.take(MAX_PER_WIDGET).map { element ->
            Hotspot(element.bounds, ActionParser.parse(element.data), element.label?.takeIf(String::isNotBlank))
        }
    }
}
