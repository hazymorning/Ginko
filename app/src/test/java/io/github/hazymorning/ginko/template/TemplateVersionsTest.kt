package io.github.hazymorning.ginko.template

import com.google.common.truth.Truth.assertThat
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class TemplateVersionsTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val versions by lazy { TemplateVersions(folder.root) }

    private fun keep(vararg minutes: Long) = minutes.forEach { minute ->
        versions.keep("a", TemplateVersion(minute * MINUTE, "saved at $minute"))
    }

    private fun kept(): List<Long> = versions.of("a").map { it.savedAt / MINUTE }

    @Test
    fun `the newest version comes first`() {
        assertThat(versions.of("a")).isEmpty()
        keep(1, 2, 12)
        assertThat(kept()).containsExactly(12L, 2L, 1L).inOrder()
        assertThat(versions.of("a").first().source).isEqualTo("saved at 12")
        assertThat(versions.of("b")).isEmpty()
    }

    @Test
    fun `many versions in a row push out neither the first one nor yesterday's`() {
        val yesterday = 10_000L
        val today = yesterday + 24 * 60
        keep(0, yesterday)
        keep(*LongArray(60) { today + it })
        assertThat(kept()).hasSize(TemplateVersions.MAX_PER_TEMPLATE)
        assertThat(kept()).containsAtLeast(0L, yesterday, today + 58, today + 59)
        // The older they are, the further apart.
        val gaps = kept().zipWithNext { newer, older -> newer - older }
        assertThat(gaps.first()).isEqualTo(1)
        assertThat(gaps[3]).isAtLeast(gaps.first())
        assertThat(gaps[5]).isGreaterThan(gaps[1])
    }

    @Test
    fun `the same code is kept once`() {
        versions.keep("a", TemplateVersion(1, "red"))
        versions.keep("a", TemplateVersion(2, "blue"))
        versions.keep("a", TemplateVersion(3, "red"))
        assertThat(versions.of("a")).containsExactly(TemplateVersion(3, "red"), TemplateVersion(2, "blue")).inOrder()
    }

    @Test
    fun `versions go with their template`() {
        keep(1)
        versions.keep("b", TemplateVersion(1, "other"))
        versions.removeAllBut(setOf("b"))
        assertThat(versions.of("a")).isEmpty()
        assertThat(versions.of("b")).hasSize(1)
        assertThat(File(folder.root, "a").exists()).isFalse()
    }

    private companion object {
        const val MINUTE = 60_000L
    }
}
