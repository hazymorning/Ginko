package io.github.hazymorning.ginko.sources

import android.Manifest
import android.app.Application
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.os.Parcel
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

@RunWith(AndroidJUnit4::class)
class BluetoothDevicesTest {
    private val application = ApplicationProvider.getApplicationContext<Application>()
    private val adapter = application.getSystemService(BluetoothManager::class.java).adapter
    private val source = BluetoothDevices(application)

    @Before
    fun allow() {
        shadowOf(application).grantPermissions(Manifest.permission.BLUETOOTH_CONNECT)
        shadowOf(adapter).setEnabled(true)
    }

    private fun device(
        address: Int,
        name: String?,
        kind: Int? = BluetoothClass.Device.AUDIO_VIDEO_HEADPHONES,
        battery: Int = UNKNOWN,
        connected: Boolean = true,
    ): BluetoothDevice {
        val device = adapter.getRemoteDevice("00:11:22:33:44:%02X".format(address))
        with(shadowOf(device)) {
            setAlias(name)
            setBluetoothClass(kind?.let(::classOf))
            setBatteryLevel(battery)
            setConnected(connected)
        }
        return device
    }

    private fun classOf(kind: Int): BluetoothClass {
        val parcel = Parcel.obtain()
        parcel.writeInt(kind)
        parcel.setDataPosition(0)
        return BluetoothClass.CREATOR.createFromParcel(parcel).also { parcel.recycle() }
    }

    private fun connected(vararg paired: BluetoothDevice) = runBlocking {
        shadowOf(adapter).setBondedDevices(paired.toSet())
        source.connected()
    }

    @Test
    fun `connected devices come with name, type and battery level, never with their address`() {
        val devices =
            connected(
                device(1, "Living room", BluetoothClass.Device.AUDIO_VIDEO_LOUDSPEAKER),
                device(2, "Wrist", BluetoothClass.Device.WEARABLE_WRIST_WATCH, battery = 55),
                device(3, "Buds", BluetoothClass.Device.AUDIO_VIDEO_WEARABLE_HEADSET, battery = 80),
                device(4, "At home", battery = 100, connected = false),
                device(5, null, kind = null, battery = 7),
            )
        assertThat(devices).isEqualTo(
            Json.parseToJsonElement(
                """
                [
                  { "name": "Buds", "type": "headphones", "battery": 80 },
                  { "name": "Wrist", "type": "watch", "battery": 55 },
                  { "name": "Unnamed device", "type": null, "battery": 7 },
                  { "name": "Living room", "type": "speaker", "battery": null }
                ]
                """,
            ),
        )
    }

    @Test
    fun `two earbuds are one device, as empty as the emptier one`() {
        val buds = connected(device(1, "Buds", battery = 90), device(2, "Buds", battery = 40), device(3, "Buds"))
        assertThat(buds.toString()).isEqualTo("""[{"name":"Buds","type":"headphones","battery":40}]""")
        val keyboard = BluetoothClass.Device.PERIPHERAL_KEYBOARD
        assertThat(connected(device(1, "Keys", keyboard), device(2, "Keys", keyboard))).hasSize(2)
    }

    @Test
    fun `phones and computers of any kind, and gamepads`() {
        val types =
            mapOf(
                BluetoothClass.Device.PHONE_SMART to "phone",
                BluetoothClass.Device.COMPUTER_LAPTOP to "computer",
                BluetoothClass.Device.PERIPHERAL_POINTING to "mouse",
                BluetoothClass.Device.PERIPHERAL_NON_KEYBOARD_NON_POINTING + 0x08 to "gamepad",
                BluetoothClass.Device.AUDIO_VIDEO_CAR_AUDIO to "car",
            )
        for ((kind, type) in types) {
            assertThat(connected(device(1, "x", kind)).toString()).contains(""""type":"$type"""")
        }
        val printer = BluetoothClass.Device.Major.IMAGING
        assertThat(connected(device(1, "x", printer)).toString()).contains(""""type":null""")
    }

    @Test
    fun `nothing connected and Bluetooth turned off are an empty list, no access is none`() {
        assertThat(connected(device(1, "Buds", connected = false))).isEmpty()
        shadowOf(adapter).setEnabled(false)
        assertThat(connected()).isEmpty()
        shadowOf(application).denyPermissions(Manifest.permission.BLUETOOTH_CONNECT)
        assertThat(connected(device(1, "Buds"))).isNull()
    }

    private companion object {
        const val UNKNOWN = -1
    }
}
