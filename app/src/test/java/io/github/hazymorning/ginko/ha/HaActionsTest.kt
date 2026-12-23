package io.github.hazymorning.ginko.ha

import com.google.common.truth.Truth.assertThat
import java.net.Proxy
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Test

class HaActionsTest {
    private val server = MockWebServer().apply { start() }
    private val home = HaConnection(server.url("/"), "secret-token")
    private val actions = HaActions(HaClient(HaHttp(OkHttpClient.Builder().proxy(Proxy.NO_PROXY).build())))

    private fun data(json: String): JsonObject = Json.parseToJsonElement(json).jsonObject

    private fun answer(vararg bodies: String) = bodies.forEach { server.enqueue(MockResponse(body = it)) }

    private fun call(service: String, json: String): HaResult<Unit> = runBlocking {
        actions.call(home, service.substringBefore('.'), service.substringAfter('.'), data(json))
    }

    private fun requests(): List<RecordedRequest> =
        generateSequence { server.takeRequest(0, TimeUnit.MILLISECONDS) }.toList()

    @After
    fun stop() = server.close()

    @Test
    fun `lights that are on become the scene, right before all of them go off`() {
        answer("""["light.kitchen", "light.sofa"]""", "[]", "[]")
        assertThat(call("light.turn_off", """{"entity_id": "all"}""")).isEqualTo(HaResult.Ok(Unit))
        val requests = requests()
        assertThat(requests.map { it.target })
            .containsExactly("/api/template", "/api/services/scene/create", "/api/services/light/turn_off")
            .inOrder()
        val sent = requests.map { data(it.body!!.utf8()) }
        assertThat(sent[0]["template"]?.jsonPrimitive?.content).isEqualTo(HaActions.LIGHTS_ON)
        assertThat(sent[1]).isEqualTo(
            data("""{"scene_id": "ginko_lights_before", "snapshot_entities": ["light.kitchen", "light.sofa"]}"""),
        )
        assertThat(sent[2]).isEqualTo(data("""{"entity_id": "all"}"""))
        assertThat(HomeAssistant.LIGHTS_BEFORE_SCENE).isEqualTo("scene.ginko_lights_before")
    }

    @Test
    fun `with no light on, the scene of the last time stays`() {
        answer("[]", "[]")
        call("light.turn_off", """{"entity_id": "all", "transition": 2}""")
        assertThat(requests().map { it.target })
            .containsExactly("/api/template", "/api/services/light/turn_off")
            .inOrder()
    }

    @Test
    fun `the lights go off also when Home Assistant cannot say or keep which were on`() {
        server.enqueue(MockResponse(code = 500, body = "oops"))
        answer("[]")
        assertThat(call("light.turn_off", """{"entity_id": "all"}""")).isEqualTo(HaResult.Ok(Unit))
        assertThat(requests().map { it.target })
            .containsExactly("/api/template", "/api/services/light/turn_off")
            .inOrder()

        answer("""["light.kitchen"]""")
        server.enqueue(MockResponse(code = 400, body = "{}"))
        answer("[]")
        assertThat(call("light.turn_off", """{"entity_id": "all"}""")).isEqualTo(HaResult.Ok(Unit))
        assertThat(requests().map { it.target })
            .containsExactly("/api/template", "/api/services/scene/create", "/api/services/light/turn_off")
            .inOrder()
    }

    @Test
    fun `other calls go to Home Assistant as they are`() {
        answer("[]", "[]", "[]")
        call("light.turn_off", """{"entity_id": "light.kitchen,light.sofa"}""")
        call("light.toggle", """{"entity_id": "all"}""")
        call("scene.turn_on", """{"entity_id": "scene.ginko_lights_before"}""")
        assertThat(requests().map { it.target })
            .containsExactly(
                "/api/services/light/turn_off",
                "/api/services/light/toggle",
                "/api/services/scene/turn_on",
            ).inOrder()
    }

    @Test
    fun `only light turn_off on all and nothing else is all lights off`() {
        fun allOff(service: String, json: String) =
            HaActions.turnsOffAllLights(service.substringBefore('.'), service.substringAfter('.'), data(json))
        assertThat(allOff("light.turn_off", """{"entity_id": "all"}""")).isTrue()
        assertThat(allOff("light.turn_off", """{"entity_id": " ALL ", "transition": 2}""")).isTrue()
        assertThat(allOff("light.turn_off", """{"entity_id": "light.kitchen"}""")).isFalse()
        assertThat(allOff("light.turn_off", """{"entity_id": "all", "area_id": "kitchen"}""")).isFalse()
        assertThat(allOff("light.turn_off", """{"area_id": "kitchen"}""")).isFalse()
        assertThat(allOff("light.turn_off", "{}")).isFalse()
        assertThat(allOff("light.turn_on", """{"entity_id": "all"}""")).isFalse()
        assertThat(allOff("light.toggle", """{"entity_id": "all"}""")).isFalse()
        assertThat(allOff("switch.turn_off", """{"entity_id": "all"}""")).isFalse()
    }

    @Test
    fun `only light ids from the answer reach the scene`() {
        assertThat(HaActions.lightsOf("""["light.a", "switch.b", 3, "light.a", "light.c"]"""))
            .containsExactly("light.a", "light.c")
            .inOrder()
        assertThat(HaActions.lightsOf("not json")).isEmpty()
        assertThat(HaActions.lightsOf("""{"light.a": "on"}""")).isEmpty()
    }
}
