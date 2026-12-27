package io.github.hazymorning.ginko.ui.editor

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.hazymorning.ginko.R
import io.github.hazymorning.ginko.ui.common.LineField
import io.github.hazymorning.ginko.ui.common.PillSwitch
import io.github.hazymorning.ginko.ui.common.PillText
import io.github.hazymorning.ginko.ui.theme.AppColors
import kotlin.math.roundToInt

/** Changes the open [color]: to one of the system's, which follow the wallpaper, or to any other. */
@Composable
internal fun ColorPanel(
    color: TemplateColor,
    styles: TemplateStyles,
    onChoose: (ColorChoice) -> Unit,
    onClose: () -> Unit,
) {
    val choice = color.choice
    val opacity =
        remember(choice.opacity) {
            SliderState(choice.opacity.toFloat(), trackRange = 0f..ColorChoice.OPAQUE.toFloat())
        }
    var mixing by remember { mutableStateOf(choice.role == null) }
    val inView = remember { BringIntoViewRequester() }
    LaunchedEffect(mixing) { inView.bringIntoView() }

    fun choose(rgb: Int, role: String? = null) {
        // What was invisible should not stay so.
        val shown = choice.opacity.takeIf { it > 0 } ?: ColorChoice.OPAQUE
        onChoose(ColorChoice(rgb, shown, role))
    }
    Column(
        Modifier.bringIntoViewRequester(inView).padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PanelTitle(color, choice, styles, onClose)
        PillSwitch(
            listOf(false, true),
            mixing,
            { mixing = it },
            Modifier.fillMaxWidth(),
            track = MaterialTheme.colorScheme.background,
        ) { own -> PillText(stringResource(if (own) R.string.color_own else R.string.color_system)) }
        if (mixing) {
            val name = stringResource(R.string.color_own)
            FlowRow {
                for (rgb in styles.ownColors) {
                    PanelColor(rgb, name, selected = choice.role == null && rgb == choice.rgb) { choose(rgb) }
                }
            }
            Mixer(choice.rgb, onChoose = { choose(it) })
        } else {
            FlowRow {
                for (role in rolesWith(choice.role)) {
                    val rgb = styles.systemColors[role.name] ?: continue
                    val name = stringResource(role.label, role.number)
                    PanelColor(rgb, name, selected = role.name == choice.role) { choose(rgb, role.name) }
                }
            }
        }
        val solid = Color(choice.copy(opacity = ColorChoice.OPAQUE).argb)
        Sliders(
            listOf(
                SliderLine(
                    label = stringResource(R.string.color_opacity),
                    state = opacity,
                    text = stringResource(R.string.percent, opacity.value.roundToInt()),
                    onDone = { onChoose(choice.copy(opacity = opacity.value.roundToInt())) },
                    colors = listOf(solid.copy(alpha = 0f), solid),
                ),
            ),
        )
    }
}

/** Says which color this is about, also where the row above has scrolled out of view, and where it applies. */
@Composable
private fun PanelTitle(color: TemplateColor, choice: ColorChoice, styles: TemplateStyles, onClose: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(
                colorLabel(color),
                Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleMedium,
            )
            if (styles.themed) {
                val applies =
                    when {
                        color.shared && choice.role != null -> R.string.color_applies_both
                        styles.dark -> R.string.color_applies_dark
                        else -> R.string.color_applies_light
                    }
                Text(
                    stringResource(applies),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        IconButton(onClick = onClose, Modifier.offset(x = 12.dp)) {
            Icon(painterResource(R.drawable.ic_close), stringResource(R.string.action_close))
        }
    }
}

@Composable
private fun PanelColor(rgb: Int, name: String, selected: Boolean, onClick: () -> Unit) {
    val color = Color(ColorChoice(rgb).argb)
    Box(
        Modifier
            .size(48.dp)
            .clip(CircleShape)
            .selectable(selected, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = name },
        contentAlignment = Alignment.Center,
    ) {
        ColorCircle(color, 40.dp, BorderStroke(1.dp, MaterialTheme.colorScheme.outline))
        if (selected) {
            val check = if (color.luminance() > EQUAL_CONTRAST) Color.Black else Color.White
            Icon(painterResource(R.drawable.ic_check), contentDescription = null, tint = check)
        }
    }
}

@Composable
internal fun ColorCircle(color: Color, size: Dp, ring: BorderStroke) {
    Box(
        Modifier
            .size(size)
            .background(AppColors.raised, CircleShape)
            .background(color, CircleShape)
            .border(ring, CircleShape),
    )
}

@Composable
private fun Mixer(rgb: Int, onChoose: (Int) -> Unit) {
    val mix = remember { Mix(rgb) }
    LaunchedEffect(rgb) { mix.follow(rgb) }
    val done = { if (mix.rgb != rgb) onChoose(mix.rgb) }

    @Composable
    fun line(label: Int, state: SliderState, unit: Int, colors: List<Color>) =
        SliderLine(stringResource(label), state, stringResource(unit, state.value.roundToInt()), done, colors)
    Sliders(
        listOf(
            line(R.string.color_hue, mix.hue, R.string.degrees, HUES),
            line(
                R.string.color_saturation,
                mix.saturation,
                R.string.percent,
                listOf(mix.color(saturation = 0f), mix.color(saturation = 1f)),
            ),
            line(
                R.string.color_brightness,
                mix.brightness,
                R.string.percent,
                listOf(Color.Black, mix.color(brightness = 1f)),
            ),
        ),
    )
    var code by remember(mix.rgb) { mutableStateOf("#%06X".format(mix.rgb)) }
    LeftToRight {
        LineField(
            value = code,
            onValueChange = { input ->
                code = input
                val typed = CODE.matchEntire(input.trim())?.groupValues?.get(1)?.toInt(16)
                if (typed != null && typed != rgb) onChoose(typed)
            },
            label = stringResource(R.string.color_code),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** Keeps the hue of a gray and the saturation of black, which the color itself doesn't have. */
private class Mix(rgb: Int) {
    val hue = SliderState(trackRange = 0f..FULL_CIRCLE)
    val saturation = SliderState(trackRange = 0f..PERCENT)
    val brightness = SliderState(trackRange = 0f..PERCENT)

    init {
        set(rgb)
    }

    val rgb: Int get() = color().toArgb() and 0xFFFFFF

    fun color(
        saturation: Float = this.saturation.value / PERCENT,
        brightness: Float = this.brightness.value / PERCENT,
    ): Color = Color.hsv(hue.value, saturation, brightness)

    fun follow(rgb: Int) {
        if (rgb != this.rgb) set(rgb)
    }

    private fun set(rgb: Int) {
        val hsv = FloatArray(3)
        android.graphics.Color.colorToHSV(rgb, hsv)
        hue.value = hsv[0]
        saturation.value = hsv[1] * PERCENT
        brightness.value = hsv[2] * PERCENT
    }

    private companion object {
        const val FULL_CIRCLE = 360f
        const val PERCENT = 100f
    }
}

internal fun colorAt(colors: List<Color>, part: Float): Color {
    val position = part.coerceIn(0f, 1f) * colors.lastIndex
    val before = position.toInt().coerceAtMost(colors.lastIndex - 1)
    return lerp(colors[before], colors[before + 1], position - before)
}

private class SystemRole(val name: String, @param:StringRes val label: Int, val number: Int = 0)

private fun rolesWith(current: String?): List<SystemRole> = if (current == null || ROLES.any { it.name == current }) {
    ROLES
} else {
    listOf(SystemRole(current, R.string.role_current)) + ROLES
}

/** The system colors that differ enough to choose from. */
private val ROLES =
    listOf(
        SystemRole("primary", R.string.role_accent, 1),
        SystemRole("secondary", R.string.role_accent, 2),
        SystemRole("tertiary", R.string.role_accent, 3),
        SystemRole("primary-container", R.string.role_soft_accent, 1),
        SystemRole("secondary-container", R.string.role_soft_accent, 2),
        SystemRole("tertiary-container", R.string.role_soft_accent, 3),
        SystemRole("surface-container-low", R.string.role_surface, 1),
        SystemRole("surface-container-high", R.string.role_surface, 2),
        SystemRole("surface-container-highest", R.string.role_surface, 3),
        SystemRole("on-surface-variant", R.string.role_soft_text),
        SystemRole("on-surface", R.string.role_text),
        SystemRole("error", R.string.role_error),
    )

/** The luminance on which black and white are equally easy to see. */
private const val EQUAL_CONTRAST = 0.18f

private val HUES = List(7) { Color.hsv(it * 60f, 1f, 1f) }
private val CODE = Regex("#?([0-9a-fA-F]{6})")
