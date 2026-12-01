package io.github.hazymorning.ginko.ha

import android.util.LruCache
import java.util.concurrent.ConcurrentHashMap

sealed interface HaImage {
    data class Image(val mimeType: String, val bytes: ByteArray) : HaImage

    data class Unavailable(val code: Int, val reason: String) : HaImage
}

/**
 * Images from Home Assistant for templates (`/ha/<path>`). Only responses of type image reach the
 * page, so the token does not make other Home Assistant data readable to templates.
 */
class HaImages(private val client: HaClient, private val connection: () -> HaConnection?) {
    /** Recent images by path, so the sizes and themes of one update share one download. */
    private val recent = ConcurrentHashMap<String, Pair<Long, HaImage.Image>>()

    /** Until then images fail at once: Home Assistant did not answer a moment ago (away from home). */
    @Volatile
    private var pausedUntil = 0L

    /**
     * The last good copy of each image, shown when Home Assistant cannot deliver it right now (on
     * mobile data, through a slow VPN), so icons do not turn into errors.
     */
    private val lastGood =
        object : LruCache<String, HaImage.Image>(LAST_GOOD_BYTES) {
            override fun sizeOf(key: String, value: HaImage.Image): Int = value.bytes.size
        }

    /** Fetches `/ha/<path>`; blocking, called on the WebView's loader thread. */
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
                        // A fixed answer: WebResourceResponse rejects 3xx codes and non-ASCII reasons,
                        // and the redirect is not followed on purpose (the token stays on this server).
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

        /** Long enough for all sizes and themes of one update, short enough for camera pictures. */
        const val CACHE_MILLIS = 10_000L
        const val MAX_CACHED_BYTES = 2 * 1024 * 1024
        const val PAUSE_MILLIS = 30_000L
        const val LAST_GOOD_BYTES = 8 * 1024 * 1024
    }
}
