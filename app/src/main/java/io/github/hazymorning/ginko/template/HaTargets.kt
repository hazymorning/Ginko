package io.github.hazymorning.ginko.template

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * What a Home Assistant call acts on: the entities, devices, areas, floors and labels its data
 * names (`entity_id`, `device_id`, …), sorted, so the same targets always give the same approval.
 * Devices and the others carry a prefix: "area:kitchen".
 */
data class HaTargets(val entities: List<String>, val others: List<String>) {
    companion object {
        /** `entity_id: all`: every entity of the service's domain. */
        const val ALL = "all"

        /** The fields Home Assistant reads targets from. */
        val FIELDS = setOf("entity_id", "device_id", "area_id", "floor_id", "label_id")

        private val ENTITY_ID = Regex("""^[a-z0-9_]+\.[a-z0-9_]+$""")
        private val OTHER_ID = Regex("""^[a-z0-9_]+$""")
        private val PREFIXES =
            mapOf("device_id" to "device:", "area_id" to "area:", "floor_id" to "floor:", "label_id" to "label:")

        /**
         * The targets of a call with [data]; null if Home Assistant could read them differently from
         * the app: anything but ids, which for entities may also be one comma-separated string, or
         * "all" on its own. A target the app cannot see must never pass an approval. Over the REST
         * API Home Assistant reads no targets from a `target` object, and a script gets it as a
         * variable, so that is refused as well.
         */
        fun of(data: JsonObject): HaTargets? {
            if ("target" in data) return null
            val entities = data["entity_id"]?.let { entityIds(it) ?: return null }.orEmpty()
            val others =
                PREFIXES.flatMap { (field, prefix) ->
                    data[field]?.let { otherIds(it) ?: return null }.orEmpty().map(prefix::plus)
                }
            return HaTargets(entities.distinct().sorted(), others.distinct().sorted())
        }

        /** Home Assistant reads a string as comma-separated ids and lower-cases them. */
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
