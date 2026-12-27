package io.github.hazymorning.ginko.ui.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.hazymorning.ginko.R

@Composable
internal fun SearchBar(search: CodeSearch, onReplacedAll: (Int) -> Unit) {
    val wide = LocalWindowInfo.current.containerDpSize.width >= WIDE
    val bar =
        Modifier
            .windowInsetsPadding(TopAppBarDefaults.windowInsets)
            .padding(top = 6.dp, bottom = 8.dp)
    NoSuggestions {
        if (wide) {
            Row(bar, verticalAlignment = Alignment.CenterVertically) {
                FindRow(search, Modifier.weight(1f))
                ReplaceRow(search, onReplacedAll, Modifier.weight(1f).padding(start = 8.dp))
            }
        } else {
            Column(bar, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                FindRow(search)
                ReplaceRow(search, onReplacedAll, Modifier.padding(start = 48.dp))
            }
        }
    }
}

@Composable
private fun FindRow(search: CodeSearch, modifier: Modifier = Modifier) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val found = search.hits.isNotEmpty()
    Row(modifier.padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = search::close) {
            Icon(painterResource(R.drawable.ic_close), stringResource(R.string.search_close))
        }
        PillField(
            search.query,
            stringResource(R.string.search_hint),
            ImeAction.Search,
            onAction = search::next,
            onFocused = { search.focused = search.query },
            modifier = Modifier.weight(1f).focusRequester(focus),
        ) {
            if (search.query.text.isNotEmpty()) {
                Text(
                    if (found) {
                        stringResource(R.string.search_count, search.current + 1, search.hits.size)
                    } else {
                        stringResource(R.string.search_none)
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            MatchCase(search.matchCase, onChange = { search.matchCase = it })
        }
        IconButton(onClick = search::previous, Modifier.size(STEP_SIZE), enabled = found) {
            Icon(
                painterResource(R.drawable.ic_expand_more),
                stringResource(R.string.search_previous),
                Modifier.rotate(HALF_TURN),
            )
        }
        IconButton(onClick = search::next, Modifier.size(STEP_SIZE), enabled = found) {
            Icon(painterResource(R.drawable.ic_expand_more), stringResource(R.string.search_next))
        }
    }
}

@Composable
private fun ReplaceRow(search: CodeSearch, onReplacedAll: (Int) -> Unit, modifier: Modifier = Modifier) {
    val found = search.hits.isNotEmpty()
    Row(
        modifier.padding(end = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PillField(
            search.replacement,
            stringResource(R.string.search_replacement_hint),
            ImeAction.Done,
            onAction = search::replace,
            onFocused = { search.focused = search.replacement },
            modifier = Modifier.weight(1f),
        )
        FilledTonalButton(onClick = search::replace, enabled = found, contentPadding = BUTTON_PADDING) {
            Text(stringResource(R.string.search_replace), maxLines = 1)
        }
        FilledTonalButton(
            onClick = { onReplacedAll(search.replaceAll()) },
            enabled = found,
            contentPadding = BUTTON_PADDING,
        ) { Text(stringResource(R.string.search_replace_all), maxLines = 1) }
    }
}

@Composable
internal fun PillField(
    state: TextFieldState,
    hint: String,
    imeAction: ImeAction,
    onAction: () -> Unit,
    modifier: Modifier = Modifier,
    onFocused: () -> Unit = {},
    trailing: @Composable () -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    val style = MaterialTheme.typography.bodyLarge
    BasicTextField(
        state = state,
        modifier =
            modifier
                .onFocusChanged { if (it.isFocused) onFocused() }
                .semantics { contentDescription = hint },
        textStyle = style.copy(color = colors.onSurface, textDirection = TextDirection.ContentOrLtr),
        keyboardOptions = CodeKeyboard.copy(imeAction = imeAction),
        onKeyboardAction = KeyboardActionHandler { onAction() },
        lineLimits = TextFieldLineLimits.SingleLine,
        cursorBrush = SolidColor(colors.primary),
        decorator = { field ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 44.dp)
                    .background(colors.surfaceContainerHighest, CircleShape)
                    .padding(start = 16.dp, end = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f)) {
                    if (state.text.isEmpty()) {
                        Text(
                            hint,
                            style = style,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    field()
                }
                trailing()
            }
        },
    )
}

@Composable
private fun MatchCase(on: Boolean, onChange: (Boolean) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val description = stringResource(R.string.search_match_case)
    Box(
        Modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(if (on) colors.secondaryContainer else Color.Transparent)
            .toggleable(on, role = Role.Checkbox, onValueChange = onChange)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            "Aa",
            style = MaterialTheme.typography.labelLarge,
            color = if (on) colors.onSecondaryContainer else colors.onSurfaceVariant,
        )
    }
}

private val WIDE = 600.dp
private val STEP_SIZE = 42.dp
private const val HALF_TURN = 180f
private val BUTTON_PADDING = PaddingValues(horizontal = 14.dp)
