package io.github.hazymorning.ginko.widget

import com.google.common.truth.Truth.assertThat
import io.github.hazymorning.ginko.widget.BitmapBudget.Plan
import org.junit.Test

class BitmapBudgetTest {
    @Test
    fun `limit is one and a half full screen ARGB buffers`() {
        assertThat(BitmapBudget.limitBytes(1080, 2400)).isEqualTo(15_552_000L)
        assertThat(BitmapBudget.imageBytes(100, 50)).isEqualTo(20_000L)
    }

    @Test
    fun `everything is kept when it fits`() {
        assertThat(BitmapBudget.plan(listOf(10, 10), bothThemes = true, limitBytes = 40))
            .containsExactly(Plan(0, true), Plan(1, true))
            .inOrder()
    }

    @Test
    fun `other theme is dropped first, starting with the last size`() {
        assertThat(BitmapBudget.plan(listOf(10, 10), bothThemes = true, limitBytes = 35))
            .containsExactly(Plan(0, true), Plan(1, false))
            .inOrder()
        assertThat(BitmapBudget.plan(listOf(10, 10), bothThemes = true, limitBytes = 20))
            .containsExactly(Plan(0, false), Plan(1, false))
            .inOrder()
    }

    @Test
    fun `then sizes are dropped from the end, but the first one stays`() {
        assertThat(BitmapBudget.plan(listOf(10, 10, 10), bothThemes = true, limitBytes = 15))
            .containsExactly(Plan(0, false))
        assertThat(BitmapBudget.plan(listOf(50, 10), bothThemes = false, limitBytes = 20))
            .containsExactly(Plan(0, false))
    }
}
