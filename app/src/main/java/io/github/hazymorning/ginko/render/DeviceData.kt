package io.github.hazymorning.ginko.render

import android.app.AlarmManager
import android.content.Context
import io.github.hazymorning.ginko.sources.Battery
import io.github.hazymorning.ginko.sources.isoTime
import io.github.hazymorning.ginko.widget.WidgetSizes
import java.time.Instant
import java.time.ZonedDateTime
import java.util.Locale

data class DeviceData(
    val now: String,
    val locale: String,
    val battery: Battery,
    val nextAlarm: String?,
    val grid: LauncherGrid = LauncherGrid(),
) {
    companion object {
        fun read(context: Context): DeviceData {
            val alarms = context.getSystemService(AlarmManager::class.java)
            val now = ZonedDateTime.now()
            return DeviceData(
                now = isoTime(now),
                locale = Locale.getDefault().toLanguageTag(),
                battery = Battery.read(context),
                nextAlarm =
                    alarms.nextAlarmClock?.let { isoTime(Instant.ofEpochMilli(it.triggerTime).atZone(now.zone)) },
                grid = WidgetSizes.grid(context),
            )
        }
    }
}
