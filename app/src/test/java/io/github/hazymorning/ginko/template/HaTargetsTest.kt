package io.github.hazymorning.ginko.template

import com.google.common.truth.Truth.assertThat
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Test

class HaTargetsTest {
    private fun targets(json: String): HaTargets? = HaTargets.of(Json.parseToJsonElement(json).jsonObject)

    @Test
    fun `entities are one sorted list, read like Home Assistant reads them`() {
        assertThat(targets("""{"entity_id": ["light.c", "Light.A"], "brightness_pct": 30}"""))
            .isEqualTo(HaTargets(listOf("light.a", "light.c"), emptyList()))
        assertThat(targets("""{"entity_id": "light.b, light.a"}"""))
            .isEqualTo(HaTargets(listOf("light.a", "light.b"), emptyList()))
        assertThat(targets("""{"entity_id": "ALL"}""")).isEqualTo(HaTargets(listOf(HaTargets.ALL), emptyList()))
        assertThat(targets("{}")).isEqualTo(HaTargets(emptyList(), emptyList()))
    }

    @Test
    fun `devices, areas, floors and labels count as well`() {
        assertThat(targets("""{"entity_id": "light.b", "area_id": ["kitchen"], "device_id": "abc", "label_id": "x"}"""))
            .isEqualTo(HaTargets(listOf("light.b"), listOf("area:kitchen", "device:abc", "label:x")))
    }

    @Test
    fun `targets Home Assistant could read differently from the app are refused`() {
        // Home Assistant takes the keys of an object as entities; the app would see none.
        assertThat(targets("""{"entity_id": {"switch.garage_opener": 0}}""")).isNull()
        assertThat(targets("""{"entity_id": ["light.a", 1]}""")).isNull()
        assertThat(targets("""{"entity_id": 5}""")).isNull()
        assertThat(targets("""{"entity_id": []}""")).isNull()
        assertThat(targets("""{"entity_id": ""}""")).isNull()
        assertThat(targets("""{"entity_id": "area:kitchen"}""")).isNull()
        assertThat(targets("""{"entity_id": ["all"]}""")).isNull()
        assertThat(targets("""{"entity_id": "all, light.a"}""")).isNull()
        // For areas a comma is part of one id, and ids are never text that could garble the dialog.
        assertThat(targets("""{"area_id": "kitchen,garage"}""")).isNull()
        assertThat(targets("""{"area_id": "kitchen\u202e"}""")).isNull()
        // Home Assistant's REST API reads no targets from "target"; a script gets it as a variable.
        assertThat(targets("""{"target": {"entity_id": "light.a"}}""")).isNull()
        assertThat(targets("""{"target": "light.a"}""")).isNull()
    }

    @Test
    fun `equal targets in another order give equal targets`() {
        assertThat(targets("""{"entity_id": "light.a,light.b"}"""))
            .isEqualTo(targets("""{"entity_id": ["light.b", "light.a"]}"""))
        assertThat(targets("""{"entity_id": "light.a,light.a"}""")).isEqualTo(HaTargets(listOf("light.a"), emptyList()))
        assertThat(JsonObject(emptyMap()).let(HaTargets::of)).isEqualTo(HaTargets(emptyList(), emptyList()))
    }
}
