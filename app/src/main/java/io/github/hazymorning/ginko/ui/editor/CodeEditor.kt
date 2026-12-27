package io.github.hazymorning.ginko.ui.editor

import android.text.InputType
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.PlatformTextInputInterceptor
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/** Where the code scrolls to. Every request is a new object, so that asking for the same place again works. */
class CodePlace(val offset: Int)

@Composable
internal fun CodeEditor(
    state: TextFieldState,
    search: CodeSearch,
    place: CodePlace?,
    onPlaceShown: () -> Unit,
    onFocusChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val textStyle =
        TextStyle(
            fontFamily = FontFamily.Monospace,
            fontSize = 13.sp,
            lineHeight = 20.sp,
            // Untrimmed, so that a line number measured alone sits at the height of its line.
            lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
            color = colors.onSurface,
        )
    val scanner = remember(state) { TokenScanner() }
    LaunchedEffect(scanner) { scanner.follow(state) }
    val styles = codeStyles()
    val highlighting = remember(styles, scanner, search) { SyntaxHighlighting(styles, scanner, search) }
    val scroll = rememberScrollState()
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val shownText =
        layout
            ?.layoutInput
            ?.text
            ?.text
            .orEmpty()
    val lineStarts = remember(shownText) { LineNumbering.starts(shownText) }
    val numbersWidth = 20.dp + 8.dp * lineStarts.size.toString().length
    LaunchedEffect(place) {
        if (place == null) return@LaunchedEffect
        scroll.reveal(place.offset, state) { layout }
        onPlaceShown()
    }
    val hit = search.hits.getOrNull(search.current)
    LaunchedEffect(hit) {
        if (hit != null) scroll.reveal(hit.start, state) { layout }
    }
    val lineColor = colors.onSurface.copy(alpha = CURRENT_LINE_ALPHA)
    val hitColor = codeColors().hit
    BoxWithConstraints(modifier) {
        val viewport = maxHeight
        Row(
            Modifier.verticalScroll(scroll).drawBehind {
                val result = layout ?: return@drawBehind
                val top = VERTICAL_PADDING.toPx()
                val cursor = state.selection.end
                if (cursor <= result.layoutInput.text.length) {
                    val (first, last) = result.rowsOfLine(cursor)
                    val lineTop = result.getLineTop(first)
                    val height = result.getLineBottom(last) - lineTop
                    drawRect(lineColor, Offset(0f, top + lineTop), Size(size.width, height))
                }
                translate((numbersWidth + CODE_START).toPx(), top) {
                    for (shown in search.hitsWithin(result, scroll, top)) {
                        drawPath(result.getPathForRange(shown.start, shown.end), hitColor)
                    }
                }
            },
        ) {
            LineNumbers(
                lineStarts,
                layout,
                scroll,
                textStyle.copy(color = colors.outline),
                Modifier.width(numbersWidth),
            )
            NoSuggestions {
                BasicTextField(
                    state = state,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = viewport)
                            .onFocusChanged { onFocusChange(it.isFocused) }
                            .padding(
                                start = CODE_START,
                                end = 16.dp,
                                top = VERTICAL_PADDING,
                                bottom = VERTICAL_PADDING,
                            ),
                    textStyle = textStyle,
                    keyboardOptions = CodeKeyboard,
                    inputTransformation = KeepIndent,
                    onTextLayout = { result -> layout = result() },
                    cursorBrush = SolidColor(colors.primary),
                    outputTransformation = highlighting,
                )
            }
        }
    }
}

internal val CodeKeyboard =
    KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false)

/** [CodeKeyboard] only turns off corrections: keyboards still offer words unless the input type says otherwise. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun NoSuggestions(content: @Composable () -> Unit) {
    val interceptor =
        remember {
            PlatformTextInputInterceptor { request, nextHandler ->
                nextHandler.startInputMethod(
                    PlatformTextInputMethodRequest { attributes ->
                        request.createInputConnection(attributes).also {
                            attributes.inputType = attributes.inputType or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                        }
                    },
                )
            }
        }
    InterceptPlatformTextInput(interceptor, content)
}

/** Code is written in this direction in every language. */
@Composable
internal fun LeftToRight(content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr, content = content)

private suspend fun ScrollState.reveal(offset: Int, code: TextFieldState, layout: () -> TextLayoutResult?) {
    val shown =
        snapshotFlow { layout() to viewportSize }
            .first { (result, height) -> height > 0 && result?.layoutInput?.text?.length == code.text.length }
            .first ?: return
    val line = shown.getLineForOffset(offset.coerceIn(0, shown.layoutInput.text.length))
    val top = shown.getLineTop(line)
    val margin = (shown.getLineBottom(line) - top) * REVEAL_MARGIN_LINES
    if (top - margin >= value && top + margin <= value + viewportSize) return
    scrollTo((top - viewportSize * REVEAL_AT).roundToInt())
}

private fun TextLayoutResult.rowsOfLine(offset: Int): Pair<Int, Int> {
    val text = layoutInput.text.text
    val start = text.lastIndexOf('\n', offset - 1) + 1
    val end = text.indexOf('\n', offset).let { if (it < 0) text.length else it }
    return getLineForOffset(start) to getLineForOffset(end)
}

/** Without the current hit, which has a color of its own. */
private fun CodeSearch.hitsWithin(layout: TextLayoutResult, scroll: ScrollState, top: Float): List<TextRange> {
    if (hits.isEmpty()) return emptyList()
    val viewTop = scroll.value - top
    val first = layout.getLineStart(layout.getLineForVerticalPosition(viewTop))
    val last = layout.getLineEnd(layout.getLineForVerticalPosition(viewTop + scroll.viewportSize))
    val currentHit = hits.getOrNull(current)
    return hits.filter {
        it.end > first && it.start < last && it != currentHit &&
            it.end <= layout.layoutInput.text.length
    }
}

@Composable
private fun LineNumbers(
    lineStarts: IntArray,
    layout: TextLayoutResult?,
    scroll: ScrollState,
    style: TextStyle,
    modifier: Modifier = Modifier,
) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val numbers = remember(measurer, style, density) { HashMap<Int, TextLayoutResult>() }
    val height = with(density) { (layout?.size?.height ?: 0).toDp() } + VERTICAL_PADDING * 2
    Box(
        modifier
            .height(height)
            .graphicsLayer()
            .drawBehind {
                val result = layout ?: return@drawBehind
                val top = VERTICAL_PADDING.toPx()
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

internal object LineNumbering {
    fun starts(text: CharSequence): IntArray {
        val starts = IntArray(text.count { it == '\n' } + 1)
        var line = 1
        text.forEachIndexed { index, char -> if (char == '\n') starts[line++] = index + 1 }
        return starts
    }

    fun shown(starts: IntArray, first: Int, last: Int): IntRange = lineAt(starts, first)..lineAt(starts, last)

    private fun lineAt(starts: IntArray, offset: Int): Int {
        val found = starts.binarySearch(offset)
        return if (found >= 0) found else -found - 2
    }
}

private class TokenScanner {
    var latest by mutableStateOf<Scan?>(null)
        private set

    suspend fun follow(state: TextFieldState) {
        snapshotFlow { state.text.toString() }.collectLatest { text ->
            if (!latest?.text.isNullOrEmpty()) delay(SCAN_DELAY_MILLIS)
            latest = withContext(Dispatchers.Default) { Scan(text, CodeTokens.scan(text)) }
        }
    }

    class Scan(val text: String, val tokens: List<Token>)
}

private class SyntaxHighlighting(
    private val styles: Map<TokenKind, SpanStyle>,
    private val scanner: TokenScanner,
    private val search: CodeSearch,
) : OutputTransformation {
    override fun TextFieldBuffer.transformOutput() {
        val scan = scanner.latest ?: return
        val tokens = CodeTokens.carryOver(scan.tokens, scan.text, asCharSequence())
        if (tokens.isNotEmpty()) mergeFollowingStyles()
        for (token in tokens) {
            styles[token.kind]?.let { addStyle(it, token.start, token.end) }
        }
        search.hits
            .getOrNull(search.current)
            ?.takeIf { it.end <= length }
            ?.let { addStyle(CodeColors.CURRENT_HIT, it.start, it.end) }
    }

    private fun TextFieldBuffer.mergeFollowingStyles() = addStyle(SpanStyle(), 0, length)
}

private const val SCAN_DELAY_MILLIS = 100L

private const val CURRENT_LINE_ALPHA = 0.07f
private const val REVEAL_AT = 0.3f
private const val REVEAL_MARGIN_LINES = 2
private val VERTICAL_PADDING = 8.dp
private val CODE_START = 8.dp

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
