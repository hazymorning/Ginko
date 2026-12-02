package io.github.hazymorning.ginko.ha

import android.util.LruCache
import java.util.concurrent.ConcurrentHashMap

sealed interface HaImage {
    data class Image(val mimeType: String, val bytes: ByteArray) : HaImage

    data class Unavailable(val code: Int, val reason: String) : HaImage
}

/** Serves images only, so templates cannot read other HA data. */
class HaImages(private val client: HaClient, private val connection: () -> HaConnection?) {
    private val recent = ConcurrentHashMap<String, Pair<Long, HaImage.Image>>()

    @Volatile
    private var pausedUntil = 0L

    private val lastGood =
        object : LruCache<String, HaImage.Image>(LAST_GOOD_BYTES) {
            override fun sizeOf(key: String, value: HaImage.Image): Int = value.bytes.size
        }

    fun fetch(pathAndQuery: String): HaImage {
        val connection =
            connection() ?: return HaImage.Unavailable(SERVICE_UNAVAILABLE, "Home Assistant not configured")
        val now = System.currentTimeMillis()
        recent.entries.removeAll { now - it.value.first > CACHE_MILLIS }
        recent[pathAndQuery]?.let { (_, image) -> return image }
        val image =
            if (now < pausedUntil) {
                HaImage.Unavailable(BAD_GATEWAY, "Home Assistant unavailable")
            } else {
                download(connection, pathAndQuery)
            }
        return when (image) {
            is HaImage.Image -> {
                if (image.bytes.size <= MAX_CACHED_BYTES) {
                    recent[pathAndQuery] = now to image
                    lastGood.put(pathAndQuery, image)
                }
                image
            }

            is HaImage.Unavailable -> lastGood.get(pathAndQuery) ?: image
        }
    }

    private fun download(connection: HaConnection, pathAndQuery: String): HaImage =
        when (val fetched = client.fetchBlocking(connection, pathAndQuery)) {
            is HaResult.Failed -> {
                if (fetched.error is HaError.Unreachable) pausedUntil = System.currentTimeMillis() + PAUSE_MILLIS
                HaImage.Unavailable(BAD_GATEWAY, "Home Assistant unavailable")
            }

            is HaResult.Ok -> {
                fetched.value.use { response ->
                    val type = response.body.contentType()
                    when {
                        // WebResourceResponse rejects 3xx codes and non-ASCII reason phrases.
                        !response.isSuccessful -> HaImage.Unavailable(BAD_GATEWAY, "Home Assistant unavailable")

                        type?.type != "image" -> HaImage.Unavailable(UNSUPPORTED_MEDIA_TYPE, "Not an image")

                        else -> HaImage.Image("${type.type}/${type.subtype}", response.body.bytes())
                    }
                }
            }
        }

    private companion object {
        const val BAD_GATEWAY = 502
        const val SERVICE_UNAVAILABLE = 503
        const val UNSUPPORTED_MEDIA_TYPE = 415

        /** Spans one update's sizes and themes but keeps camera images fresh. */
        const val CACHE_MILLIS = 10_000L
        const val MAX_CACHED_BYTES = 2 * 1024 * 1024
        const val PAUSE_MILLIS = 30_000L
        const val LAST_GOOD_BYTES = 8 * 1024 * 1024
    }
}
