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

/**
 * Runs the Home Assistant calls of widget taps. One tap is one call, so "all lights off"
 * (`light.turn_off` on `all`) could not be undone by the next tap: right before it, Home Assistant
 * keeps the lights that are on, with brightness and color, as the scene
 * [HomeAssistant.LIGHTS_BEFORE_SCENE]. Turning that scene on brings exactly them back. Home
 * Assistant keeps it until it restarts.
 */
internal class HaActions(private val client: HaClient) {
    suspend fun call(connection: HaConnection, domain: String, service: String, data: JsonObject): HaResult<Unit> {
        if (turnsOffAllLights(domain, service, data)) rememberLightsOn(connection)
        return client.callService(connection, domain, service, data)
    }

    /**
     * With no light on, the scene stays as it was, so a second "all off" does not lose the lights of
     * the first. If Home Assistant cannot say or keep them, the lights still go off, as the tap asked;
     * only the undo is missing then.
     */
    private suspend fun rememberLightsOn(connection: HaConnection) {
        val answer = client.renderTemplate(connection, LIGHTS_ON) as? HaResult.Ok ?: return
        val lights = lightsOf(answer.value)
        if (lights.isEmpty()) return
        client.callService(connection, "scene", "create", sceneData(lights))
    }

    companion object {
        /** The scene's `scene_id`; Home Assistant names its entity `scene.<scene_id>`. */
        const val LIGHTS_BEFORE_ID = "ginko_lights_before"

        /**
         * The lights that are on, as a JSON list of ids. Not light groups, which list their members
         * in `entity_id`: turning a group back on would also turn on its lights that were off.
         */
        internal const val LIGHTS_ON =
            "{{ states.light | selectattr('state', 'eq', 'on') | rejectattr('attributes.entity_id', 'defined')" +
                " | map(attribute='entity_id') | list | tojson }}"

        private val LIGHT_ID = Regex("""^light\.[a-z0-9_]+$""")

        /** Whether the call turns off all lights: `light.turn_off` with `entity_id: all` and no other target. */
        fun turnsOffAllLights(domain: String, service: String, data: JsonObject): Boolean {
            if (domain != "light" || service != "turn_off") return false
            val targets = HaTargets.of(data) ?: return false
            return targets.entities == listOf(HaTargets.ALL) && targets.others.isEmpty()
        }

        /** The light ids in Home Assistant's answer to [LIGHTS_ON]; anything else is left out. */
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
