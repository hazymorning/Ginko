package io.github.hazymorning.ginko.ui.editor

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.ui.text.TextRange
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CodeSearchTest {
    private val code = TextFieldState("--ink: red; --Ink: blue; --ink: green;", TextRange.Zero)
    private val search = CodeSearch(code)

    private fun find(query: String) {
        search.open()
        search.query.setTextAndPlaceCursorAtEnd(query)
    }

    @Test
    fun `hits are found in either case unless the case matters`() {
        find("--ink")
        assertThat(search.hits.map { it.start }).containsExactly(0, 12, 25).inOrder()
        search.matchCase = true
        assertThat(search.hits.map { it.start }).containsExactly(0, 25).inOrder()
        assertThat(findAll("aaaa", "aa", matchCase = false).map { it.start }).containsExactly(0, 2).inOrder()
    }

    @Test
    fun `without a query, or while closed, nothing is found`() {
        search.query.setTextAndPlaceCursorAtEnd("--ink")
        assertThat(search.hits).isEmpty()
        find("")
        assertThat(search.hits).isEmpty()
        assertThat(search.current).isEqualTo(-1)
        search.next()
        search.replace()
        assertThat(search.replaceAll()).isEqualTo(0)
    }

    @Test
    fun `the search starts at the cursor and goes round`() {
        code.edit { selection = TextRange(5) }
        find("--ink")
        assertThat(search.current).isEqualTo(1)
        search.next()
        assertThat(search.current).isEqualTo(2)
        search.next()
        assertThat(search.current).isEqualTo(0)
        search.previous()
        assertThat(search.current).isEqualTo(2)
    }

    @Test
    fun `behind the last hit, the search starts over`() {
        code.edit { selection = TextRange(length) }
        find("--ink")
        assertThat(search.current).isEqualTo(0)
    }

    @Test
    fun `a selection within a line becomes the query`() {
        code.edit { selection = TextRange(12, 17) }
        search.open()
        assertThat(search.query.text.toString()).isEqualTo("--Ink")
        assertThat(search.current).isEqualTo(1)
    }

    @Test
    fun `replacing goes on to the next hit, also when the new text contains the old one`() {
        find("ink")
        search.replacement.setTextAndPlaceCursorAtEnd("ink-soft")
        search.replace()
        assertThat(code.text.toString()).isEqualTo("--ink-soft: red; --Ink: blue; --ink: green;")
        assertThat(search.current).isEqualTo(1)
        search.replace()
        assertThat(code.text.toString()).isEqualTo("--ink-soft: red; --ink-soft: blue; --ink: green;")
    }

    @Test
    fun `replacing all is undone in one step`() {
        val before = code.text.toString()
        find("--ink")
        search.replacement.setTextAndPlaceCursorAtEnd("--text")
        assertThat(search.replaceAll()).isEqualTo(3)
        assertThat(code.text.toString()).isEqualTo("--text: red; --text: blue; --text: green;")
        code.undoState.undo()
        assertThat(code.text.toString()).isEqualTo(before)
    }

    @Test
    fun `closing leaves the cursor behind the hit it was at`() {
        find("--ink")
        search.next()
        search.close()
        assertThat(code.selection).isEqualTo(TextRange(17))
        assertThat(search.hits).isEmpty()
    }
}
