package io.github.hazymorning.ginko.ui.editor

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle

/** Fixed, since the dynamic color roles are too much alike to tell the parts of the code apart. */
@Immutable
internal class CodeColors(val tokens: Map<TokenKind, Color>, val hit: Color) {
    companion object {
        val DARK =
            CodeColors(
                mapOf(
                    TokenKind.TAG to Color(0xFF7FD6C2),
                    TokenKind.ATTRIBUTE to Color(0xFFE8C37E),
                    TokenKind.STRING to Color(0xFFB5DB8E),
                    TokenKind.COMMENT to Color(0xFF98A29C),
                    TokenKind.KEYWORD to Color(0xFFCFA6F2),
                    TokenKind.NUMBER to Color(0xFFF5A27A),
                    TokenKind.PROPERTY to Color(0xFF8FBCF5),
                ),
                hit = Color(0x66C79A2E),
            )

        val LIGHT =
            CodeColors(
                mapOf(
                    TokenKind.TAG to Color(0xFF00695C),
                    TokenKind.ATTRIBUTE to Color(0xFF8A5300),
                    TokenKind.STRING to Color(0xFF3D6B12),
                    TokenKind.COMMENT to Color(0xFF616A64),
                    TokenKind.KEYWORD to Color(0xFF7A3EB1),
                    TokenKind.NUMBER to Color(0xFFA63A0C),
                    TokenKind.PROPERTY to Color(0xFF1F5FAE),
                ),
                hit = Color(0x66FFD54F),
            )

        val CURRENT_HIT = SpanStyle(color = Color(0xFF1B1B1B), background = Color(0xFFFFC857))
    }
}

@Composable
internal fun codeStyles(): Map<TokenKind, SpanStyle> {
    val colors = codeColors()
    val scheme = MaterialTheme.colorScheme
    return remember(colors, scheme) {
        colors.tokens.mapValues { (_, color) -> SpanStyle(color = color) } +
            (TokenKind.TEMPLATE to SpanStyle(scheme.onTertiaryContainer, background = scheme.tertiaryContainer))
    }
}

@Composable
internal fun codeColors(): CodeColors = if (isSystemInDarkTheme()) CodeColors.DARK else CodeColors.LIGHT
