package io.github.hazymorning.ginko.ha

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import java.net.Proxy
import java.util.concurrent.CountDownLatch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.Headers.Companion.headersOf
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HaImagesTest {
    private val answer = CountDownLatch(1)
    private var image = "png"
    private val server =
        MockWebServer().apply {
            dispatcher =
                object : Dispatcher() {
                    override fun dispatch(request: RecordedRequest): MockResponse {
                        answer.await()
                        return MockResponse(headers = headersOf("Content-Type", "image/png"), body = image)
                    }
                }
            start()
        }
    private val home = HaConnection(server.url("/"), "token")
    private val images = HaImages(HaClient(HaHttp(OkHttpClient.Builder().proxy(Proxy.NO_PROXY).build()))) { home }

    @After
    fun stop() {
        answer.countDown()
        server.close()
    }

    private fun fetch(timeoutMillis: Long, camera: String = "door") =
        images.fetch("/api/camera_proxy/camera.$camera", timeoutMillis)

    @Test
    fun `a slow image does not hold up its page, and its late answer serves the next page without a new request`() {
        val started = System.nanoTime()
        val first = fetch(timeoutMillis = 200)
        val waitedMillis = (System.nanoTime() - started) / 1_000_000
        answer.countDown()
        val next = fetch(timeoutMillis = 5_000)

        assertThat(first).isEqualTo(HaImage.Unavailable(504, "Home Assistant too slow"))
        assertThat(waitedMillis).isLessThan(2_000)
        assertThat((next as HaImage.Image).bytes.decodeToString()).isEqualTo("png")
        assertThat(server.requestCount).isEqualTo(1)
    }

    @Test
    fun `pages that ask for an image at the same time share one download`() = runBlocking {
        val pages = List(20) { async(Dispatchers.IO) { fetch(timeoutMillis = 5_000) } }
        server.takeRequest()
        answer.countDown()
        val shown = pages.awaitAll().map { (it as HaImage.Image).bytes.decodeToString() }
        assertThat(shown.distinct()).containsExactly("png")
        assertThat(server.requestCount).isEqualTo(1)
    }

    @Test
    fun `no image outlasts the connection it came through, not even one still on its way`() {
        val onItsWay = fetch(timeoutMillis = 200)
        images.clear()
        answer.countDown()
        image = "next"
        val next = fetch(timeoutMillis = 5_000)
        assertThat(onItsWay).isInstanceOf(HaImage.Unavailable::class.java)
        assertThat((next as HaImage.Image).bytes.decodeToString()).isEqualTo("next")
        assertThat(server.requestCount).isEqualTo(2)

        images.clear()
        image = "last"
        assertThat((fetch(timeoutMillis = 5_000) as HaImage.Image).bytes.decodeToString()).isEqualTo("last")
    }

    @Test
    fun `an image that is far too large is not read to its end`() {
        answer.countDown()
        image = "x".repeat(HaImages.MAX_IMAGE_BYTES)
        assertThat(fetch(timeoutMillis = 10_000)).isInstanceOf(HaImage.Image::class.java)
        image += "x"
        assertThat(fetch(timeoutMillis = 10_000)).isEqualTo(HaImage.Unavailable(413, "Image too large"))
    }

    @Test
    fun `a widget's sizes and themes share their images, also when there are many large ones`() {
        answer.countDown()
        image = "x".repeat(2 * 1024 * 1024)
        val cameras = List(8) { "large_$it" }
        val fetched = List(3) { cameras.map { camera -> fetch(timeoutMillis = 5_000, camera) } }.flatten()
        assertThat(fetched.count { it is HaImage.Image }).isEqualTo(24)
        assertThat(server.requestCount).isEqualTo(8)
    }
}
