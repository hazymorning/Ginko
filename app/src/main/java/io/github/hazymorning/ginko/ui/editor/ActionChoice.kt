package io.github.hazymorning.ginko.ui.editor

import io.github.hazymorning.ginko.ha.HaEntity
import io.github.hazymorning.ginko.template.HaActionPolicy

sealed interface ActionChoice {
    val label: String
    val attributes: List<Pair<String, String>>

    data class App(val packageName: String, override val label: String) : ActionChoice {
        override val attributes get() = listOf("data-action" to "app:$packageName")
    }

    data class Link(val uri: String, override val label: String) : ActionChoice {
        override val attributes get() = listOf("data-action" to "url:$uri")
    }

    data class Intent(val values: List<Pair<String, String>>, override val label: String) : ActionChoice {
        override val attributes get() = listOf("data-action" to "intent") + values.filter { it.second.isNotBlank() }
    }

    data class HomeAssistant(val entity: HaEntity) : ActionChoice {
        enum class Effect(val service: String?) {
            TOGGLE("toggle"),
            RUN("turn_on"),
            PRESS("press"),
            SHOW(null),
        }

        val effect: Effect
            get() =
                when {
                    entity.domain == "scene" || entity.domain == "script" -> Effect.RUN
                    entity.domain == "button" || entity.domain == "input_button" -> Effect.PRESS
                    entity.domain == "cover" && entity.deviceClass !in HaActionPolicy.SAFE_COVER_CLASSES -> Effect.SHOW
                    entity.domain in TOGGLED -> Effect.TOGGLE
                    else -> Effect.SHOW
                }

        val service: String? get() = effect.service

        override val label: String get() = entity.name
        override val attributes
            get() =
                listOfNotNull(
                    service?.let { "data-action" to "ha:${entity.domain}.$it" },
                    "data-entity" to entity.entityId,
                )

        private companion object {
            /** No locks or alarm panels: a tap must never unlock the house. */
            val TOGGLED =
                setOf(
                    "light",
                    "switch",
                    "fan",
                    "input_boolean",
                    "cover",
                    "media_player",
                    "climate",
                    "humidifier",
                    "siren",
                    "automation",
                    "vacuum",
                )
        }
    }

    data class Refresh(override val label: String) : ActionChoice {
        override val attributes get() = listOf("data-action" to "refresh")
    }
}
