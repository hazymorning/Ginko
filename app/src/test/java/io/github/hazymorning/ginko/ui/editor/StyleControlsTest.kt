package io.github.hazymorning.ginko.ui.editor

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.hazymorning.ginko.R
import io.github.hazymorning.ginko.render.PageStyle
import io.github.hazymorning.ginko.ui.ComposeHost
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StyleControlsTest {
    @get:Rule(order = 0)
    val compose = createEmptyComposeRule()

    @get:Rule(order = 1)
    val host = ComposeHost()

    private val application: Application = ApplicationProvider.getApplicationContext()
    private var open by mutableStateOf<String?>(null)
    private val chosen = mutableListOf<Pair<String, ColorChoice>>()

    @Before
    fun showColors() {
        val source =
            "<style>:root { --ink: #112233; --accent: var(--sys-primary); } i { all: var(--ink) var(--accent); }</style>"
        val report = listOf(PageStyle("--ink", color = "#112233ff"), PageStyle("--accent", color = "#376a3eff"))
        val system = mapOf("primary" to 0x376A3E, "error" to 0xBA1A1A)
        val styles = TemplateStyles(source, source, ShownStyles(report, dark = false, themed = true, system))
        host.show {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Colors(styles, open, onOpen = { open = it }, onChoose = { name, choice -> chosen += name to choice })
            }
        }
    }

    private fun text(id: Int) = application.getString(id)

    private fun tile(label: Int) =
        compose.onNode(hasText(text(label)) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))

    private fun title(label: Int) = compose.onNode(hasText(text(label)) and isHeading())

    @Test
    fun `the color to change is marked, and named where it changes`() {
        tile(R.string.color_accent).assertIsNotSelected().performClick().assertIsSelected()
        title(R.string.color_accent).assertExists()
        compose.onNodeWithText(text(R.string.color_applies_both)).assertExists()

        tile(R.string.color_text).performScrollTo().performClick().assertIsSelected()
        tile(R.string.color_accent).assertIsNotSelected()
        title(R.string.color_accent).assertDoesNotExist()
        title(R.string.color_text).assertExists()

        compose.onNodeWithContentDescription(text(R.string.action_close)).performScrollTo().performClick()
        tile(R.string.color_text).assertIsNotSelected()
        title(R.string.color_text).assertDoesNotExist()
    }

    @Test
    fun `a color comes from the wallpaper or is one's own`() {
        tile(R.string.color_accent).performClick()
        compose.onNodeWithContentDescription(text(R.string.role_error)).performScrollTo().performClick()
        assertThat(chosen).containsExactly("--accent" to ColorChoice(0xBA1A1A, role = "error"))
        compose.onNodeWithText(text(R.string.color_code)).assertDoesNotExist()

        compose.onNodeWithText(text(R.string.color_own)).performScrollTo().performClick()
        compose.onNodeWithContentDescription(text(R.string.role_error)).assertDoesNotExist()
        compose.onNodeWithText(text(R.string.color_code)).performScrollTo().performTextReplacement("#336699")
        assertThat(chosen.last()).isEqualTo("--accent" to ColorChoice(0x336699))
    }

    @Test
    fun `a color of the template's own opens on that side`() {
        tile(R.string.color_text).performClick()
        compose.onNodeWithText(text(R.string.color_own)).assertIsSelected()
        compose.onNodeWithText(text(R.string.color_code)).assertExists()
    }
}
