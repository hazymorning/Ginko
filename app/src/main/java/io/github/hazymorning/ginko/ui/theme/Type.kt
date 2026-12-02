package io.github.hazymorning.ginko.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import io.github.hazymorning.ginko.R

/** The font's weight axis spans 400 to 700. */
private val weights = listOf(400, 450, 500, 600, 650, 700)

private fun googleSansFlex(size: TextUnit): FontFamily = FontFamily(
    weights.map { weight ->
        Font(
            R.font.google_sans_flex,
            FontWeight(weight),
            variationSettings =
                FontVariation.Settings(
                    FontVariation.weight(weight),
                    FontVariation.opticalSizing(size),
                ),
        )
    },
)

private fun TextStyle.flex(weight: Int, tracking: Float): TextStyle = copy(
    fontFamily = googleSansFlex(fontSize),
    fontWeight = FontWeight(weight),
    letterSpacing = tracking.sp,
)

private val material = Typography()

val AppTypography =
    Typography(
        displayLarge = material.displayLarge.flex(650, -0.6f),
        displayMedium = material.displayMedium.flex(650, -0.5f),
        displaySmall = material.displaySmall.flex(650, -0.4f),
        headlineLarge = material.headlineLarge.flex(650, -0.35f),
        headlineMedium = material.headlineMedium.flex(650, -0.3f),
        headlineSmall = material.headlineSmall.flex(650, -0.2f),
        titleLarge = material.titleLarge.flex(600, -0.1f),
        titleMedium = material.titleMedium.flex(600, 0f),
        titleSmall = material.titleSmall.flex(600, 0f),
        bodyLarge = material.bodyLarge.flex(400, 0f),
        bodyMedium = material.bodyMedium.flex(400, 0f),
        bodySmall = material.bodySmall.flex(450, 0.1f),
        labelLarge = material.labelLarge.flex(600, 0f),
        labelMedium = material.labelMedium.flex(600, 0.1f),
        labelSmall = material.labelSmall.flex(600, 0.2f),
        displayLargeEmphasized = material.displayLargeEmphasized.flex(700, -0.6f),
        displayMediumEmphasized = material.displayMediumEmphasized.flex(700, -0.5f),
        displaySmallEmphasized = material.displaySmallEmphasized.flex(700, -0.4f),
        headlineLargeEmphasized = material.headlineLargeEmphasized.flex(700, -0.35f),
        headlineMediumEmphasized = material.headlineMediumEmphasized.flex(700, -0.3f),
        headlineSmallEmphasized = material.headlineSmallEmphasized.flex(700, -0.2f),
        titleLargeEmphasized = material.titleLargeEmphasized.flex(700, -0.1f),
        titleMediumEmphasized = material.titleMediumEmphasized.flex(700, 0f),
        titleSmallEmphasized = material.titleSmallEmphasized.flex(700, 0f),
        bodyLargeEmphasized = material.bodyLargeEmphasized.flex(500, 0f),
        bodyMediumEmphasized = material.bodyMediumEmphasized.flex(500, 0f),
        bodySmallEmphasized = material.bodySmallEmphasized.flex(500, 0.1f),
        labelLargeEmphasized = material.labelLargeEmphasized.flex(700, 0f),
        labelMediumEmphasized = material.labelMediumEmphasized.flex(700, 0.1f),
        labelSmallEmphasized = material.labelSmallEmphasized.flex(700, 0.2f),
    )
