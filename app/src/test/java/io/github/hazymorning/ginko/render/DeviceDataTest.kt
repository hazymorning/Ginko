package io.github.hazymorning.ginko.render

import android.content.Context
import android.os.BatteryManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

@RunWith(AndroidJUnit4::class)
class DeviceDataTest {
    @Test
    fun `a battery level that Android does not know is 0`() {
        val context: Context = ApplicationProvider.getApplicationContext()
        shadowOf(context.getSystemService(BatteryManager::class.java))
            .setIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY, Int.MIN_VALUE)
        assertThat(DeviceData.read(context).batteryLevel).isEqualTo(0)
    }
}
