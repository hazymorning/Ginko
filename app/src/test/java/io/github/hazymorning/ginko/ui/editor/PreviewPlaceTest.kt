package io.github.hazymorning.ginko.ui.editor

import androidx.compose.ui.unit.dp
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class PreviewPlaceTest {
    private fun place(width: Int, height: Int, keyboard: Int = 0) = PreviewPlace.of(width.dp, height.dp, keyboard.dp)

    @Test
    fun `stays in view above the settings, or beside them on a wide screen`() {
        assertThat(place(412, 680)).isEqualTo(PreviewPlace.ABOVE)
        assertThat(place(360, 400)).isEqualTo(PreviewPlace.ABOVE)
        assertThat(place(800, 1050)).isEqualTo(PreviewPlace.ABOVE)
        assertThat(place(915, 180)).isEqualTo(PreviewPlace.BESIDE)
    }

    @Test
    fun `scrolls with the settings where there is no room for both`() {
        assertThat(place(412, 250)).isEqualTo(PreviewPlace.LISTED)
    }

    @Test
    fun `makes room for the keyboard without moving anywhere else`() {
        assertThat(place(412, 360, keyboard = 320)).isEqualTo(PreviewPlace.ABOVE)
        for ((width, height) in listOf(412 to 680, 360 to 400, 412 to 250, 673 to 650, 640 to 650)) {
            val before = place(width, height)
            for (keyboard in 0..height step 10) {
                assertThat(place(width, height - keyboard, keyboard)).isAnyOf(before, PreviewPlace.HIDDEN)
            }
        }
    }
}
