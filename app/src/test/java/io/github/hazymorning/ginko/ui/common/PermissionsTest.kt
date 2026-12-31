package io.github.hazymorning.ginko.ui.common

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.hazymorning.ginko.template.TemplatePermissions
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf

@RunWith(AndroidJUnit4::class)
class PermissionsTest {
    private fun shown(permission: String): String {
        var text = ""
        Robolectric.buildActivity(ComponentActivity::class.java).setup().get().setContent {
            text = permissionText(permission)
        }
        shadowOf(Looper.getMainLooper()).idle()
        return text
    }

    @Test
    fun `a stepper's approval reads as one for every number`() {
        assertThat(shown("""ha-action:climate.set_temperature@climate.living_room#{"temperature":"*"}"""))
            .isEqualTo("Run without asking: climate.set_temperature for climate.living_room with any temperature")
        assertThat(shown("""ha-action:cover.set_cover_position@cover.blinds#{"position":"*"}"""))
            .isEqualTo("Run without asking: cover.set_cover_position for cover.blinds with any position")
        assertThat(shown("""ha-action:climate.set_temperature@climate.a#{"hvac_mode":"heat","temperature":"*"}"""))
            .isEqualTo(
                """Run without asking: climate.set_temperature for climate.a with any temperature and """ +
                    """{"hvac_mode":"heat"}""",
            )
    }

    @Test
    fun `values from other apps are named as such`() {
        assertThat(shown(TemplatePermissions.VALUES)).isEqualTo("Show values that other apps send")
    }

    @Test
    fun `other approvals show their targets and data as they are`() {
        assertThat(shown("ha-action:light.turn_off@all")).isEqualTo("Run without asking: light.turn_off for all")
        assertThat(shown("""ha-action:light.turn_on@light.a#{"brightness":10}"""))
            .isEqualTo("""Run without asking: light.turn_on for light.a with {"brightness":10}""")
    }
}
