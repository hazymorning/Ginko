package io.github.hazymorning.ginko.ha

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.hazymorning.ginko.graph
import java.net.Proxy
import java.security.KeyStore
import java.security.Provider
import java.security.SecureRandom
import java.security.Security
import java.security.spec.AlgorithmParameterSpec
import javax.crypto.KeyGeneratorSpi
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Headers.Companion.headersOf
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HomeAssistantTest {
    private val settings = ApplicationProvider.getApplicationContext<Context>().graph.settings
    private val http = HaHttp(OkHttpClient.Builder().proxy(Proxy.NO_PROXY).build())
    private val server = MockWebServer().apply { start() }

    @After
    fun stop() {
        server.close()
        Security.removeProvider(KeystoreStandIn.name)
    }

    @Test
    fun `images return by themselves after the keystore failed for a moment`() {
        Security.addProvider(KeystoreStandIn)
        runBlocking { HomeAssistant(settings, http).store(server.url("/"), "token", userName = null) }
        server.enqueue(MockResponse(headers = headersOf("Content-Type", "image/png"), body = "png"))

        Security.removeProvider(KeystoreStandIn.name)
        val images = HomeAssistant(settings, http).images
        assertThat(images.fetch("/api/image", 5_000)).isInstanceOf(HaImage.Unavailable::class.java)
        Security.addProvider(KeystoreStandIn)
        assertThat(images.fetch("/api/image", 5_000)).isInstanceOf(HaImage.Image::class.java)
    }

    @Test
    fun `signing out forgets the images, and signing in again shows new ones`() {
        Security.addProvider(KeystoreStandIn)
        val homeAssistant = HomeAssistant(settings, http)

        fun signIn() = runBlocking { homeAssistant.store(server.url("/"), "token", userName = null) }

        fun shown(image: String): Boolean {
            server.enqueue(MockResponse(headers = headersOf("Content-Type", "image/png"), body = image))
            val fetched = homeAssistant.images.fetch("/api/image", 5_000)
            return (fetched as? HaImage.Image)?.bytes?.decodeToString() == image
        }

        signIn()
        assertThat(shown("before")).isTrue()
        assertThat(runBlocking { homeAssistant.signOut() }).isTrue()
        assertThat(homeAssistant.images.fetch("/api/image", 5_000))
            .isEqualTo(HaImage.Unavailable(503, "Home Assistant not configured"))
        signIn()
        assertThat(shown("after")).isTrue()
    }

    private object KeystoreStandIn : Provider("AndroidKeyStore", 1.0, "") {
        init {
            provide("KeyStore", "AndroidKeyStore") {
                KeyStore.getInstance("PKCS12").provider.getService("KeyStore", "PKCS12").newInstance(null)
            }
            provide("KeyGenerator", "AES") { AlwaysTheSameKey() }
        }

        private fun provide(type: String, algorithm: String, create: () -> Any) = putService(
            object : Service(this, type, algorithm, "", null, null) {
                override fun newInstance(parameter: Any?): Any = create()
            },
        )
    }

    private class AlwaysTheSameKey : KeyGeneratorSpi() {
        override fun engineInit(random: SecureRandom?) = Unit

        override fun engineInit(parameters: AlgorithmParameterSpec?, random: SecureRandom?) = Unit

        override fun engineInit(bits: Int, random: SecureRandom?) = Unit

        override fun engineGenerateKey() = SecretKeySpec(ByteArray(32), "AES")
    }
}
