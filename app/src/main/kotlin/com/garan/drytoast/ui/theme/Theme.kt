package com.garan.drytoast.ui.theme

import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.garan.drytoast.core.model.ThemeMode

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
private val AmoledBlackArgb = AmoledBlack.toArgb()
private val PaperWhiteArgb = PaperWhite.toArgb()

fun ComponentActivity.applySystemBarsAndWindowBackground(useDarkTheme: Boolean, applyDecorBackground: Boolean = true) {
    val barStyle = if (useDarkTheme) {
        SystemBarStyle.dark(TransparentArgb)
    } else {
        SystemBarStyle.light(TransparentArgb, TransparentArgb)
    }
    enableEdgeToEdge(
        statusBarStyle = barStyle,
        navigationBarStyle = barStyle,
    )
    if (applyDecorBackground) {
        window?.decorView?.setBackgroundColor(if (useDarkTheme) AmoledBlackArgb else PaperWhiteArgb)
    }
}

@Composable
fun DryToastTheme(darkTheme: Boolean = true, content: @Composable () -> Unit) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val toasterColors = if (darkTheme) DarkToasterSceneColors else LightToasterSceneColors
    CompositionLocalProvider(LocalToasterSceneColors provides toasterColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = DryToastTypography,
            content = content,
        )
    }
}
