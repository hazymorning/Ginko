package io.github.hazymorning.ginko.render

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/** One grid direction, in dp. */
data class GridAxis(val cell: Float, val gap: Float) {
    fun cells(length: Float): Int = max(1, ((length + gap) / (cell + gap)).roundToInt())

    fun length(cells: Int): Float = cells * (cell + gap) - gap
}

data class GridCells(
    val columns: Int,
    val rows: Int,
    val cellWidth: Float,
    val cellHeight: Float,
    val gapX: Float,
    val gapY: Float,
)

/** Home screen grid, worked out from the sizes of the placed widgets. */
data class LauncherGrid(val portrait: Orientation = Orientation(), val landscape: Orientation = Orientation()) {
    data class Orientation(val x: GridAxis? = null, val y: GridAxis? = null) {
        fun mismatch(size: WidgetSize): Float = off(x, size.widthDp) + off(y, size.heightDp)

        private fun off(axis: GridAxis?, length: Float): Float =
            if (axis == null) UNMEASURED else abs(axis.length(axis.cells(length)) - length)
    }

    fun cells(size: WidgetSize): GridCells {
        val orientation = if (landscape.mismatch(size) < portrait.mismatch(size)) landscape else portrait
        val x = orientation.x ?: estimate(size.widthDp, WIDTH_CLASSES)
        val y = orientation.y ?: estimate(size.heightDp, HEIGHT_CLASSES)
        return GridCells(x.cells(size.widthDp), y.cells(size.heightDp), x.cell, y.cell, x.gap, y.gap)
    }

    companion object {
        private const val MAX_CELLS = 8

        private const val MIN_CELL = 48f

        /** dp sizes come from whole pixels, so equal lengths can differ. */
        private const val TOLERANCE = 1.5f

        /** About 30 dp gaps between 65 dp cells on a four-column phone. */
        private const val GAP_RATIO = 0.45f
        private const val UNMEASURED = 1_000f

        /** dp breakpoints for 2, 3 and 4 cells, as the built-in templates use. */
        private val WIDTH_CLASSES = floatArrayOf(110f, 220f, 300f)
        private val HEIGHT_CLASSES = floatArrayOf(100f, 230f, 300f)

        fun measure(widgets: List<List<WidgetSize>>): LauncherGrid {
            // Narrowest size is portrait, widest is landscape.
            val aspect = { size: WidgetSize -> size.widthDp / size.heightDp }
            val portrait = orientation(widgets.mapNotNull { sizes -> sizes.minByOrNull(aspect) })
            val turned = widgets.filter { it.size > 1 }.map { sizes -> sizes.minBy(aspect) to sizes.maxBy(aspect) }
            // A widget spans the same cells in both orientations.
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

        /** Finest fitting grid; [lengths] must be sorted and distinct. */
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
                    val finer = best == null || pitch < best.cell + best.gap
                    if (plausible && fits && finer) best = axis
                }
            }
            return best
        }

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
