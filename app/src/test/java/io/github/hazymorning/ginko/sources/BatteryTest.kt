package io.github.hazymorning.ginko.sources

import android.app.Application
import android.content.Intent
import android.os.BatteryManager
import android.os.PowerManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

@RunWith(AndroidJUnit4::class)
class BatteryTest {
    private val application = ApplicationProvider.getApplicationContext<Application>()
    private val battery = shadowOf(application.getSystemService(BatteryManager::class.java))

    @Suppress("DEPRECATION")
    private fun plugIn(source: Int) = application.sendStickyBroadcast(
        Intent(Intent.ACTION_BATTERY_CHANGED).putExtra(BatteryManager.EXTRA_PLUGGED, source),
    )

    @Test
    fun `a level that Android does not know is 0 for templates`() {
        battery.setIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY, Int.MIN_VALUE)
        assertThat(Battery.read(application).level).isNull()
        assertThat(Battery.read(application).json().toString()).startsWith("""{"level":0,"charging":false,""")
    }

    @Test
    fun `charging comes with its source and the minutes left`() {
        battery.setIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY, 64)
        battery.setIsCharging(true)
        battery.setChargeTimeRemaining(90_001)
        plugIn(BatteryManager.BATTERY_PLUGGED_WIRELESS)
        shadowOf(application.getSystemService(PowerManager::class.java)).setIsPowerSaveMode(true)
        assertThat(Battery.read(application)).isEqualTo(
            Battery(level = 64, charging = true, source = "wireless", minutesToFull = 2, powerSave = true),
        )
        battery.setChargeTimeRemaining(-1)
        assertThat(Battery.read(application).minutesToFull).isNull()
    }

    @Test
    fun `on battery power there is neither a source nor a time`() {
        battery.setIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY, 64)
        battery.setChargeTimeRemaining(60_000)
        plugIn(0)
        assertThat(Battery.read(application)).isEqualTo(Battery(level = 64))
    }
}
