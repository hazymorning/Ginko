package io.github.hazymorning.ginko.ui.editor

import com.google.common.truth.Truth.assertThat
import io.github.hazymorning.ginko.ha.HaEntity
import io.github.hazymorning.ginko.template.SourceElements
import org.junit.Test

class ActionChoiceTest {
    private fun choice(entityId: String) = ActionChoice.HomeAssistant(HaEntity(entityId, "Name"))

    @Test
    fun `switchable entities are toggled`() {
        val toggled =
            listOf(
                "light",
                "switch",
                "fan",
                "input_boolean",
                "media_player",
                "climate",
                "humidifier",
                "siren",
                "automation",
                "vacuum",
            )
        for (domain in toggled) {
            assertThat(choice("$domain.x").attributes)
                .containsExactly("data-action" to "ha:$domain.toggle", "data-entity" to "$domain.x")
                .inOrder()
        }
    }

    @Test
    fun `garage doors, gates, doors and covers of unknown kind are only shown, blinds are toggled`() {
        for (deviceClass in listOf("garage", "gate", "door", "window", null)) {
            val choice = ActionChoice.HomeAssistant(HaEntity("cover.x", "Gate", deviceClass))
            assertThat(choice.effect).isEqualTo(ActionChoice.HomeAssistant.Effect.SHOW)
            assertThat(choice.attributes).containsExactly("data-entity" to "cover.x")
        }
        // Home Assistant has no group.toggle; groups are only shown.
        assertThat(choice("group.downstairs").effect).isEqualTo(ActionChoice.HomeAssistant.Effect.SHOW)
        for (deviceClass in listOf("shutter", "blind", "awning", "curtain", "shade")) {
            assertThat(
                ActionChoice.HomeAssistant(HaEntity("cover.x", "Blinds", deviceClass)).service,
            ).isEqualTo("toggle")
        }
    }

    @Test
    fun `scenes and scripts are run, buttons pressed`() {
        assertThat(choice("scene.evening").attributes.first()).isEqualTo("data-action" to "ha:scene.turn_on")
        assertThat(choice("script.good_night").attributes.first()).isEqualTo("data-action" to "ha:script.turn_on")
        assertThat(choice("button.doorbell").attributes.first()).isEqualTo("data-action" to "ha:button.press")
        assertThat(choice("input_button.reset").attributes.first()).isEqualTo("data-action" to "ha:input_button.press")
    }

    @Test
    fun `other entities are only shown, so locks and alarms never get a tap action`() {
        val shown = listOf("sensor", "binary_sensor", "weather", "lock", "alarm_control_panel", "person", "sun")
        for (domain in shown) {
            val choice = choice("$domain.x")
            assertThat(choice.effect).isEqualTo(ActionChoice.HomeAssistant.Effect.SHOW)
            assertThat(choice.service).isNull()
            assertThat(choice.attributes).containsExactly("data-entity" to "$domain.x")
            assertThat(choice.label).isEqualTo("Name")
        }
    }

    @Test
    fun `a shown entity replaces an earlier action in the tag`() {
        val tag =
            SourceElements
                .annotate("""<div class="t" data-action="ha:lock.unlock" data-entity="lock.front_door">x</div>""")
                .tags
                .single()
        val choice = choice("lock.front_door")
        assertThat(SourceElements.retag(tag, choice.attributes, choice.label))
            .isEqualTo("""<div class="t" data-entity="lock.front_door" aria-label="Name">""")
    }

    @Test
    fun `inserted elements follow the same rules`() {
        assertThat(Snippets.homeAssistant(HaEntity("light.kitchen", "Kitchen"))).isEqualTo(
            """<div data-action="ha:light.toggle" data-entity="light.kitchen" aria-label="Kitchen">""" +
                "Kitchen: {{ states('light.kitchen') }}</div>",
        )
        assertThat(Snippets.homeAssistant(HaEntity("lock.front_door", "Front door"))).isEqualTo(
            """<div data-entity="lock.front_door" aria-label="Front door">""" +
                "Front door: {{ states('lock.front_door') }}</div>",
        )
    }
}
