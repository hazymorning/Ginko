package io.github.hazymorning.ginko.ui.editor

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.hazymorning.ginko.render.PageStyle
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TemplateStylesTest {
    private val light =
        mapOf(
            "primary" to 0x376A3E,
            "on-primary" to 0xFFFFFF,
            "primary-container" to 0xB8F1B9,
            "surface" to 0xF7FBF1,
            "on-primary-container" to 0x1F5128,
            "surface-container-low" to 0xF1F5EC,
            "on-surface" to 0x181D17,
            "on-surface-variant" to 0x424940,
        )

    private val clock =
        """
        <style>
        :root {
          --radius: var(--sys-widget-radius, 28px);
          --pad: 16px;
          --width: 90px;
          --edge: color-mix(in srgb, #000 6%, transparent);
          --on-control: var(--sys-on-primary-container);
          --control: var(--sys-primary-container);
          --ink-soft: var(--sys-on-surface-variant);
          --ink-faint: color-mix(in srgb, var(--sys-on-surface-variant) 64%, transparent);
          --ink: var(--sys-on-surface);
          --panel: var(--sys-surface-container-low);
        }
        @media (prefers-color-scheme: dark) { :root { --panel: var(--sys-surface-container); } }
        i { all: var(--radius) var(--pad) var(--width) var(--edge) var(--on-control) var(--control) var(--ink-soft)
          var(--ink-faint) var(--ink) var(--panel); }
        </style>
        """.trimIndent()

    private val report =
        listOf(
            PageStyle("--radius", length = 28f),
            PageStyle("--pad", length = 16f),
            PageStyle("--width", length = 90f),
            PageStyle("--edge", color = "#0000000f"),
            PageStyle("--on-control", color = "#1f5128ff"),
            PageStyle("--control", color = "#b8f1b9ff"),
            PageStyle("--ink-soft", color = "#424940ff"),
            PageStyle("--ink-faint", color = "#424940a3"),
            PageStyle("--ink", color = "#181d17ff"),
            PageStyle("--panel", color = "#f1f5ecff"),
        )

    private fun styles(source: String = clock, shownSource: String = source, report: List<PageStyle> = this.report) =
        TemplateStyles(source, shownSource, ShownStyles(report, dark = false, themed = true, light))

    private fun TemplateStyles.color(name: String) = colors.single { it.name == name }

    @Test
    fun `lists the best known first`() {
        assertThat(styles().colors.map { it.name })
            .containsExactly("--panel", "--ink", "--control", "--on-control", "--ink-soft", "--ink-faint", "--edge")
            .inOrder()
        assertThat(styles().sizes.map { it.name to it.dp })
            .containsExactly("--radius" to 28, "--pad" to 16, "--width" to 90)
            .inOrder()
    }

    @Test
    fun `reads colors from the code, else from the page`() {
        val styles = styles()
        assertThat(styles.color("--panel").choice)
            .isEqualTo(ColorChoice(0xF1F5EC, role = "surface-container-low"))
        assertThat(styles.color("--ink-faint").choice).isEqualTo(ColorChoice(0x424940, 64, "on-surface-variant"))
        assertThat(styles.color("--edge").choice).isEqualTo(ColorChoice(0x000000, 6))
        assertThat(styles.color("--panel").shared).isFalse()
        assertThat(styles.color("--ink").shared).isTrue()
        val changed = clock.replace("--ink: var(--sys-on-surface)", "--ink: #11223380")
        assertThat(styles(changed, shownSource = clock).color("--ink").choice).isEqualTo(ColorChoice(0x112233, 50))
    }

    @Test
    fun `writes system colors for both themes and fixed ones for the theme shown`() {
        val primary = ColorChoice(0x376A3E, role = "primary")
        assertThat(styles().withColor("--ink", primary))
            .isEqualTo(clock.replace("--ink: var(--sys-on-surface)", "--ink: var(--sys-primary)"))
        assertThat(styles().withColor("--ink", primary.copy(opacity = 40)))
            .contains("--ink: color-mix(in srgb, var(--sys-primary) 40%, transparent);")
        val fixed = styles().withColor("--ink", ColorChoice(0xBF360C))
        assertThat(fixed).contains("--ink: var(--sys-on-surface);")
        assertThat(fixed)
            .contains("}\n@media (prefers-color-scheme: light) {\n  :root {\n    --ink: #bf360c;\n  }\n}\n")
        assertThat(styles().withColor("--ink", ColorChoice(0xBF360C, 50))).contains("--ink: #bf360c80;")
    }

    @Test
    fun `keeps what is on a color readable`() {
        val button = styles().withColor("--control", ColorChoice(0x1F5128, role = "on-primary-container"))
        assertThat(button).contains("--on-control: var(--sys-surface);")
        val same = styles().withColor("--control", ColorChoice(0xF1F5EC, role = "surface-container-low"))
        assertThat(same).contains("--on-control: var(--sys-on-primary-container);")

        val dark = styles().withColor("--panel", ColorChoice(0x101010))
        assertThat(dark).contains("--panel: #101010;")
        assertThat(dark).contains("--ink: #ffffff;")
        assertThat(dark).contains("--ink-soft: #ffffffbf;")
        assertThat(dark).contains("--ink-faint: #ffffffa3;")
        assertThat(dark).doesNotContain("--on-control: #")
        val accent = styles().withColor("--panel", ColorChoice(0x376A3E, role = "primary"))
        assertThat(accent).contains("--ink: var(--sys-on-primary);")
        assertThat(styles().withColor("--panel", ColorChoice(0x101010, 20))).doesNotContain("--ink: #")
    }

    @Test
    fun `leaves text alone that is on other backgrounds, too`() {
        val home = clock.replace(
            "  --pad:",
            "  --tile: #eeeeee;\n  --pad:",
        ).replace("var(--pad)", "var(--pad) var(--tile)")
        val styles = styles(home, report = report + PageStyle("--tile", color = "#eeeeeeff"))
        assertThat(styles.withColor("--panel", ColorChoice(0x101010))).doesNotContain("--ink: #")
    }

    @Test
    fun `changes sizes for both themes`() {
        assertThat(styles().withSize("--pad", 12)).isEqualTo(clock.replace("16px", "12px"))
        assertThat(styles().withSize("--radius", 0))
            .isEqualTo(clock.replace("var(--sys-widget-radius, 28px)", "0px"))
        val changed = clock.replace("16px", "12px")
        assertThat(styles(changed, shownSource = clock).sizes.first { it.name == "--pad" }.dp).isEqualTo(12)
    }

    @Test
    fun `leaves out sizes that the template sets again for the size shown`() {
        val narrow = report.map { if (it.name == "--pad") it.copy(length = 8f) else it }
        assertThat(styles(report = narrow).sizes.map { it.name }).containsExactly("--radius", "--width")
    }

    @Test
    fun `names what it does not know`() {
        assertThat(plainName("--card-width")).isEqualTo("Card width")
        assertThat(ColorKind.of("--ink")).isEqualTo(ColorKind.TEXT)
        assertThat(ColorKind.of("--ink-other")).isNull()
        assertThat(TemplateColor("--on-ink", ColorChoice(0), shared = true).base).isEqualTo("--on")
        assertThat(TemplateColor("--on-chip", ColorChoice(0), shared = true).base).isEqualTo("--chip")
        assertThat(TemplateColor("--on", ColorChoice(0), shared = true).base).isNull()
    }
}
