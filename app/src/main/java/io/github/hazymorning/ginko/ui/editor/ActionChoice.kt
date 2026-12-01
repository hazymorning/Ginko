package io.github.hazymorning.ginko.ui.editor

import io.github.hazymorning.ginko.ha.HaEntity
import io.github.hazymorning.ginko.template.HaActionPolicy

/** What a tap should do, as chosen in the editor; becomes the element's action attributes. */
sealed interface ActionChoice {
    /** Name of the action for accessibility services (aria-label). */
    val label: String

    /** The attributes, starting with data-action if a tap does something. */
    val attributes: List<Pair<String, String>>

    data class App(val packageName: String, override val label: String) : ActionChoice {
        override val attributes get() = listOf("data-action" to "app:$packageName")
    }

    /** A link or deep link such as https:, tel: or geo:. */
    data class Link(val uri: String, override val label: String) : ActionChoice {
        override val attributes get() = listOf("data-action" to "url:$uri")
    }

    /** Intent attributes (data-intent-*); blank values are left out. */
    data class Intent(val values: List<Pair<String, String>>, override val label: String) : ActionChoice {
        override val attributes get() = listOf("data-action" to "intent") + values.filter { it.second.isNotBlank() }
    }

    /**
     * The entity's typical action: switch it, run a scene or script, press a button. Other
     * entities (sensors, locks, alarm panels, …) are only shown: the element names the entity in
     * `data-entity` for the template (the Jinja variable `entities`), and a tap does nothing.
     */
    data class HomeAssistant(val entity: HaEntity) : ActionChoice {
        /** What a tap does with the entity, and the service it runs. */
        enum class Effect(val service: String?) {
            TOGGLE("toggle"),

            /** Scenes and scripts. */
            RUN("turn_on"),
            PRESS("press"),

            /** The entity is only shown; a tap does nothing. */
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

        /** The service a tap runs, or null for an entity that is only shown. */
        val service: String? get() = effect.service

        override val label: String get() = entity.name
        override val attributes
            get() =
                listOfNotNull(
                    service?.let { "data-action" to "ha:${entity.domain}.$it" },
                    "data-entity" to entity.entityId,
                )

        private companion object {
            /**
             * Domains a single tap may switch. Locks and alarm panels are deliberately missing: a
             * tap on a widget must never open a door or disarm an alarm. Covers are blinds and the
             * like here ([HaActionPolicy.SAFE_COVER_CLASSES]); doors, gates and unknown ones are only shown.
             */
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
