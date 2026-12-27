package com.garan.drytoast.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.PlatformParagraphStyle
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.garan.drytoast.core.model.HomeTypeface

/**
 * OpenType features:
 * - "tnum": Tabular numbers (monospaced figures 0-9 to prevent layout jitter as digits update).
 * - "zero": Slashed or dotted zero for mechanical clarity and distinction from 'O'.
 */
const val DRY_TOAST_FONT_FEATURE_SETTINGS = "tnum, zero"

private val DEFAULT_PLATFORM_TEXT_STYLE = PlatformTextStyle(
    spanStyle = null,
    paragraphStyle = PlatformParagraphStyle.Default,
)

private fun buildDryToastTypography(fontFamily: FontFamily): Typography {
    val base = TextStyle(
        fontFamily = fontFamily,
        fontFeatureSettings = DRY_TOAST_FONT_FEATURE_SETTINGS,
        platformStyle = DEFAULT_PLATFORM_TEXT_STYLE,
    )
    return Typography(
        displayLarge = base.copy(
            fontWeight = FontWeight.Light,
            fontSize = 72.sp,
            lineHeight = 76.sp,
            letterSpacing = (-1.5).sp,
        ),
        displayMedium = base.copy(
            fontWeight = FontWeight.Light,
            fontSize = 54.sp,
            lineHeight = 58.sp,
            letterSpacing = (-1.0).sp,
        ),
        displaySmall = base.copy(
            fontWeight = FontWeight.Normal,
            fontSize = 40.sp,
            lineHeight = 44.sp,
            letterSpacing = (-0.5).sp,
        ),
        headlineLarge = base.copy(
            fontWeight = FontWeight.Normal,
            fontSize = 32.sp,
            lineHeight = 36.sp,
        ),
        headlineMedium = base.copy(
            fontWeight = FontWeight.Normal,
            fontSize = 24.sp,
            lineHeight = 28.sp,
            letterSpacing = 0.5.sp,
        ),
        headlineSmall = base.copy(
            fontWeight = FontWeight.Medium,
            fontSize = 18.sp,
            lineHeight = 24.sp,
            letterSpacing = 0.5.sp,
        ),
        titleLarge = base.copy(
            fontWeight = FontWeight.Medium,
            fontSize = 20.sp,
            lineHeight = 26.sp,
        ),
        titleMedium = base.copy(
            fontWeight = FontWeight.Medium,
            fontSize = 16.sp,
            lineHeight = 22.sp,
        ),
        titleSmall = base.copy(
            fontWeight = FontWeight.Medium,
            fontSize = 14.sp,
            lineHeight = 20.sp,
        ),
        bodyLarge = base.copy(
            fontWeight = FontWeight.Normal,
            fontSize = 16.sp,
            lineHeight = 22.sp,
            letterSpacing = 0.sp,
        ),
        bodyMedium = base.copy(
            fontWeight = FontWeight.Normal,
            fontSize = 14.sp,
            lineHeight = 20.sp,
            letterSpacing = 0.sp,
        ),
        bodySmall = base.copy(
            fontWeight = FontWeight.Normal,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            letterSpacing = 0.sp,
        ),
        labelLarge = base.copy(
            fontWeight = FontWeight.Medium,
            fontSize = 14.sp,
            lineHeight = 20.sp,
            letterSpacing = 0.5.sp,
        ),
        labelMedium = base.copy(
            fontWeight = FontWeight.Medium,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            letterSpacing = 0.5.sp,
        ),
        labelSmall = base.copy(
            fontWeight = FontWeight.Medium,
            fontSize = 11.sp,
            lineHeight = 16.sp,
            letterSpacing = 0.5.sp,
        ),
    )
}

val DryToastTypography = buildDryToastTypography(FontFamily.Default)
private val DryToastMonoTypography = buildDryToastTypography(FontFamily.Monospace)
private val DryToastSerifTypography = buildDryToastTypography(FontFamily.Serif)

internal fun typographyFor(typeface: HomeTypeface): Typography = when (typeface) {
    HomeTypeface.SANS -> DryToastTypography
    HomeTypeface.MONO -> DryToastMonoTypography
    HomeTypeface.SERIF -> DryToastSerifTypography
}
