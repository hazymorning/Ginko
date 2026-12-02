package io.github.hazymorning.ginko.ui.editor

import io.github.hazymorning.ginko.render.PxRect
import io.github.hazymorning.ginko.render.SourceNode
import io.github.hazymorning.ginko.widget.Hotspot

data class PreviewTarget(val bounds: PxRect, val source: Int?, val hotspot: Hotspot?, val larger: PreviewTarget?)

object PreviewTargets {
    fun at(
        x: Int,
        y: Int,
        hotspots: List<Hotspot>,
        hotspotSources: List<Int?>,
        nodes: List<SourceNode>,
    ): PreviewTarget? {
        val hit =
            hotspots.indices
                .filter { index -> hotspots[index].bounds.contains(x, y) }
                .minByOrNull { index -> hotspots[index].bounds.area }
        if (hit != null) return ofHotspot(hit, hotspots, hotspotSources)
        // Document order: of equal sizes, the last is the innermost.
        val node =
            nodes
                .withIndex()
                .filter { (_, node) -> !node.inline && node.bounds.contains(x, y) }
                .minWithOrNull(compareBy({ it.value.bounds.area }, { -it.index }))
                ?.value ?: return null
        return ofNode(node, nodes)
    }

    fun ofHotspot(index: Int, hotspots: List<Hotspot>, hotspotSources: List<Int?>): PreviewTarget? {
        val hotspot = hotspots.getOrNull(index) ?: return null
        return PreviewTarget(hotspot.bounds, hotspotSources.getOrNull(index), hotspot, larger = null)
    }

    private fun ofNode(node: SourceNode, nodes: List<SourceNode>): PreviewTarget =
        PreviewTarget(node.bounds, node.source, hotspot = null, larger = larger(node, nodes))

    /** Jinja loops repeat a tag, so the parent is matched by bounds too. */
    private fun larger(node: SourceNode, nodes: List<SourceNode>): PreviewTarget? {
        var current = node
        while (true) {
            val parentSource = current.parent ?: return null
            val parent =
                nodes
                    .filter { it.source == parentSource && it.bounds.contains(current.bounds) }
                    .minByOrNull { it.bounds.area } ?: return null
            if (parent.bounds != node.bounds) return ofNode(parent, nodes)
            current = parent
        }
    }
}
