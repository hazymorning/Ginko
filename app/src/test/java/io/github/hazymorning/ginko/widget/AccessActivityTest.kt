package io.github.hazymorning.ginko.widget

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.WorkManager
import com.google.common.truth.Truth.assertThat
import io.github.hazymorning.ginko.update.RenderWorker
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf

@RunWith(AndroidJUnit4::class)
class AccessActivityTest {
    private val application = ApplicationProvider.getApplicationContext<Application>()
    private val permission = Manifest.permission.BLUETOOTH_CONNECT

    @Suppress("DEPRECATION")
    private fun answered(answer: Int): AccessActivity {
        val intent = AccessActivity.intent(application, permission)
        val activity = Robolectric.buildActivity(AccessActivity::class.java, intent).setup().get()
        val asked = shadowOf(activity).lastRequestedPermission
        assertThat(asked.requestedPermissions).asList().containsExactly(permission)
        activity.onRequestPermissionsResult(asked.requestCode, asked.requestedPermissions, intArrayOf(answer))
        assertThat(activity.isFinishing).isTrue()
        return activity
    }

    private fun updates(): Int =
        WorkManager.getInstance(application).getWorkInfosByTag(RenderWorker::class.java.name).get().size

    @Test
    fun `access updates the widgets`() {
        val before = updates()
        answered(PackageManager.PERMISSION_GRANTED)
        assertThat(updates()).isEqualTo(before + 1)
    }

    @Test
    fun `where Android does not ask any more, its settings open`() {
        val before = updates()
        val activity = answered(PackageManager.PERMISSION_DENIED)
        assertThat(updates()).isEqualTo(before)
        assertThat(shadowOf(activity).nextStartedActivity.action)
            .isEqualTo(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
    }
}
