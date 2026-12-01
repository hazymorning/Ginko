package io.github.hazymorning.ginko.render

import android.app.AlarmManager
import android.content.Context
import android.os.BatteryManager
import io.github.hazymorning.ginko.widget.WidgetSizes
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/** Device state exposed to templates as `window.widget`; needs no extra permissions. */
data class DeviceData(
    val now: String,
    val locale: String,
    val batteryLevel: Int,
    val charging: Boolean,
    val nextAlarm: String?,
    /** The home screen grid, for `widget.grid`. */
    val grid: LauncherGrid = LauncherGrid(),
) {
    companion object {
        fun read(context: Context): DeviceData {
            val battery = context.getSystemService(BatteryManager::class.java)
            val alarms = context.getSystemService(AlarmManager::class.java)
            val zone = ZoneId.systemDefault()
            return DeviceData(
                now = format(OffsetDateTime.now(zone)),
                locale = Locale.getDefault().toLanguageTag(),
                batteryLevel = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY),
                charging = battery.isCharging,
                nextAlarm =
                    alarms.nextAlarmClock?.let {
                        format(Instant.ofEpochMilli(it.triggerTime).atZone(zone).toOffsetDateTime())
                    },
                grid = WidgetSizes.grid(context),
            )
        }

        private fun format(time: OffsetDateTime): String =
            DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(time.truncatedTo(ChronoUnit.SECONDS))
    }
}
