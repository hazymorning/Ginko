package io.github.hazymorning.ginko.ha

/**
 * What templates that use Home Assistant only optionally fall back on: the last successful render
 * of each, shown for up to [FALLBACK_MILLIS] when Home Assistant fails, and a pause of
 * [PAUSE_MILLIS] after an unreachable server, so a clock that renders every minute does not wait
 * for a connection timeout each time. In memory only; [now] is a monotonic clock in milliseconds.
 */
internal class OptionalRenders(private val now: () -> Long) {
    private class Stored(val at: Long, val html: String)

    private val lock = Any()

    /** By template, least recently used first. */
    private val stored = LinkedHashMap<String, Stored>(INITIAL_CAPACITY, LOAD_FACTOR, true)
    private var storedChars = 0L
    private var pausedUntil = 0L
    private var pausedBy: HaError? = null

    /** The error that paused Home Assistant for optional renders, while the pause lasts. */
    fun pause(): HaError? = synchronized(lock) { pausedBy?.takeIf { now() < pausedUntil } }

    /** Home Assistant could not be reached: optional renders skip it for a while. */
    fun unreachable(error: HaError) {
        synchronized(lock) {
            pausedUntil = now() + PAUSE_MILLIS
            pausedBy = error
        }
    }

    /** Home Assistant answered: optional renders ask it again. */
    fun reachable() {
        synchronized(lock) { pausedBy = null }
    }

    /** Other Home Assistant settings: earlier renders and the pause belong to the old ones. */
    fun clear() {
        synchronized(lock) {
            stored.clear()
            storedChars = 0
            pausedBy = null
        }
    }

    /** Remembers a successful render of [template]. */
    fun rendered(template: String, html: String) {
        synchronized(lock) {
            forget(template)
            val chars = template.length.toLong() + html.length
            if (chars > MAX_CHARS) return
            stored[template] = Stored(now(), html)
            storedChars += chars
            val oldest = stored.entries.iterator()
            while (storedChars > MAX_CHARS && oldest.hasNext()) {
                val (key, value) = oldest.next()
                storedChars -= key.length + value.html.length
                oldest.remove()
            }
        }
    }

    /**
     * What [template] shows after Home Assistant failed with [error]: its last render if that is at
     * most [FALLBACK_MILLIS] old, otherwise its source as it is.
     */
    fun fallback(template: String, error: HaError): HaDocument {
        synchronized(lock) {
            val last = stored[template]
            if (last != null && now() - last.at <= FALLBACK_MILLIS) {
                return HaDocument(last.html, homeAssistant = true, problem = error)
            }
            forget(template)
            return HaDocument(template, homeAssistant = false, problem = error)
        }
    }

    private fun forget(template: String) {
        stored.remove(template)?.let { storedChars -= template.length + it.html.length }
    }

    companion object {
        const val FALLBACK_MILLIS = 30 * 60 * 1000L
        const val PAUSE_MILLIS = 2 * 60 * 1000L

        /** Templates and their renders together, in characters (two bytes each). */
        const val MAX_CHARS = 2_000_000L
        private const val INITIAL_CAPACITY = 16
        private const val LOAD_FACTOR = 0.75f
    }
}
