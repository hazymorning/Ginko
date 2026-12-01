package io.github.hazymorning.ginko.ha

import io.github.hazymorning.ginko.template.TemplateFeatures
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.putJsonArray

/**
 * The variables the app passes to every Home Assistant template, over REST and in live
 * subscriptions. They depend only on the template's text, so results can be cached by it.
 */
internal object TemplateVariables {
    /** `entities`: the template's literal `data-entity` ids, see [TemplateFeatures.entities]. */
    fun of(template: String): JsonObject = buildJsonObject {
        putJsonArray("entities") { TemplateFeatures.entities(template).forEach { add(it) } }
    }
}
