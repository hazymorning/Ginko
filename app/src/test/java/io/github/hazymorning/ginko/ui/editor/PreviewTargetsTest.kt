package io.github.hazymorning.ginko.ui.editor

import com.google.common.truth.Truth.assertThat
import io.github.hazymorning.ginko.render.PxRect
import io.github.hazymorning.ginko.render.SourceNode
import io.github.hazymorning.ginko.widget.Hotspot
import io.github.hazymorning.ginko.widget.ParsedAction
import io.github.hazymorning.ginko.widget.WidgetAction
import org.junit.Test

class PreviewTargetsTest {
    private val row = SourceNode(0, null, PxRect(0, 0, 400, 100), inline = false)
    private val tile = SourceNode(1, 0, PxRect(0, 0, 100, 100), inline = false)
    private val badge = SourceNode(2, 1, PxRect(60, 0, 100, 40), inline = false)
    private val text = SourceNode(3, 1, PxRect(10, 80, 50, 95), inline = true)
    private val nodes = listOf(row, tile, badge, text)

    private fun hotspot(bounds: PxRect, tagIndex: Int) =
        Hotspot(bounds, ParsedAction.Valid(WidgetAction.Refresh), null, tagIndex)

    @Test
    fun `a tap area wins over the elements under it, the smallest one first`() {
        val hotspots =
            listOf(hotspot(PxRect(0, 0, 400, 100), tagIndex = 0), hotspot(PxRect(0, 0, 100, 100), tagIndex = 1))
        val target = PreviewTargets.at(50, 50, hotspots, nodes)
        assertThat(target?.tagIndex).isEqualTo(1)
        assertThat(target?.hotspot).isEqualTo(hotspots[1])
        assertThat(target?.larger).isNull()
    }

    @Test
    fun `without a tap area the innermost element is taken, with larger ones around it`() {
        val tileTarget = PreviewTargets.at(20, 20, emptyList(), nodes)
        assertThat(tileTarget?.tagIndex).isEqualTo(1)
        assertThat(tileTarget?.hotspot).isNull()
        assertThat(tileTarget?.larger?.tagIndex).isEqualTo(0)
        assertThat(tileTarget?.larger?.larger).isNull()

        val badgeTarget = PreviewTargets.at(70, 10, emptyList(), nodes)
        assertThat(badgeTarget?.tagIndex).isEqualTo(2)
        assertThat(badgeTarget?.larger?.tagIndex).isEqualTo(1)
        assertThat(badgeTarget?.larger?.larger?.tagIndex).isEqualTo(0)
    }

    @Test
    fun `an area acts as before if a script sets its old action again`() {
        val before = hotspot(PxRect(0, 0, 100, 100), tagIndex = 1)
        val picked = before.copy(action = ParsedAction.Valid(WidgetAction.OpenApp("com.example.picked")))
        val other = hotspot(PxRect(0, 0, 400, 100), tagIndex = 0)
        assertThat(PreviewTargets.actsAsBefore(before, listOf(other, before.copy(label = "New")))).isTrue()
        assertThat(PreviewTargets.actsAsBefore(before, listOf(other, picked))).isFalse()
        assertThat(PreviewTargets.actsAsBefore(before, listOf(other))).isFalse()
    }

    @Test
    fun `text inside an element means the element, empty space means nothing`() {
        assertThat(PreviewTargets.at(20, 85, emptyList(), nodes)?.tagIndex).isEqualTo(1)
        assertThat(PreviewTargets.at(500, 50, emptyList(), nodes)).isNull()
    }

    @Test
    fun `wrappers of the same size are the same choice`() {
        val outer = SourceNode(0, null, PxRect(0, 0, 200, 100), inline = false)
        val wrapper = SourceNode(1, 0, PxRect(0, 0, 100, 100), inline = false)
        val inner = SourceNode(2, 1, PxRect(0, 0, 100, 100), inline = false)
        val target = PreviewTargets.at(50, 50, emptyList(), listOf(outer, wrapper, inner))
        assertThat(target?.tagIndex).isEqualTo(2)
        assertThat(target?.larger?.tagIndex).isEqualTo(0)
    }

    @Test
    fun `elements repeated by a loop lead to the copy around the tapped one`() {
        val first = SourceNode(4, null, PxRect(0, 0, 100, 100), inline = false)
        val second = SourceNode(4, null, PxRect(100, 0, 200, 100), inline = false)
        val firstChild = SourceNode(5, 4, PxRect(10, 10, 50, 50), inline = false)
        val secondChild = SourceNode(5, 4, PxRect(110, 10, 150, 50), inline = false)
        val nodes = listOf(first, firstChild, second, secondChild)
        val target = PreviewTargets.at(120, 20, emptyList(), nodes)
        assertThat(target?.bounds).isEqualTo(secondChild.bounds)
        assertThat(target?.larger?.bounds).isEqualTo(second.bounds)
    }
}
