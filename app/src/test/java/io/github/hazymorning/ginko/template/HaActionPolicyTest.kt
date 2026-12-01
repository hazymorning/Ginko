package io.github.hazymorning.ginko.template

import com.google.common.truth.Truth.assertThat
import io.github.hazymorning.ginko.template.HaActionPolicy.Inspected
import io.github.hazymorning.ginko.template.HaActionPolicy.Inspection
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Test

class HaActionPolicyTest {
    private fun data(json: String): JsonObject = Json.parseToJsonElement(json).jsonObject

    private fun key(service: String, json: String): String? =
        HaActionPolicy.approvalKey(service.substringBefore('.'), service.substringAfter('.'), data(json))

    /** What Home Assistant knows in these tests; anything else does not exist. */
    private val home =
        mapOf(
            "cover.blinds" to Inspected("blind", emptyList()),
            "cover.garage" to Inspected("garage", emptyList()),
            "cover.plain" to Inspected("", emptyList()),
            "cover.blinds_group" to Inspected("shutter", listOf("cover.blinds")),
            "cover.mixed_group" to Inspected("shutter", listOf("cover.blinds", "cover.garage")),
            "scene.evening" to Inspected("", listOf("light.a", "cover.blinds")),
            "scene.welcome" to Inspected("", listOf("light.a", "lock.front_door")),
            "scene.leaving" to Inspected("", listOf("light.a", "cover.garage")),
        )

    private fun inspect(json: String, known: Map<String, Inspected> = home): Inspection = runBlocking {
        HaActionPolicy.inspect(data(json)) { known[it] ?: Inspected("", emptyList()) }
    }

    private fun secure(service: String, json: String): Boolean =
        HaActionPolicy.isSecure(service.substringBefore('.'), data(json), inspect(json))

    @Test
    fun `an approval names the service, the entities and the other data`() {
        assertThat(key("light.toggle", """{"entity_id": "light.b,light.a"}"""))
            .isEqualTo("ha-action:light.toggle@light.a,light.b")
        assertThat(key("light.turn_off", """{"entity_id": "all"}""")).isEqualTo("ha-action:light.turn_off@all")
        assertThat(key("scene.turn_on", """{"entity_id": "scene.evening"}"""))
            .isEqualTo("ha-action:scene.turn_on@scene.evening")
        assertThat(key("light.turn_on", """{"entity_id": "light.a", "brightness": 10, "rgb": {"r": 1, "g": 2}}"""))
            .isEqualTo("""ha-action:light.turn_on@light.a#{"brightness":10,"rgb":{"g":2,"r":1}}""")
    }

    @Test
    fun `equal calls give equal approvals and other data another one`() {
        val one = key("light.turn_on", """{"brightness": 10, "entity_id": "light.a", "color_name": "red"}""")
        assertThat(key("light.turn_on", """{"color_name": "red", "entity_id": ["light.a"], "brightness": 10}"""))
            .isEqualTo(one)
        assertThat(key("light.turn_on", """{"entity_id": "light.a", "brightness": 11, "color_name": "red"}"""))
            .isNotEqualTo(one)
        // A script cannot be pointed at other entities through its variables after the approval.
        assertThat(key("script.turn_on", """{"entity_id": "script.open", "variables": {"which": "light.a"}}"""))
            .isNotEqualTo(key("script.turn_on", """{"entity_id": "script.open", "variables": {"which": "light.b"}}"""))
    }

    @Test
    fun `calls across domains, through integrations or on unseen targets are never approved`() {
        // homeassistant.toggle hands a garage door to cover.toggle.
        assertThat(key("homeassistant.toggle", """{"entity_id": "cover.garage_door"}""")).isNull()
        assertThat(key("homeassistant.turn_on", """{"entity_id": "light.a"}""")).isNull()
        assertThat(key("scene.apply", """{"entities": {"lock.front_door": "unlocked"}}""")).isNull()
        assertThat(key("mqtt.publish", """{"topic": "garage/open"}""")).isNull()
        assertThat(key("nuki.lock_n_go", """{"entity_id": "lock.front_door", "unlatch": true}""")).isNull()
        assertThat(key("light.turn_off", """{"area_id": "kitchen"}""")).isNull()
        assertThat(key("light.turn_on", """{"entity_id": "light.a", "device_id": "abc"}""")).isNull()
        assertThat(key("script.morning", "{}")).isNull()
        // script.<name> runs that script; the entity beside it is only a variable.
        assertThat(key("script.unlock_front_door", """{"entity_id": "script.good_night"}""")).isNull()
        assertThat(key("light.turn_on", """{"entity_id": "switch.garage"}""")).isNull()
        assertThat(key("light.turn_on", """{"entity_id": "group.downstairs"}""")).isNull()
        assertThat(key("switch.toggle", """{"entity_id": {"switch.garage_opener": 0}}""")).isNull()
    }

    @Test
    fun `all is approved only for lights and the like, which run and open nothing else`() {
        assertThat(key("fan.turn_off", """{"entity_id": "all"}""")).isEqualTo("ha-action:fan.turn_off@all")
        // Every automation, with its conditions skipped, could include "open the garage".
        assertThat(key("automation.trigger", """{"entity_id": "all"}""")).isNull()
        assertThat(key("script.turn_on", """{"entity_id": "all"}""")).isNull()
        assertThat(key("scene.turn_on", """{"entity_id": "all"}""")).isNull()
        assertThat(key("button.press", """{"entity_id": "all"}""")).isNull()
        assertThat(key("switch.turn_on", """{"entity_id": "all"}""")).isNull()
        assertThat(key("cover.open_cover", """{"entity_id": "all"}""")).isNull()
    }

    @Test
    fun `secure entities, groups, and covers or scenes named outside the targets keep a call from being approved`() {
        assertThat(key("lock.lock", """{"entity_id": "lock.front_door"}""")).isNull()
        assertThat(key("alarm_control_panel.alarm_arm_away", """{"entity_id": "alarm_control_panel.home"}""")).isNull()
        assertThat(key("valve.open_valve", """{"entity_id": "valve.garden"}""")).isNull()
        assertThat(
            key("script.turn_on", """{"entity_id": "script.go", "variables": {"d": "lock.front_door"}}"""),
        ).isNull()
        assertThat(key("script.turn_on", """{"entity_id": "script.go", "variables": {"d": "group.doors"}}""")).isNull()
        assertThat(key("script.turn_on", """{"entity_id": "script.go", "variables": {"d": "cover.garage"}}""")).isNull()
        assertThat(
            key("script.turn_on", """{"entity_id": "script.go", "variables": {"d": "scene.leaving"}}"""),
        ).isNull()
        // Home Assistant strips the line break U+0085 around an id; the app still sees the lock.
        assertThat(key("script.turn_on", """{"entity_id": "script.go", "variables": {"d": "lock.front_door\u0085"}}"""))
            .isNull()
        // A cover or scene as the call's own target can be approved; it is looked up before each call.
        assertThat(key("cover.open_cover", """{"entity_id": "cover.blinds"}"""))
            .isEqualTo("ha-action:cover.open_cover@cover.blinds")
    }

    @Test
    fun `locks, alarms, valves, groups and covers that are not blinds are secure`() {
        assertThat(secure("lock.lock", """{"entity_id": "lock.front_door"}""")).isTrue()
        assertThat(secure("lock.unlock", """{"area_id": "hall"}""")).isTrue()
        assertThat(secure("homeassistant.toggle", """{"entity_id": "lock.front_door"}""")).isTrue()
        assertThat(secure("scene.apply", """{"entities": {"lock.front_door": "unlocked"}}""")).isTrue()
        assertThat(secure("homeassistant.turn_on", """{"entity_id": "group.doors"}""")).isTrue()
        assertThat(secure("cover.open_cover", """{"entity_id": "cover.blinds"}""")).isFalse()
        assertThat(secure("cover.open_cover", """{"entity_id": "cover.garage"}""")).isTrue()
        assertThat(secure("cover.open_cover", """{"entity_id": "cover.plain"}""")).isTrue()
        assertThat(secure("cover.open_cover", """{"entity_id": "cover.unknown"}""")).isTrue()
        assertThat(secure("cover.open_cover", """{"entity_id": "cover.blinds,cover.garage"}""")).isTrue()
        assertThat(secure("homeassistant.toggle", """{"entity_id": "cover.garage"}""")).isTrue()
        assertThat(secure("homeassistant.toggle", """{"entity_id": "cover.blinds"}""")).isFalse()
    }

    @Test
    fun `scenes and cover groups are as secure as their members`() {
        assertThat(secure("scene.turn_on", """{"entity_id": "scene.evening"}""")).isFalse()
        assertThat(secure("scene.turn_on", """{"entity_id": "scene.welcome"}""")).isTrue()
        assertThat(secure("scene.turn_on", """{"entity_id": "scene.leaving"}""")).isTrue()
        assertThat(secure("cover.open_cover", """{"entity_id": "cover.blinds_group"}""")).isFalse()
        // The group's own class says shutter; one of its members is the garage door.
        assertThat(secure("cover.open_cover", """{"entity_id": "cover.mixed_group"}""")).isTrue()
    }

    @Test
    fun `whatever cannot be looked up, or too much to look up, counts as secure`() {
        val unreachable = runBlocking { HaActionPolicy.inspect(data("""{"entity_id": "cover.blinds"}""")) { null } }
        assertThat(unreachable).isEqualTo(Inspection.Unavailable)
        assertThat(HaActionPolicy.isSecure("cover", data("""{"entity_id": "cover.blinds"}"""), unreachable)).isTrue()
        val many = (1..13).joinToString(",") { "cover.c$it" }
        assertThat(inspect("""{"entity_id": "$many"}""")).isEqualTo(Inspection.TooMany)
        assertThat(secure("cover.open_cover", """{"entity_id": "$many"}""")).isTrue()
        // Nothing to look up: an answer at once.
        assertThat(inspect("""{"entity_id": "light.a"}""")).isEqualTo(Inspection.Found(emptyMap()))
    }

    @Test
    fun `unseen targets are secure for everything but lights and the like`() {
        assertThat(secure("cover.open_cover", """{"area_id": "garage"}""")).isTrue()
        assertThat(secure("cover.open_cover", """{"entity_id": "all"}""")).isTrue()
        assertThat(secure("homeassistant.turn_on", """{"area_id": "garage"}""")).isTrue()
        assertThat(secure("homeassistant.turn_on", """{"entity_id": "all"}""")).isTrue()
        assertThat(secure("automation.trigger", """{"entity_id": "all"}""")).isTrue()
        assertThat(secure("script.turn_on", """{"label_id": "doors"}""")).isTrue()
        assertThat(secure("switch.turn_on", """{"area_id": "garage"}""")).isTrue()
        assertThat(secure("light.turn_off", """{"area_id": "garage"}""")).isFalse()
        assertThat(secure("light.turn_off", """{"entity_id": "all"}""")).isFalse()
        assertThat(secure("mqtt.publish", """{"topic": "garage/open"}""")).isFalse()
        assertThat(secure("light.toggle", """{"entity_id": {"lock.x": 1}}""")).isTrue()
    }

    @Test
    fun `the covers and scenes of a call are found in its targets and its data`() {
        assertThat(
            HaActionPolicy.toInspect(data("""{"entity_id": "cover.a", "variables": {"x": "scene.b, light.c"}}""")),
        ).containsExactly("cover.a", "scene.b")
        assertThat(HaActionPolicy.toInspect(data("""{"entity_id": "light.a"}"""))).isEmpty()
    }

    /** A heating stepper's call on climate.a with [fields] beside the entity. */
    private fun heating(fields: String): String? =
        key("climate.set_temperature", """{"entity_id": "climate.a", $fields}""")

    /** A blinds stepper's call on [cover] with [fields] beside the entity. */
    private fun blinds(fields: String, cover: String = "cover.blinds"): String? =
        key("cover.set_cover_position", """{"entity_id": "$cover", $fields}""")

    @Test
    fun `a stepper's approval holds for every number it sets`() {
        val warm = heating(""""temperature": 20.5""")
        assertThat(warm).isEqualTo("""ha-action:climate.set_temperature@climate.a#{"temperature":"*"}""")
        assertThat(heating(""""temperature": 22""")).isEqualTo(warm)
        assertThat(heating(""""temperature": -1.5e1""")).isEqualTo(warm)
        assertThat(heating(""""target_temp_low": 18, "target_temp_high": 24"""))
            .isEqualTo("""ha-action:climate.set_temperature@climate.a#{"target_temp_high":"*","target_temp_low":"*"}""")
        val down = blinds(""""position": 40""")
        assertThat(down).isEqualTo("""ha-action:cover.set_cover_position@cover.blinds#{"position":"*"}""")
        assertThat(blinds(""""position": 100""")).isEqualTo(down)
        // The targets still belong to the approval.
        assertThat(blinds(""""position": 40""", cover = "cover.shutter")).isNotEqualTo(down)
    }

    @Test
    fun `a stepper's other data stays exact, and anything but a number asks on every tap`() {
        val heat = heating(""""temperature": 21, "hvac_mode": "heat"""")
        assertThat(heat)
            .isEqualTo("""ha-action:climate.set_temperature@climate.a#{"hvac_mode":"heat","temperature":"*"}""")
        assertThat(heating(""""temperature": 21, "hvac_mode": "cool"""")).isNotEqualTo(heat)
        for (value in listOf("\"21\"", "\"\"", "\"**\"", """{"value": 21}""", "[21]", "true", "null")) {
            assertThat(heating(""""temperature": $value""")).isNull()
            assertThat(blinds(""""position": $value""")).isNull()
        }
        // Only these services and fields: other numbers stay exact.
        assertThat(heating(""""humidity": 40"""))
            .isEqualTo("""ha-action:climate.set_temperature@climate.a#{"humidity":40}""")
        assertThat(key("climate.set_humidity", """{"entity_id": "climate.a", "temperature": 21}"""))
            .isEqualTo("""ha-action:climate.set_humidity@climate.a#{"temperature":21}""")
        assertThat(key("cover.set_cover_tilt_position", """{"entity_id": "cover.blinds", "position": 40}"""))
            .isEqualTo("""ha-action:cover.set_cover_tilt_position@cover.blinds#{"position":40}""")
    }

    @Test
    fun `a stepper's approval reads back as one for every number`() {
        val climate = "climate.set_temperature"
        assertThat(HaActionPolicy.approvalOf(heating(""""temperature": 20.5""")!!))
            .isEqualTo(HaActionPolicy.Approval(climate, listOf("climate.a"), null, HaActionPolicy.AnyValue.TEMPERATURE))
        assertThat(HaActionPolicy.approvalOf(heating(""""temperature": 21, "hvac_mode": "heat"""")!!)).isEqualTo(
            HaActionPolicy.Approval(
                climate,
                listOf("climate.a"),
                """{"hvac_mode":"heat"}""",
                HaActionPolicy.AnyValue.TEMPERATURE,
            ),
        )
        assertThat(HaActionPolicy.approvalOf(blinds(""""position": 40""")!!)?.anyValue)
            .isEqualTo(HaActionPolicy.AnyValue.POSITION)
        // A key with the number itself is not one the policy hands out; "*" elsewhere is plain data.
        assertThat(HaActionPolicy.approvalOf("""ha-action:cover.set_cover_position@cover.blinds#{"position":40}"""))
            .isNull()
        val effect = key("light.turn_on", """{"entity_id": "light.a", "effect": "*"}""")!!
        assertThat(HaActionPolicy.approvalOf(effect))
            .isEqualTo(HaActionPolicy.Approval("light.turn_on", listOf("light.a"), """{"effect":"*"}"""))
    }

    @Test
    fun `a stepper on a garage door still asks on every tap`() {
        fun position(cover: String) = secure("cover.set_cover_position", """{"entity_id": "$cover", "position": 40}""")
        assertThat(position("cover.garage")).isTrue()
        assertThat(position("cover.plain")).isTrue()
        assertThat(position("cover.mixed_group")).isTrue()
        assertThat(position("cover.blinds")).isFalse()
        assertThat(secure("climate.set_temperature", """{"entity_id": "climate.a", "temperature": 21}""")).isFalse()
        assertThat(HaActionPolicy.toInspect(data("""{"entity_id": "cover.garage", "position": 40}""")))
            .containsExactly("cover.garage")
    }

    @Test
    fun `stored approvals count only if the policy hands them out`() {
        val withData = key("light.turn_on", """{"entity_id": "light.a", "color": "#ff0000"}""")!!
        assertThat(HaActionPolicy.approvalOf(withData))
            .isEqualTo(HaActionPolicy.Approval("light.turn_on", listOf("light.a"), """{"color":"#ff0000"}"""))
        assertThat(HaActionPolicy.approvalOf("ha-action:light.turn_off@all"))
            .isEqualTo(HaActionPolicy.Approval("light.turn_off", listOf("all"), null))
        // A service on any entity, calls the policy does not approve, and damaged keys.
        assertThat(HaActionPolicy.approvalOf("ha-action:light.toggle")).isNull()
        assertThat(HaActionPolicy.approvalOf("ha-action:homeassistant.toggle@cover.garage_door")).isNull()
        assertThat(HaActionPolicy.approvalOf("ha-action:light.turn_off@area:kitchen")).isNull()
        assertThat(HaActionPolicy.approvalOf("ha-action:lock.unlock@lock.front_door")).isNull()
        assertThat(HaActionPolicy.approvalOf("ha-action:automation.trigger@all")).isNull()
        assertThat(HaActionPolicy.approvalOf("""ha-action:light.turn_on@light.a#{"b":1,"a":2}""")).isNull()
        assertThat(HaActionPolicy.approvalOf("""ha-action:script.go@script.x#{"target":{"a":1}}""")).isNull()
        assertThat(HaActionPolicy.approvalOf("ha-action:light.turn_on@light.a#not json")).isNull()
        assertThat(HaActionPolicy.approvalOf("internet:example.com")).isNull()
    }
}
