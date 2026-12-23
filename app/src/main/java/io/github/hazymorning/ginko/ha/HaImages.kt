package io.github.hazymorning.ginko.ha

import android.util.LruCache
import java.io.IOException
import java.net.HttpURLConnection.HTTP_BAD_GATEWAY
import java.net.HttpURLConnection.HTTP_GATEWAY_TIMEOUT
import java.net.HttpURLConnection.HTTP_UNAVAILABLE
import java.net.HttpURLConnection.HTTP_UNSUPPORTED_TYPE
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor

sealed interface HaImage {
    class Image(val mimeType: String, val bytes: ByteArray) : HaImage

    data class Unavailable(val code: Int, val reason: String) : HaImage
}

/** Serves images only, so templates cannot read other Home Assistant data. */
class HaImages(private val client: HaClient, private val connection: () -> HaConnection?) {
    private class Kept(val at: Long, val image: HaImage.Image)

    private val kept =
        object : LruCache<String, Kept>(MAX_TOTAL_BYTES) {
            override fun sizeOf(key: String, value: Kept): Int = value.image.bytes.size
        }

    private val downloads = ConcurrentHashMap<String, CompletableFuture<HaImage>>()

    @Volatile
    private var pausedUntil = 0L

    fun fetch(pathAndQuery: String, timeoutMillis: Long): HaImage {
        val connection = connection() ?: return HaImage.Unavailable(HTTP_UNAVAILABLE, "Home Assistant not configured")
        val now = System.currentTimeMillis()
        val running = downloads[pathAndQuery]
        kept.get(pathAndQuery)?.takeIf { now - it.at <= FRESH_MILLIS }?.let { return it.image }
        val image =
            if (now < pausedUntil) {
                UNAVAILABLE
            } else {
                val download = running ?: downloads.computeIfAbsent(pathAndQuery) { start(connection, it) }
                try {
                    download.get(timeoutMillis, TimeUnit.MILLISECONDS)
                } catch (_: TimeoutException) {
                    HaImage.Unavailable(HTTP_GATEWAY_TIMEOUT, "Home Assistant too slow")
                }
            }
        return image as? HaImage.Image ?: kept.get(pathAndQuery)?.image ?: image
    }

    private fun start(connection: HaConnection, pathAndQuery: String): CompletableFuture<HaImage> =
        CompletableFuture.supplyAsync(
            {
                try {
                    download(connection, pathAndQuery).also { image ->
                        if (image is HaImage.Image && image.bytes.size <= MAX_IMAGE_BYTES) {
                            kept.put(pathAndQuery, Kept(System.currentTimeMillis(), image))
                        }
                    }
                } finally {
                    downloads.remove(pathAndQuery)
                }
            },
            Dispatchers.IO.asExecutor(),
        )

    private fun download(connection: HaConnection, pathAndQuery: String): HaImage =
        when (val fetched = client.fetchBlocking(connection, pathAndQuery)) {
            is HaResult.Failed -> {
                if (fetched.error is HaError.Unreachable) pausedUntil = System.currentTimeMillis() + PAUSE_MILLIS
                UNAVAILABLE
            }

            is HaResult.Ok -> fetched.value.use { response ->
                val type = response.body.contentType()
                when {
                    !response.isSuccessful -> UNAVAILABLE

                    type?.type != "image" -> HaImage.Unavailable(HTTP_UNSUPPORTED_TYPE, "Not an image")

                    else ->
                        try {
                            HaImage.Image("${type.type}/${type.subtype}", response.body.bytes())
                        } catch (_: IOException) {
                            UNAVAILABLE
                        }
                }
            }
        }

    private companion object {
        val UNAVAILABLE = HaImage.Unavailable(HTTP_BAD_GATEWAY, "Home Assistant unavailable")

        /** Spans one update's sizes and themes but keeps camera images fresh. */
        const val FRESH_MILLIS = 10_000L
        const val MAX_IMAGE_BYTES = 2 * 1024 * 1024
        const val PAUSE_MILLIS = 30_000L
        const val MAX_TOTAL_BYTES = 8 * MAX_IMAGE_BYTES
    }
}
