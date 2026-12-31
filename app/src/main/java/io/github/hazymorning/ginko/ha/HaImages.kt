package io.github.hazymorning.ginko.ha

import android.util.LruCache
import java.io.IOException
import java.net.HttpURLConnection.HTTP_BAD_GATEWAY
import java.net.HttpURLConnection.HTTP_ENTITY_TOO_LARGE
import java.net.HttpURLConnection.HTTP_GATEWAY_TIMEOUT
import java.net.HttpURLConnection.HTTP_UNAVAILABLE
import java.net.HttpURLConnection.HTTP_UNSUPPORTED_TYPE
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import okhttp3.ResponseBody

sealed interface HaImage {
    class Image(val mimeType: String, val bytes: ByteArray) : HaImage

    data class Unavailable(val code: Int, val reason: String) : HaImage
}

/** Serves images only, so templates cannot read other Home Assistant data. */
class HaImages(private val client: HaClient, private val connection: () -> HaConnection?) {
    private class Kept(val at: Long, val image: HaImage.Image)

    /** Belongs to one connection. A download that outlasts it still ends up here, where nobody looks any more. */
    private class Cache {
        val kept =
            object : LruCache<String, Kept>(MAX_TOTAL_BYTES) {
                override fun sizeOf(key: String, value: Kept): Int = value.image.bytes.size
            }

        val downloads = ConcurrentHashMap<String, CompletableFuture<HaImage>>()

        @Volatile
        var pausedUntil = 0L
    }

    @Volatile
    private var current = Cache()

    fun clear() {
        current = Cache()
    }

    fun fetch(pathAndQuery: String, timeoutMillis: Long): HaImage {
        // Before the connection: the other way round, an old connection could fill the cache of a new one.
        val cache = current
        val connection = connection() ?: return HaImage.Unavailable(HTTP_UNAVAILABLE, "Home Assistant not configured")
        val now = System.currentTimeMillis()
        val running = cache.downloads[pathAndQuery]
        cache.kept.get(pathAndQuery)?.takeIf { now - it.at <= FRESH_MILLIS }?.let { return it.image }
        val image =
            if (now < cache.pausedUntil) {
                UNAVAILABLE
            } else {
                val download = running ?: cache.downloads.computeIfAbsent(pathAndQuery) { start(cache, connection, it) }
                try {
                    download.get(timeoutMillis, TimeUnit.MILLISECONDS)
                } catch (_: TimeoutException) {
                    HaImage.Unavailable(HTTP_GATEWAY_TIMEOUT, "Home Assistant too slow")
                }
            }
        return image as? HaImage.Image ?: cache.kept.get(pathAndQuery)?.image ?: image
    }

    private fun start(cache: Cache, connection: HaConnection, pathAndQuery: String): CompletableFuture<HaImage> =
        CompletableFuture.supplyAsync(
            {
                try {
                    download(cache, connection, pathAndQuery).also { image ->
                        if (image is HaImage.Image && image.bytes.size <= MAX_KEPT_IMAGE_BYTES) {
                            cache.kept.put(pathAndQuery, Kept(System.currentTimeMillis(), image))
                        }
                    }
                } finally {
                    cache.downloads.remove(pathAndQuery)
                }
            },
            Dispatchers.IO.asExecutor(),
        )

    private fun download(cache: Cache, connection: HaConnection, pathAndQuery: String): HaImage =
        when (val fetched = client.fetchBlocking(connection, pathAndQuery)) {
            is HaResult.Failed -> {
                if (fetched.error is HaError.Unreachable) cache.pausedUntil = System.currentTimeMillis() + PAUSE_MILLIS
                UNAVAILABLE
            }

            is HaResult.Ok -> fetched.value.use { response ->
                val type = response.body.contentType()
                when {
                    !response.isSuccessful -> UNAVAILABLE

                    type?.type != "image" -> HaImage.Unavailable(HTTP_UNSUPPORTED_TYPE, "Not an image")

                    else ->
                        try {
                            readLimited(response.body)?.let { HaImage.Image("${type.type}/${type.subtype}", it) }
                                ?: HaImage.Unavailable(HTTP_ENTITY_TOO_LARGE, "Image too large")
                        } catch (_: IOException) {
                            UNAVAILABLE
                        }
                }
            }
        }

    private fun readLimited(body: ResponseBody): ByteArray? {
        val source = body.source()
        return if (source.request(MAX_IMAGE_BYTES + 1L)) null else source.readByteArray()
    }

    companion object {
        const val MAX_IMAGE_BYTES = 16 * 1024 * 1024

        private val UNAVAILABLE = HaImage.Unavailable(HTTP_BAD_GATEWAY, "Home Assistant unavailable")

        /** Spans one update's sizes and themes but keeps camera images fresh. */
        private const val FRESH_MILLIS = 10_000L
        private const val MAX_KEPT_IMAGE_BYTES = 2 * 1024 * 1024
        private const val PAUSE_MILLIS = 30_000L
        private const val MAX_TOTAL_BYTES = 8 * MAX_KEPT_IMAGE_BYTES
    }
}
