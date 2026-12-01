package io.github.hazymorning.ginko.render

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class IconTintTest {
    @Test
    fun `six hex digits in any case become an opaque color`() {
        assertThat(IconTint.parse("1b1c18")).isEqualTo(0xFF1B1C18.toInt())
        assertThat(IconTint.parse("1B1c18")).isEqualTo(0xFF1B1C18.toInt())
        assertThat(IconTint.parse("000000")).isEqualTo(0xFF000000.toInt())
        assertThat(IconTint.parse("FFFFFF")).isEqualTo(0xFFFFFFFF.toInt())
    }

    @Test
    fun `anything else is no tint`() {
        val invalid =
            listOf("", "1b1c1", "1b1c180", "#1b1c18", "1b1c1g", " 1b1c18", "1b1c18\n", "+1b1c1", "-1b1c1", "fff")
        for (value in invalid) assertThat(IconTint.parse(value)).isNull()
    }
}
