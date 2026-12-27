package com.garan.drytoast.core.model

/**
 * Subtle, low-saturation whole-app colour tint applied on top of [ThemeMode].
 *
 * - [NEUTRAL]: Pure `#000000` AMOLED / `#FFFFFF` Paper monochrome (default).
 * - [TOAST]: Warm roasted espresso dark / cotton paper light.
 * - [AQUA]: Cool deep slate-teal dark / pale glacier light.
 * - [SAGE]: Muted pine dark / soft sage paper light.
 * - [AMBER]: Warm tungsten charcoal dark / parchment light.
 * - [DUSK]: Quiet plum-slate dark / cool lavender paper light.
 */
enum class ThemeTint {
    NEUTRAL,
    TOAST,
    AQUA,
    SAGE,
    AMBER,
    DUSK,
}

/**
 * Horizontal text alignment for the Home screen clock, status metadata, and Quick Actions.
 */
enum class HomeTextAlignment {
    START,
    CENTER,
    END,
}

/**
 * Vertical anchor position for the Quick Actions block on the Home screen.
 */
enum class HomeVerticalAnchor {
    TOP,
    CENTER,
    BOTTOM,
}

/**
 * Relative text scale multiplier for Home screen Quick Actions.
 *
 * Applied on top of `MaterialTheme.typography` without clamping Android's accessibility `fontScale`.
 */
enum class HomeTextScale(val multiplier: Float) {
    SMALL(0.85f),
    MEDIUM(1.0f),
    LARGE(1.15f),
    EXTRA_LARGE(1.30f),
}

/**
 * Built-in Android system typeface family for the Home screen (zero bundled font assets / 0 KB RAM).
 */
enum class HomeTypeface {
    SANS,
    MONO,
    SERIF,
}

/**
 * Font weight for Home screen Quick Action labels.
 */
enum class HomeTextWeight {
    LIGHT,
    REGULAR,
    BOLD,
}

/**
 * Resolves the active [ThemeTint] by selecting the highest-priority (lowest [CustomProfile.priority])
 * active profile with a non-null [CustomProfile.themeTintOverride], falling back to [globalTint].
 */
fun resolveEffectiveThemeTint(globalTint: ThemeTint, activeProfiles: List<CustomProfile>): ThemeTint = activeProfiles
    .sortedBy { it.priority }
    .firstNotNullOfOrNull { it.themeTintOverride }
    ?: globalTint
