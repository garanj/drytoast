package com.garan.drytoast.core.model

/**
 * Visual polarity mode for Dry Toast's Monochrome Instrument theme.
 *
 * - [DARK]: Pure `#000000` AMOLED background with crisp `#FFFFFF` ink (default).
 * - [LIGHT]: High-contrast `#FFFFFF` paper background with `#0A0A0A` ink, tuned for bright
 *   daylight and reflective Carta e-ink panels (zero drop shadows, flat neutral containers).
 * - [SYSTEM]: Follows the Android OS Night Mode setting (`Configuration.UI_MODE_NIGHT_MASK`).
 */
enum class ThemeMode {
    DARK,
    LIGHT,
    SYSTEM,
}
