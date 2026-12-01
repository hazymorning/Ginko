package io.github.hazymorning.ginko.widget

import com.google.common.truth.Truth.assertThat
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Test

class ActionParserTest {
    private fun parse(vararg data: Pair<String, String>) = ActionParser.parse(mapOf(*data))

    private fun valid(vararg data: Pair<String, String>) = (parse(*data) as ParsedAction.Valid).action

    private fun problem(vararg data: Pair<String, String>) = (parse(*data) as ParsedAction.Invalid).problem

    @Test
    fun `app and url keep everything after the first colon`() {
        assertThat(valid("action" to "app:com.whatsapp")).isEqualTo(WidgetAction.OpenApp("com.whatsapp"))
        assertThat(valid("action" to "url:https://example.com/a?b=c:d"))
            .isEqualTo(WidgetAction.OpenUri("https://example.com/a?b=c:d"))
        assertThat(valid("action" to "url:tel:+491234")).isEqualTo(WidgetAction.OpenUri("tel:+491234"))
        assertThat(valid("action" to "url:sms:")).isEqualTo(WidgetAction.OpenUri("sms:"))
    }

    @Test
    fun `roles open the default app for calls, messages, the camera and the browser`() {
        assertThat(valid("action" to "app:@phone")).isEqualTo(WidgetAction.OpenDefaultApp(AppRole.PHONE))
        assertThat(valid("action" to "app:@messages")).isEqualTo(WidgetAction.OpenDefaultApp(AppRole.MESSAGES))
        assertThat(valid("action" to "app:@camera")).isEqualTo(WidgetAction.OpenDefaultApp(AppRole.CAMERA))
        assertThat(valid("action" to " app: @browser ")).isEqualTo(WidgetAction.OpenDefaultApp(AppRole.BROWSER))
        assertThat(AppRole.entries.map { it.key }).containsExactly("phone", "messages", "camera", "browser").inOrder()
    }

    @Test
    fun `unknown roles are a problem of their own`() {
        assertThat(problem("action" to "app:@fax")).isEqualTo(ActionProblem.UnknownAppRole("fax"))
        assertThat(problem("action" to "app:@Phone")).isEqualTo(ActionProblem.UnknownAppRole("Phone"))
        assertThat(problem("action" to "app:@")).isEqualTo(ActionProblem.UnknownAppRole(""))
        assertThat(problem("action" to "app:@phone call")).isEqualTo(ActionProblem.MissingTarget)
        val long = problem("action" to "app:@" + "x".repeat(200)) as ActionProblem.UnknownAppRole
        assertThat(long.name).hasLength(80)
        // Without "@" it stays a package name.
        assertThat(valid("action" to "app:phone")).isEqualTo(WidgetAction.OpenApp("phone"))
    }

    @Test
    fun `links need a scheme and apps a package`() {
        assertThat(problem("action" to "url:example.com")).isEqualTo(ActionProblem.UriWithoutScheme)
        assertThat(problem("action" to "url:")).isEqualTo(ActionProblem.MissingTarget)
        assertThat(problem("action" to "app:")).isEqualTo(ActionProblem.MissingTarget)
        assertThat(problem("action" to "app:com.example app")).isEqualTo(ActionProblem.MissingTarget)
    }

    @Test
    fun `oversized actions are rejected before they reach intents or work data`() {
        val data = "{\"text\":\"" + "é".repeat(ActionParser.MAX_ACTION_BYTES / 2) + "\"}"
        assertThat(problem("action" to "ha:light.turn_on", "data" to data))
            .isEqualTo(ActionProblem.TooLarge(ActionParser.MAX_ACTION_BYTES))
        val atLimit = "x".repeat(ActionParser.MAX_ACTION_BYTES - "app:".length)
        assertThat(valid("action" to "app:$atLimit")).isEqualTo(WidgetAction.OpenApp(atLimit))
        // Control characters are short in the attribute but take six bytes once serialized again.
        val controls = "{\"t\":\"" + "\u0001".repeat(ActionParser.MAX_ACTION_BYTES / 4) + "\"}"
        assertThat(problem("action" to "ha:light.turn_on", "data" to controls))
            .isEqualTo(ActionProblem.TooLarge(ActionParser.MAX_ACTION_BYTES))
        // Unrelated data attributes of the element do not count.
        assertThat(valid("action" to "refresh", "label" to "x".repeat(10_000))).isEqualTo(WidgetAction.Refresh)
    }

    @Test
    fun `hints show long actions shortened`() {
        val invalid = parse("action" to "open:" + "x".repeat(200)) as ParsedAction.Invalid
        assertThat(invalid.raw).hasLength(80)
        assertThat(invalid.raw).endsWith("…")
    }

    @Test
    fun `file URIs are rejected for links and intent data`() {
        assertThat(parse("action" to "url:file:///sdcard/x.html")).isEqualTo(
            ParsedAction.Invalid("url:file:///sdcard/x.html", ActionProblem.FileUri),
        )
        assertThat(parse("action" to "url:FILE:///x").let { (it as ParsedAction.Invalid).problem })
            .isEqualTo(ActionProblem.FileUri)
        val intent =
            parse(
                "action" to "intent",
                "intentAction" to "android.intent.action.VIEW",
                "intentData" to " file:///x",
            )
        assertThat((intent as ParsedAction.Invalid).problem).isEqualTo(ActionProblem.FileUri)
    }

    @Test
    fun `unknown and empty actions are reported`() {
        assertThat(problem("action" to "open:x")).isEqualTo(ActionProblem.UnknownType("open:x"))
        assertThat(problem("action" to "")).isEqualTo(ActionProblem.UnknownType(""))
        assertThat(problem("action" to "Refresh")).isEqualTo(ActionProblem.UnknownType("Refresh"))
    }

    @Test
    fun `intent reads all attributes and typed extras`() {
        val action =
            valid(
                "action" to "intent",
                "intentAction" to "android.intent.action.VIEW",
                "intentData" to "geo:0,0?q=Berlin",
                "intentPackage" to "com.example",
                "intentClass" to ".MainActivity",
                "intentExtras" to """{"text":"hi","count":3,"big":4000000000,"ratio":0.5,"on":true}""",
            )
        assertThat(action)
            .isEqualTo(
                WidgetAction.SendIntent(
                    action = "android.intent.action.VIEW",
                    data = "geo:0,0?q=Berlin",
                    packageName = "com.example",
                    className = "com.example.MainActivity",
                    extras =
                        mapOf(
                            "text" to IntentExtra.Text("hi"),
                            "count" to IntentExtra.Whole(3),
                            "big" to IntentExtra.Whole(4_000_000_000),
                            "ratio" to IntentExtra.Decimal(0.5),
                            "on" to IntentExtra.Flag(true),
                        ),
                ),
            )
    }

    @Test
    fun `numeric strings stay strings`() {
        val action = valid("action" to "intent", "intentAction" to "a", "intentExtras" to """{"n":"42"}""")
        assertThat((action as WidgetAction.SendIntent).extras).containsExactly("n", IntentExtra.Text("42"))
    }

    @Test
    fun `intent problems`() {
        assertThat(problem("action" to "intent")).isEqualTo(ActionProblem.MissingIntentAction)
        assertThat(problem("action" to "intent", "intentAction" to "a", "intentClass" to "C"))
            .isEqualTo(ActionProblem.ClassWithoutPackage)
        assertThat(problem("action" to "intent", "intentAction" to "a", "intentExtras" to """{"x":[1]}"""))
            .isEqualTo(ActionProblem.InvalidJson("data-intent-extras"))
        assertThat(problem("action" to "intent", "intentAction" to "a", "intentExtras" to """{"x":null}"""))
            .isEqualTo(ActionProblem.InvalidJson("data-intent-extras"))
        assertThat(problem("action" to "intent", "intentAction" to "a", "intentExtras" to "not json"))
            .isEqualTo(ActionProblem.InvalidJson("data-intent-extras"))
    }

    @Test
    fun `home assistant service with entity and data`() {
        val action =
            valid("action" to "ha:light.turn_on", "entity" to "light.kitchen", "data" to """{"brightness":120}""")
        assertThat(action)
            .isEqualTo(
                WidgetAction.CallHomeAssistant(
                    domain = "light",
                    service = "turn_on",
                    entityId = "light.kitchen",
                    data = kotlinx.serialization.json.JsonObject(mapOf("brightness" to JsonPrimitive(120))),
                ),
            )
        assertThat(problem("action" to "ha:light")).isEqualTo(ActionProblem.InvalidHomeAssistantService)
        assertThat(problem("action" to "ha:light.toggle", "data" to "[1]"))
            .isEqualTo(ActionProblem.InvalidJson("data-data"))
    }

    @Test
    fun `home assistant targets other than ids are a problem, so no call acts on something unseen`() {
        val invalid = ActionProblem.InvalidHomeAssistantTarget
        assertThat(problem("action" to "ha:switch.toggle", "data" to """{"entity_id": {"switch.garage": 0}}"""))
            .isEqualTo(invalid)
        assertThat(problem("action" to "ha:light.toggle", "entity" to "area:kitchen")).isEqualTo(invalid)
        assertThat(problem("action" to "ha:light.toggle", "data" to """{"target": {"area_id": ["a", 1]}}"""))
            .isEqualTo(invalid)
        assertThat(
            valid("action" to "ha:light.turn_off", "entity" to "all"),
        ).isInstanceOf(WidgetAction.CallHomeAssistant::class.java)
    }
}
