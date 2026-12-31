package io.github.hazymorning.ginko.ui

import android.app.Application
import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import io.github.hazymorning.ginko.ui.theme.GinkoTheme
import org.junit.rules.ExternalResource
import org.robolectric.Shadows.shadowOf

/** Shows a part of the app in an activity of its own. */
class ComposeHost : ExternalResource() {
    private var scenario: ActivityScenario<ComponentActivity>? = null

    fun show(content: @Composable () -> Unit) {
        val application: Application = ApplicationProvider.getApplicationContext()
        val host = ComponentName(application, ComponentActivity::class.java)
        shadowOf(application.packageManager).addActivityIfNotPresent(host)
        val launched = ActivityScenario.launch(ComponentActivity::class.java)
        scenario = launched
        launched.onActivity { it.setContent { GinkoTheme { content() } } }
    }

    /** As when another screen or app covers this one while the [action] runs. */
    fun whileCovered(action: () -> Unit) {
        scenario?.moveToState(Lifecycle.State.CREATED)
        action()
        scenario?.moveToState(Lifecycle.State.RESUMED)
    }

    override fun after() {
        scenario?.close()
    }
}
