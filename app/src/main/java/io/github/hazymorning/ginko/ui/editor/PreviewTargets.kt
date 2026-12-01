package io.github.hazymorning.ginko.ui.editor

import io.github.hazymorning.ginko.render.PxRect
import io.github.hazymorning.ginko.render.SourceNode
import io.github.hazymorning.ginko.widget.Hotspot

/** Something in the preview the user tapped to choose what it does. */
data class PreviewTarget(
    val bounds: PxRect,
    /** The element's tag in the source, or null if the page created it (for example a script). */
    val source: Int?,
    /** The tap area, if the element already has an action. */
    val hotspot: Hotspot?,
    /** A larger element around it that could take the action instead. */
    val larger: PreviewTarget?,
)

/** Finds what a tap in the preview refers to. Coordinates and bounds are bitmap pixels. */
object PreviewTargets {
    /**
     * The smallest tap area at the point; otherwise the smallest element of the source there that
     * is not part of a line of text (a tap on an icon inside a tile means the tile).
     */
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
        // Nodes come in document order, so of equally large ones the last is the innermost.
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

    /**
     * The nearest element around [node] that is visibly larger; elements of the same size (such as
     * a wrapper) are passed over. With a Jinja loop several elements share a tag, so the one around
     * [node] is taken.
     */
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
