package io.github.hazymorning.ginko.template

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** `<domain>.<name>`, the form of Home Assistant's entity ids and services. */
internal val HA_NAME = Regex("""([a-z0-9_]+)\.([a-z0-9_]+)""")

data class HaTargets(val entities: List<String>, val others: List<String>) {
    companion object {
        const val ALL = "all"

        val FIELDS = setOf("entity_id", "device_id", "area_id", "floor_id", "label_id")

        private val OTHER_ID = Regex("""[a-z0-9_]+""")
        private val PREFIXES =
            mapOf("device_id" to "device:", "area_id" to "area:", "floor_id" to "floor:", "label_id" to "label:")

        /** Null where Home Assistant might read the targets differently. */
        fun of(data: JsonObject): HaTargets? {
            if ("target" in data) return null
            val entities = data["entity_id"]?.let { entityIds(it) ?: return null }.orEmpty()
            val others =
                PREFIXES.flatMap { (field, prefix) ->
                    data[field]?.let { otherIds(it) ?: return null }.orEmpty().map(prefix::plus)
                }
            return HaTargets(entities.distinct().sorted(), others.distinct().sorted())
        }

        /** HA splits a string on commas and lower-cases the ids. */
        private fun entityIds(element: JsonElement): List<String>? {
            val text = string(element)
            if (text?.trim().equals(ALL, ignoreCase = true)) return listOf(ALL)
            val ids = text?.split(',') ?: strings(element) ?: return null
            return ids.map { it.trim().lowercase() }.takeIf { it.isNotEmpty() && it.all(HA_NAME::matches) }
        }

        private fun otherIds(element: JsonElement): List<String>? {
            val ids = string(element)?.let(::listOf) ?: strings(element) ?: return null
            return ids.takeIf { it.isNotEmpty() && it.all(OTHER_ID::matches) }
        }

        private fun strings(element: JsonElement): List<String>? =
            (element as? JsonArray)?.map { string(it) ?: return null }

        private fun string(element: JsonElement): String? =
            (element as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.content
    }
}
