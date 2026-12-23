package io.github.hazymorning.ginko.ha

import android.util.LruCache

/** What templates that also work without Home Assistant show while it does not answer. */
internal class OptionalRenders(private val now: () -> Long) {
    private class Render(val at: Long, val document: HaDocument)

    private class Outage(val until: Long, val error: HaError)

    private val renders =
        object : LruCache<String, Render>(MAX_CHARS) {
            override fun sizeOf(template: String, render: Render): Int = template.length + render.document.html.length
        }

    @Volatile
    private var outage: Outage? = null

    fun pause(): HaError? = outage?.takeIf { now() < it.until }?.error

    fun unreachable(error: HaError) {
        outage = Outage(now() + PAUSE_MILLIS, error)
    }

    fun reachable() {
        outage = null
    }

    fun clear() {
        renders.evictAll()
        outage = null
    }

    fun rendered(template: String, document: HaDocument) {
        renders.remove(template)
        if (template.length + document.html.length <= MAX_CHARS) renders.put(template, Render(now(), document))
    }

    fun fallback(template: String, error: HaError): HaDocument {
        val last = renders.get(template)?.takeIf { now() - it.at <= FALLBACK_MILLIS }
        return (last?.document ?: HaDocument(template)).copy(problem = error)
    }

    companion object {
        const val FALLBACK_MILLIS = 30 * 60 * 1000L
        const val PAUSE_MILLIS = 2 * 60 * 1000L

        const val MAX_CHARS = 2_000_000
    }
}
