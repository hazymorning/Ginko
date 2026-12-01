package io.github.hazymorning.ginko.ha

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class OptionalRendersTest {
    private var now = 1_000_000L
    private val renders = OptionalRenders { now }
    private val unreachable = HaError.Unreachable("timeout")

    @Test
    fun `after a failure the last render shows for 30 minutes, then the source`() {
        renders.rendered("template", "rendered")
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
        renders.rendered("other template", "rendered")
        assertThat(renders.fallback("template", error))
            .isEqualTo(HaDocument("template", homeAssistant = false, problem = error))
    }

    @Test
    fun `a newer render replaces the older one`() {
        renders.rendered("template", "first")
        now += OptionalRenders.FALLBACK_MILLIS
        renders.rendered("template", "second")
        now += OptionalRenders.FALLBACK_MILLIS
        assertThat(renders.fallback("template", unreachable).html).isEqualTo("second")
    }

    @Test
    fun `new settings forget the kept renders and the pause`() {
        renders.rendered("template", "rendered by the old server")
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
        val quarter = "x".repeat((OptionalRenders.MAX_CHARS / 4).toInt())
        renders.rendered("a", quarter)
        renders.rendered("b", quarter)
        renders.rendered("c", quarter)
        // Using "a" makes "b" the oldest.
        assertThat(renders.fallback("a", unreachable).homeAssistant).isTrue()
        renders.rendered("d", quarter)
        assertThat(renders.fallback("b", unreachable).homeAssistant).isFalse()
        for (kept in listOf("a", "c", "d")) assertThat(renders.fallback(kept, unreachable).homeAssistant).isTrue()
        // Larger than all of the memory: not kept at all.
        renders.rendered("huge", "x".repeat(OptionalRenders.MAX_CHARS.toInt()))
        assertThat(renders.fallback("huge", unreachable).homeAssistant).isFalse()
    }
}
