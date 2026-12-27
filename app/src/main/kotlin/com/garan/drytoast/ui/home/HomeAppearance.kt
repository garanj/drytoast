package com.garan.drytoast.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.isSpecified
import com.garan.drytoast.core.model.GeneralSettings
import com.garan.drytoast.core.model.HomeTextAlignment
import com.garan.drytoast.core.model.HomeTextScale
import com.garan.drytoast.core.model.HomeTextWeight
import com.garan.drytoast.core.model.HomeTypeface
import com.garan.drytoast.core.model.HomeVerticalAnchor

/**
 * Immutable UI snapshot of Home screen typography and layout customisation preferences.
 *
 * Defaults match Dry Toast's original monochrome layout 1:1 so existing users and Roborazzi
 * goldens remain pixel-identical unless explicitly customised.
 */
@Immutable
data class HomeAppearanceSpec(
    val alignment: HomeTextAlignment = HomeTextAlignment.START,
    val verticalAnchor: HomeVerticalAnchor = HomeVerticalAnchor.TOP,
    val textScale: HomeTextScale = HomeTextScale.MEDIUM,
    val typeface: HomeTypeface = HomeTypeface.SANS,
    val textWeight: HomeTextWeight = HomeTextWeight.REGULAR,
    val italic: Boolean = false,
    val showQuickActionNumbers: Boolean = true,
    val showDividers: Boolean = false,
) {
    fun toComposeFontFamily(): FontFamily = when (typeface) {
        HomeTypeface.SANS -> FontFamily.SansSerif
        HomeTypeface.MONO -> FontFamily.Monospace
        HomeTypeface.SERIF -> FontFamily.Serif
    }

    fun toComposeFontWeight(): FontWeight = when (textWeight) {
        HomeTextWeight.LIGHT -> FontWeight.Light
        HomeTextWeight.REGULAR -> FontWeight.Normal
        HomeTextWeight.BOLD -> FontWeight.Bold
    }

    fun toComposeFontStyle(): FontStyle = if (italic) FontStyle.Italic else FontStyle.Normal

    fun toHorizontalAlignment(): Alignment.Horizontal = when (alignment) {
        HomeTextAlignment.START -> Alignment.Start
        HomeTextAlignment.CENTER -> Alignment.CenterHorizontally
        HomeTextAlignment.END -> Alignment.End
    }

    fun toHorizontalArrangement(): Arrangement.Horizontal = when (alignment) {
        HomeTextAlignment.START -> Arrangement.Start
        HomeTextAlignment.CENTER -> Arrangement.Center
        HomeTextAlignment.END -> Arrangement.End
    }

    fun toVerticalArrangement(): Arrangement.Vertical = when (verticalAnchor) {
        HomeVerticalAnchor.TOP -> Arrangement.Top
        HomeVerticalAnchor.CENTER -> Arrangement.Center
        HomeVerticalAnchor.BOTTOM -> Arrangement.Bottom
    }

    fun toTextAlign(layoutDirection: LayoutDirection): TextAlign = when (alignment) {
        HomeTextAlignment.START -> if (layoutDirection == LayoutDirection.Rtl) TextAlign.Right else TextAlign.Left
        HomeTextAlignment.CENTER -> TextAlign.Center
        HomeTextAlignment.END -> if (layoutDirection == LayoutDirection.Rtl) TextAlign.Left else TextAlign.Right
    }

    /**
     * Applies [textScale], [typeface], [textWeight], [italic], and [alignment] onto a base
     * [MaterialTheme.typography] Quick Action style without clamping Android's OS `fontScale`.
     */
    fun applyToQuickActionStyle(base: TextStyle, layoutDirection: LayoutDirection): TextStyle {
        val factor = textScale.multiplier
        val scaledFontSize = if (base.fontSize.isSpecified && factor != 1.0f) {
            base.fontSize * factor
        } else {
            base.fontSize
        }
        val scaledLineHeight = if (base.lineHeight.isSpecified && factor != 1.0f) {
            base.lineHeight * factor
        } else {
            base.lineHeight
        }
        return base.copy(
            fontSize = scaledFontSize,
            lineHeight = scaledLineHeight,
            fontFamily = if (typeface == HomeTypeface.SANS) base.fontFamily else toComposeFontFamily(),
            fontWeight = if (textWeight == HomeTextWeight.REGULAR) base.fontWeight else toComposeFontWeight(),
            fontStyle = toComposeFontStyle(),
            textDirection = TextDirection.Content,
            textAlign = toTextAlign(layoutDirection),
        )
    }

    /**
     * Applies [typeface] and [textScale] onto a Quick Action index number (`01`, `02`, ...) style.
     */
    fun applyToSlotNumberStyle(base: TextStyle): TextStyle {
        val factor = textScale.multiplier
        val scaledFontSize = if (base.fontSize.isSpecified && factor != 1.0f) {
            base.fontSize * factor
        } else {
            base.fontSize
        }
        val scaledLineHeight = if (base.lineHeight.isSpecified && factor != 1.0f) {
            base.lineHeight * factor
        } else {
            base.lineHeight
        }
        return base.copy(
            fontSize = scaledFontSize,
            lineHeight = scaledLineHeight,
            fontFamily = if (typeface == HomeTypeface.SANS) base.fontFamily else toComposeFontFamily(),
            fontWeight = if (textWeight == HomeTextWeight.REGULAR) base.fontWeight else toComposeFontWeight(),
            fontStyle = toComposeFontStyle(),
            textDirection = TextDirection.Ltr,
        )
    }

    /**
     * Applies [typeface] to header/search text when a non-default typeface is chosen.
     */
    fun applyToHeaderStyle(base: TextStyle): TextStyle =
        if (typeface == HomeTypeface.SANS) base else base.copy(fontFamily = toComposeFontFamily())

    /**
     * Applies [typeface] and a restrained weight step (`ExtraLight` / base / `Medium`) to the
     * Home clock readout so display-size numerals respond to [textWeight] without turning heavy.
     */
    fun applyToClockStyle(base: TextStyle): TextStyle {
        val clockWeight = when (textWeight) {
            HomeTextWeight.LIGHT -> FontWeight.ExtraLight
            HomeTextWeight.REGULAR -> base.fontWeight
            HomeTextWeight.BOLD -> FontWeight.Medium
        }
        return base.copy(
            fontFamily = if (typeface == HomeTypeface.SANS) base.fontFamily else toComposeFontFamily(),
            fontWeight = clockWeight,
        )
    }

    /**
     * Applies [typeface] and [textWeight] (`Light` / base / `Bold`) to the Home date readout.
     */
    fun applyToDateStyle(base: TextStyle): TextStyle = base.copy(
        fontFamily = if (typeface == HomeTypeface.SANS) base.fontFamily else toComposeFontFamily(),
        fontWeight = if (textWeight == HomeTextWeight.REGULAR) base.fontWeight else toComposeFontWeight(),
    )

    companion object {
        fun fromGeneralSettings(general: GeneralSettings): HomeAppearanceSpec = HomeAppearanceSpec(
            alignment = general.homeTextAlignment,
            verticalAnchor = general.homeVerticalAnchor,
            textScale = general.homeTextScale,
            typeface = general.homeTypeface,
            textWeight = general.homeTextWeight,
            italic = general.homeTextItalic,
            showQuickActionNumbers = general.showQuickActionNumbers,
            showDividers = general.showHomeDividers,
        )
    }
}

val LocalHomeAppearance = compositionLocalOf { HomeAppearanceSpec() }
