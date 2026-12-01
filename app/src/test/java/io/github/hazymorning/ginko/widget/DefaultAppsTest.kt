package io.github.hazymorning.ginko.widget

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class DefaultAppsTest {
    private val browsers = listOf("org.mozilla.firefox", "com.android.chrome")

    @Test
    fun `the app the user chose wins`() {
        assertThat(DefaultApps.choose("com.android.chrome", browsers)).isEqualTo("com.android.chrome")
    }

    @Test
    fun `without a choice Android resolves to its chooser, and the first candidate is taken`() {
        assertThat(DefaultApps.choose("android", browsers)).isEqualTo("org.mozilla.firefox")
        assertThat(DefaultApps.choose(null, browsers)).isEqualTo("org.mozilla.firefox")
    }

    @Test
    fun `without candidates there is no app`() {
        assertThat(DefaultApps.choose("android", emptyList())).isNull()
        assertThat(DefaultApps.choose(null, emptyList())).isNull()
    }

    @Test
    fun `roles are found by their key alone`() {
        assertThat(AppRole.of("camera")).isEqualTo(AppRole.CAMERA)
        assertThat(AppRole.of("@camera")).isNull()
        assertThat(AppRole.of("Camera")).isNull()
    }
}
