package io.github.hazymorning.ginko.ha

import com.google.common.truth.Truth.assertThat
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
}
