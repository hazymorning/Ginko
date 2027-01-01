package io.github.hazymorning.ginko.render

import android.app.Application
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DeviceDataTest {
    private val application = ApplicationProvider.getApplicationContext<Application>()

    @Test
    fun `widgets show as many hours as the device`() {
        for ((hours, hourCycle) in mapOf("24" to "h23", "12" to "h12")) {
            Settings.System.putString(application.contentResolver, Settings.System.TIME_12_24, hours)
            assertThat(DeviceData.read(application).hourCycle).isEqualTo(hourCycle)
        }
    }
}
