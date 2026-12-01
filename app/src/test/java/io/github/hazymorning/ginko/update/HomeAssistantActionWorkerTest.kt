package io.github.hazymorning.ginko.update

import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.ListenableWorker
import androidx.work.testing.TestListenableWorkerBuilder
import com.google.common.truth.Truth.assertThat
import io.github.hazymorning.ginko.R
import io.github.hazymorning.ginko.graph
import io.github.hazymorning.ginko.widget.WidgetAction
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Future
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowToast

/** What a widget tap's work does before it calls Home Assistant, on Robolectric's Android. */
@RunWith(AndroidJUnit4::class)
class HomeAssistantActionWorkerTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun call(domain: String, service: String, entity: String) =
        WidgetAction.CallHomeAssistant(domain, service, entity, JsonObject(emptyMap()))

    /** Waits for [future] on the test's thread, Robolectric's main one, which the app's work also needs. */
    private fun <T> await(future: Future<T>): T {
        while (!future.isDone) shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(10))
        return future.get()
    }

    private fun <T> blocking(block: suspend () -> T): T = await(
        CompletableFuture.supplyAsync {
            runBlocking { block() }
        },
    )

    private fun template(vararg permissions: String): String = blocking {
        val graph = context.graph
        val info = graph.templates.create("Gate", "<p>x</p>")
        graph.templates.grant(info.id, permissions.toSet())
        info.id
    }

    /** Runs the work as WorkManager would. */
    private fun work(templateId: String, action: WidgetAction.CallHomeAssistant, confirmed: Boolean, attempt: Int = 0) =
        await(
            TestListenableWorkerBuilder<HomeAssistantActionWorker>(context)
                .setInputData(HomeAssistantActionWorker.inputOf(7, templateId, action, confirmed))
                .setRunAttemptCount(attempt)
                .build()
                .startWork(),
        )

    private fun permissions(templateId: String) = blocking {
        context.graph.templates.info(templateId)?.permissions.orEmpty()
    }

    @Test
    fun `work that runs again after it was cut off never calls a second time`() {
        val result = work(template(), call("lock", "unlock", "lock.front_door"), confirmed = true, attempt = 1)
        assertThat(result).isEqualTo(ListenableWorker.Result.success())
        assertThat(ShadowToast.getLatestToast()).isNull()
    }

    @Test
    fun `a direct tap whose approval was taken back in the meantime does not run`() {
        work(template(), call("light", "toggle", "light.kitchen"), confirmed = false)
        assertThat(
            ShadowToast.getTextOfLatestToast(),
        ).isEqualTo(context.getString(R.string.hint_action_needs_confirmation))
    }

    @Test
    fun `a direct tap that cannot be checked does not run, and keeps its approval`() {
        val blinds = call("cover", "open_cover", "cover.living_room")
        val approval = blinds.approvalKey!!
        val templateId = template(approval)
        // Home Assistant is not set up here, so the cover's device class cannot be looked up.
        work(templateId, blinds, confirmed = false)
        assertThat(ShadowToast.getTextOfLatestToast()).isEqualTo(context.getString(R.string.hint_action_unchecked))
        assertThat(permissions(templateId)).contains(approval)
    }

    @Test
    fun `a confirmed tap calls Home Assistant`() {
        work(template(), call("lock", "unlock", "lock.front_door"), confirmed = true)
        // Not set up here: the call fails, and says so.
        assertThat(
            ShadowToast.getTextOfLatestToast(),
        ).startsWith(context.getString(R.string.ha_action_failed, "").trim())
    }
}
