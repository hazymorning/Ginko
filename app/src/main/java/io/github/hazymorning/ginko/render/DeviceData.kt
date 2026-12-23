package io.github.hazymorning.ginko.render

import android.app.AlarmManager
import android.content.Context
import android.os.BatteryManager
import io.github.hazymorning.ginko.sources.isoTime
import io.github.hazymorning.ginko.widget.WidgetSizes
import java.time.Instant
import java.time.ZonedDateTime
import java.util.Locale

data class DeviceData(
    val now: String,
    val locale: String,
    val batteryLevel: Int,
    val charging: Boolean,
    val nextAlarm: String?,
    val grid: LauncherGrid = LauncherGrid(),
) {
    companion object {
        fun read(context: Context): DeviceData {
            val battery = context.getSystemService(BatteryManager::class.java)
            val alarms = context.getSystemService(AlarmManager::class.java)
            val now = ZonedDateTime.now()
            return DeviceData(
                now = isoTime(now),
                locale = Locale.getDefault().toLanguageTag(),
                batteryLevel = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).coerceIn(0, 100),
                charging = battery.isCharging,
                nextAlarm =
                    alarms.nextAlarmClock?.let { isoTime(Instant.ofEpochMilli(it.triggerTime).atZone(now.zone)) },
                grid = WidgetSizes.grid(context),
            )
        }
    }
}
