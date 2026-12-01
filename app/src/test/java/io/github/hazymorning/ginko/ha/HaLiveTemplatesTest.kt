package io.github.hazymorning.ginko.ha

import com.google.common.truth.Truth.assertThat
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Test

class HaLiveTemplatesTest {
    @Test
    fun `a subscription sends the Jinja the REST render sends, with the variables of the whole template`() {
        val template =
            """<div data-entity="sensor.temp"></div><template>{{ states(entities[0]) }}</template><script>run()</script>"""
        val fields = checkNotNull(HaLiveTemplates.subscription(template))
        assertThat(fields.keys).containsExactly("template", "report_errors", "variables")
        assertThat(fields["template"])
            .isEqualTo(JsonPrimitive("|{% autoescape true %}{{ states(entities[0]) }}{% endautoescape %}|"))
        assertThat(fields["template"]).isEqualTo(JsonPrimitive(checkNotNull(JinjaRegion.of(template)).request))
        assertThat(fields["report_errors"]).isEqualTo(JsonPrimitive(true))
        assertThat(fields["variables"].toString()).isEqualTo("""{"entities":["sensor.temp"]}""")
    }

    @Test
    fun `a template without Jinja gets no subscription`() {
        assertThat(HaLiveTemplates.subscription("""<p data-entity="sensor.temp">{ no Jinja }</p>""")).isNull()
    }
}
