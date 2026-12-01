package io.github.hazymorning.ginko.render

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class LauncherGridTest {
    /** Pixel Launcher with four columns: cells of 66 × 64 dp, 29 and 31 dp apart; wide, flat cells in landscape. */
    private fun widget(columns: Int, rows: Int) = listOf(
        WidgetSize(95f * columns - 29f, 95f * rows - 31f),
        WidgetSize(174f * columns - 24f, 62f * rows - 12f),
    )

    @Test
    fun `widgets of different sizes give the cells and the gaps between them`() {
        val grid = LauncherGrid.measure(listOf(widget(2, 2), widget(2, 1), widget(4, 1)))
        val square = grid.cells(WidgetSize(161f, 159f))
        assertThat(square).isEqualTo(GridCells(2, 2, 66f, 64f, 29f, 31f))
        // The same widget in landscape, in the landscape grid.
        assertThat(grid.cells(WidgetSize(324f, 112f))).isEqualTo(GridCells(2, 2, 150f, 50f, 24f, 12f))
        // Sizes no widget has yet are placed in the same grid.
        assertThat(grid.cells(WidgetSize(256f, 254f)).let { it.columns to it.rows }).isEqualTo(3 to 3)
    }

    @Test
    fun `the finest grid that explains the sizes wins over one with merged cells`() {
        // 161 and 351 dp are also one and two cells of 161 dp, which no launcher on a phone has.
        val x = LauncherGrid.fit(listOf(161f, 351f))!!
        assertThat(x.cells(161f)).isEqualTo(2)
        assertThat(x.cells(351f)).isEqualTo(4)
        assertThat(x.gap).isWithin(0.01f).of(29f)
    }

    @Test
    fun `a direction with one length takes the gap of the other`() {
        val grid = LauncherGrid.measure(listOf(listOf(WidgetSize(161f, 159f)), listOf(WidgetSize(161f, 64f))))
        val cells = grid.cells(WidgetSize(161f, 159f))
        assertThat(cells.columns).isEqualTo(2)
        assertThat(cells.gapX).isEqualTo(31f)
        assertThat(cells.cellWidth).isEqualTo(65f)
    }

    @Test
    fun `without measurements and on free sizes the cells are estimated from the widget`() {
        val alone = LauncherGrid().cells(WidgetSize(161f, 159f))
        assertThat(alone.columns to alone.rows).isEqualTo(2 to 2)
        assertThat(alone.cellWidth * 2 + alone.gapX).isWithin(0.01f).of(161f)
        // Lengths that are no whole number of any cells: no grid to line up with.
        assertThat(LauncherGrid.fit(listOf(150f, 233f, 371f))).isNull()
        val free = LauncherGrid.measure(listOf(150f, 233f, 371f).map { listOf(WidgetSize(it, 150f)) })
        assertThat(free.cells(WidgetSize(371f, 150f)).columns).isEqualTo(4)
    }
}
