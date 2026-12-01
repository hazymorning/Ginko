package io.github.hazymorning.ginko.render

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/** One direction of a home screen grid: the length of a one-cell widget and the space between two cells, in dp. */
data class GridAxis(val cell: Float, val gap: Float) {
    /** How many cells a widget of [length] spans. */
    fun cells(length: Float): Int = max(1, ((length + gap) / (cell + gap)).roundToInt())

    /** The length of a widget [cells] long. */
    fun length(cells: Int): Float = cells * (cell + gap) - gap
}

/** Where a widget sits in the grid: the cells it spans and their size, as templates see it in `widget.grid`. */
data class GridCells(
    val columns: Int,
    val rows: Int,
    val cellWidth: Float,
    val cellHeight: Float,
    val gapX: Float,
    val gapY: Float,
)

/**
 * The home screen grid, measured from the widgets placed on it. Launchers report a widget's size,
 * not its cells; a widget n cells wide is n cells and n - 1 gaps wide, so two widgets of different
 * widths give the cell and the gap. Directions without a measurement are estimated from the
 * widget's own size.
 */
data class LauncherGrid(val portrait: Orientation = Orientation(), val landscape: Orientation = Orientation()) {
    data class Orientation(val x: GridAxis? = null, val y: GridAxis? = null) {
        /** How far [size] is from whole cells, in dp; directions that were not measured count as far off. */
        fun mismatch(size: WidgetSize): Float = off(x, size.widthDp) + off(y, size.heightDp)

        private fun off(axis: GridAxis?, length: Float): Float =
            if (axis == null) UNMEASURED else abs(axis.length(axis.cells(length)) - length)
    }

    /** The cells of a widget shown at [size], in the orientation that size fits. */
    fun cells(size: WidgetSize): GridCells {
        val orientation = if (landscape.mismatch(size) < portrait.mismatch(size)) landscape else portrait
        val x = orientation.x ?: estimate(size.widthDp, WIDTH_CLASSES)
        val y = orientation.y ?: estimate(size.heightDp, HEIGHT_CLASSES)
        return GridCells(x.cells(size.widthDp), y.cells(size.heightDp), x.cell, y.cell, x.gap, y.gap)
    }

    companion object {
        /** Widgets are at most this many cells long. */
        private const val MAX_CELLS = 8

        /** A cell holds at least an app icon: no grid has smaller ones (dp). */
        private const val MIN_CELL = 48f

        /** Launchers report sizes in dp from whole pixels: equal lengths may differ by this much (dp). */
        private const val TOLERANCE = 1.5f

        /** A phone with four columns leaves about 30 dp between cells of about 65 dp. */
        private const val GAP_RATIO = 0.45f
        private const val UNMEASURED = 1_000f

        /** Breakpoints in dp from one to two, three and four cells, as the built-in templates use them. */
        private val WIDTH_CLASSES = floatArrayOf(110f, 220f, 300f)
        private val HEIGHT_CLASSES = floatArrayOf(100f, 230f, 300f)

        /** The grid behind the sizes of the placed widgets, each with its sizes in portrait and landscape. */
        fun measure(widgets: List<List<WidgetSize>>): LauncherGrid {
            // Each widget's narrowest size (for its height) is the portrait one, its widest the landscape one.
            val aspect = { size: WidgetSize -> size.widthDp / size.heightDp }
            val portrait = orientation(widgets.mapNotNull { sizes -> sizes.minByOrNull(aspect) })
            val turned = widgets.filter { it.size > 1 }.map { sizes -> sizes.minBy(aspect) to sizes.maxBy(aspect) }
            // A widget spans the same cells when the screen turns; only their size changes.
            val landscape =
                Orientation(
                    x = withSpans(turned.map { (upright, wide) -> upright.widthDp to wide.widthDp }, portrait.x),
                    y = withSpans(turned.map { (upright, wide) -> upright.heightDp to wide.heightDp }, portrait.y),
                )
            return LauncherGrid(portrait, landscape)
        }

        private fun orientation(sizes: List<WidgetSize>): Orientation {
            val widths = distinct(sizes.map { it.widthDp })
            val heights = distinct(sizes.map { it.heightDp })
            val x = fit(widths)
            val y = fit(heights)
            return Orientation(
                x = x ?: widths.singleOrNull()?.let { alone(it, y, WIDTH_CLASSES) },
                y = y ?: heights.singleOrNull()?.let { alone(it, x, HEIGHT_CLASSES) },
            )
        }

        /**
         * The finest grid in which each of [lengths] (sorted, distinct) is a whole number of cells,
         * or null when there is none, as on launchers that size widgets freely.
         */
        internal fun fit(lengths: List<Float>): GridAxis? {
            if (lengths.size < 2) return null
            val shortest = lengths.first()
            val longest = lengths.last()
            var best: GridAxis? = null
            for (short in 1 until MAX_CELLS) {
                for (long in short + 1..MAX_CELLS) {
                    val pitch = (longest - shortest) / (long - short)
                    val gap = short * pitch - shortest
                    if (gap < -TOLERANCE) continue
                    val axis = GridAxis(pitch - max(gap, 0f), max(gap, 0f))
                    val plausible = axis.cell >= MIN_CELL && axis.gap <= axis.cell
                    val fits = lengths.all { abs(axis.length(axis.cells(it)) - it) <= TOLERANCE }
                    // A coarser grid that also fits would only merge cells.
                    val finer = best == null || pitch < best.cell + best.gap
                    if (plausible && fits && finer) best = axis
                }
            }
            return best
        }

        /** Landscape lengths, each with the portrait length of the same widget, whose cells it shares. */
        private fun withSpans(lengths: List<Pair<Float, Float>>, portrait: GridAxis?): GridAxis? {
            if (portrait == null) return null
            val spans = lengths.map { (upright, turned) -> portrait.cells(upright) to turned }
            val (fewest, short) = spans.minByOrNull { it.first } ?: return null
            val (most, long) = spans.maxBy { it.first }
            val axis =
                if (fewest == most) {
                    GridAxis((short - (fewest - 1) * portrait.gap) / fewest, portrait.gap)
                } else {
                    val pitch = (long - short) / (most - fewest)
                    val gap = max(fewest * pitch - short, 0f)
                    GridAxis(pitch - gap, gap)
                }
            val fits = spans.all { (cells, length) -> abs(axis.length(cells) - length) <= TOLERANCE }
            return axis.takeIf { fits && it.cell > 0 }
        }

        /** One length only: with the gap of the other direction where that is known, else as on a typical phone. */
        private fun alone(length: Float, other: GridAxis?, classes: FloatArray): GridAxis {
            if (other != null) {
                val likely =
                    (1..MAX_CELLS)
                        .map { cells -> GridAxis((length - (cells - 1) * other.gap) / cells, other.gap) }
                        .filter { it.cell >= MIN_CELL }
                        .minByOrNull { abs(it.cell - other.cell) }
                if (likely != null) return likely
            }
            return estimate(length, classes)
        }

        private fun estimate(length: Float, classes: FloatArray): GridAxis {
            val cells = classes.count { length >= it } + 1
            val cell = length / (cells + GAP_RATIO * (cells - 1))
            return GridAxis(cell, cell * GAP_RATIO)
        }

        private fun distinct(lengths: List<Float>): List<Float> = lengths.sorted().fold(mutableListOf()) {
                kept,
                length,
            ->
            if (kept.isEmpty() || length - kept.last() > TOLERANCE) kept += length
            kept
        }
    }
}
