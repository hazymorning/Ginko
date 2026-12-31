package io.github.hazymorning.ginko.template

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class ValueNameTest {
    @Test
    fun `a name is the same however it is written`() {
        for (written in listOf(
            "living_room",
            "Living Room",
            "LIVING-ROOM",
            " living.room ",
            "%living_room",
            "living  room!",
        )) {
            assertThat(ValueName.of(written)).isEqualTo("living_room")
        }
    }

    @Test
    fun `letters and digits of every language stay`() {
        assertThat(ValueName.of("Außentemperatur 2")).isEqualTo("außentemperatur_2")
        assertThat(ValueName.of("Температура")).isEqualTo("температура")
        assertThat(ValueName.of("気温")).isEqualTo("気温")
        assertThat(ValueName.of("तापमान")).isEqualTo("तापमान")
        // An accent can be a character of its own.
        assertThat(ValueName.of("Cafe\u0301")).isEqualTo("caf\u00E9")
    }

    @Test
    fun `a name stays the same when it is read again`() {
        for (written in listOf("Living Room", "İstanbul", "Cafe\u0301", "½ m²")) {
            val name = checkNotNull(ValueName.of(written))
            assertThat(ValueName.of(name)).isEqualTo(name)
        }
    }

    @Test
    fun `a name has a letter or digit, and not too many`() {
        for (nothing in listOf("", " ", "_", "%", "°…")) assertThat(ValueName.of(nothing)).isNull()
        val longest = "a".repeat(ValueName.MAX_LENGTH)
        assertThat(ValueName.of(" $longest ")).isEqualTo(longest)
        assertThat(ValueName.of("${longest}a")).isNull()
    }

    @Test
    fun `an element names a value with a prefix`() {
        assertThat(ValueName.inKey("values.test")).isEqualTo("test")
        assertThat(ValueName.inKey(" values.Living room ")).isEqualTo("living_room")
        for (other in listOf("time", "test", "values", "values.", "values.%", "value.test")) {
            assertThat(ValueName.inKey(other)).isNull()
        }
    }

    @Test
    fun `no value of the app has the prefix`() {
        assertThat(WidgetValue.entries.mapNotNull { ValueName.inKey(it.key) }).isEmpty()
    }
}
