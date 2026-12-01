package io.github.hazymorning.ginko.template

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class TemplateNamesTest {
    @Test
    fun `a name is one line without hidden or direction-changing characters`() {
        assertThat(TemplateNames.clean("  Smart\nHome\t ")).isEqualTo("Smart Home")
        assertThat(
            TemplateNames.clean("Light\u202e” wants to run lock.unlock"),
        ).isEqualTo("Light ” wants to run lock.unlock")
        assertThat(TemplateNames.clean("a\u200bb\u0000c\u2028d")).isEqualTo("a b c d")
        assertThat(TemplateNames.clean("Café 🏠")).isEqualTo("Café 🏠")
        assertThat(TemplateNames.clean("\n\u200b")).isEmpty()
    }

    @Test
    fun `a long name is cut with an ellipsis, never inside an emoji`() {
        val long = TemplateNames.clean("x".repeat(100))
        assertThat(long).hasLength(60)
        assertThat(long).endsWith("…")
        assertThat(TemplateNames.clean("x".repeat(57) + "🏠🏠🏠")).isEqualTo("x".repeat(57) + "🏠…")
        assertThat(TemplateNames.clean("x".repeat(58) + "🏠🏠")).isEqualTo("x".repeat(58) + "…")
    }
}
