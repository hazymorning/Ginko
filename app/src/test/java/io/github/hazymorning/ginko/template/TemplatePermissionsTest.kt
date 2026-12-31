package io.github.hazymorning.ginko.template

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class TemplatePermissionsTest {
    private fun action(service: String, vararg entities: String) =
        "ha-action:$service@${entities.sorted().joinToString(",")}"

    @Test
    fun `the source asks for Home Assistant and the actions on its elements, with their targets`() {
        val source = """<div data-action="ha:light.toggle" data-entity="light.a">{{ states('light.a') }}</div>"""
        assertThat(TemplatePermissions.requestedBy(source))
            .containsExactly(TemplatePermissions.HOME_ASSISTANT, action("light.toggle", "light.a"))
        assertThat(TemplatePermissions.requestedBy("""<img src="/ha/api/camera_proxy/camera.door">"""))
            .containsExactly(TemplatePermissions.HOME_ASSISTANT)
        assertThat(TemplatePermissions.requestedBy("<p>Hello</p>")).isEmpty()
    }

    @Test
    fun `the calls on elements come with their targets and data, escaped or not`() {
        val source =
            """<b data-action="ha:light.turn_on" data-data='{"entity_id": ["light.b", "light.a"]}'></b>""" +
                """<b data-action="ha:light.turn_off" data-entity="all" """ +
                """data-data="{&quot;transition&quot;: 2}"></b>""" +
                """<b data-action="ha:light.turn_off" data-data='{"area_id": "kitchen"}'></b>""" +
                """<b data-action="ha:script.morning"></b>"""
        assertThat(TemplatePermissions.requestedBy(source)).containsExactly(
            action("light.turn_on", "light.a", "light.b"),
            """ha-action:light.turn_off@all#{"transition":2}""",
        )
    }

    @Test
    fun `secure actions, covers and actions a script or Jinja sets are never asked for in advance`() {
        val source =
            """<b data-action="ha:lock.unlock" data-entity="lock.door"></b>""" +
                """<b data-action="ha:alarm_control_panel.alarm_disarm" data-entity="alarm_control_panel.home"></b>""" +
                """<b data-action="ha:valve.open_valve" data-entity="valve.water"></b>""" +
                """<b data-action="ha:cover.toggle" data-entity="cover.blinds"></b>""" +
                """<b data-action="ha:homeassistant.toggle" data-entity="cover.garage_door"></b>""" +
                """<b data-action="ha:switch.toggle" data-entity="{{ entities[0] }}"></b>""" +
                """<b data-action="ha:fan.toggle" data-data="not json"></b>""" +
                """<script>tile.dataset.action = 'ha:switch.toggle'</script>"""
        assertThat(TemplatePermissions.requestedBy(source)).containsExactly(TemplatePermissions.HOME_ASSISTANT)
    }

    @Test
    fun `place and weather, events, and Bluetooth devices are permissions of their own`() {
        val weatherSource = "<script>show(widget.weather)</script>"
        val eventsSource = "<script>for (const e of widget.events || []) {}</script>"
        val weather = TemplateFeatures.of(weatherSource)
        val events = TemplateFeatures.of(eventsSource)
        val devices = TemplateFeatures.of("""<b data-widget-value="bluetooth.battery"></b>""")
        assertThat(TemplatePermissions.requestedBy(weatherSource)).containsExactly(TemplatePermissions.LOCATION)
        assertThat(TemplatePermissions.requestedBy("<script>show(widget.location.name)</script>"))
            .containsExactly(TemplatePermissions.LOCATION)
        assertThat(TemplatePermissions.requestedBy(eventsSource)).containsExactly(TemplatePermissions.CALENDAR)
        assertThat(TemplatePermissions.requestedBy("""<b data-widget-value="event"></b>"""))
            .containsExactly(TemplatePermissions.CALENDAR)
        assertThat(TemplatePermissions.requestedBy("<script>show(widget.bluetooth)</script>"))
            .containsExactly(TemplatePermissions.BLUETOOTH)
        assertThat(weather.needsPeriodicUpdates).isTrue()
        assertThat(events.needsPeriodicUpdates).isTrue()

        val none = TemplatePermissions.forRender(emptySet())
        val both = TemplatePermissions.forRender(setOf(TemplatePermissions.LOCATION, TemplatePermissions.CALENDAR))
        assertThat(TemplatePermissions.lacksDataPermission(weather, none)).isTrue()
        assertThat(TemplatePermissions.lacksDataPermission(events, none)).isTrue()
        assertThat(TemplatePermissions.lacksDataPermission(weather, both)).isFalse()
        assertThat(TemplatePermissions.lacksDataPermission(events, both)).isFalse()
        assertThat(TemplatePermissions.lacksDataPermission(devices, both)).isTrue()
        val bluetooth = TemplatePermissions.forRender(setOf(TemplatePermissions.BLUETOOTH))
        assertThat(TemplatePermissions.lacksDataPermission(devices, bluetooth)).isFalse()
        assertThat(TemplatePermissions.lacksDataPermission(TemplateFeatures.of("<p>x</p>"), none)).isFalse()
        assertThat(
            TemplatePermissions.kindOf(TemplatePermissions.LOCATION),
        ).isEqualTo(TemplatePermissions.Kind.Location)
        assertThat(
            TemplatePermissions.kindOf(TemplatePermissions.CALENDAR),
        ).isEqualTo(TemplatePermissions.Kind.Calendar)
        assertThat(
            TemplatePermissions.kindOf(TemplatePermissions.BLUETOOTH),
        ).isEqualTo(TemplatePermissions.Kind.Bluetooth)
        val data = setOf(TemplatePermissions.LOCATION, TemplatePermissions.CALENDAR, TemplatePermissions.BLUETOOTH)
        assertThat(TemplatePermissions.keptOnReload(data)).isEmpty()
    }

    @Test
    fun `values from other apps are a permission of their own`() {
        val element = """<b data-widget-value="values.test"></b>"""
        for (source in listOf(element, "<script>show(widget.values.test)</script>")) {
            val features = TemplateFeatures.of(source)
            assertThat(TemplatePermissions.requestedBy(source)).containsExactly(TemplatePermissions.VALUES)
            val others = TemplatePermissions.forRender(
                setOf(TemplatePermissions.LOCATION, TemplatePermissions.CALENDAR),
            )
            assertThat(TemplatePermissions.lacksDataPermission(features, others)).isTrue()
            val values = TemplatePermissions.forRender(setOf(TemplatePermissions.VALUES))
            assertThat(TemplatePermissions.lacksDataPermission(features, values)).isFalse()
        }
        assertThat(TemplatePermissions.kindOf(TemplatePermissions.VALUES)).isEqualTo(TemplatePermissions.Kind.Values)
        assertThat(TemplatePermissions.keptOnReload(setOf(TemplatePermissions.VALUES))).isEmpty()
    }

    @Test
    fun `what Android tells every app takes no permission`() {
        val source = """<b data-widget-value="storage"></b><script>show(widget.network, widget.sound)</script>"""
        assertThat(TemplatePermissions.requestedBy(source)).isEmpty()
        val none = TemplatePermissions.forRender(emptySet())
        assertThat(none.data).containsExactly(DataKind.STORAGE, DataKind.NETWORK, DataKind.SOUND)
        assertThat(TemplatePermissions.lacksDataPermission(TemplateFeatures.of(source), none)).isFalse()
    }

    @Test
    fun `Home Assistant is used only with the permission, and only required Home Assistant blocks a template`() {
        val optionalSource = """<meta name="widget-home-assistant" content="optional"><template>{{ 1 }}</template>"""
        val optional = TemplateFeatures.of(optionalSource)
        val required = TemplateFeatures.of("<p>{{ 1 }}</p>")
        val none = TemplatePermissions.forRender(emptySet())
        val granted = TemplatePermissions.forRender(setOf(TemplatePermissions.HOME_ASSISTANT))
        assertThat(TemplatePermissions.lacksDataPermission(optional, none)).isFalse()
        assertThat(TemplatePermissions.lacksDataPermission(required, none)).isTrue()
        assertThat(TemplatePermissions.rendersWithHomeAssistant(optional, none)).isFalse()
        assertThat(TemplatePermissions.rendersWithHomeAssistant(optional, granted)).isTrue()
        assertThat(TemplatePermissions.rendersWithHomeAssistant(required, none)).isFalse()
        assertThat(TemplatePermissions.rendersWithHomeAssistant(required, granted)).isTrue()
        assertThat(TemplatePermissions.rendersWithHomeAssistant(TemplateFeatures.of("<p>x</p>"), granted)).isFalse()
        assertThat(TemplatePermissions.requestedBy(optionalSource)).containsExactly(TemplatePermissions.HOME_ASSISTANT)
        val withWeather =
            TemplateFeatures.of(
                """<meta name="widget-home-assistant" content="optional">{{ 1 }}<script>widget.weather</script>""",
            )
        assertThat(TemplatePermissions.lacksDataPermission(withWeather, granted)).isTrue()
    }

    @Test
    fun `only well-formed hosts reach the page`() {
        val granted =
            setOf(
                TemplatePermissions.HOME_ASSISTANT,
                TemplatePermissions.internet("api.example.com"),
                TemplatePermissions.internet("cdn.example.com:8443"),
                TemplatePermissions.internet("evil.example; script-src *"),
                action("light.toggle", "light.a"),
            )
        val permissions = TemplatePermissions.forRender(granted)
        assertThat(permissions.internetHosts).containsExactly("api.example.com", "cdn.example.com:8443")
        assertThat(permissions.homeAssistant).isTrue()
    }

    @Test
    fun `a reloaded template keeps only reading Home Assistant`() {
        val granted =
            setOf(
                TemplatePermissions.HOME_ASSISTANT,
                TemplatePermissions.internet("api.example.com"),
                action("light.toggle", "light.a"),
            )
        assertThat(TemplatePermissions.keptOnReload(granted)).containsExactly(TemplatePermissions.HOME_ASSISTANT)
    }

    @Test
    fun `permissions are told apart for display`() {
        assertThat(TemplatePermissions.kindOf(TemplatePermissions.HOME_ASSISTANT))
            .isEqualTo(TemplatePermissions.Kind.HomeAssistant)
        assertThat(TemplatePermissions.kindOf(TemplatePermissions.internet("Api.Example.com")))
            .isEqualTo(TemplatePermissions.Kind.Internet("api.example.com"))
        assertThat(TemplatePermissions.kindOf(action("light.toggle", "light.b", "light.a")))
            .isEqualTo(HaActionPolicy.Approval("light.toggle", listOf("light.a", "light.b"), null))
        assertThat(TemplatePermissions.kindOf("ha-action:script.morning")).isNull()
        assertThat(TemplatePermissions.kindOf("something")).isNull()
    }

    @Test
    fun `both buttons of a stepper ask for one approval, for every number`() {
        val source =
            """<b data-action="ha:climate.set_temperature" data-entity="climate.living_room" """ +
                """data-data='{"temperature": 21.5}'></b>""" +
                """<b data-action="ha:climate.set_temperature" data-entity="climate.living_room" """ +
                """data-data='{"temperature": 22}'></b>"""
        assertThat(TemplatePermissions.requestedBy(source))
            .containsExactly("""ha-action:climate.set_temperature@climate.living_room#{"temperature":"*"}""")
    }

    @Test
    fun `permissions are listed by kind, then alphabetically`() {
        val listed =
            TemplatePermissions.ordered(
                listOf(
                    action("switch.toggle", "switch.a"),
                    "something",
                    TemplatePermissions.internet("cdn.example.com"),
                    TemplatePermissions.VALUES,
                    TemplatePermissions.BLUETOOTH,
                    TemplatePermissions.CALENDAR,
                    action("light.toggle", "light.a"),
                    TemplatePermissions.internet("api.example.com"),
                    TemplatePermissions.LOCATION,
                    TemplatePermissions.HOME_ASSISTANT,
                ),
            )
        assertThat(listed)
            .containsExactly(
                TemplatePermissions.HOME_ASSISTANT,
                TemplatePermissions.LOCATION,
                TemplatePermissions.CALENDAR,
                TemplatePermissions.BLUETOOTH,
                TemplatePermissions.VALUES,
                TemplatePermissions.internet("api.example.com"),
                TemplatePermissions.internet("cdn.example.com"),
                action("light.toggle", "light.a"),
                action("switch.toggle", "switch.a"),
                "something",
            ).inOrder()
    }
}
