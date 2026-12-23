package io.github.hazymorning.ginko.widget

import android.content.Context
import android.icu.text.BreakIterator
import android.icu.util.ULocale
import android.util.SizeF
import android.util.TypedValue
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.annotation.LayoutRes
import io.github.hazymorning.ginko.R
import kotlin.math.ceil
import kotlin.math.floor

/**
 * Chooses how a widget message shows at each size: in the largest text that fits there whole, with its icon where
 * there is room. Measures the layouts as home screens draw them.
 */
internal class MessageFit(context: Context, private val text: String) {
    data class Form(@LayoutRes val layout: Int, val textSp: Float, val lines: Int)

    private val homeScreenContext = ContextThemeWrapper(context, android.R.style.Theme_DeviceDefault_DayNight)
    private val density = context.resources.displayMetrics.density
    private val breaks =
        BreakIterator.getLineInstance(ULocale.forLocale(context.resources.configuration.locales[0])).also {
            it.setText(text)
        }
    private val probes = HashMap<Pair<Int, Float>, Probe>()

    /**
     * The forms to offer home screens, by the size each is for: for each size the launcher [reported], the largest that
     * fits; and for each layout and line count, the size from which it fits at full text size. Null stands for the icon
     * alone, which fits any size.
     */
    fun forms(reported: List<SizeF>): Map<SizeF, Form?> {
        val forms = LinkedHashMap<SizeF, Form?>()
        forms[SizeF(0f, 0f)] = null
        for (size in reported) {
            val key = SizeF(ceil(size.width), ceil(size.height))
            largest(key)?.let { forms.putIfAbsent(key, it) }
        }
        for ((key, form) in steps()) forms.putIfAbsent(key, form)
        return forms.entries.take(MAX_FORMS).associate { it.toPair() }
    }

    /** The largest form that fits every widget a home screen may show the form for [key] in; null if none does. */
    fun largest(key: SizeF): Form? {
        val width = fewestPixels(key.width)
        val height = fewestPixels(key.height)
        return FORMS.firstNotNullOfOrNull { (layout, textSp) ->
            probe(layout, textSp)
                .wholeWordsIn(width)
                ?.takeIf { it.lines <= MAX_LINES && it.height <= height }
                ?.let { Form(layout, textSp, it.lines) }
        }
    }

    private fun steps(): Map<SizeF, Form> = buildMap {
        for (layout in LAYOUTS) {
            val probe = probe(layout, TEXT_SP)
            var widest = probe.widthOfOneLine()
            for (lines in 1..MAX_LINES) {
                var low = 1
                var high = widest
                while (low < high) {
                    val middle = (low + high) / 2
                    val needed = probe.wholeWordsIn(middle)?.lines ?: Int.MAX_VALUE
                    if (needed <= lines) high = middle else low = middle + 1
                }
                probe.wholeWordsIn(high)?.takeIf { it.lines == lines }?.let {
                    put(SizeF(key(high), key(it.height)), Form(layout, TEXT_SP, lines))
                }
                widest = high
            }
        }
    }

    /**
     * The fewest pixels of a widget that a home screen may show the form for [key] dp in: it rounds the widget's size
     * up, then allows a dp more.
     */
    private fun fewestPixels(key: Float): Int = floor((ceil(key) - 1) * density).toInt() + 1

    private fun key(px: Int): Float = ceil(px / density) + 1

    private fun probe(@LayoutRes layout: Int, textSp: Float): Probe =
        probes.getOrPut(layout to textSp) { Probe(layout, textSp) }

    private class Measured(val lines: Int, val height: Int)

    private inner class Probe(@LayoutRes layout: Int, textSp: Float) {
        private val root = LayoutInflater.from(homeScreenContext).inflate(layout, FrameLayout(homeScreenContext), false)
        private val view =
            root.findViewById<TextView>(R.id.widget_message_text).apply {
                setTextSize(TypedValue.COMPLEX_UNIT_SP, textSp)
                text = this@MessageFit.text
            }

        fun wholeWordsIn(width: Int): Measured? {
            root.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            )
            val layout = view.layout ?: return null
            val lines = layout.lineCount
            val splitsWord = (0 until lines - 1).any { !breaks.isBoundary(layout.getLineEnd(it)) }
            return if (splitsWord) null else Measured(lines, root.measuredHeight)
        }

        fun widthOfOneLine(): Int {
            root.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
            return root.measuredWidth + 1
        }
    }

    private companion object {
        const val TEXT_SP = 14f
        const val SMALL_TEXT_SP = 11f
        const val MAX_LINES = 4
        const val MAX_FORMS = 16

        val LAYOUTS = listOf(R.layout.widget_message, R.layout.widget_message_text)

        /** Larger text first, and at each size with the icon first. */
        val FORMS = listOf(TEXT_SP, SMALL_TEXT_SP).flatMap { textSp -> LAYOUTS.map { it to textSp } }
    }
}
