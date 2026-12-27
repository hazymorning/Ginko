package io.github.hazymorning.ginko.ui.editor

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.selectAll
import androidx.compose.foundation.text.input.setTextAndSelectAll
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange

internal fun findAll(text: String, query: String, matchCase: Boolean): List<TextRange> {
    if (query.isEmpty()) return emptyList()
    return generateSequence(text.indexOf(query, ignoreCase = !matchCase)) { last ->
        text.indexOf(query, last + query.length, ignoreCase = !matchCase)
    }.takeWhile { it >= 0 }.map { TextRange(it, it + query.length) }.toList()
}

@Stable
class CodeSearch(private val code: TextFieldState) {
    val query = TextFieldState()
    val replacement = TextFieldState()

    var open by mutableStateOf(false)
        private set
    var matchCase by mutableStateOf(false)

    /** The field of the search bar that has the focus, null if none has. */
    var focused by mutableStateOf<TextFieldState?>(null)

    val hits: List<TextRange> by derivedStateOf {
        if (open) findAll(code.text.toString(), query.text.toString(), matchCase) else emptyList()
    }

    /** The current hit is the first one from here on, so that it stays while the query gets longer. */
    private var from by mutableIntStateOf(0)

    val current: Int by derivedStateOf {
        if (hits.isEmpty()) -1 else hits.indexOfFirst { it.start >= from }.coerceAtLeast(0)
    }

    fun open() {
        val selection = code.selection
        val selected = code.text.substring(selection.min, selection.max)
        val searched = selected.isNotEmpty() && '\n' !in selected
        if (searched) query.setTextAndSelectAll(selected) else query.edit { selectAll() }
        from = selection.min
        open = true
    }

    fun close() {
        if (!open) return
        hits.getOrNull(current)?.let { hit -> code.edit { this.selection = TextRange(hit.end) } }
        open = false
        focused = null
    }

    fun next() = move(1)

    fun previous() = move(-1)

    private fun move(by: Int) {
        if (hits.isNotEmpty()) from = hits[(current + by).mod(hits.size)].start
    }

    fun replace() {
        val hit = hits.getOrNull(current) ?: return
        val with = replacement.text
        code.edit { replace(hit.start, hit.end, with) }
        from = hit.start + with.length
    }

    /** One step to undo, however many hits there are. */
    fun replaceAll(): Int {
        val all = hits
        val with = replacement.text
        if (all.isNotEmpty()) code.edit { for (hit in all.asReversed()) replace(hit.start, hit.end, with) }
        return all.size
    }
}
