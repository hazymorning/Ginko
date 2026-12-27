package io.github.hazymorning.ginko.ui.editor

/** Where two versions of a text differ: what lies before [start] and behind the ends is the same in both. */
internal class TextChange(before: CharSequence, after: CharSequence) {
    val start: Int
    val endBefore: Int
    val endAfter: Int

    init {
        val shorter = minOf(before.length, after.length)
        var prefix = 0
        while (prefix < shorter && before[prefix] == after[prefix]) prefix++
        var suffix = 0
        while (suffix < shorter - prefix && before[before.length - 1 - suffix] == after[after.length - 1 - suffix]) {
            suffix++
        }
        start = prefix
        endBefore = before.length - suffix
        endAfter = after.length - suffix
    }

    val nothing: Boolean get() = start == endBefore && start == endAfter

    /** Where the character at [offset] is now, null if it is in the changed part. */
    fun moved(offset: Int): Int? = when {
        offset < start -> offset
        offset >= endBefore -> offset + endAfter - endBefore
        else -> null
    }
}
