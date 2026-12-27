package com.garan.drytoast.ui.settings

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import com.garan.drytoast.core.model.CustomProfile
import com.garan.drytoast.core.model.GeneralSettings
import com.garan.drytoast.core.model.HomeTextAlignment
import com.garan.drytoast.core.model.HomeTextScale
import com.garan.drytoast.core.model.HomeTextWeight
import com.garan.drytoast.core.model.HomeTypeface
import com.garan.drytoast.core.model.HomeVerticalAnchor
import com.garan.drytoast.core.model.ThemeMode
import com.garan.drytoast.core.model.ThemeTint
import com.garan.drytoast.ui.theme.DryToastTheme
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class AppearanceEditorScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun colourTab_selectsThemeModeAndTint_andShowsActiveProfileOverrideBanner() {
        var selectedMode: ThemeMode? = null
        var selectedTint: ThemeTint? = null
        var resetCalled = false

        val workProfile = CustomProfile(
            id = "work",
            name = "Work",
            priority = 0,
            themeTintOverride = ThemeTint.AQUA,
        )

        composeRule.setContent {
            DryToastTheme(darkTheme = true, themeTint = ThemeTint.TOAST) {
                AppearanceEditorScreen(
                    general = GeneralSettings(themeTint = ThemeTint.TOAST),
                    quickActions = emptyList(),
                    overridingProfile = workProfile,
                    onUpdateThemeMode = { selectedMode = it },
                    onUpdateThemeTint = { selectedTint = it },
                    onUpdateAlignment = {},
                    onUpdateVerticalAnchor = {},
                    onUpdateTextScale = {},
                    onUpdateTypeface = {},
                    onUpdateTextWeight = {},
                    onUpdateItalic = {},
                    onUpdateShowQuickActionNumbers = {},
                    onResetAppearance = { resetCalled = true },
                    onBack = {},
                )
            }
        }

        composeRule.onNodeWithTag(AppearanceEditorTestTags.PREVIEW_STAGE).assertIsDisplayed()
        composeRule.onNodeWithTag(AppearanceEditorTestTags.ACTIVE_OVERRIDE_BANNER)
            .performScrollTo()
            .assertIsDisplayed()

        composeRule.onNodeWithTag(AppearanceEditorTestTags.themeModeButton(ThemeMode.LIGHT)).performClick()
        assertThat(selectedMode).isEqualTo(ThemeMode.LIGHT)

        composeRule.onNodeWithTag(AppearanceEditorTestTags.tintSwatch(ThemeTint.SAGE)).performClick()
        assertThat(selectedTint).isEqualTo(ThemeTint.SAGE)

        composeRule.onNodeWithTag(AppearanceEditorTestTags.RESET_BUTTON).performClick()
        assertThat(resetCalled).isTrue()
    }

    @Test
    fun typeAndLayoutTab_updatesAllTypographyAndLayoutDials() {
        var alignment: HomeTextAlignment? = null
        var anchor: HomeVerticalAnchor? = null
        var scale: HomeTextScale? = null
        var typeface: HomeTypeface? = null
        var weight: HomeTextWeight? = null
        var italic: Boolean? = null
        var showNumbers: Boolean? = null
        var showDividers: Boolean? = null

        composeRule.setContent {
            DryToastTheme(darkTheme = true) {
                AppearanceEditorScreen(
                    general = GeneralSettings(),
                    quickActions = emptyList(),
                    onUpdateThemeMode = {},
                    onUpdateThemeTint = {},
                    onUpdateAlignment = { alignment = it },
                    onUpdateVerticalAnchor = { anchor = it },
                    onUpdateTextScale = { scale = it },
                    onUpdateTypeface = { typeface = it },
                    onUpdateTextWeight = { weight = it },
                    onUpdateItalic = { italic = it },
                    onUpdateShowQuickActionNumbers = { showNumbers = it },
                    onUpdateShowHomeDividers = { showDividers = it },
                    onResetAppearance = {},
                    onBack = {},
                )
            }
        }

        // Default appearance disables Reset button
        composeRule.onNodeWithTag(AppearanceEditorTestTags.RESET_BUTTON).assertIsNotEnabled()

        // Switch to Type & Layout tab
        composeRule.onNodeWithTag(AppearanceEditorTestTags.TAB_TYPE_LAYOUT).performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(AppearanceEditorTestTags.alignmentButton(HomeTextAlignment.END))
            .performSemanticsAction(SemanticsActions.OnClick)
        assertThat(alignment).isEqualTo(HomeTextAlignment.END)

        composeRule.onNodeWithTag(AppearanceEditorTestTags.anchorButton(HomeVerticalAnchor.BOTTOM))
            .performSemanticsAction(SemanticsActions.OnClick)
        assertThat(anchor).isEqualTo(HomeVerticalAnchor.BOTTOM)

        composeRule.onNodeWithTag(AppearanceEditorTestTags.scaleButton(HomeTextScale.LARGE))
            .performSemanticsAction(SemanticsActions.OnClick)
        assertThat(scale).isEqualTo(HomeTextScale.LARGE)

        composeRule.onNodeWithTag(AppearanceEditorTestTags.typefaceButton(HomeTypeface.MONO))
            .performSemanticsAction(SemanticsActions.OnClick)
        assertThat(typeface).isEqualTo(HomeTypeface.MONO)

        composeRule.onNodeWithTag(AppearanceEditorTestTags.weightButton(HomeTextWeight.BOLD))
            .performSemanticsAction(SemanticsActions.OnClick)
        assertThat(weight).isEqualTo(HomeTextWeight.BOLD)

        composeRule.onNodeWithTag(AppearanceEditorTestTags.ITALIC_CHIP)
            .performSemanticsAction(SemanticsActions.OnClick)
        assertThat(italic).isEqualTo(true)

        composeRule.onNodeWithTag(AppearanceEditorTestTags.SHOW_NUMBERS_TOGGLE)
            .performSemanticsAction(SemanticsActions.OnClick)
        assertThat(showNumbers).isEqualTo(false)

        composeRule.onNodeWithTag(AppearanceEditorTestTags.SHOW_DIVIDERS_TOGGLE)
            .performSemanticsAction(SemanticsActions.OnClick)
        assertThat(showDividers).isEqualTo(true)
    }
}
