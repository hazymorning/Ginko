package io.github.hazymorning.ginko.sources

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import java.io.File
import java.util.concurrent.CountDownLatch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WeatherRepositoryTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val munich = Place("Munich", 48.137154, 11.576124)
    private val sydney = Place("Sydney", -33.868820, 151.209290)
    private var downloads = 0
    private var onDownload: () -> Unit = {}
    private val http =
        OkHttpClient
            .Builder()
            .addInterceptor { chain ->
                downloads++
                onDownload()
                Response
                    .Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(FORECAST.toResponseBody())
                    .build()
            }.build()

    @Test
    fun `a forecast is downloaded once, for a place of any precision, and still there after a restart`() = runBlocking {
        val weather = WeatherRepository(context, http)
        val downloaded = weather.forecast(munich)
        assertThat(downloaded?.current?.temperature).isEqualTo(4.3)
        assertThat(weather.forecast(munich)).isEqualTo(downloaded)
        assertThat(WeatherRepository(context, http).forecast(munich)).isEqualTo(downloaded)
        assertThat(downloads).isEqualTo(1)

        assertThat(weather.forecast(sydney)?.place?.name).isEqualTo("Sydney")
        assertThat(downloads).isEqualTo(2)
    }

    @Test
    fun `a forecast stays only as long as its place`() = runBlocking {
        val weather = WeatherRepository(context, http)
        val file = File(context.filesDir, "weather.json")
        val downloaded = weather.forecast(munich)
        weather.forgetAllBut(munich)
        assertThat(weather.known(munich)).isEqualTo(downloaded)

        weather.forgetAllBut(sydney)
        assertThat(weather.known(munich)).isNull()
        assertThat(file.exists()).isFalse()

        weather.forecast(munich)
        assertThat(file.exists()).isTrue()
        WeatherRepository(context, http).forgetAllBut(null)
        assertThat(file.exists()).isFalse()
    }

    @Test
    fun `what is known shows without waiting for a download`() = runBlocking {
        val weather = WeatherRepository(context, http)
        val downloaded = weather.forecast(munich)
        val started = CountDownLatch(1)
        val answer = CountDownLatch(1)
        onDownload = {
            started.countDown()
            answer.await()
        }
        val running = async(Dispatchers.IO) { weather.forecast(sydney) }
        try {
            started.await()
            assertThat(withTimeoutOrNull(5_000) { weather.known(munich) }).isEqualTo(downloaded)
        } finally {
            answer.countDown()
        }
        assertThat(running.await()?.place).isEqualTo(sydney)
    }

    private companion object {
        const val FORECAST =
            """
            {
              "utc_offset_seconds": 3600,
              "current": {"temperature_2m": 4.3, "apparent_temperature": 0.9, "relative_humidity_2m": 84,
                          "weather_code": 2, "is_day": 0, "wind_speed_10m": 14.4, "precipitation": 0.0},
              "hourly": {"time": [], "temperature_2m": [], "weather_code": [], "precipitation_probability": [],
                         "is_day": []},
              "daily": {"time": [], "weather_code": [], "temperature_2m_max": [], "temperature_2m_min": [],
                        "precipitation_probability_max": [], "sunrise": [], "sunset": []}
            }
            """
    }
}
