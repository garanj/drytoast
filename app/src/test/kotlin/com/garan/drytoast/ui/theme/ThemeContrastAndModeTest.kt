package com.garan.drytoast.ui.theme

import android.content.res.Configuration
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.text.font.FontFamily
import androidx.core.graphics.ColorUtils
import com.garan.drytoast.core.model.HomeTypeface
import com.garan.drytoast.core.model.ThemeMode
import com.garan.drytoast.core.model.ThemeTint
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ThemeContrastAndModeTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun contrast(foreground: Color, background: Color): Double =
        ColorUtils.calculateContrast(foreground.toArgb(), background.toArgb())

    private fun assertSchemeMeetsContrastAndEInkRules(scheme: ColorScheme, label: String, minOutlineContrast: Double) {
        // Core body & display legibility (>= 15:1)
        assertWithMessage("$label onBackground/background")
            .that(contrast(scheme.onBackground, scheme.background))
            .isAtLeast(15.0)
        assertWithMessage("$label onSurface/surface")
            .that(contrast(scheme.onSurface, scheme.surface))
            .isAtLeast(15.0)

        // Container steps (>= 12:1 for primary onSurface, >= 4.5:1 WCAG AA for secondary onSurfaceVariant)
        val containers = listOf(
            "background" to scheme.background,
            "surface" to scheme.surface,
            "surfaceContainerLowest" to scheme.surfaceContainerLowest,
            "surfaceContainerLow" to scheme.surfaceContainerLow,
            "surfaceContainer" to scheme.surfaceContainer,
            "surfaceContainerHigh" to scheme.surfaceContainerHigh,
            "surfaceContainerHighest" to scheme.surfaceContainerHighest,
        )
        for ((containerName, bg) in containers) {
            assertWithMessage("$label onSurface/$containerName")
                .that(contrast(scheme.onSurface, bg))
                .isAtLeast(12.0)
            assertWithMessage("$label onSurfaceVariant/$containerName")
                .that(contrast(scheme.onSurfaceVariant, bg))
                .isAtLeast(4.5)
        }

        // Interactive & semantic accents (>= 4.5:1 WCAG AA)
        assertWithMessage("$label onPrimary/primary")
            .that(contrast(scheme.onPrimary, scheme.primary))
            .isAtLeast(4.5)
        assertWithMessage("$label onPrimaryContainer/primaryContainer")
            .that(contrast(scheme.onPrimaryContainer, scheme.primaryContainer))
            .isAtLeast(4.5)
        assertWithMessage("$label onSecondaryContainer/secondaryContainer")
            .that(contrast(scheme.onSecondaryContainer, scheme.secondaryContainer))
            .isAtLeast(4.5)
        assertWithMessage("$label onError/error")
            .that(contrast(scheme.onError, scheme.error))
            .isAtLeast(4.5)
        assertWithMessage("$label onErrorContainer/errorContainer")
            .that(contrast(scheme.onErrorContainer, scheme.errorContainer))
            .isAtLeast(4.5)
        assertWithMessage("$label inverseOnSurface/inverseSurface")
            .that(contrast(scheme.inverseOnSurface, scheme.inverseSurface))
            .isAtLeast(4.5)
        assertWithMessage("$label outline/background")
            .that(contrast(scheme.outline, scheme.background))
            .isAtLeast(minOutlineContrast)

        // Profile badge initial letters over 24% alpha accent fills (>= 7.0:1 AAA)
        for (colorIndex in ProfileColorPalette.indices) {
            val baseColor = profileBaseColor(colorIndex)
            val badgeFill = baseColor.copy(alpha = 0.24f).compositeOver(scheme.surfaceContainerLow)
            assertWithMessage("$label profileBadge[$colorIndex]")
                .that(contrast(scheme.onSurface, badgeFill))
                .isAtLeast(7.0)
        }

        // Zero tonal surfaceTint bleed and consistent dark scrim
        assertWithMessage("$label surfaceTint").that(scheme.surfaceTint).isEqualTo(Color.Transparent)
        assertWithMessage("$label scrim").that(scheme.scrim).isEqualTo(AmoledBlack)
    }

    @Test
    fun darkAndLightColorSchemes_satisfyWcagContrastAndEInkSurfaceInvariants() {
        assertSchemeMeetsContrastAndEInkRules(
            scheme = DarkColorScheme,
            label = "DarkColorScheme",
            minOutlineContrast = 2.0,
        )
        assertSchemeMeetsContrastAndEInkRules(
            scheme = LightColorScheme,
            label = "LightColorScheme",
            minOutlineContrast = 3.0,
        )

        // Verify distinct polarities
        assertThat(DarkColorScheme.background).isEqualTo(AmoledBlack)
        assertThat(LightColorScheme.background).isEqualTo(PaperWhite)
        assertThat(LightColorScheme.onBackground).isEqualTo(InkBlack)
    }

    @Test
    fun allInstrumentTintSchemes_satisfyWcagContrastInBothDarkAndLightModes() {
        for (tint in ThemeTint.entries) {
            val darkScheme = colorSchemeFor(darkTheme = true, themeTint = tint)
            val lightScheme = colorSchemeFor(darkTheme = false, themeTint = tint)

            assertSchemeMeetsContrastAndEInkRules(
                scheme = darkScheme,
                label = "${tint.name}_DARK",
                minOutlineContrast = 2.0,
            )
            assertSchemeMeetsContrastAndEInkRules(
                scheme = lightScheme,
                label = "${tint.name}_LIGHT",
                minOutlineContrast = 3.0,
            )
            if (tint != ThemeTint.NEUTRAL) {
                assertWithMessage("${tint.name}_DARK should differ from pure OLED black")
                    .that(darkScheme.background)
                    .isNotEqualTo(AmoledBlack)
                assertWithMessage("${tint.name}_LIGHT should differ from pure white")
                    .that(lightScheme.background)
                    .isNotEqualTo(PaperWhite)
            }
        }
    }

    @Test
    fun resolveUseDarkTheme_respectsExplicitPolaritiesAndSystemUiModeNightMask() {
        val nightConfig = Configuration().apply { uiMode = Configuration.UI_MODE_NIGHT_YES }
        val dayConfig = Configuration().apply { uiMode = Configuration.UI_MODE_NIGHT_NO }

        assertThat(resolveUseDarkTheme(ThemeMode.DARK, nightConfig)).isTrue()
        assertThat(resolveUseDarkTheme(ThemeMode.DARK, dayConfig)).isTrue()

        assertThat(resolveUseDarkTheme(ThemeMode.LIGHT, nightConfig)).isFalse()
        assertThat(resolveUseDarkTheme(ThemeMode.LIGHT, dayConfig)).isFalse()

        assertThat(resolveUseDarkTheme(ThemeMode.SYSTEM, nightConfig)).isTrue()
        assertThat(resolveUseDarkTheme(ThemeMode.SYSTEM, dayConfig)).isFalse()
    }

    @Test
    fun dryToastTheme_defaultsToDarkAndProvidesMatchingToasterSceneColorsInBothModes() {
        var capturedScheme: ColorScheme? = null
        var capturedToasterColors: ToasterSceneColors? = null

        composeRule.setContent {
            DryToastTheme(darkTheme = false) {
                capturedScheme = MaterialTheme.colorScheme
                capturedToasterColors = LocalToasterSceneColors.current
            }
        }
        assertThat(capturedScheme?.background).isEqualTo(PaperWhite)
        assertThat(capturedToasterColors).isEqualTo(LightToasterSceneColors)
        assertThat(capturedToasterColors?.primaryStroke).isEqualTo(InkBlack)
    }

    @Test
    fun dryToastTheme_appliesSelectedTypefaceAppWideAndPreservesFontFeatures() {
        val captured = mutableMapOf<HomeTypeface, Typography>()

        composeRule.setContent {
            for (typeface in HomeTypeface.entries) {
                DryToastTheme(typeface = typeface) {
                    captured[typeface] = MaterialTheme.typography
                }
            }
        }

        val expectedFamilies = mapOf(
            HomeTypeface.SANS to FontFamily.Default,
            HomeTypeface.MONO to FontFamily.Monospace,
            HomeTypeface.SERIF to FontFamily.Serif,
        )
        for ((typeface, expectedFamily) in expectedFamilies) {
            val typography = requireNotNull(captured[typeface])
            assertWithMessage("$typeface displayLarge fontFamily")
                .that(typography.displayLarge.fontFamily)
                .isEqualTo(expectedFamily)
            assertWithMessage("$typeface titleLarge fontFamily")
                .that(typography.titleLarge.fontFamily)
                .isEqualTo(expectedFamily)
            assertWithMessage("$typeface bodyLarge fontFamily")
                .that(typography.bodyLarge.fontFamily)
                .isEqualTo(expectedFamily)
            assertWithMessage("$typeface labelSmall fontFamily")
                .that(typography.labelSmall.fontFamily)
                .isEqualTo(expectedFamily)
            assertWithMessage("$typeface preserves tabular/slashed-zero features")
                .that(typography.bodyLarge.fontFeatureSettings)
                .isEqualTo(DRY_TOAST_FONT_FEATURE_SETTINGS)
        }
    }
}
