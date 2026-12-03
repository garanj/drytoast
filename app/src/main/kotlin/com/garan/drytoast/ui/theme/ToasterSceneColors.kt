package com.garan.drytoast.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * Semantic color tokens for the custom 120Hz isometric 8-slice Dualit toaster canvas so custom
 * `DrawScope` rendering adapts cleanly between AMOLED Dark and Light / E-Ink polarities without
 * raw hex imports inside UI surfaces.
 */
@Immutable
data class ToasterSceneColors(
    val floorShadow: Color,
    val feet: Color,
    val bodyTop: Color,
    val bodyFront: Color,
    val bodySide: Color,
    val primaryStroke: Color,
    val trim: Color,
    val nameplateBorder: Color,
    val nameplateRule: Color,
    val dialDimTick: Color,
    val dialKnobFill: Color,
    val cueArrow: Color,
    val slotRecess: Color,
    val slotBorder: Color,
    val breadIdleOutline: Color,
    val breadIdleCrust: Color,
    val breadIdleCrustFill: Color,
    val breadLoweredCrust: Color,
    val breadLoweredCrustFill: Color,
    val breadPoppedOutline: Color,
    val breadPoppedCrust: Color,
    val breadPoppedCrustFill: Color,
    val breadNewestCrust: Color,
    val breadNewestCrustFill: Color,
    val breadNewestFace: Color,
    val breadFace: Color,
)

internal val DarkToasterSceneColors = ToasterSceneColors(
    floorShadow = ToasterFloorShadow,
    feet = SubtleGray,
    bodyTop = ToasterBodyTop,
    bodyFront = ToasterBodyFront,
    bodySide = ToasterBodySide,
    primaryStroke = PureWhite,
    trim = ToasterTrimGray,
    nameplateBorder = ToasterNameplateBorder,
    nameplateRule = ToasterNameplateRule,
    dialDimTick = OutlineGray,
    dialKnobFill = SurfaceContainerLow,
    cueArrow = SubtleGray,
    slotRecess = ToasterSlotRecess,
    slotBorder = ToasterSlotBorder,
    breadIdleOutline = ToasterBreadIdleOutline,
    breadIdleCrust = ToasterBreadIdleCrust,
    breadIdleCrustFill = ToasterBreadIdleCrustFill,
    breadLoweredCrust = ToasterBreadLoweredCrust,
    breadLoweredCrustFill = ToasterBreadLoweredCrustFill,
    breadPoppedOutline = ToasterBreadPoppedOutline,
    breadPoppedCrust = ToasterBreadPoppedCrust,
    breadPoppedCrustFill = ToasterBreadPoppedCrustFill,
    breadNewestCrust = ToasterBreadNewestCrust,
    breadNewestCrustFill = ToasterBreadNewestCrustFill,
    breadNewestFace = ToasterBreadNewestFace,
    breadFace = ToasterBodyFront,
)

internal val LightToasterSceneColors = ToasterSceneColors(
    floorShadow = LightToasterFloorShadow,
    feet = LightSubtleGray,
    bodyTop = LightToasterBodyTop,
    bodyFront = LightToasterBodyFront,
    bodySide = LightToasterBodySide,
    primaryStroke = InkBlack,
    trim = LightToasterTrimGray,
    nameplateBorder = LightToasterNameplateBorder,
    nameplateRule = LightToasterNameplateRule,
    dialDimTick = LightToasterDialDimTick,
    dialKnobFill = PaperWhite,
    cueArrow = LightSubtleGray,
    slotRecess = LightToasterSlotRecess,
    slotBorder = LightToasterSlotBorder,
    breadIdleOutline = LightToasterBreadIdleOutline,
    breadIdleCrust = LightToasterBreadIdleCrust,
    breadIdleCrustFill = LightToasterBreadIdleCrustFill,
    breadLoweredCrust = LightToasterBreadLoweredCrust,
    breadLoweredCrustFill = LightToasterBreadLoweredCrustFill,
    breadPoppedOutline = LightToasterBreadPoppedOutline,
    breadPoppedCrust = LightToasterBreadPoppedCrust,
    breadPoppedCrustFill = LightToasterBreadPoppedCrustFill,
    breadNewestCrust = LightToasterBreadNewestCrust,
    breadNewestCrustFill = LightToasterBreadNewestCrustFill,
    breadNewestFace = LightToasterBreadFace,
    breadFace = LightToasterBreadFace,
)

internal val LocalToasterSceneColors = staticCompositionLocalOf { DarkToasterSceneColors }
