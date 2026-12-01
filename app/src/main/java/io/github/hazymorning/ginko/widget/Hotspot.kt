package io.github.hazymorning.ginko.widget

import io.github.hazymorning.ginko.render.ActionElement
import io.github.hazymorning.ginko.render.PxRect

/** A transparent tap area over a rendered element. */
data class Hotspot(val bounds: PxRect, val action: ParsedAction, val label: String?) {
    companion object {
        /** The widget layout has this many tap areas; further elements are ignored. */
        const val MAX_PER_WIDGET = 24

        fun from(elements: List<ActionElement>): List<Hotspot> = elements.take(MAX_PER_WIDGET).map { element ->
            Hotspot(element.bounds, ActionParser.parse(element.data), element.label?.takeIf(String::isNotBlank))
        }
    }
}
