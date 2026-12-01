package io.github.hazymorning.ginko.widget

import android.Manifest
import android.app.Application
import android.content.Context
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.WorkManager
import androidx.work.WorkQuery
import com.google.common.truth.Truth.assertThat
import io.github.hazymorning.ginko.R
import io.github.hazymorning.ginko.update.HomeAssistantActionWorker
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

/** The question before a Home Assistant action runs, on Robolectric's Android. */
@RunWith(AndroidJUnit4::class)
class HaActionActivityTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private var scenario: ActivityScenario<HaActionActivity>? = null

    private fun ask(domain: String, service: String, entity: String, data: String = "{}") {
        // A normal permission, which Android grants at installation and Robolectric does not.
        shadowOf(context as Application).grantPermissions(Manifest.permission.HIDE_OVERLAY_WINDOWS)
        val action = WidgetAction.CallHomeAssistant(domain, service, entity, Json.parseToJsonElement(data).jsonObject)
        scenario = ActivityScenario.launch(HaActionActivity.intent(context, 7, "template", action))
    }

    private fun text(id: Int) = context.getString(id)

    private fun actionsEnqueued(): Int = WorkManager
        .getInstance(context)
        .getWorkInfos(WorkQuery.fromTags(HomeAssistantActionWorker::class.java.name))
        .get()
        .size

    @After
    fun close() {
        scenario?.close()
    }

    @Test
    fun `a light can be allowed, and runs as one action only after a moment`() {
        compose.mainClock.autoAdvance = false
        ask("light", "toggle", "light.kitchen")
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithText("light.toggle").assertExists()
        compose.onNodeWithText(text(R.string.ha_confirm_entity).format("light.kitchen")).assertExists()
        compose.onNodeWithText(text(R.string.ha_confirm_remember)).assertExists()
        compose.onNodeWithText(text(R.string.ha_confirm_any_temperature)).assertDoesNotExist()
        // The second tap of a double tap on the widget lands here: nothing runs yet.
        compose.onNodeWithText(text(R.string.ha_confirm_run)).assertIsNotEnabled()
        compose.mainClock.advanceTimeBy(600)
        val run = compose.onNodeWithText(text(R.string.ha_confirm_run)).assertIsEnabled()
        run.performClick()
        assertThat(actionsEnqueued()).isEqualTo(1)
    }

    @Test
    fun `allowing a stepper says that it holds for every number`() {
        ask("climate", "set_temperature", "climate.living_room", """{"temperature": 21.5}""")
        compose.onNodeWithText(text(R.string.ha_confirm_data).format("""{"temperature":21.5}""")).assertExists()
        compose.onNodeWithText(text(R.string.ha_confirm_remember)).assertExists()
        compose.onNodeWithText(text(R.string.ha_confirm_any_temperature)).assertExists()
    }

    @Test
    fun `a stepper with anything but a number cannot be allowed`() {
        ask("climate", "set_temperature", "climate.living_room", """{"temperature": "warm"}""")
        compose.onNodeWithText(text(R.string.ha_confirm_not_a_number)).assertExists()
        compose.onNodeWithText(text(R.string.ha_confirm_remember)).assertDoesNotExist()
        compose.onNodeWithText(text(R.string.ha_confirm_any_temperature)).assertDoesNotExist()
    }

    @Test
    fun `a lock asks every time, with the warning right below the action`() {
        ask("lock", "unlock", "lock.front_door")
        compose.onNodeWithText("lock.unlock").assertExists()
        compose.onNodeWithText(text(R.string.ha_confirm_secure)).assertExists()
        compose.onNodeWithText(text(R.string.ha_confirm_remember)).assertDoesNotExist()
    }

    @Test
    fun `a service across domains can never be allowed`() {
        ask("homeassistant", "toggle", "light.kitchen")
        compose.onNodeWithText(text(R.string.ha_confirm_always)).assertExists()
        compose.onNodeWithText(text(R.string.ha_confirm_remember)).assertDoesNotExist()
    }

    @Test
    fun `a cover that cannot be looked up is not offered to be allowed`() {
        // Home Assistant is not set up here, so the cover's device class stays unknown.
        ask("cover", "open_cover", "cover.garage")
        compose.onNodeWithText(text(R.string.ha_confirm_unchecked)).assertExists()
        compose.onNodeWithText(text(R.string.ha_confirm_remember)).assertDoesNotExist()
    }
}
