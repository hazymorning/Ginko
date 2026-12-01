package io.github.hazymorning.ginko.ui.editor

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext

/**
 * Monospace code field with line numbers and syntax highlighting, on the surface around it; undo
 * and redo come from [state].
 */
@Composable
fun CodeEditor(state: TextFieldState, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val textStyle =
        TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp, lineHeight = 20.sp, color = colors.onSurface)
    val scanner = remember(state) { TokenScanner() }
    LaunchedEffect(scanner) { scanner.follow(state) }
    val highlighting = remember(colors, scanner) { SyntaxHighlighting(colors, scanner) }
    val scroll = rememberScrollState()
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    Row(modifier.verticalScroll(scroll)) {
        LineNumbers(layout, scroll, textStyle.copy(color = colors.outline))
        BasicTextField(
            state = state,
            modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
            textStyle = textStyle,
            keyboardOptions =
                KeyboardOptions(
                    capitalization = KeyboardCapitalization.None,
                    autoCorrectEnabled = false,
                ),
            inputTransformation = KeepIndent,
            onTextLayout = { result -> layout = result() },
            cursorBrush = SolidColor(colors.primary),
            outputTransformation = highlighting,
        )
    }
}

/**
 * Numbers each logical line at the height of its first visual line, so wrapped lines stay aligned.
 * Only the numbers in view are drawn, as the editor scrolls as a whole; each one is laid out once.
 */
@Composable
private fun LineNumbers(layout: TextLayoutResult?, scroll: ScrollState, style: TextStyle) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val text =
        layout
            ?.layoutInput
            ?.text
            ?.text
            .orEmpty()
    val lineStarts = remember(text) { LineNumbering.starts(text) }
    val numbers = remember(measurer, style, density) { HashMap<Int, TextLayoutResult>() }
    val digits = lineStarts.size.toString().length
    val height = with(density) { (layout?.size?.height ?: 0).toDp() } + 16.dp
    Box(
        Modifier
            .width(20.dp + (digits * 8).dp)
            .height(height)
            // In its own layer, scrolling redraws only the numbers, and the blinking cursor does not redraw them.
            .graphicsLayer()
            .drawBehind {
                val result = layout ?: return@drawBehind
                val top = 8.dp.toPx()
                val viewTop = scroll.value - top
                val first = result.getLineStart(result.getLineForVerticalPosition(viewTop))
                val last = result.getLineStart(result.getLineForVerticalPosition(viewTop + scroll.viewportSize))
                for (index in LineNumbering.shown(lineStarts, first, last)) {
                    val number = numbers.getOrPut(index) { measurer.measure((index + 1).toString(), style) }
                    val y = top + result.getLineTop(result.getLineForOffset(lineStarts[index]))
                    drawText(number, topLeft = Offset(size.width - number.size.width - 4.dp.toPx(), y))
                }
            },
    )
}

/** Where the logical lines of a text start, and which of them a part of the text shows. */
internal object LineNumbering {
    fun starts(text: CharSequence): IntArray {
        val starts = IntArray(text.count { it == '\n' } + 1)
        var line = 1
        text.forEachIndexed { index, char -> if (char == '\n') starts[line++] = index + 1 }
        return starts
    }

    /** The lines from the one around offset [first] to the one around offset [last]. */
    fun shown(starts: IntArray, first: Int, last: Int): IntRange = lineAt(starts, first)..lineAt(starts, last)

    private fun lineAt(starts: IntArray, offset: Int): Int {
        val found = starts.binarySearch(offset)
        return if (found >= 0) found else -found - 2
    }
}

/**
 * Scans the text for [SyntaxHighlighting] off the main thread, as a scan of a large template takes
 * longer than a frame; while the user types, it waits for a pause.
 */
private class TokenScanner {
    var latest by mutableStateOf<Scan?>(null)
        private set

    suspend fun follow(state: TextFieldState) {
        snapshotFlow { state.text.toString() }.collectLatest { text ->
            // The template the editor opens with is colored right away, edits once typing pauses.
            if (!latest?.text.isNullOrEmpty()) delay(SCAN_DELAY_MILLIS)
            latest = withContext(Dispatchers.Default) { Scan(text, CodeTokens.scan(text)) }
        }
    }

    class Scan(val text: String, val tokens: List<Token>)
}

/** Colors HTML, CSS, JavaScript and Jinja without changing the text. */
private class SyntaxHighlighting(colors: ColorScheme, private val scanner: TokenScanner) : OutputTransformation {
    private val styles =
        mapOf(
            TokenKind.TAG to SpanStyle(color = colors.primary),
            TokenKind.ATTRIBUTE to SpanStyle(color = colors.tertiary),
            TokenKind.STRING to SpanStyle(color = colors.secondary),
            TokenKind.COMMENT to SpanStyle(color = colors.outline),
            TokenKind.KEYWORD to SpanStyle(color = colors.primary),
            TokenKind.NUMBER to SpanStyle(color = colors.tertiary),
            TokenKind.PROPERTY to SpanStyle(color = colors.primary),
            TokenKind.TEMPLATE to SpanStyle(color = colors.onTertiaryContainer, background = colors.tertiaryContainer),
        )

    override fun TextFieldBuffer.transformOutput() {
        val scan = scanner.latest ?: return
        // Until the next scan, the last one's tokens follow the edits.
        val tokens = CodeTokens.carryOver(scan.tokens, scan.text, asCharSequence())
        if (tokens.isEmpty()) return
        // Compose records every style as a change and checks it against all earlier ones, merging only
        // touching changes; a first, empty style over the whole text keeps them at one instead of thousands.
        addStyle(SpanStyle(), 0, length)
        for (token in tokens) {
            styles[token.kind]?.let { addStyle(it, token.start, token.end) }
        }
    }
}

private const val SCAN_DELAY_MILLIS = 100L

/** A line break typed on the keyboard keeps the indentation of the line it ends. */
private object KeepIndent : InputTransformation {
    override fun TextFieldBuffer.transformInput() {
        if (changes.changeCount != 1) return
        val inserted = changes.getRange(0)
        if (changes.getOriginalRange(0).length != 0 || inserted.length != 1 || charAt(inserted.start) != '\n') return
        var lineStart = inserted.start
        while (lineStart > 0 && charAt(lineStart - 1) != '\n') lineStart--
        var indentEnd = lineStart
        while (indentEnd < inserted.start && (charAt(indentEnd) == ' ' || charAt(indentEnd) == '\t')) indentEnd++
        if (indentEnd == lineStart) return
        val indent = asCharSequence().substring(lineStart, indentEnd)
        replace(inserted.end, inserted.end, indent)
        selection = TextRange(inserted.end + indent.length)
    }
}
