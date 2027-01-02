package io.github.hazymorning.ginko.template

import com.google.common.truth.Truth.assertThat
import java.io.File
import org.junit.Test

class StyleVariablesTest {
    private val source =
        """
        <style>
        :root {
          --panel: var(--sys-surface); /* the card */
          --accent: #ff7043;
          --pad: 16px;
          --unused: 1px
        }
        @media (prefers-color-scheme: dark) {
          :root {
            --panel: #101010;
          }
        }
        [data-w="1"] { --pad: 8px; }
        .card { background: var(--panel); color: var( --accent ); padding: var(--pad, 4px); }
        </style>
        """.trimIndent()

    private val variables = StyleVariables.of(source)

    @Test
    fun findsWhatThePageUses() {
        assertThat(variables.names).containsExactly("--panel", "--accent", "--pad").inOrder()
        assertThat(variables.value("--panel", dark = false)).isEqualTo("var(--sys-surface)")
        assertThat(variables.value("--panel", dark = true)).isEqualTo("#101010")
        assertThat(variables.value("--accent", dark = true)).isEqualTo("#ff7043")
        assertThat(variables.value("--pad", dark = false)).isEqualTo("16px")
        assertThat(variables.isShared("--panel")).isFalse()
        assertThat(variables.isShared("--accent")).isTrue()
    }

    @Test
    fun changesTheValueOfTheThemeOrTheSharedOne() {
        assertThat(variables.with(mapOf("--panel" to "red"), dark = true, thisThemeOnly = false))
            .isEqualTo(source.replace("#101010", "red"))
        assertThat(variables.with(mapOf("--panel" to "red"), dark = false, thisThemeOnly = true))
            .isEqualTo(source.replace("var(--sys-surface)", "red"))
        val both = mapOf("--accent" to "blue", "--pad" to "12px")
        assertThat(variables.with(both, dark = true, thisThemeOnly = false))
            .isEqualTo(source.replace("#ff7043", "blue").replace("16px", "12px"))
    }

    @Test
    fun givesAThemeAValueOfItsOwn() {
        assertThat(variables.with(mapOf("--accent" to "blue"), dark = true, thisThemeOnly = true))
            .isEqualTo(source.replace("#101010;", "#101010;\n    --accent: blue;"))
        assertThat(variables.with(mapOf("--accent" to "blue"), dark = false, thisThemeOnly = true)).isEqualTo(
            source.replace(
                "--unused: 1px\n}",
                "--unused: 1px\n}\n@media (prefers-color-scheme: light) {\n  :root {\n    --accent: blue;\n  }\n}",
            ),
        )
    }

    @Test
    fun keepsTheShapeOfTheCode() {
        val short = "<style>:root{--a:red}@media (prefers-color-scheme:dark){:root{--b:blue}}p{color:var(--a)}</style>"
        assertThat(StyleVariables.of(short).with(mapOf("--a" to "green"), dark = true, thisThemeOnly = true))
            .isEqualTo(short.replace("--b:blue", "--b:blue; --a: green;"))
        val indented = "<style>\n    :root {\n      --a: red;\n    }\n    p { color: var(--a); }\n</style>"
        assertThat(StyleVariables.of(indented).with(mapOf("--a" to "green"), dark = true, thisThemeOnly = true))
            .contains(
                "    }\n    @media (prefers-color-scheme: dark) {\n      :root {\n        --a: green;\n      }\n    }\n",
            )
    }

    @Test
    fun readsNestedThemesAndLaterRules() {
        val nested =
            """
            <style>
            html { --a: 1px; --a: 2px; @media screen and (prefers-color-scheme: dark) { --a: 3px; } }
            :root, :host { --b: "a;}"; }
            </style>
            <style>:root { --a: 4px } i { width: var(--a); content: var(--b) }</style>
            """.trimIndent()
        val variables = StyleVariables.of(nested)
        assertThat(variables.value("--a", dark = false)).isEqualTo("4px")
        assertThat(variables.value("--a", dark = true)).isEqualTo("3px")
        assertThat(variables.value("--b", dark = true)).isEqualTo("\"a;}\"")
    }

    @Test
    fun ignoresWhatIsNotOnTheRootElementOrNotFixed() {
        val other =
            """
            <!-- <style>:root { --a: 1px; }</style> -->
            <style media="print">:root { --b: 1px; }</style>
            <style>
            /* :root { --c: 1px; } */
            .card { --d: 1px; }
            @media (width < 100px) { :root { --e: 1px; } }
            :root { --f: {{ states('sensor.a') }}px; --g: 1px; }
            i { width: calc(var(--a) + var(--b) + var(--c) + var(--d) + var(--e) + var(--f) + var(--g)); }
            </style>
            """.trimIndent()
        assertThat(StyleVariables.of(other).names).containsExactly("--g")
        assertThat(StyleVariables.of("<p>Hello</p>").names).isEmpty()
        assertThat(StyleVariables.of("<style>:root { --a: 1px").names).isEmpty()
    }

    @Test
    fun builtInTemplatesKeepTheirColorsInVariables() {
        val files = File("src/main/assets/templates").listFiles { file -> file.extension == "html" }!!
        for (file in files.filter { it.name != SKELETON }) {
            val variables = StyleVariables.of(file.readText())
            assertThat(variables.names).contains("--panel")
            assertThat(variables.isShared("--panel")).isFalse()
        }
    }

    @Test
    fun newTemplatesStartWithColorsAndSizesToChange() {
        val variables = StyleVariables.of(File("src/main/assets/templates", SKELETON).readText())
        assertThat(variables.names)
            .containsExactly("--background", "--text", "--radius", "--pad", "--title", "--body")
        assertThat(variables.isShared("--background")).isTrue()
    }

    private companion object {
        const val SKELETON = "skeleton.html"
    }
}
