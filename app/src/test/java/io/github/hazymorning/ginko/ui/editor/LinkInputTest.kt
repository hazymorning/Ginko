package io.github.hazymorning.ginko.ui.editor

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class LinkInputTest {
    @Test
    fun `phone numbers become tel links`() {
        assertThat(LinkInput.normalize("+49 170 1234567")).isEqualTo("tel:+491701234567")
        assertThat(LinkInput.normalize("030 / 123-45 (6)")).isEqualTo("tel:030123456")
    }

    @Test
    fun `bare web addresses become https links`() {
        assertThat(LinkInput.normalize("example.com")).isEqualTo("https://example.com")
        assertThat(LinkInput.normalize(" www.example.org/weather?q=1 "))
            .isEqualTo("https://www.example.org/weather?q=1")
    }

    @Test
    fun `e-mail addresses become mailto links`() {
        assertThat(LinkInput.normalize("max@example.com")).isEqualTo("mailto:max@example.com")
    }

    @Test
    fun `links with a scheme stay as they are`() {
        assertThat(LinkInput.normalize("https://example.com/a")).isEqualTo("https://example.com/a")
        assertThat(LinkInput.normalize("geo:0,0?q=Berlin")).isEqualTo("geo:0,0?q=Berlin")
        assertThat(LinkInput.normalize("sms:")).isEqualTo("sms:")
        assertThat(LinkInput.normalize("spotify:playlist:37i9dQZF1DX0XUsuxWHRQd"))
            .isEqualTo("spotify:playlist:37i9dQZF1DX0XUsuxWHRQd")
    }

    @Test
    fun `anything else is not a link`() {
        assertThat(LinkInput.normalize("")).isNull()
        assertThat(LinkInput.normalize("https://")).isNull()
        assertThat(LinkInput.normalize("hello world")).isNull()
        assertThat(LinkInput.normalize("12")).isNull()
    }
}
