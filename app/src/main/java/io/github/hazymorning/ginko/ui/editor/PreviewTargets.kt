package io.github.hazymorning.ginko.ui.editor

import io.github.hazymorning.ginko.render.PxRect
import io.github.hazymorning.ginko.render.SourceNode
import io.github.hazymorning.ginko.widget.Hotspot

data class PreviewTarget(val bounds: PxRect, val tagIndex: Int?, val hotspot: Hotspot?, val larger: PreviewTarget?)

object PreviewTargets {
    fun at(x: Int, y: Int, hotspots: List<Hotspot>, nodes: List<SourceNode>): PreviewTarget? {
        val hit = hotspots.filter { it.bounds.contains(x, y) }.minByOrNull { it.bounds.area }
        if (hit != null) return of(hit)
        return innermost(x, y, nodes.filterNot { it.inline })?.let { ofNode(it, nodes) }
    }

    fun innermost(x: Int, y: Int, nodes: List<SourceNode>): SourceNode? =
        nodes.asReversed().filter { it.bounds.contains(x, y) }.minByOrNull { it.bounds.area }

    /** Whether the element of [before] still does the same in a preview with these [hotspots]. */
    fun actsAsBefore(before: Hotspot, hotspots: List<Hotspot>): Boolean =
        hotspots.any { it.tagIndex == before.tagIndex && it.action == before.action }

    fun of(hotspot: Hotspot) = PreviewTarget(hotspot.bounds, hotspot.tagIndex, hotspot, larger = null)

    private fun ofNode(node: SourceNode, nodes: List<SourceNode>): PreviewTarget =
        PreviewTarget(node.bounds, node.tagIndex, hotspot = null, larger = larger(node, nodes))

    /** Jinja loops repeat a tag, so the parent is matched by bounds too. */
    private fun larger(node: SourceNode, nodes: List<SourceNode>): PreviewTarget? {
        var current = node
        while (true) {
            val parentTagIndex = current.parentTagIndex ?: return null
            val parent =
                nodes
                    .filter { it.tagIndex == parentTagIndex && it.bounds.contains(current.bounds) }
                    .minByOrNull { it.bounds.area } ?: return null
            if (parent.bounds != node.bounds) return ofNode(parent, nodes)
            current = parent
        }
    }
}
