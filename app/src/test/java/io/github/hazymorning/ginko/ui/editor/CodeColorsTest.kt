package io.github.hazymorning.ginko.ui.editor

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test

class CodeColorsTest {
    private fun contrast(color: Color, background: Color): Float {
        val (darker, lighter) = listOf(color.luminance(), background.luminance()).sorted()
        return (lighter + 0.05f) / (darker + 0.05f)
    }

    private fun assertReadable(colors: CodeColors, backgrounds: List<Color>) {
        for ((kind, color) in colors.tokens) {
            for (background in backgrounds) {
                assertWithMessage("$kind on $background").that(contrast(color, background)).isAtLeast(4.5f)
            }
        }
    }

    @Test
    fun `every color can be read on the editor's background, also in the line of the cursor`() {
        fun withCursor(background: Color, ink: Color) =
            listOf(background, ink.copy(alpha = 0.07f).compositeOver(background))
        assertReadable(CodeColors.DARK, withCursor(Color(0xFF1D201E), ink = Color(0xFFE1E3DF)))
        assertReadable(CodeColors.DARK, withCursor(Color(0xFF201F24), ink = Color(0xFFE6E1E9)))
        assertReadable(CodeColors.LIGHT, withCursor(Color(0xFFFFFFFF), ink = Color(0xFF191C1A)))
        assertReadable(CodeColors.LIGHT, withCursor(Color(0xFFF5FBF5), ink = Color(0xFF171D19)))
    }

    @Test
    fun `the current hit stands out with dark text`() {
        val hit = CodeColors.CURRENT_HIT
        assertWithMessage("current hit").that(contrast(hit.color, hit.background)).isAtLeast(7f)
    }
}
