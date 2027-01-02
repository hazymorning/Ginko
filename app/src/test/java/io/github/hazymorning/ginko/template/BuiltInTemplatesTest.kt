package io.github.hazymorning.ginko.template

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import io.github.hazymorning.ginko.ha.JinjaRegion
import java.io.File
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Test

class BuiltInTemplatesTest {
    private val sources =
        File("src/main/assets/templates").listFiles { file -> file.extension == "html" }!!
            .associate { it.name to it.readText() }
    private val home = sources.getValue("home.html")

    @Test
    fun `no web address is built into a template`() {
        // The built-ins and the blank one.
        assertThat(sources).hasSize(BuiltInTemplate.entries.size + 1)
        for ((name, source) in sources) assertWithMessage(name).that(source).doesNotContainMatch("https?:")
    }

    @Test
    fun `no template has to be drawn again every minute`() {
        for ((name, source) in sources) {
            assertWithMessage(name).that(TemplateFeatures.of(source).refreshMinutes ?: 5).isAtLeast(5)
        }
    }

    @Test
    fun `every template gets the data it shows`() {
        val data = sources.mapValues { (_, source) -> TemplateFeatures.of(source).data }
        assertThat(data).containsExactlyEntriesIn(
            mapOf(
                "weather.html" to setOf(DataKind.LOCATION),
                "next.html" to setOf(DataKind.CALENDAR),
                "tiles.html" to setOf(DataKind.LOCATION),
                "home.html" to emptySet(),
                "skeleton.html" to emptySet(),
            ),
        )
    }

    @Test
    fun `copies that kept no origin are recognized`() {
        for (builtIn in BuiltInTemplate.entries) {
            val source = sources.getValue(builtIn.assetPath.removePrefix("templates/"))
            assertThat(BuiltInTemplate.recognize(source)).isEqualTo(builtIn)
        }
    }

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
        assertThat(features.homeAssistantImages).isTrue()
        assertThat(TemplateFeatures.entities(home)).isEmpty()
    }
}
