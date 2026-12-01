package io.github.hazymorning.ginko.widget

import com.google.common.truth.Truth.assertThat
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Test

class ActionIntentsTest {
    private val ownPackage = "io.github.hazymorning.ginko"

    @Test
    fun `a tap may start another app's activity`() {
        assertThat(ActionIntents.refusal("com.android.chrome", ownPackage, Hint.NO_APP_FOR_LINK)).isNull()
        assertThat(ActionIntents.refusal("com.google.android.deskclock", ownPackage, Hint.NO_APP_FOR_INTENT)).isNull()
        // The system's chooser when several apps take the intent.
        assertThat(ActionIntents.refusal("android", ownPackage, Hint.NO_APP_FOR_INTENT)).isNull()
    }

    @Test
    fun `without an activity for the intent the tap explains that`() {
        assertThat(ActionIntents.refusal(null, ownPackage, Hint.NO_APP_FOR_LINK)).isEqualTo(Hint.NO_APP_FOR_LINK)
        assertThat(ActionIntents.refusal(null, ownPackage, Hint.NO_APP_FOR_INTENT)).isEqualTo(Hint.NO_APP_FOR_INTENT)
    }

    @Test
    fun `the app's own activities are refused, exported or not`() {
        assertThat(ActionIntents.refusal(ownPackage, ownPackage, Hint.NO_APP_FOR_INTENT)).isEqualTo(Hint.APP_INTERNAL)
        assertThat(ActionIntents.refusal(ownPackage, ownPackage, Hint.NO_APP_FOR_LINK)).isEqualTo(Hint.APP_INTERNAL)
    }

    @Test
    fun `a package that only starts like the app's own is another app`() {
        assertThat(ActionIntents.refusal("$ownPackage.evil", ownPackage, Hint.NO_APP_FOR_INTENT)).isNull()
        assertThat(ActionIntents.refusal("io.github.hazymorning", ownPackage, Hint.NO_APP_FOR_INTENT)).isNull()
    }

    private fun call(domain: String, service: String, entity: String?) =
        WidgetAction.CallHomeAssistant(domain, service, entity, JsonObject(emptyMap()))

    private fun taps(vararg permissions: String, ready: Boolean = true) = TapContext("t", ready, permissions.toSet())

    @Test
    fun `a Home Assistant tap runs directly only with an approval of exactly that call`() {
        val kitchen = call("light", "toggle", "light.kitchen")
        val approval = kitchen.approvalKey!!
        assertThat(ActionIntents.homeAssistantRoute(kitchen, taps(approval))).isEqualTo(ActionIntents.HaRoute.DIRECT)
        assertThat(ActionIntents.homeAssistantRoute(call("light", "toggle", "light.garden"), taps(approval)))
            .isEqualTo(ActionIntents.HaRoute.CONFIRM)
        // An approval of the service on any entity is none.
        assertThat(ActionIntents.homeAssistantRoute(kitchen, taps("ha-action:light.toggle")))
            .isEqualTo(ActionIntents.HaRoute.CONFIRM)
        assertThat(ActionIntents.homeAssistantRoute(kitchen, taps(approval, ready = false)))
            .isEqualTo(ActionIntents.HaRoute.NOT_CONFIGURED)
    }

    @Test
    fun `targets and data belong to the approval, so another call does not slip through`() {
        fun lights(json: String) = WidgetAction.CallHomeAssistant(
            "light",
            "turn_on",
            null,
            Json.parseToJsonElement(json).jsonObject,
        )
        val oneLight = lights("""{"entity_id": "light.a", "brightness": 10}""")
        assertThat(
            ActionIntents.homeAssistantRoute(
                lights("""{"entity_id": "all", "brightness": 10}"""),
                taps(oneLight.approvalKey!!),
            ),
        )
            .isEqualTo(ActionIntents.HaRoute.CONFIRM)
        assertThat(
            ActionIntents.homeAssistantRoute(
                lights("""{"entity_id": "light.a", "brightness": 255}"""),
                taps(oneLight.approvalKey!!),
            ),
        )
            .isEqualTo(ActionIntents.HaRoute.CONFIRM)
        // The element's entity takes the place of the data's.
        val overridden =
            WidgetAction.CallHomeAssistant(
                "light",
                "turn_on",
                "light.a",
                Json.parseToJsonElement("""{"entity_id": "light.b", "brightness": 10}""").jsonObject,
            )
        assertThat(ActionIntents.homeAssistantRoute(overridden, taps(oneLight.approvalKey!!)))
            .isEqualTo(ActionIntents.HaRoute.DIRECT)
    }

    @Test
    fun `a stepper allowed once runs directly with every other number`() {
        fun heating(json: String) = WidgetAction.CallHomeAssistant(
            "climate",
            "set_temperature",
            "climate.living_room",
            Json.parseToJsonElement(json).jsonObject,
        )
        val approval = heating("""{"temperature": 20.5}""").approvalKey!!
        assertThat(ActionIntents.homeAssistantRoute(heating("""{"temperature": 21}"""), taps(approval)))
            .isEqualTo(ActionIntents.HaRoute.DIRECT)
        // Other data still belongs to the approval.
        val heatingMode = heating("""{"temperature": 21, "hvac_mode": "heat"}""")
        assertThat(ActionIntents.homeAssistantRoute(heatingMode, taps(approval)))
            .isEqualTo(ActionIntents.HaRoute.CONFIRM)
        assertThat(ActionIntents.homeAssistantRoute(heating("""{"temperature": "21"}"""), taps(approval)))
            .isEqualTo(ActionIntents.HaRoute.CONFIRM)
    }

    @Test
    fun `secure calls and calls across domains always ask, whatever is granted`() {
        val unlock = call("lock", "unlock", "lock.front_door")
        val garage = call("homeassistant", "toggle", "cover.garage_door")
        assertThat(unlock.approvalKey).isNull()
        assertThat(garage.approvalKey).isNull()
        val granted = taps("ha-action:lock.unlock@lock.front_door", "ha-action:homeassistant.toggle@cover.garage_door")
        assertThat(ActionIntents.homeAssistantRoute(unlock, granted)).isEqualTo(ActionIntents.HaRoute.CONFIRM)
        assertThat(ActionIntents.homeAssistantRoute(garage, granted)).isEqualTo(ActionIntents.HaRoute.CONFIRM)
    }
}
