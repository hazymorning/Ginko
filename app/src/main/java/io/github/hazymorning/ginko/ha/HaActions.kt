package io.github.hazymorning.ginko.ha

import io.github.hazymorning.ginko.template.HaTargets
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

internal class HaActions(private val client: HaClient) {
    suspend fun call(connection: HaConnection, domain: String, service: String, data: JsonObject): HaResult<Unit> {
        if (turnsOffAllLights(domain, service, data)) rememberLightsOn(connection)
        return client.callService(connection, domain, service, data)
    }

    private suspend fun rememberLightsOn(connection: HaConnection) {
        val answer = client.renderTemplate(connection, LIGHTS_ON) as? HaResult.Ok ?: return
        val lights = lightsOf(answer.value)
        if (lights.isEmpty()) return
        client.callService(connection, "scene", "create", sceneData(lights))
    }

    companion object {
        const val LIGHTS_BEFORE_ID = "ginko_lights_before"

        /** Excludes light groups, which would turn on members that were off. */
        internal const val LIGHTS_ON =
            "{{ states.light | selectattr('state', 'eq', 'on') | rejectattr('attributes.entity_id', 'defined')" +
                " | map(attribute='entity_id') | list | tojson }}"

        private val LIGHT_ID = Regex("""^light\.[a-z0-9_]+$""")

        fun turnsOffAllLights(domain: String, service: String, data: JsonObject): Boolean {
            if (domain != "light" || service != "turn_off") return false
            val targets = HaTargets.of(data) ?: return false
            return targets.entities == listOf(HaTargets.ALL) && targets.others.isEmpty()
        }

        internal fun lightsOf(answer: String): List<String> {
            val list =
                try {
                    Json.parseToJsonElement(answer) as? JsonArray
                } catch (_: SerializationException) {
                    null
                }
            return list.orEmpty()
                .mapNotNull { (it as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.content }
                .filter(LIGHT_ID::matches)
                .distinct()
        }

        internal fun sceneData(lights: List<String>): JsonObject = buildJsonObject {
            put("scene_id", LIGHTS_BEFORE_ID)
            putJsonArray("snapshot_entities") { lights.forEach { add(it) } }
        }
    }
}
