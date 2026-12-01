package io.github.hazymorning.ginko.ui.editor

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class LineNumberingTest {
    private val starts = LineNumbering.starts("ab\ncd\n\ne")

    @Test
    fun `each line starts after a line break`() {
        assertThat(starts.asList()).containsExactly(0, 3, 6, 7).inOrder()
        assertThat(LineNumbering.starts("").asList()).containsExactly(0)
        assertThat(LineNumbering.starts("ab\n").asList()).containsExactly(0, 3).inOrder()
    }

    @Test
    fun `the shown lines run from the line around the first offset to the line around the last`() {
        assertThat(LineNumbering.shown(starts, 0, 0)).isEqualTo(0..0)
        assertThat(LineNumbering.shown(starts, 3, 7)).isEqualTo(1..3)
        assertThat(LineNumbering.shown(starts, 8, 8)).isEqualTo(3..3)
    }

    @Test
    fun `a wrapped line that starts above the view is still shown`() {
        assertThat(LineNumbering.shown(starts, 1, 4)).isEqualTo(0..1)
    }
}
