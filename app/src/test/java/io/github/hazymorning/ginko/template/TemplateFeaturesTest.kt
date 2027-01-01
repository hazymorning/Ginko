package io.github.hazymorning.ginko.template

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class TemplateFeaturesTest {
    @Test
    fun `refresh is at least a minute and rounded to whole minutes`() {
        assertThat(TemplateFeatures.refreshMinutes("60")).isEqualTo(1)
        assertThat(TemplateFeatures.refreshMinutes("10")).isEqualTo(1)
        assertThat(TemplateFeatures.refreshMinutes("89")).isEqualTo(1)
        assertThat(TemplateFeatures.refreshMinutes("90")).isEqualTo(2)
        assertThat(TemplateFeatures.refreshMinutes("300")).isEqualTo(5)
        assertThat(TemplateFeatures.refreshMinutes("0")).isNull()
        assertThat(TemplateFeatures.refreshMinutes("-60")).isNull()
        assertThat(TemplateFeatures.refreshMinutes("soon")).isNull()
    }

    @Test
    fun `home assistant images are found`() {
        val features = TemplateFeatures.of(
            """<img src="/ha/api/camera_proxy/camera.door"><b data-action="ha:light.toggle"></b>""",
        )
        assertThat(features.homeAssistant).isFalse()
        assertThat(features.homeAssistantImages).isTrue()
    }

    @Test
    fun `meta tags in any attribute order, quoting and case`() {
        val features =
            TemplateFeatures.of(
                """<META content='120' NAME="widget-refresh"><meta name=widget-async/><p>Hello</p>""",
            )
        assertThat(features.refreshMinutes).isEqualTo(2)
        assertThat(features.async).isTrue()
        assertThat(features.invalidRefresh).isNull()
    }

    @Test
    fun `a meta tag ends at the first closing bracket and counts only with one`() {
        assertThat(TemplateFeatures.of("<meta <meta name=widget-async>").async).isTrue()
        assertThat(TemplateFeatures.of("<metadata name=widget-async>").async).isFalse()
        assertThat(TemplateFeatures.of("<meta name=widget-async").async).isFalse()
    }

    @Test(timeout = 10_000)
    fun `meta tags without an end hold nothing up`() {
        assertThat(TemplateFeatures.of("<meta ".repeat(200_000)).async).isFalse()
    }

    @Test
    fun `without meta tags nothing is periodic`() {
        val features = TemplateFeatures.of("<meta charset=\"utf-8\"><p>static</p>")
        assertThat(features.refreshMinutes).isNull()
        assertThat(features.async).isFalse()
        assertThat(features.needsPeriodicUpdates).isFalse()
    }

    @Test
    fun `unreadable refresh values are reported`() {
        val features = TemplateFeatures.of("""<meta name="widget-refresh" content="often">""")
        assertThat(features.refreshMinutes).isNull()
        assertThat(features.invalidRefresh).isEqualTo("often")
    }

    @Test
    fun `home assistant can be optional`() {
        val optional = TemplateFeatures.of("""<meta name="widget-home-assistant" content="optional"><p>{{ 1 }}</p>""")
        assertThat(optional.homeAssistantOptional).isTrue()
        assertThat(optional.homeAssistant).isTrue()
        assertThat(optional.needsPeriodicUpdates).isTrue()
        assertThat(
            TemplateFeatures.of("""<META CONTENT=' Optional ' Name=widget-home-assistant/>""").homeAssistantOptional,
        ).isTrue()
        assertThat(
            TemplateFeatures.of("""<meta name="widget-home-assistant" content="required">""").homeAssistantOptional,
        ).isFalse()
        assertThat(TemplateFeatures.of("""<meta name="widget-home-assistant">""").homeAssistantOptional).isFalse()
        assertThat(TemplateFeatures.of("""<meta name="widget-async" content="optional">""").homeAssistantOptional)
            .isFalse()
        assertThat(TemplateFeatures.of("{{ 1 }}").homeAssistantOptional).isFalse()
    }

    @Test
    fun `entities are the literal data-entity ids, each once, in source order`() {
        val source =
            """
            <div data-entity="sensor.living_room_temperature"></div>
            <b data-action="ha:light.toggle" DATA-ENTITY='light.kitchen'></b>
            <i data-entity=switch.pump_2></i>
            <i data-entity="sensor.living_room_temperature"></i>
            <i data-entity="{{ entity }}"></i>
            <i data-entity="light.{{ name }}"></i>
            <i data-entity="Light.Kitchen"></i>
            <i data-entity="light"></i>
            <i data-entity=""></i>
            <i data-entity-id="sensor.other"></i>
            <i xdata-entity="sensor.other"></i>
            <i data-entity = " cover.blinds "></i>
            """.trimIndent()
        assertThat(TemplateFeatures.entities(source))
            .containsExactly("sensor.living_room_temperature", "light.kitchen", "switch.pump_2", "cover.blinds")
            .inOrder()
        assertThat(TemplateFeatures.entities("<p>{{ states('sun.sun') }}</p>")).isEmpty()
    }

    @Test
    fun `values say what a template needs`() {
        val clock = TemplateFeatures.of("""<b data-widget-value="time"></b><i data-widget-value='battery'></i>""")
        assertThat(clock.values).containsExactly(WidgetValue.TIME, WidgetValue.BATTERY)
        assertThat(clock.needsPeriodicUpdates).isTrue()
        assertThat(clock.data).isEmpty()
        assertThat(TemplateFeatures.of("""<b data-widget-value="weather.temperature"></b>""").data)
            .containsExactly(DataKind.LOCATION)
        assertThat(TemplateFeatures.of("<b data-widget-value=event.title></b>").data).containsExactly(DataKind.CALENDAR)
    }

    @Test
    fun `elements name the values from other apps they show, and a script can read them all`() {
        val elements =
            TemplateFeatures.of(
                """<b data-widget-value="values.test"></b><b data-widget-value='values.Living &amp; dining room'></b>""",
            )
        assertThat(elements.data).containsExactly(DataKind.VALUES)
        assertThat(elements.receivedValues).containsExactly("test", "living_dining_room")
        assertThat(elements.unknownValues).isEmpty()
        assertThat(elements.showsReceived("test")).isTrue()
        assertThat(elements.showsReceived("other")).isFalse()

        val script = TemplateFeatures.of("<script>show(widget.values.test)</script>")
        assertThat(script.data).containsExactly(DataKind.VALUES)
        assertThat(script.receivedValues).isEmpty()
        assertThat(script.showsReceived("other")).isTrue()
        assertThat(TemplateFeatures.of("<b data-widget-value=time></b>").showsReceived("time")).isFalse()
    }

    @Test
    fun `values from other apps update a widget when they come, not every few minutes`() {
        val source = """<b data-widget-value="values.test"></b><script>show(widget.values)</script>"""
        assertThat(TemplateFeatures.of(source).needsPeriodicUpdates).isFalse()
        assertThat(TemplateFeatures.of("""$source<b data-widget-value="time"></b>""").needsPeriodicUpdates).isTrue()
        assertThat(TemplateFeatures.of("$source<script>show(widget.sound)</script>").needsPeriodicUpdates).isTrue()
    }

    @Test
    fun `the source names the data a template gets`() {
        val source = "<script>show(widget.bluetooth, widget.storage, widget.network, widget.sound)</script>"
        val features = TemplateFeatures.of(source)
        assertThat(features.data)
            .containsExactly(DataKind.BLUETOOTH, DataKind.STORAGE, DataKind.NETWORK, DataKind.SOUND)
        assertThat(features.needsPeriodicUpdates).isTrue()
        assertThat(TemplateFeatures.of("<script>show(widget.battery)</script>").needsPeriodicUpdates).isFalse()
    }

    @Test
    fun `unknown values are reported, those of Home Assistant are not`() {
        val features =
            TemplateFeatures.of(
                """<b data-widget-value="tide"></b><b data-widget-value="{{ 'time' }}"></b>""" +
                    """<b data-widget-value="values.{{ name }}"></b><b data-widget-value="values."></b>""",
            )
        assertThat(features.values).isEmpty()
        assertThat(features.receivedValues).isEmpty()
        assertThat(features.unknownValues).containsExactly("tide", "values.")
    }

    @Test
    fun `theme and home assistant markers`() {
        assertThat(TemplateFeatures.of("color: var(--sys-primary)").themed).isTrue()
        assertThat(TemplateFeatures.of("@media (prefers-color-scheme: dark) {}").themed).isTrue()
        assertThat(TemplateFeatures.of("if (widget.dark) {}").themed).isTrue()
        assertThat(TemplateFeatures.of("""<meta name="color-scheme" content="light dark">""").themed).isTrue()
        assertThat(TemplateFeatures.of("body { color: red }").themed).isFalse()
        assertThat(TemplateFeatures.of("{{ states('sun.sun') }}").homeAssistant).isTrue()
        assertThat(TemplateFeatures.of("{% if true %}x{% endif %}").needsPeriodicUpdates).isTrue()
        assertThat(TemplateFeatures.of("a { b: c }").homeAssistant).isFalse()
    }
}
