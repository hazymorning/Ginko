package io.github.hazymorning.ginko.sources

import android.app.Application
import android.app.NotificationManager
import android.app.usage.StorageStatsManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.storage.StorageManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowNetwork
import org.robolectric.shadows.ShadowNetworkCapabilities

@RunWith(AndroidJUnit4::class)
class PhoneStateTest {
    private val application = ApplicationProvider.getApplicationContext<Application>()
    private val connectivity = application.getSystemService(ConnectivityManager::class.java)
    private val phone = PhoneState(application)

    private fun capabilities(vararg transports: Int, validated: Boolean = true): NetworkCapabilities {
        val capabilities = ShadowNetworkCapabilities.newInstance()
        with(shadowOf(capabilities)) {
            transports.forEach { addTransportType(it) }
            addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            if (validated) addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        }
        return capabilities
    }

    private fun network(vararg transports: Int, validated: Boolean = true): String {
        shadowOf(connectivity)
            .setNetworkCapabilities(connectivity.activeNetwork, capabilities(*transports, validated = validated))
        return phone.network().toString()
    }

    @Test
    fun `free storage changes in steps, so that widgets are not drawn again for every file`() = runBlocking {
        val storage = shadowOf(application.getSystemService(StorageStatsManager::class.java))
        storage.setStorageDeviceFreeAndTotalBytes(StorageManager.UUID_DEFAULT, 42_345_678_901, 128_000_000_000)
        assertThat(phone.storage().toString()).isEqualTo("""{"free":42300000000,"total":128000000000}""")
    }

    @Test
    fun `the connection has a type, a VPN that of the network below it`() {
        assertThat(network(NetworkCapabilities.TRANSPORT_WIFI)).isEqualTo("""{"type":"wifi","online":true}""")
        assertThat(network(NetworkCapabilities.TRANSPORT_CELLULAR, NetworkCapabilities.TRANSPORT_VPN))
            .isEqualTo("""{"type":"mobile","online":true}""")
        assertThat(network(NetworkCapabilities.TRANSPORT_ETHERNET)).isEqualTo("""{"type":"ethernet","online":true}""")
        assertThat(network(NetworkCapabilities.TRANSPORT_BLUETOOTH)).isEqualTo("""{"type":"other","online":true}""")
        assertThat(network(NetworkCapabilities.TRANSPORT_WIFI, validated = false))
            .isEqualTo("""{"type":"wifi","online":false}""")
    }

    @Test
    fun `without an active network the others tell, as while Android keeps the app from the network`() {
        val shadow = shadowOf(connectivity)
        shadow.clearAllNetworks()
        shadow.setActiveNetworkInfo(null)
        assertThat(phone.network().toString()).isEqualTo("""{"type":null,"online":false}""")

        val transports = listOf(NetworkCapabilities.TRANSPORT_CELLULAR, NetworkCapabilities.TRANSPORT_WIFI)
        transports.forEachIndexed { id, transport ->
            val network = ShadowNetwork.newInstance(id + 1)
            shadow.addNetwork(network, null)
            shadow.setNetworkCapabilities(network, capabilities(transport))
        }
        assertThat(phone.network().toString()).isEqualTo("""{"type":"wifi","online":true}""")
    }

    @Test
    fun `sound is the ringer mode and Do Not Disturb`() {
        val audio = application.getSystemService(AudioManager::class.java)
        assertThat(phone.sound().toString()).isEqualTo("""{"mode":"normal","doNotDisturb":false}""")
        audio.ringerMode = AudioManager.RINGER_MODE_VIBRATE
        assertThat(phone.sound().toString()).isEqualTo("""{"mode":"vibrate","doNotDisturb":false}""")
        audio.ringerMode = AudioManager.RINGER_MODE_SILENT
        application
            .getSystemService(NotificationManager::class.java)
            .setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
        assertThat(phone.sound().toString()).isEqualTo("""{"mode":"silent","doNotDisturb":true}""")
    }
}
