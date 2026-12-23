package io.github.hazymorning.ginko.ui.editor

import io.github.hazymorning.ginko.render.LauncherGrid
import io.github.hazymorning.ginko.render.WidgetSize
import io.github.hazymorning.ginko.widget.WidgetSizes

data class PreviewSize(val size: WidgetSize, val columns: Int, val rows: Int, val kind: Kind) {
    enum class Kind {
        /** The widget the editor was opened for: the one being set up, or the one tapped. */
        THIS_WIDGET,

        /** A widget that shows this template. */
        YOUR_WIDGET,

        NEW_WIDGET,
        OTHER,
    }

    val cells: Pair<Int, Int> get() = columns to rows
}

data class PlacedWidget(val id: Int, val templateId: String?, val size: WidgetSize)

object PreviewSizes {
    private val ALWAYS_OFFERED = listOf(1 to 1, 2 to 1, 2 to 2, 4 to 1, 4 to 2, 4 to 4)
    private val NEW_WIDGET = WidgetSizes.NEW_COLUMNS to WidgetSizes.NEW_ROWS

    /**
     * Sizes for the template [templateId], opened for the widget [widgetId]: the widgets on the home screen and common
     * sizes, one for each number of cells, by width.
     */
    fun of(
        grid: LauncherGrid,
        turned: Boolean,
        widgets: List<PlacedWidget>,
        templateId: String,
        widgetId: Int,
    ): List<PreviewSize> {
        fun placed(widget: PlacedWidget, kind: PreviewSize.Kind): PreviewSize {
            val cells = grid.cells(widget.size)
            return PreviewSize(widget.size, cells.columns, cells.rows, kind)
        }

        fun common(cells: Pair<Int, Int>, kind: PreviewSize.Kind): PreviewSize =
            PreviewSize(grid.size(cells.first, cells.second, turned), cells.first, cells.second, kind)

        val others = widgets.filter { it.id != widgetId }
        val byPriority =
            widgets.filter { it.id == widgetId }.map { placed(it, PreviewSize.Kind.THIS_WIDGET) } +
                others.filter { it.templateId == templateId }.map { placed(it, PreviewSize.Kind.YOUR_WIDGET) } +
                common(NEW_WIDGET, PreviewSize.Kind.NEW_WIDGET) +
                others.filter { it.templateId != templateId }.map { placed(it, PreviewSize.Kind.OTHER) } +
                ALWAYS_OFFERED.map { common(it, PreviewSize.Kind.OTHER) }
        return byPriority.distinctBy { it.cells }.sortedWith(compareBy(PreviewSize::columns, PreviewSize::rows))
    }

    /**
     * The widget the editor was opened for, else the smallest one with the template, else a new widget's size. A
     * widget whose size the launcher has not told yet is about to be placed, at a new widget's size.
     */
    fun default(sizes: List<PreviewSize>, openedForWidget: Boolean): PreviewSize {
        // A widget with the cells of a new one stands in for it.
        val newWidget = sizes.firstOrNull { it.cells == NEW_WIDGET }
        return sizes.firstOrNull { it.kind == PreviewSize.Kind.THIS_WIDGET }
            ?: newWidget?.takeIf { openedForWidget }
            ?: sizes.filter { it.kind == PreviewSize.Kind.YOUR_WIDGET }.minByOrNull { it.size.area }
            ?: newWidget
            ?: sizes.first()
    }
}
