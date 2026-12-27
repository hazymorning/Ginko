package io.github.hazymorning.ginko.sources

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.PowerManager
import kotlin.math.ceil
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** [level] is null if Android does not know it, [source] on battery power, [minutesToFull] without an estimate. */
data class Battery(
    val level: Int?,
    val charging: Boolean = false,
    val source: String? = null,
    val minutesToFull: Int? = null,
    val powerSave: Boolean = false,
) {
    fun json(): JsonObject = buildJsonObject {
        put("level", level ?: 0)
        put("charging", charging)
        put("source", source)
        put("minutesToFull", minutesToFull)
        put("powerSave", powerSave)
    }

    companion object {
        private const val MILLIS_PER_MINUTE = 60_000.0

        fun read(context: Context): Battery {
            val battery = context.getSystemService(BatteryManager::class.java)
            val state = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val charging = battery.isCharging
            return Battery(
                level = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).takeIf { it in 0..100 },
                charging = charging,
                source =
                    when (state?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)) {
                        BatteryManager.BATTERY_PLUGGED_AC -> "ac"
                        BatteryManager.BATTERY_PLUGGED_USB -> "usb"
                        BatteryManager.BATTERY_PLUGGED_WIRELESS -> "wireless"
                        BatteryManager.BATTERY_PLUGGED_DOCK -> "dock"
                        else -> null
                    },
                minutesToFull =
                    battery
                        .takeIf { charging }
                        ?.computeChargeTimeRemaining()
                        ?.takeIf { it >= 0 }
                        ?.let { ceil(it / MILLIS_PER_MINUTE).toInt() },
                powerSave = context.getSystemService(PowerManager::class.java).isPowerSaveMode,
            )
        }
    }
}
