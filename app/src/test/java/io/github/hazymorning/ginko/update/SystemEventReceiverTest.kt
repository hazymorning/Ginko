package io.github.hazymorning.ginko.update

import android.app.Application
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.hazymorning.ginko.runWithClockRunning
import java.io.File
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SystemEventReceiverTest {
    private val application = ApplicationProvider.getApplicationContext<Application>()

    @Test
    fun `an app update deletes the forecast that an earlier version kept for a removed place`() {
        val forecast = File(application.filesDir, "weather.json").apply { writeText("{}") }
        application.sendBroadcast(Intent(Intent.ACTION_MY_PACKAGE_REPLACED))
        runWithClockRunning { withTimeoutOrNull(10_000) { while (forecast.exists()) delay(10) } }
        assertThat(forecast.exists()).isFalse()
    }
}
