package io.github.hazymorning.ginko.render

import android.app.AlarmManager
import android.content.Context
import android.text.format.DateFormat
import io.github.hazymorning.ginko.sources.Battery
import io.github.hazymorning.ginko.sources.isoTime
import io.github.hazymorning.ginko.widget.WidgetSizes
import java.time.Instant
import java.time.ZonedDateTime
import java.util.Locale

data class DeviceData(
    val now: String,
    val locale: String,
    /** As `Intl` names it: `h23` for 24 hours, `h12` with AM and PM. */
    val hourCycle: String,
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
                hourCycle = if (DateFormat.is24HourFormat(context)) "h23" else "h12",
                battery = Battery.read(context),
                nextAlarm =
                    alarms.nextAlarmClock?.let { isoTime(Instant.ofEpochMilli(it.triggerTime).atZone(now.zone)) },
                grid = WidgetSizes.grid(context),
            )
        }
    }
}
