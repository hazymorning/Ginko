package io.github.hazymorning.ginko.template

import com.google.common.truth.Truth.assertThat
import io.github.hazymorning.ginko.ha.JinjaRegion
import java.io.File
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Test

/** What the app relies on in the Smart Home card it ships. */
class BuiltInTemplatesTest {
    private val home = File("src/main/assets/templates/home.html").readText()

    @Test
    fun `Home Assistant gets only the card's data part`() {
        val region = JinjaRegion.of(home)!!.region
        assertThat(region.trimStart()).startsWith("{%- set gone")
        assertThat(region).doesNotContain("<script")
        assertThat(region).doesNotContain("</template>")
    }

    @Test
    fun `the first tile turns all lights off without asking from the start`() {
        val allOff = HaActionPolicy.approvalKey(
            "light",
            "turn_off",
            JsonObject(mapOf("entity_id" to JsonPrimitive("all"))),
        )
        assertThat(TemplatePermissions.requestedBy(home)).containsExactly(TemplatePermissions.HOME_ASSISTANT, allOff)
    }

    @Test
    fun `the card works without Home Assistant and follows it while it is there`() {
        val features = TemplateFeatures.of(home)
        assertThat(features.homeAssistantOptional).isTrue()
        assertThat(features.needsPeriodicUpdates).isTrue()
        assertThat(features.usesLocation).isFalse()
        assertThat(features.usesCalendar).isFalse()
        assertThat(TemplateFeatures.entities(home)).isEmpty()
    }
}
