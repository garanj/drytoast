package com.garan.drytoast.ui.theme

import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.garan.drytoast.core.model.HomeTypeface
import com.garan.drytoast.core.model.ThemeMode
import com.garan.drytoast.core.model.ThemeTint

internal val DarkColorScheme =
    darkColorScheme(
        primary = PureWhite,
        onPrimary = AmoledBlack,
        primaryContainer = SurfaceContainerHigh,
        onPrimaryContainer = PureWhite,
        secondary = MutedWhite,
        onSecondary = AmoledBlack,
        secondaryContainer = SurfaceContainer,
        onSecondaryContainer = PureWhite,
        background = AmoledBlack,
        onBackground = PureWhite,
        surface = AmoledBlack,
        onSurface = PureWhite,
        surfaceVariant = CharcoalGray,
        onSurfaceVariant = SubtleGray,
        surfaceTint = Color.Transparent,
        inverseSurface = PaperWhite,
        inverseOnSurface = InkBlack,
        inversePrimary = InkBlack,
        surfaceContainerLowest = AmoledBlack,
        surfaceContainerLow = SurfaceContainerLow,
        surfaceContainer = SurfaceContainer,
        surfaceContainerHigh = SurfaceContainerHigh,
        surfaceContainerHighest = SurfaceContainerHighest,
        outline = OutlineGray,
        outlineVariant = HairlineBorder,
        scrim = AmoledBlack,
        error = ErrorMonochrome,
        onError = AmoledBlack,
        errorContainer = ErrorContainerMonochrome,
        onErrorContainer = PureWhite,
    )

internal val LightColorScheme =
    lightColorScheme(
        primary = InkBlack,
        onPrimary = PaperWhite,
        primaryContainer = LightSurfaceContainerHigh,
        onPrimaryContainer = InkBlack,
        secondary = LightMutedInk,
        onSecondary = PaperWhite,
        secondaryContainer = LightSurfaceContainerHigh,
        onSecondaryContainer = InkBlack,
        background = PaperWhite,
        onBackground = InkBlack,
        surface = PaperWhite,
        onSurface = InkBlack,
        surfaceVariant = LightSurfaceVariant,
        onSurfaceVariant = LightSubtleGray,
        surfaceTint = Color.Transparent,
        inverseSurface = InkBlack,
        inverseOnSurface = PaperWhite,
        inversePrimary = MutedWhite,
        surfaceContainerLowest = PaperWhite,
        surfaceContainerLow = LightSurfaceContainerLow,
        surfaceContainer = LightSurfaceContainer,
        surfaceContainerHigh = LightSurfaceContainerHigh,
        surfaceContainerHighest = LightSurfaceContainerHighest,
        outline = LightOutlineGray,
        outlineVariant = LightHairlineBorder,
        scrim = AmoledBlack,
        error = LightErrorMonochrome,
        onError = PaperWhite,
        errorContainer = LightErrorContainerMonochrome,
        onErrorContainer = InkBlack,
    )

private fun InstrumentTintPalette.toDarkColorScheme(inverse: InstrumentTintPalette): ColorScheme = darkColorScheme(
    primary = ink,
    onPrimary = background,
    primaryContainer = surfaceContainerHigh,
    onPrimaryContainer = ink,
    secondary = mutedInk,
    onSecondary = background,
    secondaryContainer = surfaceContainer,
    onSecondaryContainer = ink,
    background = background,
    onBackground = ink,
    surface = background,
    onSurface = ink,
    surfaceVariant = surfaceVariant,
    onSurfaceVariant = subtleInk,
    surfaceTint = Color.Transparent,
    inverseSurface = inverse.background,
    inverseOnSurface = inverse.ink,
    inversePrimary = inverse.ink,
    surfaceContainerLowest = background,
    surfaceContainerLow = surfaceContainerLow,
    surfaceContainer = surfaceContainer,
    surfaceContainerHigh = surfaceContainerHigh,
    surfaceContainerHighest = surfaceContainerHighest,
    outline = outline,
    outlineVariant = outlineVariant,
    scrim = AmoledBlack,
    error = error,
    onError = background,
    errorContainer = errorContainer,
    onErrorContainer = ink,
)

private fun InstrumentTintPalette.toLightColorScheme(inverse: InstrumentTintPalette): ColorScheme = lightColorScheme(
    primary = ink,
    onPrimary = background,
    primaryContainer = surfaceContainerHigh,
    onPrimaryContainer = ink,
    secondary = mutedInk,
    onSecondary = background,
    secondaryContainer = surfaceContainerHigh,
    onSecondaryContainer = ink,
    background = background,
    onBackground = ink,
    surface = background,
    onSurface = ink,
    surfaceVariant = surfaceVariant,
    onSurfaceVariant = subtleInk,
    surfaceTint = Color.Transparent,
    inverseSurface = inverse.background,
    inverseOnSurface = inverse.ink,
    inversePrimary = inverse.mutedInk,
    surfaceContainerLowest = background,
    surfaceContainerLow = surfaceContainerLow,
    surfaceContainer = surfaceContainer,
    surfaceContainerHigh = surfaceContainerHigh,
    surfaceContainerHighest = surfaceContainerHighest,
    outline = outline,
    outlineVariant = outlineVariant,
    scrim = AmoledBlack,
    error = error,
    onError = background,
    errorContainer = errorContainer,
    onErrorContainer = ink,
)

private val ToastDarkColorScheme = ToastDarkPalette.toDarkColorScheme(ToastLightPalette)
private val ToastLightColorScheme = ToastLightPalette.toLightColorScheme(ToastDarkPalette)
private val AquaDarkColorScheme = AquaDarkPalette.toDarkColorScheme(AquaLightPalette)
private val AquaLightColorScheme = AquaLightPalette.toLightColorScheme(AquaDarkPalette)
private val SageDarkColorScheme = SageDarkPalette.toDarkColorScheme(SageLightPalette)
private val SageLightColorScheme = SageLightPalette.toLightColorScheme(SageDarkPalette)
private val AmberDarkColorScheme = AmberDarkPalette.toDarkColorScheme(AmberLightPalette)
private val AmberLightColorScheme = AmberLightPalette.toLightColorScheme(AmberDarkPalette)
private val DuskDarkColorScheme = DuskDarkPalette.toDarkColorScheme(DuskLightPalette)
private val DuskLightColorScheme = DuskLightPalette.toLightColorScheme(DuskDarkPalette)

internal fun colorSchemeFor(darkTheme: Boolean, themeTint: ThemeTint): ColorScheme = when (themeTint) {
    ThemeTint.NEUTRAL -> if (darkTheme) DarkColorScheme else LightColorScheme
    ThemeTint.TOAST -> if (darkTheme) ToastDarkColorScheme else ToastLightColorScheme
    ThemeTint.AQUA -> if (darkTheme) AquaDarkColorScheme else AquaLightColorScheme
    ThemeTint.SAGE -> if (darkTheme) SageDarkColorScheme else SageLightColorScheme
    ThemeTint.AMBER -> if (darkTheme) AmberDarkColorScheme else AmberLightColorScheme
    ThemeTint.DUSK -> if (darkTheme) DuskDarkColorScheme else DuskLightColorScheme
}

/**
 * Returns `(swatchGround, swatchInk)` preview colours for a [ThemeTint] chip in the Appearance
 * and Profile editors without exposing raw colour literals outside `ui/theme/`.
 */
fun tintSwatchColors(themeTint: ThemeTint, darkTheme: Boolean): Pair<Color, Color> = when (themeTint) {
    ThemeTint.NEUTRAL -> if (darkTheme) AmoledBlack to PureWhite else PaperWhite to InkBlack
    ThemeTint.TOAST -> if (darkTheme) {
        ToastDarkPalette.swatchGround to ToastDarkPalette.swatchInk
    } else {
        ToastLightPalette.swatchGround to ToastLightPalette.swatchInk
    }
    ThemeTint.AQUA -> if (darkTheme) {
        AquaDarkPalette.swatchGround to AquaDarkPalette.swatchInk
    } else {
        AquaLightPalette.swatchGround to AquaLightPalette.swatchInk
    }
    ThemeTint.SAGE -> if (darkTheme) {
        SageDarkPalette.swatchGround to SageDarkPalette.swatchInk
    } else {
        SageLightPalette.swatchGround to SageLightPalette.swatchInk
    }
    ThemeTint.AMBER -> if (darkTheme) {
        AmberDarkPalette.swatchGround to AmberDarkPalette.swatchInk
    } else {
        AmberLightPalette.swatchGround to AmberLightPalette.swatchInk
    }
    ThemeTint.DUSK -> if (darkTheme) {
        DuskDarkPalette.swatchGround to DuskDarkPalette.swatchInk
    } else {
        DuskLightPalette.swatchGround to DuskLightPalette.swatchInk
    }
}

fun resolveUseDarkTheme(themeMode: ThemeMode, configuration: Configuration): Boolean = when (themeMode) {
    ThemeMode.DARK -> true
    ThemeMode.LIGHT -> false
    ThemeMode.SYSTEM ->
        (configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
}

@Composable
fun shouldUseDarkTheme(themeMode: ThemeMode): Boolean = when (themeMode) {
    ThemeMode.DARK -> true
    ThemeMode.LIGHT -> false
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
}

private val TransparentArgb = Color.Transparent.toArgb()

fun ComponentActivity.applyEdgeToEdgeSystemBars(useDarkTheme: Boolean) {
    val barStyle = if (useDarkTheme) {
        SystemBarStyle.dark(TransparentArgb)
    } else {
        SystemBarStyle.light(TransparentArgb, TransparentArgb)
    }
    enableEdgeToEdge(
        statusBarStyle = barStyle,
        navigationBarStyle = barStyle,
    )
}

fun ComponentActivity.applyWindowDecorBackground(useDarkTheme: Boolean, themeTint: ThemeTint = ThemeTint.NEUTRAL) {
    window?.decorView?.setBackgroundColor(colorSchemeFor(useDarkTheme, themeTint).background.toArgb())
}

@Composable
fun DryToastTheme(
    darkTheme: Boolean = true,
    themeTint: ThemeTint = ThemeTint.NEUTRAL,
    typeface: HomeTypeface = HomeTypeface.SANS,
    content: @Composable () -> Unit,
) {
    val colorScheme = colorSchemeFor(darkTheme, themeTint)
    val toasterColors = if (darkTheme) DarkToasterSceneColors else LightToasterSceneColors
    CompositionLocalProvider(LocalToasterSceneColors provides toasterColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = typographyFor(typeface),
            content = content,
        )
    }
}
