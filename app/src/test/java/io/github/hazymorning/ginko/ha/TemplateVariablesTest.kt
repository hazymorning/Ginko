package io.github.hazymorning.ginko.ha

import com.google.common.truth.Truth.assertThat
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Test

class TemplateVariablesTest {
    private val template =
        """<div data-entity="sensor.temp"></div><i data-entity="light.a"></i>""" +
            "<template>{{ states(entities[0]) if entities else none }}</template>"

    @Test
    fun `every template gets its entities, also an empty list`() {
        assertThat(TemplateVariables.of(template).toString()).isEqualTo("""{"entities":["sensor.temp","light.a"]}""")
        assertThat(TemplateVariables.of("{{ 1 }}").toString()).isEqualTo("""{"entities":[]}""")
    }

    @Test
    fun `the REST render and the live subscription pass the same variables`() {
        val variables = TemplateVariables.of(template)
        val body = HaClient.templateBody("{{ 1 }}", variables)
        assertThat(body["template"]).isEqualTo(JsonPrimitive("{{ 1 }}"))
        assertThat(body["variables"]).isEqualTo(variables)
        assertThat(HaClient.templateBody("{{ 1 }}", variables = null).keys).containsExactly("template")
        val fields = checkNotNull(HaLiveTemplates.subscription(template))
        assertThat(fields["template"]).isEqualTo(JsonPrimitive(checkNotNull(JinjaRegion.of(template)).request))
        assertThat(fields["report_errors"]).isEqualTo(JsonPrimitive(true))
        assertThat(fields["variables"]).isEqualTo(variables)
    }
}
