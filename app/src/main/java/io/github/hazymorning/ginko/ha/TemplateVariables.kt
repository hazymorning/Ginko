package io.github.hazymorning.ginko.ha

import io.github.hazymorning.ginko.template.TemplateFeatures
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.putJsonArray

/** Must depend only on the template text: renders are cached by it. */
internal object TemplateVariables {
    fun of(template: String): JsonObject = buildJsonObject {
        putJsonArray("entities") { TemplateFeatures.entities(template).forEach { add(it) } }
    }
}
