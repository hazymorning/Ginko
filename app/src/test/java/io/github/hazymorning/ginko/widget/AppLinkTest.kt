package io.github.hazymorning.ginko.widget

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class AppLinkTest {
    @Test
    fun `the documented links name the settings, the place, values from other apps and Android's permissions`() {
        assertThat(AppLink.of("ginko://settings")).isEqualTo(AppLink.SETTINGS)
        assertThat(AppLink.of("ginko://settings/location")).isEqualTo(AppLink.PLACE)
        assertThat(AppLink.of("ginko://settings/values")).isEqualTo(AppLink.VALUES)
        assertThat(AppLink.of("ginko://permission/calendar")).isEqualTo(AppLink.CALENDAR_ACCESS)
        assertThat(AppLink.of("ginko://permission/bluetooth")).isEqualTo(AppLink.BLUETOOTH_ACCESS)
    }

    @Test
    fun `each link reads back from its canonical form`() {
        AppLink.entries.forEach { link -> assertThat(AppLink.of(link.uri)).isEqualTo(link) }
    }

    @Test
    fun `query and fragment do not change the link, other settings paths open the settings`() {
        assertThat(AppLink.of("ginko://settings/location?from=widget")).isEqualTo(AppLink.PLACE)
        assertThat(AppLink.of("ginko://permission/calendar#now")).isEqualTo(AppLink.CALENDAR_ACCESS)
        assertThat(AppLink.of("ginko://settings/")).isEqualTo(AppLink.SETTINGS)
        assertThat(AppLink.of("ginko://settings/home-assistant")).isEqualTo(AppLink.SETTINGS)
    }

    @Test
    fun `unknown links of the app's scheme name nothing`() {
        assertThat(AppLink.of("ginko://permission/location")).isNull()
        assertThat(AppLink.of("ginko://permission")).isNull()
        assertThat(AppLink.of("ginko://permission/calendar/extra")).isNull()
        assertThat(AppLink.of("ginko://editor")).isNull()
        assertThat(AppLink.of("ginko:settings")).isNull()
        assertThat(AppLink.of("ginko://")).isNull()
    }

    @Test
    fun `only the app's scheme, written as Android matches it, counts as an app link`() {
        assertThat(AppLink.isAppLink("ginko://settings")).isTrue()
        assertThat(AppLink.isAppLink("ginko:anything")).isTrue()
        assertThat(AppLink.isAppLink("GINKO://settings")).isFalse()
        assertThat(AppLink.isAppLink("https://ginko.example/settings")).isFalse()
        assertThat(AppLink.isAppLink("ginkox://settings")).isFalse()
        assertThat(AppLink.of("GINKO://settings")).isNull()
        assertThat(AppLink.of("https://settings/location")).isNull()
    }
}
