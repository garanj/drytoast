package com.garan.drytoast.ui.theme

import androidx.compose.ui.graphics.Color

val AmoledBlack = Color(0xFF000000)
val PureWhite = Color(0xFFFFFFFF)
val MutedWhite = Color(0xFFCCCCCC)
val SubtleGray = Color(0xFF888888)
val CharcoalGray = Color(0xFF1E1E1E)
val HairlineBorder = Color(0xFF262626)

// Material 3 Dark Surface Container & Outline Hierarchy (AMOLED Monochrome Instrument Palette)
val SurfaceContainerLow = Color(0xFF0C0C0C)
val SurfaceContainer = Color(0xFF121212)
val SurfaceContainerHigh = Color(0xFF1A1A1A)
val SurfaceContainerHighest = Color(0xFF212121)
val OutlineGray = Color(0xFF444444)
val ErrorMonochrome = Color(0xFFE6E6E6)
val ErrorContainerMonochrome = Color(0xFF222222)

// Material 3 Light / E-Ink Surface Container & Outline Hierarchy (Carta 16-Level Grayscale Tuned)
val PaperWhite = Color(0xFFFFFFFF)
val InkBlack = Color(0xFF0A0A0A)
val LightMutedInk = Color(0xFF262626)
val LightSubtleGray = Color(0xFF525252)
val LightSurfaceVariant = Color(0xFFE2E2E2)
val LightSurfaceContainerLow = Color(0xFFF5F5F5)
val LightSurfaceContainer = Color(0xFFECECEC)
val LightSurfaceContainerHigh = Color(0xFFE2E2E2)
val LightSurfaceContainerHighest = Color(0xFFD6D6D6)
val LightOutlineGray = Color(0xFF707070)
val LightHairlineBorder = Color(0xFFD0D0D0)
val LightErrorMonochrome = Color(0xFF1A1A1A)
val LightErrorContainerMonochrome = Color(0xFFE2E2E2)

// 5-Step Monochrome Luminance Ramp for Caret Tracing Checkpoint
val CaretPass1Gray = Color(0xFF2B2B2B)
val CaretPass2Gray = Color(0xFF555555)
val CaretPass3Gray = Color(0xFF888888)
val CaretPass4Gray = Color(0xFFBFBFBF)
val CaretPass5White = PureWhite

// Dark Monochrome Instrument Palette for Isometric 8-Slice Dualit Toaster Checkpoint
val ToasterFloorShadow = Color(0xFF0D0D0D)
val ToasterBodyTop = Color(0xFF0E0E0E)
val ToasterBodyFront = Color(0xFF050505)
val ToasterBodySide = Color(0xFF111111)
val ToasterTrimGray = Color(0xFF333333)
val ToasterNameplateBorder = Color(0xFF3A3A3A)
val ToasterNameplateRule = Color(0xFF5A5A5A)
val ToasterSlotRecess = Color(0xFF040404)
val ToasterSlotBorder = Color(0xFF484848)
val ToasterBreadIdleOutline = Color(0xFF686868)
val ToasterBreadIdleCrust = Color(0xFF404040)
val ToasterBreadIdleCrustFill = Color(0xFF101010)
val ToasterBreadLoweredCrust = Color(0xFF525252)
val ToasterBreadLoweredCrustFill = Color(0xFF141414)
val ToasterBreadPoppedOutline = Color(0xFFD0D0D0)
val ToasterBreadPoppedCrust = Color(0xFF828282)
val ToasterBreadPoppedCrustFill = Color(0xFF1A1A1A)
val ToasterBreadNewestCrust = Color(0xFFc4c4c4)
val ToasterBreadNewestCrustFill = Color(0xFF262626)
val ToasterBreadNewestFace = Color(0xFF060606)

// Light / E-Ink Architectural Line-Drawing Palette for Isometric 8-Slice Dualit Toaster Checkpoint
val LightToasterFloorShadow = Color(0xFFEBEBEB)
val LightToasterBodyTop = Color(0xFFFAFAFA)
val LightToasterBodyFront = Color(0xFFF3F3F3)
val LightToasterBodySide = Color(0xFFEAEAEA)
val LightToasterTrimGray = Color(0xFFB8B8B8)
val LightToasterNameplateBorder = Color(0xFF9E9E9E)
val LightToasterNameplateRule = Color(0xFF707070)
val LightToasterDialDimTick = Color(0xFFB0B0B0)
val LightToasterSlotRecess = Color(0xFFD0D0D0)
val LightToasterSlotBorder = Color(0xFF707070)
val LightToasterBreadIdleOutline = Color(0xFF7A7A7A)
val LightToasterBreadIdleCrust = Color(0xFF9A9A9A)
val LightToasterBreadIdleCrustFill = Color(0xFFE4E4E4)
val LightToasterBreadLoweredCrust = Color(0xFF888888)
val LightToasterBreadLoweredCrustFill = Color(0xFFDCDCDC)
val LightToasterBreadPoppedOutline = Color(0xFF262626)
val LightToasterBreadPoppedCrust = Color(0xFF525252)
val LightToasterBreadPoppedCrustFill = Color(0xFFC8C8C8)
val LightToasterBreadNewestCrust = Color(0xFF333333)
val LightToasterBreadNewestCrustFill = Color(0xFFB8B8B8)
val LightToasterBreadFace = PaperWhite

// Profile Accent Palette (blended at low alpha over surface containers for dark/light adaptability)
val ProfileAmber = Color(0xFFD97706)
val ProfileEmerald = Color(0xFF059669)
val ProfileCyan = Color(0xFF0284C7)
val ProfileIndigo = Color(0xFF4F46E5)
val ProfileViolet = Color(0xFF9333EA)
val ProfileCrimson = Color(0xFFE11D48)

val ProfileColorPalette: List<Color> = listOf(
    ProfileAmber,
    ProfileEmerald,
    ProfileCyan,
    ProfileIndigo,
    ProfileViolet,
    ProfileCrimson,
)

fun profileBaseColor(colorIndex: Int): Color {
    val size = ProfileColorPalette.size
    val normalizedIndex = ((colorIndex % size) + size) % size
    return ProfileColorPalette[normalizedIndex]
}

/**
 * Low-saturation instrument tint colour tokens for [com.garan.drytoast.core.model.ThemeTint].
 * All pairs maintain WCAG AAA primary contrast (>= 12:1) and AA+ secondary contrast (>= 4.5:1).
 */
internal data class InstrumentTintPalette(
    val background: Color,
    val ink: Color,
    val mutedInk: Color,
    val subtleInk: Color,
    val surfaceVariant: Color,
    val surfaceContainerLow: Color,
    val surfaceContainer: Color,
    val surfaceContainerHigh: Color,
    val surfaceContainerHighest: Color,
    val outline: Color,
    val outlineVariant: Color,
    val error: Color,
    val errorContainer: Color,
    val swatchGround: Color,
    val swatchInk: Color,
)

internal val ToastDarkPalette = InstrumentTintPalette(
    background = Color(0xFF140E0A),
    ink = Color(0xFFF5EFE7),
    mutedInk = Color(0xFFD2C6B8),
    subtleInk = Color(0xFFB2A394),
    surfaceVariant = Color(0xFF281E17),
    surfaceContainerLow = Color(0xFF1A120D),
    surfaceContainer = Color(0xFF201711),
    surfaceContainerHigh = Color(0xFF261B14),
    surfaceContainerHighest = Color(0xFF2C2018),
    outline = Color(0xFF5E4B3E),
    outlineVariant = Color(0xFF3A2C22),
    error = Color(0xFFEBE0D4),
    errorContainer = Color(0xFF2C2018),
    swatchGround = Color(0xFF241913),
    swatchInk = Color(0xFFF5EFE7),
)

internal val ToastLightPalette = InstrumentTintPalette(
    background = Color(0xFFF6F0E6),
    ink = Color(0xFF100B08),
    mutedInk = Color(0xFF33271E),
    subtleInk = Color(0xFF524539),
    surfaceVariant = Color(0xFFE5DACB),
    surfaceContainerLow = Color(0xFFF1EAE0),
    surfaceContainer = Color(0xFFECE3D6),
    surfaceContainerHigh = Color(0xFFE5DACB),
    surfaceContainerHighest = Color(0xFFDDD2C2),
    outline = Color(0xFF6E5E4E),
    outlineVariant = Color(0xFFCBBBA5),
    error = Color(0xFF1C140E),
    errorContainer = Color(0xFFE5DACB),
    swatchGround = Color(0xFFF4ECDF),
    swatchInk = Color(0xFF1C140E),
)

internal val AquaDarkPalette = InstrumentTintPalette(
    background = Color(0xFF081215),
    ink = Color(0xFFE8F4F6),
    mutedInk = Color(0xFFBED4D8),
    subtleInk = Color(0xFF96B0B5),
    surfaceVariant = Color(0xFF16272C),
    surfaceContainerLow = Color(0xFF0D181C),
    surfaceContainer = Color(0xFF121F24),
    surfaceContainerHigh = Color(0xFF16262B),
    surfaceContainerHighest = Color(0xFF1B2D33),
    outline = Color(0xFF3F5B63),
    outlineVariant = Color(0xFF243940),
    error = Color(0xFFDCECEF),
    errorContainer = Color(0xFF1B2D33),
    swatchGround = Color(0xFF11252B),
    swatchInk = Color(0xFFE8F4F6),
)

internal val AquaLightPalette = InstrumentTintPalette(
    background = Color(0xFFEFF6F7),
    ink = Color(0xFF091518),
    mutedInk = Color(0xFF1E3338),
    subtleInk = Color(0xFF3F565B),
    surfaceVariant = Color(0xFFD9E7EA),
    surfaceContainerLow = Color(0xFFE9F2F4),
    surfaceContainer = Color(0xFFE1ECEE),
    surfaceContainerHigh = Color(0xFFD9E7EA),
    surfaceContainerHighest = Color(0xFFD0E0E3),
    outline = Color(0xFF526A6F),
    outlineVariant = Color(0xFFB1C7CB),
    error = Color(0xFF102226),
    errorContainer = Color(0xFFD9E7EA),
    swatchGround = Color(0xFFE9F4F6),
    swatchInk = Color(0xFF0D2126),
)

internal val SageDarkPalette = InstrumentTintPalette(
    background = Color(0xFF0A130D),
    ink = Color(0xFFEAF3EC),
    mutedInk = Color(0xFFC0D4C4),
    subtleInk = Color(0xFF98B09D),
    surfaceVariant = Color(0xFF19291E),
    surfaceContainerLow = Color(0xFF0F1912),
    surfaceContainer = Color(0xFF142018),
    surfaceContainerHigh = Color(0xFF18271D),
    surfaceContainerHighest = Color(0xFF1D2E23),
    outline = Color(0xFF425D4A),
    outlineVariant = Color(0xFF263B2D),
    error = Color(0xFFDFECE2),
    errorContainer = Color(0xFF1D2E23),
    swatchGround = Color(0xFF14261B),
    swatchInk = Color(0xFFEAF3EC),
)

internal val SageLightPalette = InstrumentTintPalette(
    background = Color(0xFFF1F5F0),
    ink = Color(0xFF0B150E),
    mutedInk = Color(0xFF213325),
    subtleInk = Color(0xFF435747),
    surfaceVariant = Color(0xFFDBE6DA),
    surfaceContainerLow = Color(0xFFEBF0EA),
    surfaceContainer = Color(0xFFE3EAE2),
    surfaceContainerHigh = Color(0xFFDBE6DA),
    surfaceContainerHighest = Color(0xFFD2DED1),
    outline = Color(0xFF566A5A),
    outlineVariant = Color(0xFFB5C6B6),
    error = Color(0xFF121F16),
    errorContainer = Color(0xFFDBE6DA),
    swatchGround = Color(0xFFECF3EB),
    swatchInk = Color(0xFF122417),
)

internal val AmberDarkPalette = InstrumentTintPalette(
    background = Color(0xFF151008),
    ink = Color(0xFFF7EEDB),
    mutedInk = Color(0xFFD6C7A9),
    subtleInk = Color(0xFFB8A787),
    surfaceVariant = Color(0xFF2A2112),
    surfaceContainerLow = Color(0xFF1B150B),
    surfaceContainer = Color(0xFF221A0E),
    surfaceContainerHigh = Color(0xFF281F11),
    surfaceContainerHighest = Color(0xFF2E2414),
    outline = Color(0xFF635031),
    outlineVariant = Color(0xFF3E311D),
    error = Color(0xFFEDE1C7),
    errorContainer = Color(0xFF2E2414),
    swatchGround = Color(0xFF291F0F),
    swatchInk = Color(0xFFF7EEDB),
)

internal val AmberLightPalette = InstrumentTintPalette(
    background = Color(0xFFF8F3E6),
    ink = Color(0xFF120E06),
    mutedInk = Color(0xFF352B18),
    subtleInk = Color(0xFF564933),
    surfaceVariant = Color(0xFFE7DEC9),
    surfaceContainerLow = Color(0xFFF3EDE0),
    surfaceContainer = Color(0xFFEDE5D4),
    surfaceContainerHigh = Color(0xFFE7DEC9),
    surfaceContainerHighest = Color(0xFFDFD5BE),
    outline = Color(0xFF6F6046),
    outlineVariant = Color(0xFFCDC0A3),
    error = Color(0xFF20190C),
    errorContainer = Color(0xFFE7DEC9),
    swatchGround = Color(0xFFF7F0DF),
    swatchInk = Color(0xFF241B0D),
)

internal val DuskDarkPalette = InstrumentTintPalette(
    background = Color(0xFF120C15),
    ink = Color(0xFFF3EEF8),
    mutedInk = Color(0xFFCEC3D8),
    subtleInk = Color(0xFFAC9EB9),
    surfaceVariant = Color(0xFF251B2C),
    surfaceContainerLow = Color(0xFF18101C),
    surfaceContainer = Color(0xFF1E1423),
    surfaceContainerHigh = Color(0xFF24192A),
    surfaceContainerHighest = Color(0xFF2A1E31),
    outline = Color(0xFF584664),
    outlineVariant = Color(0xFF362840),
    error = Color(0xFFE8E0F0),
    errorContainer = Color(0xFF2A1E31),
    swatchGround = Color(0xFF23182A),
    swatchInk = Color(0xFFF3EEF8),
)

internal val DuskLightPalette = InstrumentTintPalette(
    background = Color(0xFFF5F1F7),
    ink = Color(0xFF100A14),
    mutedInk = Color(0xFF2F2337),
    subtleInk = Color(0xFF4E4158),
    surfaceVariant = Color(0xFFE1D8E7),
    surfaceContainerLow = Color(0xFFEFEAF3),
    surfaceContainer = Color(0xFFE8E1EE),
    surfaceContainerHigh = Color(0xFFE1D8E7),
    surfaceContainerHighest = Color(0xFFD9CFE0),
    outline = Color(0xFF675872),
    outlineVariant = Color(0xFFC2B4CC),
    error = Color(0xFF1B1221),
    errorContainer = Color(0xFFE1D8E7),
    swatchGround = Color(0xFFF1EBF5),
    swatchInk = Color(0xFF1D1324),
)
