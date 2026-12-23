package io.github.hazymorning.ginko.ha

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OptionalRendersTest {
    private var now = 1_000_000L
    private val renders = OptionalRenders { now }
    private val unreachable = HaError.Unreachable("timeout")

    private fun rendered(template: String, html: String) =
        renders.rendered(template, HaDocument(html, homeAssistant = true))

    @Test
    fun `after a failure the last render shows for 30 minutes, then the source`() {
        rendered("template", "rendered")
        now += OptionalRenders.FALLBACK_MILLIS
        assertThat(renders.fallback("template", unreachable))
            .isEqualTo(HaDocument("rendered", homeAssistant = true, problem = unreachable))
        now += 1
        assertThat(renders.fallback("template", unreachable))
            .isEqualTo(HaDocument("template", homeAssistant = false, problem = unreachable))
    }

    @Test
    fun `without an earlier render of the same template the source shows`() {
        val error = HaError.Template("unexpected '}'")
        rendered("other template", "rendered")
        assertThat(renders.fallback("template", error))
            .isEqualTo(HaDocument("template", homeAssistant = false, problem = error))
    }

    @Test
    fun `a newer render replaces the older one`() {
        rendered("template", "first")
        now += OptionalRenders.FALLBACK_MILLIS
        rendered("template", "second")
        now += OptionalRenders.FALLBACK_MILLIS
        assertThat(renders.fallback("template", unreachable).html).isEqualTo("second")
    }

    @Test
    fun `new settings forget the kept renders and the pause`() {
        rendered("template", "rendered by the old server")
        renders.unreachable(unreachable)
        renders.clear()
        assertThat(renders.pause()).isNull()
        assertThat(renders.fallback("template", unreachable))
            .isEqualTo(HaDocument("template", homeAssistant = false, problem = unreachable))
    }

    @Test
    fun `an unreachable server pauses Home Assistant for two minutes or until it answers`() {
        assertThat(renders.pause()).isNull()
        renders.unreachable(unreachable)
        assertThat(renders.pause()).isEqualTo(unreachable)
        now += OptionalRenders.PAUSE_MILLIS - 1
        assertThat(renders.pause()).isEqualTo(unreachable)
        now += 1
        assertThat(renders.pause()).isNull()
        renders.unreachable(unreachable)
        renders.reachable()
        assertThat(renders.pause()).isNull()
    }

    @Test
    fun `memory is bounded and the least recently used render goes first`() {
        val quarter = "x".repeat(OptionalRenders.MAX_CHARS / 4)
        rendered("a", quarter)
        rendered("b", quarter)
        rendered("c", quarter)
        assertThat(renders.fallback("a", unreachable).homeAssistant).isTrue()
        rendered("d", quarter)
        assertThat(renders.fallback("b", unreachable).homeAssistant).isFalse()
        for (kept in listOf("a", "c", "d")) assertThat(renders.fallback(kept, unreachable).homeAssistant).isTrue()
        rendered("huge", "x".repeat(OptionalRenders.MAX_CHARS))
        assertThat(renders.fallback("huge", unreachable).homeAssistant).isFalse()
        assertThat(renders.fallback("d", unreachable).homeAssistant).isTrue()
    }
}
