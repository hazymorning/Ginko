package io.github.hazymorning.ginko.sources

import android.content.Context
import io.github.hazymorning.ginko.data.jsonDataStore
import io.github.hazymorning.ginko.template.ValueName
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable

/** Values that other apps have sent, by [ValueName]. There are none while [on] is false. */
@Serializable
data class ReceivedValues(val on: Boolean = false, val all: Map<String, ReceivedValue> = emptyMap()) {
    val full: Boolean get() = all.size >= MAX_COUNT

    companion object {
        const val MAX_COUNT = 100
        const val MAX_LENGTH = 10_000
    }
}

/** [cut] tells that there was more [text] than the app keeps. */
@Serializable
data class ReceivedValue(val text: String, val receivedAt: Long, val cut: Boolean = false)

/** What changes the values returns the names of those that show something else now. */
class ReceivedValueStore(context: Context, private val now: () -> Long = System::currentTimeMillis) {
    private val store = jsonDataStore(context, "values.json", ReceivedValues.serializer(), ReceivedValues())

    val values: Flow<ReceivedValues> = store.data

    suspend fun current(): ReceivedValues = values.first()

    suspend fun turnOn() {
        store.updateData { it.copy(on = true) }
    }

    suspend fun turnOff(): Set<String> = change { ReceivedValues(on = false) }

    /** Keeps what an app has [sent]. An empty text deletes the value. */
    suspend fun receive(sent: Map<String, String>): Set<String> {
        // To the minute, so that a value that comes again and again unchanged is not written every time.
        val receivedAt = now() / MINUTE_MILLIS * MINUTE_MILLIS
        return change { values ->
            if (!values.on) return@change values
            val all = values.all.toMutableMap()
            // Deletions first, as they make room.
            for ((written, text) in sent.entries.sortedBy { it.value.isNotEmpty() }) {
                val name = ValueName.of(written) ?: continue
                when {
                    text.isEmpty() -> all -= name
                    name in all || all.size < ReceivedValues.MAX_COUNT -> all[name] = received(text, receivedAt)
                }
            }
            values.copy(all = all)
        }
    }

    private fun received(text: String, at: Long): ReceivedValue {
        val lines = text.replace("\r\n", "\n").replace('\r', '\n')
        val end = ReceivedValues.MAX_LENGTH
        if (lines.length <= end) return ReceivedValue(lines, at)
        return ReceivedValue(lines.take(if (lines[end - 1].isHighSurrogate()) end - 1 else end), at, cut = true)
    }

    suspend fun delete(names: Set<String>): Set<String> = change { it.copy(all = it.all - names) }

    /** Takes back a deletion, except where a value has come again since. */
    suspend fun restore(deleted: Map<String, ReceivedValue>): Set<String> =
        change { if (it.on) it.copy(all = deleted + it.all) else it }

    private suspend fun change(change: (ReceivedValues) -> ReceivedValues): Set<String> {
        var changed = emptySet<String>()
        store.updateData { before ->
            change(before).also { after ->
                changed =
                    (before.all.keys + after.all.keys)
                        .filterTo(mutableSetOf()) { before.all[it]?.text != after.all[it]?.text }
            }
        }
        return changed
    }

    private companion object {
        const val MINUTE_MILLIS = 60_000L
    }
}
