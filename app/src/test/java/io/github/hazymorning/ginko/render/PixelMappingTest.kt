package io.github.hazymorning.ginko.render

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class PixelMappingTest {
    @Test
    fun `edges are rounded independently so neighbors stay adjacent`() {
        val density = 2.625f
        val left = PixelMapping.cssRectToPx(0f, 0f, 33.3f, 10f, density, 1000, 1000)
        val right = PixelMapping.cssRectToPx(33.3f, 0f, 33.3f, 10f, density, 1000, 1000)
        assertThat(left).isEqualTo(PxRect(0, 0, 87, 26))
        assertThat(right).isEqualTo(PxRect(87, 0, 175, 26))
    }

    @Test
    fun `rectangles are clipped to the bitmap`() {
        assertThat(PixelMapping.cssRectToPx(-10f, -5f, 30f, 20f, 2f, 100, 100)).isEqualTo(PxRect(0, 0, 40, 30))
        assertThat(PixelMapping.cssRectToPx(40f, 40f, 30f, 30f, 2f, 100, 100)).isEqualTo(PxRect(80, 80, 100, 100))
    }

    @Test
    fun `invisible or outside elements have no rectangle`() {
        assertThat(PixelMapping.cssRectToPx(10f, 10f, 0f, 0f, 2f, 100, 100)).isNull()
        assertThat(PixelMapping.cssRectToPx(60f, 0f, 10f, 10f, 2f, 100, 100)).isNull()
        assertThat(PixelMapping.cssRectToPx(5f, 5f, 0.1f, 0.1f, 2f, 100, 100)).isNull()
    }

    @Test
    fun `widget sizes round to at least one pixel`() {
        assertThat(PixelMapping.dpToPx(250f, 2.625f)).isEqualTo(656)
        assertThat(PixelMapping.dpToPx(0.1f, 1f)).isEqualTo(1)
    }

    @Test
    fun `a viewport fits a bitmap of its size in whole CSS pixels`() {
        val widthPx = PixelMapping.dpToPx(175.4f, 2.625f)
        val heightPx = PixelMapping.dpToPx(186.2f, 2.625f)
        assertThat(PixelMapping.viewportFits(175f, 186f, widthPx, heightPx, 2.625f)).isTrue()
        assertThat(PixelMapping.viewportFits(176f, 187f, widthPx, heightPx, 2.625f)).isTrue()
    }

    @Test
    fun `a page that started before the view had its size does not fit`() {
        val widthPx = PixelMapping.dpToPx(175.4f, 2.625f)
        val heightPx = PixelMapping.dpToPx(186.2f, 2.625f)
        assertThat(PixelMapping.viewportFits(0f, 0f, widthPx, heightPx, 2.625f)).isFalse()
        assertThat(PixelMapping.viewportFits(175f, 80f, widthPx, heightPx, 2.625f)).isFalse()
        assertThat(PixelMapping.viewportFits(980f, 186f, widthPx, heightPx, 2.625f)).isFalse()
    }
}
