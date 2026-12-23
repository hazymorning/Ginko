package io.github.hazymorning.ginko.render

/** The last renders of this process, for the diagnostic info; no template content. */
internal class RenderLog {
    data class Entry(
        val timeMillis: Long,
        val widthPx: Int,
        val heightPx: Int,
        val dark: Boolean,
        val reused: Boolean,
        val trace: RenderSession.Trace,
        val direct: Boolean,
        val error: RenderError?,
        /** Without its message, which can name what the template shows. */
        val exceptionClass: String?,
    )

    private val entries = ArrayDeque<Entry>(MAX_ENTRIES)

    @Synchronized
    fun add(entry: Entry) {
        if (entries.size == MAX_ENTRIES) entries.removeFirst()
        entries.addLast(entry)
    }

    @Synchronized
    fun entries(): List<Entry> = entries.toList()

    private companion object {
        const val MAX_ENTRIES = 20
    }
}
