package io.github.hazymorning.ginko.update

import com.google.common.truth.Truth.assertThat
import io.github.hazymorning.ginko.render.WidgetSize
import org.junit.Test

class RenderInputsTest {
    private val base = RenderInputs("<p>x</p>", listOf(WidgetSize(250f, 110f)), 2.625f, null, null)

    @Test
    fun `equal inputs give equal hashes and every input matters`() {
        assertThat(base.copy().hash).isEqualTo(base.hash)
        val variants =
            listOf(
                base.copy(html = "<p>y</p>"),
                base.copy(sizes = listOf(WidgetSize(250f, 111f))),
                base.copy(density = 3f),
                base.copy(theme = "night=true"),
                base.copy(refreshInterval = 1L),
                base.copy(data = "weather-2"),
                base.copy(homeAssistant = true),
                base.copy(grid = "GridCells(columns=2, rows=2)"),
            )
        assertThat(variants.map { it.hash }.toSet() + base.hash).hasSize(variants.size + 1)
    }

    @Test
    fun `fields cannot be shifted into each other`() {
        val a = base.copy(html = "ab", theme = "c")
        val b = base.copy(html = "a", theme = "bc")
        assertThat(a.hash).isNotEqualTo(b.hash)
    }

    @Test
    fun `refresh intervals start on whole multiples of the interval`() {
        val minute = 60_000L
        assertThat(RenderInputs.refreshInterval(0, 5)).isEqualTo(0)
        assertThat(RenderInputs.refreshInterval(5 * minute - 1, 5)).isEqualTo(0)
        assertThat(RenderInputs.refreshInterval(5 * minute, 5)).isEqualTo(1)
        assertThat(RenderInputs.refreshInterval(61 * minute, 1)).isEqualTo(61)
    }
}
