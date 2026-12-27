package io.github.hazymorning.ginko.sources

import android.annotation.SuppressLint
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Context
import io.github.hazymorning.ginko.R
import io.github.hazymorning.ginko.template.DataKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.put

class BluetoothDevices(private val context: Context) {
    /** The paired devices that are connected, those with a known battery level first; null without access. */
    suspend fun connected(): JsonArray? = withContext(Dispatchers.IO) {
        if (!DataKind.BLUETOOTH.allowedByAndroid(context)) return@withContext null
        val devices =
            try {
                val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
                adapter?.bondedDevices.orEmpty().filter { it.system("isConnected") == true }.map { device ->
                    Connected(
                        name = device.alias?.takeIf(String::isNotBlank) ?: context.getString(R.string.device_unnamed),
                        type = device.bluetoothClass?.let(DeviceType::of),
                        battery = (device.system("getBatteryLevel") as? Int)?.takeIf { it in 0..100 },
                    )
                }
            } catch (_: SecurityException) {
                return@withContext null
            }
        toJson(devices)
    }

    private fun toJson(devices: List<Connected>): JsonArray = buildJsonArray {
        devices
            .groupBy { if (it.type == DeviceType.HEADPHONES) it.name else it }
            // Earbuds can be two devices of one name; the first to run out of power counts.
            .map { (_, same) -> same.minBy { it.battery ?: Int.MAX_VALUE } }
            .sortedWith(
                compareBy({ it.battery == null }, { it.type?.ordinal ?: DeviceType.entries.size }, { it.name }),
            ).forEach { device ->
                addJsonObject {
                    put("name", device.name)
                    put("type", device.type?.key)
                    put("battery", device.battery)
                }
            }
    }

    private class Connected(val name: String, val type: DeviceType?, val battery: Int?)

    /**
     * What a device says it is, in the order they are listed. The numbers come from the Bluetooth specification, so they
     * mean the same on versions of Android that have no names for them yet.
     */
    @SuppressLint("InlinedApi")
    private enum class DeviceType(val key: String, private vararg val classes: Int) {
        HEADPHONES(
            "headphones",
            BluetoothClass.Device.AUDIO_VIDEO_HEADPHONES,
            BluetoothClass.Device.AUDIO_VIDEO_WEARABLE_HEADSET,
        ),
        SPEAKER(
            "speaker",
            BluetoothClass.Device.AUDIO_VIDEO_LOUDSPEAKER,
            BluetoothClass.Device.AUDIO_VIDEO_PORTABLE_AUDIO,
            BluetoothClass.Device.AUDIO_VIDEO_HIFI_AUDIO,
        ),
        WATCH("watch", BluetoothClass.Device.WEARABLE_WRIST_WATCH),
        KEYBOARD(
            "keyboard",
            BluetoothClass.Device.PERIPHERAL_KEYBOARD,
            BluetoothClass.Device.PERIPHERAL_KEYBOARD_POINTING,
        ),
        MOUSE("mouse", BluetoothClass.Device.PERIPHERAL_POINTING),
        GAMEPAD("gamepad", BluetoothClass.Device.PERIPHERAL_NON_KEYBOARD_NON_POINTING or GAMEPAD_BITS),
        CAR("car", BluetoothClass.Device.AUDIO_VIDEO_CAR_AUDIO),
        PHONE("phone", BluetoothClass.Device.Major.PHONE),
        COMPUTER("computer", BluetoothClass.Device.Major.COMPUTER),
        ;

        companion object {
            fun of(kind: BluetoothClass): DeviceType? =
                entries.firstOrNull { kind.deviceClass in it.classes || kind.majorDeviceClass in it.classes }
        }
    }

    private companion object {
        /** From the Bluetooth specification; Android has no name for it. */
        const val GAMEPAD_BITS = 0x08

        /** Android offers these only to its own apps by name, but does not keep others from calling them. */
        fun BluetoothDevice.system(function: String): Any? = try {
            BluetoothDevice::class.java.getMethod(function).invoke(this)
        } catch (_: ReflectiveOperationException) {
            null
        }
    }
}
