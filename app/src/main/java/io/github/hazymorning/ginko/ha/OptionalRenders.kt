package io.github.hazymorning.ginko.ha

internal class OptionalRenders(private val now: () -> Long) {
    private class Stored(val at: Long, val html: String)

    private val lock = Any()

    /** Least recently used first. */
    private val stored = LinkedHashMap<String, Stored>(INITIAL_CAPACITY, LOAD_FACTOR, true)
    private var storedChars = 0L
    private var pausedUntil = 0L
    private var pausedBy: HaError? = null

    fun pause(): HaError? = synchronized(lock) { pausedBy?.takeIf { now() < pausedUntil } }

    fun unreachable(error: HaError) {
        synchronized(lock) {
            pausedUntil = now() + PAUSE_MILLIS
            pausedBy = error
        }
    }

    fun reachable() {
        synchronized(lock) { pausedBy = null }
    }

    fun clear() {
        synchronized(lock) {
            stored.clear()
            storedChars = 0
            pausedBy = null
        }
    }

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

        /** Templates plus renders, in UTF-16 chars. */
        const val MAX_CHARS = 2_000_000L
        private const val INITIAL_CAPACITY = 16
        private const val LOAD_FACTOR = 0.75f
    }
}
