package io.github.hazymorning.ginko.template

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

data class HaTargets(val entities: List<String>, val others: List<String>) {
    companion object {
        const val ALL = "all"

        val FIELDS = setOf("entity_id", "device_id", "area_id", "floor_id", "label_id")

        private val ENTITY_ID = Regex("""^[a-z0-9_]+\.[a-z0-9_]+$""")
        private val OTHER_ID = Regex("""^[a-z0-9_]+$""")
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
            val text = (element as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.content
            if (text != null && text.trim().equals(ALL, ignoreCase = true)) return listOf(ALL)
            val ids = text?.split(',') ?: strings(element) ?: return null
            return ids.map { it.trim().lowercase() }.takeIf { it.isNotEmpty() && it.all(ENTITY_ID::matches) }
        }

        private fun otherIds(element: JsonElement): List<String>? = (
            (element as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.let { listOf(it.content) }
                ?: strings(element)
            )
            ?.takeIf { it.isNotEmpty() && it.all(OTHER_ID::matches) }

        private fun strings(element: JsonElement): List<String>? = (element as? JsonArray)?.map { item ->
            (item as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.content ?: return null
        }
    }
}
