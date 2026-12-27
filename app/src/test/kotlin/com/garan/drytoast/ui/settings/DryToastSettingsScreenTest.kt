package com.garan.drytoast.ui.settings

import android.content.Context
import android.content.Intent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.garan.drytoast.core.model.BaseProfileSettings
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.GeneralSettings
import com.garan.drytoast.core.model.InstalledApp
import com.garan.drytoast.core.model.ThemeMode
import com.garan.drytoast.core.port.HapticEngine
import com.garan.drytoast.ui.theme.DryToastTheme
import com.google.common.truth.Truth.assertThat
import kotlinx.collections.immutable.persistentListOf
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DryToastSettingsScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun requireRebootToggle_showsConfirmationDialogWhenEnablingFromOff() {
        var updatedValue: Boolean? = null

        composeRule.setContent {
            DryToastTheme {
                DryToastSettingsScreen(
                    uiState = SettingsUiState(
                        general = GeneralSettings(requireRebootForSettingsChange = false),
                        isRequireRebootActiveOnLive = false,
                        hasPendingRebootChanges = false,
                        isLoading = false,
                    ),
                    onBack = {},
                    onNavigateToConfigureApps = {},
                    onUpdateShowUnlocks = {},
                    onUpdateShowRest = {},
                    onUpdateRequireFullTyping = {},
                    onUpdateDefaultFriction = {},
                    onAddQuickAction = {},
                    onRemoveQuickAction = {},
                    onUpdateRequireReboot = { updatedValue = it },
                )
            }
        }

        composeRule.onNodeWithTag(SettingsTestTags.SETTINGS_LIST)
            .performScrollToNode(hasTestTag(SettingsTestTags.TOGGLE_REQUIRE_REBOOT))
        composeRule.onNodeWithTag(SettingsTestTags.TOGGLE_REQUIRE_REBOOT)
            .performClick()

        // Should show confirmation dialog before invoking callback
        assertThat(updatedValue).isNull()
        composeRule.onNodeWithTag(SettingsTestTags.CONFIRM_REQUIRE_REBOOT_DIALOG)
            .assertIsDisplayed()

        // Confirming enables the setting
        composeRule.onNodeWithTag(SettingsTestTags.CONFIRM_REQUIRE_REBOOT_BUTTON)
            .performClick()
        assertThat(updatedValue).isTrue()
    }

    @Test
    fun pendingRebootBanner_displaysWhenPendingChangesExistAndInvokesDiscard() {
        var discardClicked = false

        composeRule.setContent {
            DryToastTheme {
                DryToastSettingsScreen(
                    uiState = SettingsUiState(
                        general = GeneralSettings(requireRebootForSettingsChange = false),
                        isRequireRebootActiveOnLive = true,
                        hasPendingRebootChanges = true,
                        isLoading = false,
                    ),
                    onBack = {},
                    onNavigateToConfigureApps = {},
                    onUpdateShowUnlocks = {},
                    onUpdateShowRest = {},
                    onUpdateRequireFullTyping = {},
                    onUpdateDefaultFriction = {},
                    onAddQuickAction = {},
                    onRemoveQuickAction = {},
                    onDiscardPendingChanges = { discardClicked = true },
                )
            }
        }

        composeRule.onNodeWithTag(SettingsTestTags.PENDING_REBOOT_BANNER)
            .assertIsDisplayed()
        composeRule.onNodeWithTag(SettingsTestTags.DISCARD_PENDING_CHANGES_BUTTON)
            .performClick()

        assertThat(discardClicked).isTrue()
    }

    @Test
    fun setPureBlackWallpaperAction_showsConfirmationDialogAndInvokesCallbackOnConfirm() {
        var appliedWallpaper = false

        composeRule.setContent {
            DryToastTheme {
                DryToastSettingsScreen(
                    uiState = SettingsUiState(isLoading = false),
                    onBack = {},
                    onNavigateToConfigureApps = {},
                    onUpdateShowUnlocks = {},
                    onUpdateShowRest = {},
                    onUpdateRequireFullTyping = {},
                    onUpdateDefaultFriction = {},
                    onAddQuickAction = {},
                    onRemoveQuickAction = {},
                    onApplyPureBlackWallpaper = { appliedWallpaper = true },
                )
            }
        }

        composeRule.onNodeWithTag(SettingsTestTags.SETTINGS_LIST)
            .performScrollToNode(hasTestTag(SettingsTestTags.SET_BLACK_WALLPAPER_ACTION))
        composeRule.onNodeWithTag(SettingsTestTags.SET_BLACK_WALLPAPER_ACTION)
            .performClick()

        assertThat(appliedWallpaper).isFalse()
        composeRule.onNodeWithTag(SettingsTestTags.CONFIRM_BLACK_WALLPAPER_DIALOG)
            .assertIsDisplayed()

        composeRule.onNodeWithTag(SettingsTestTags.CONFIRM_BLACK_WALLPAPER_BUTTON)
            .performClick()
        assertThat(appliedWallpaper).isTrue()
    }

    @Test
    fun feedbackButton_displaysAtBottomOfSettingsAndInvokesCallback() {
        var feedbackClicked = false

        composeRule.setContent {
            DryToastTheme {
                DryToastSettingsScreen(
                    uiState = SettingsUiState(isLoading = false),
                    onBack = {},
                    onNavigateToConfigureApps = {},
                    onUpdateShowUnlocks = {},
                    onUpdateShowRest = {},
                    onUpdateRequireFullTyping = {},
                    onUpdateDefaultFriction = {},
                    onAddQuickAction = {},
                    onRemoveQuickAction = {},
                    onSendFeedback = { feedbackClicked = true },
                )
            }
        }

        composeRule.onNodeWithTag(SettingsTestTags.SETTINGS_LIST)
            .performScrollToNode(hasTestTag(SettingsTestTags.FEEDBACK_BUTTON))
        composeRule.onNodeWithTag(SettingsTestTags.FEEDBACK_BUTTON)
            .assertIsDisplayed()
            .performClick()

        assertThat(feedbackClicked).isTrue()
    }

    @Test
    fun showDialerIconToggle_displaysDefaultCheckedAndInvokesCallback() {
        var updatedValue: Boolean? = null

        composeRule.setContent {
            DryToastTheme {
                DryToastSettingsScreen(
                    uiState = SettingsUiState(
                        general = GeneralSettings(showDialerIcon = true),
                        isLoading = false,
                    ),
                    onBack = {},
                    onNavigateToConfigureApps = {},
                    onUpdateShowUnlocks = {},
                    onUpdateShowRest = {},
                    onUpdateShowDialerIcon = { updatedValue = it },
                    onUpdateRequireFullTyping = {},
                    onUpdateDefaultFriction = {},
                    onAddQuickAction = {},
                    onRemoveQuickAction = {},
                )
            }
        }

        composeRule.onNodeWithTag(SettingsTestTags.SETTINGS_LIST)
            .performScrollToNode(hasTestTag(SettingsTestTags.TOGGLE_SHOW_DIALER_ICON))
        composeRule.onNodeWithTag(SettingsTestTags.TOGGLE_SHOW_DIALER_ICON)
            .assertIsDisplayed()
            .performClick()

        assertThat(updatedValue).isFalse()
    }

    @Test
    fun showHelpIconToggle_displaysDefaultCheckedAndInvokesCallback() {
        var updatedValue: Boolean? = null

        composeRule.setContent {
            DryToastTheme {
                DryToastSettingsScreen(
                    uiState = SettingsUiState(
                        general = GeneralSettings(showHelpIcon = true),
                        isLoading = false,
                    ),
                    onBack = {},
                    onNavigateToConfigureApps = {},
                    onUpdateShowUnlocks = {},
                    onUpdateShowRest = {},
                    onUpdateShowHelpIcon = { updatedValue = it },
                    onUpdateRequireFullTyping = {},
                    onUpdateDefaultFriction = {},
                    onAddQuickAction = {},
                    onRemoveQuickAction = {},
                )
            }
        }

        composeRule.onNodeWithTag(SettingsTestTags.SETTINGS_LIST)
            .performScrollToNode(hasTestTag(SettingsTestTags.TOGGLE_SHOW_HELP_ICON))
        composeRule.onNodeWithTag(SettingsTestTags.TOGGLE_SHOW_HELP_ICON)
            .assertIsDisplayed()
            .performClick()

        assertThat(updatedValue).isFalse()
    }

    @Test
    fun showSettingsIconToggle_displaysDefaultCheckedAndInvokesCallback() {
        var updatedValue: Boolean? = null

        composeRule.setContent {
            DryToastTheme {
                DryToastSettingsScreen(
                    uiState = SettingsUiState(
                        general = GeneralSettings(showSettingsIcon = true),
                        isLoading = false,
                    ),
                    onBack = {},
                    onNavigateToConfigureApps = {},
                    onUpdateShowUnlocks = {},
                    onUpdateShowRest = {},
                    onUpdateShowSettingsIcon = { updatedValue = it },
                    onUpdateRequireFullTyping = {},
                    onUpdateDefaultFriction = {},
                    onAddQuickAction = {},
                    onRemoveQuickAction = {},
                )
            }
        }

        composeRule.onNodeWithTag(SettingsTestTags.SETTINGS_LIST)
            .performScrollToNode(hasTestTag(SettingsTestTags.TOGGLE_SHOW_SETTINGS_ICON))
        composeRule.onNodeWithTag(SettingsTestTags.TOGGLE_SHOW_SETTINGS_ICON)
            .assertIsDisplayed()
            .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)

        assertThat(updatedValue).isFalse()
    }

    @Test
    fun feedbackEmailIntentFactory_createsMailtoIntentWithExpectedRecipientSubjectAndBody() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val intent = FeedbackEmailIntentFactory.createFeedbackEmailIntent(
            context = context,
            appVersion = "0.1.0",
            androidVersion = "17 (SDK 37)",
            deviceModel = "Google Pixel 9a",
        )

        assertThat(intent.action).isEqualTo(Intent.ACTION_SENDTO)
        assertThat(intent.dataString).isEqualTo("mailto:")
        assertThat(intent.getStringArrayExtra(Intent.EXTRA_EMAIL)?.toList())
            .containsExactly("bardyapps" + "@" + "gmail.com")
        assertThat(intent.getStringExtra(Intent.EXTRA_SUBJECT))
            .isEqualTo("Dry Toast feedback")
        assertThat(intent.getStringExtra(Intent.EXTRA_TEXT)).isEqualTo(
            """
            App version: 0.1.0
            Android version: 17 (SDK 37)
            Device: Google Pixel 9a

            Add your feedback here.
            """.trimIndent(),
        )
    }

    @Test
    fun quickActions_renderPersistedLabelImmediatelyWithoutAvailableAppsLoaded() {
        val chromeKey = ComponentKey("com.android.chrome", "Main")
        val chromeApp = InstalledApp(chromeKey, "Chrome")

        composeRule.setContent {
            DryToastTheme {
                DryToastSettingsScreen(
                    uiState = SettingsUiState(
                        baseProfile = BaseProfileSettings(quickActions = listOf(chromeApp)),
                        availableApps = kotlinx.collections.immutable.persistentListOf(),
                        isLoading = true,
                    ),
                    onBack = {},
                    onNavigateToConfigureApps = {},
                    onUpdateShowUnlocks = {},
                    onUpdateShowRest = {},
                    onUpdateRequireFullTyping = {},
                    onUpdateDefaultFriction = {},
                    onAddQuickAction = {},
                    onRemoveQuickAction = {},
                )
            }
        }

        composeRule.onNodeWithText("Chrome").assertIsDisplayed()
        composeRule.onNodeWithText("com.android.chrome").assertDoesNotExist()
    }

    @Test
    fun hardenedModeRow_displaysStatusSummaryAndNavigatesOnClick() {
        var navigatedToHardenedMode = false

        composeRule.setContent {
            DryToastTheme {
                DryToastSettingsScreen(
                    uiState = SettingsUiState(
                        isHardenedModeActive = true,
                        isLoading = false,
                    ),
                    onBack = {},
                    onNavigateToConfigureApps = {},
                    onNavigateToHardenedMode = { navigatedToHardenedMode = true },
                    onUpdateShowUnlocks = {},
                    onUpdateShowRest = {},
                    onUpdateRequireFullTyping = {},
                    onUpdateDefaultFriction = {},
                    onAddQuickAction = {},
                    onRemoveQuickAction = {},
                )
            }
        }

        composeRule.onNodeWithTag(SettingsTestTags.SETTINGS_LIST)
            .performScrollToNode(hasTestTag(SettingsTestTags.NAV_HARDENED_MODE))
        composeRule.onNodeWithText("Active · Kernel-level enforcement")
            .assertIsDisplayed()
        composeRule.onNodeWithTag(SettingsTestTags.NAV_HARDENED_MODE)
            .performClick()

        assertThat(navigatedToHardenedMode).isTrue()
    }

    @Test
    fun guardedGracePeriodRow_hiddenWhenHardenedModeInactive() {
        composeRule.setContent {
            DryToastTheme {
                DryToastSettingsScreen(
                    uiState = SettingsUiState(
                        general = GeneralSettings(guardedSessionGraceMinutes = 5),
                        isHardenedModeActive = false,
                        isLoading = false,
                    ),
                    onBack = {},
                    onNavigateToConfigureApps = {},
                    onUpdateShowUnlocks = {},
                    onUpdateShowRest = {},
                    onUpdateRequireFullTyping = {},
                    onUpdateDefaultFriction = {},
                    onAddQuickAction = {},
                    onRemoveQuickAction = {},
                )
            }
        }

        composeRule.onNodeWithTag(SettingsTestTags.SETTINGS_LIST)
            .performScrollToNode(hasTestTag(SettingsTestTags.NAV_HARDENED_MODE))
        composeRule.onNodeWithTag(SettingsTestTags.GUARDED_GRACE_PERIOD_ROW)
            .assertDoesNotExist()
    }

    @Test
    fun guardedGracePeriodRow_opensBottomSheetAndUpdatesGraceMinutes() {
        var selectedMinutes: Int? = null

        composeRule.setContent {
            DryToastTheme {
                DryToastSettingsScreen(
                    uiState = SettingsUiState(
                        general = GeneralSettings(guardedSessionGraceMinutes = 5),
                        isHardenedModeActive = true,
                        isLoading = false,
                    ),
                    onBack = {},
                    onNavigateToConfigureApps = {},
                    onUpdateShowUnlocks = {},
                    onUpdateShowRest = {},
                    onUpdateRequireFullTyping = {},
                    onUpdateDefaultFriction = {},
                    onAddQuickAction = {},
                    onRemoveQuickAction = {},
                    onUpdateGuardedSessionGraceMinutes = { selectedMinutes = it },
                )
            }
        }

        composeRule.onNodeWithTag(SettingsTestTags.SETTINGS_LIST)
            .performScrollToNode(hasTestTag(SettingsTestTags.GUARDED_GRACE_PERIOD_ROW))
        composeRule.onNodeWithText("5 minutes").assertIsDisplayed()
        composeRule.onNodeWithTag(SettingsTestTags.GUARDED_GRACE_PERIOD_ROW)
            .performClick()

        composeRule.onNodeWithTag(SettingsTestTags.GUARDED_GRACE_PERIOD_SHEET)
            .assertIsDisplayed()
        composeRule.onNodeWithTag(SettingsTestTags.guardedGraceOptionTag(15))
            .performSemanticsAction(SemanticsActions.OnClick)

        assertThat(selectedMinutes).isEqualTo(15)
    }

    @Test
    fun docsLinkRow_opensConfigurationWebsite() {
        val openedUrls = mutableListOf<String>()

        composeRule.setContent {
            DryToastTheme {
                DryToastSettingsScreen(
                    uiState = SettingsUiState(isLoading = false),
                    onBack = {},
                    onNavigateToConfigureApps = {},
                    onUpdateShowUnlocks = {},
                    onUpdateShowRest = {},
                    onUpdateRequireFullTyping = {},
                    onUpdateDefaultFriction = {},
                    onAddQuickAction = {},
                    onRemoveQuickAction = {},
                    onOpenWebsite = { openedUrls.add(it) },
                )
            }
        }

        composeRule.onNodeWithTag(SettingsTestTags.SETTINGS_LIST)
            .performScrollToNode(hasTestTag(SettingsTestTags.DOCS_LINK_ROW))
        composeRule.onNodeWithTag(SettingsTestTags.DOCS_LINK_ROW)
            .performClick()

        assertThat(openedUrls).containsExactly("https://drytoast.app/configuration")
    }

    @Test
    fun consoleLinkRow_opensSecondDeviceBottomSheetWithConsoleUrl() {
        val openedUrls = mutableListOf<String>()

        composeRule.setContent {
            DryToastTheme {
                DryToastSettingsScreen(
                    uiState = SettingsUiState(isLoading = false),
                    onBack = {},
                    onNavigateToConfigureApps = {},
                    onUpdateShowUnlocks = {},
                    onUpdateShowRest = {},
                    onUpdateRequireFullTyping = {},
                    onUpdateDefaultFriction = {},
                    onAddQuickAction = {},
                    onRemoveQuickAction = {},
                    onOpenWebsite = { openedUrls.add(it) },
                )
            }
        }

        composeRule.onNodeWithTag(SettingsTestTags.SETTINGS_LIST)
            .performScrollToNode(hasTestTag(SettingsTestTags.CONSOLE_LINK_ROW))
        composeRule.onNodeWithTag(SettingsTestTags.CONSOLE_LINK_ROW)
            .performClick()

        composeRule.onNodeWithTag(SecondDeviceSheetTestTags.SHEET).assertIsDisplayed()
        composeRule.onNodeWithText("drytoast.app/console").assertIsDisplayed()
        composeRule.onNodeWithTag(SecondDeviceSheetTestTags.OPEN_HERE_BUTTON)
            .performSemanticsAction(SemanticsActions.OnClick)

        assertThat(openedUrls).containsExactly("https://drytoast.app/console")
    }

    @Test
    fun addQuickActionSheet_preservesOpenSheetAndSearchQueryAcrossStateRestoration() {
        val restorationTester = StateRestorationTester(composeRule)
        val apps = persistentListOf(
            InstalledApp(ComponentKey("com.android.camera", "CameraActivity"), "Camera"),
            InstalledApp(ComponentKey("com.android.calculator", "CalcActivity"), "Calculator"),
            InstalledApp(ComponentKey("com.google.android.apps.maps", "MapsActivity"), "Maps"),
        )

        restorationTester.setContent {
            DryToastTheme {
                DryToastSettingsScreen(
                    uiState = SettingsUiState(
                        availableApps = apps,
                        isLoading = false,
                    ),
                    onBack = {},
                    onNavigateToConfigureApps = {},
                    onUpdateShowUnlocks = {},
                    onUpdateShowRest = {},
                    onUpdateRequireFullTyping = {},
                    onUpdateDefaultFriction = {},
                    onAddQuickAction = {},
                    onRemoveQuickAction = {},
                )
            }
        }

        composeRule.onNodeWithTag(SettingsTestTags.ADD_QUICK_ACTION).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(SettingsTestTags.ADD_QUICK_ACTION_SEARCH_INPUT)
            .performTextInput("Map")
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Maps").assertIsDisplayed()
        composeRule.onNodeWithText("Camera").assertDoesNotExist()

        restorationTester.emulateSavedInstanceStateRestore()

        composeRule.onNodeWithTag(SettingsTestTags.ADD_QUICK_ACTION_SHEET).assertIsDisplayed()
        composeRule.onNodeWithTag(SettingsTestTags.ADD_QUICK_ACTION_SEARCH_INPUT)
            .assertTextContains("Map")
        composeRule.onNodeWithText("Maps").assertIsDisplayed()
        composeRule.onNodeWithText("Camera").assertDoesNotExist()
    }

    @Test
    fun themeSelector_displaysCurrentModeMeets48dpTouchTargetsAndInvokesCallback() {
        val selectedModes = mutableListOf<ThemeMode>()

        composeRule.setContent {
            DryToastTheme {
                DryToastSettingsScreen(
                    uiState = SettingsUiState(
                        general = GeneralSettings(themeMode = ThemeMode.LIGHT),
                        isLoading = false,
                    ),
                    onBack = {},
                    onNavigateToConfigureApps = {},
                    onUpdateShowUnlocks = {},
                    onUpdateShowRest = {},
                    onUpdateRequireFullTyping = {},
                    onUpdateDefaultFriction = {},
                    onAddQuickAction = {},
                    onRemoveQuickAction = {},
                    onUpdateThemeMode = { selectedModes.add(it) },
                )
            }
        }

        composeRule.onNodeWithTag(SettingsTestTags.SETTINGS_LIST)
            .performScrollToNode(hasTestTag(SettingsTestTags.TOGGLE_SHOW_DIALER_ICON))

        val darkNode = composeRule.onNodeWithTag(SettingsTestTags.THEME_MODE_DARK)
        val lightNode = composeRule.onNodeWithTag(SettingsTestTags.THEME_MODE_LIGHT)
        val systemNode = composeRule.onNodeWithTag(SettingsTestTags.THEME_MODE_SYSTEM)

        darkNode.assertIsDisplayed()
        lightNode.assertIsDisplayed()
        lightNode.assertIsSelected()
        systemNode.assertIsDisplayed()

        // Enforce >= 48dp minimum touch target height on all three segmented options
        with(composeRule.density) {
            assertThat(darkNode.fetchSemanticsNode().boundsInRoot.height.toDp().value).isAtLeast(48f)
            assertThat(lightNode.fetchSemanticsNode().boundsInRoot.height.toDp().value).isAtLeast(48f)
            assertThat(systemNode.fetchSemanticsNode().boundsInRoot.height.toDp().value).isAtLeast(48f)
        }

        darkNode.performSemanticsAction(SemanticsActions.OnClick)
        systemNode.performSemanticsAction(SemanticsActions.OnClick)

        assertThat(selectedModes).containsExactly(ThemeMode.DARK, ThemeMode.SYSTEM).inOrder()
    }

    @Test
    fun quickActions_singleItem_hidesReorderControls() {
        val chromeApp = InstalledApp(ComponentKey("com.android.chrome", "Main"), "Chrome")

        composeRule.setContent {
            DryToastTheme {
                DryToastSettingsScreen(
                    uiState = SettingsUiState(
                        baseProfile = BaseProfileSettings(quickActions = listOf(chromeApp)),
                        isLoading = false,
                    ),
                    onBack = {},
                    onNavigateToConfigureApps = {},
                    onUpdateShowUnlocks = {},
                    onUpdateShowRest = {},
                    onUpdateRequireFullTyping = {},
                    onUpdateDefaultFriction = {},
                    onAddQuickAction = {},
                    onRemoveQuickAction = {},
                )
            }
        }

        composeRule.onNodeWithTag(SettingsTestTags.quickActionMoveUp(chromeApp.quickActionKey))
            .assertDoesNotExist()
        composeRule.onNodeWithTag(SettingsTestTags.quickActionMoveDown(chromeApp.quickActionKey))
            .assertDoesNotExist()
        composeRule.onNodeWithTag(SettingsTestTags.quickActionDelete(chromeApp.quickActionKey))
            .assertIsDisplayed()
    }

    @Test
    fun quickActions_multipleItems_reordersWith48dpTargetsBoundaryDisablingAndHaptics() {
        val chromeApp = InstalledApp(ComponentKey("com.android.chrome", "Main"), "Chrome")
        val clockApp = InstalledApp(ComponentKey("com.android.deskclock", "DeskClock"), "Clock")
        val mapsApp = InstalledApp(ComponentKey("com.google.android.apps.maps", "MapsActivity"), "Maps")

        var rotaryCount = 0
        val spyHaptics = object : HapticEngine {
            override fun rotaryDetent() {
                rotaryCount++
            }
            override fun targetSnap() {}
            override fun resistanceDetent() {}
            override fun relaySnap() {}
        }

        val stateHolder = androidx.compose.runtime.mutableStateOf(
            SettingsUiState(
                baseProfile = BaseProfileSettings(quickActions = listOf(chromeApp, clockApp, mapsApp)),
                isLoading = false,
            ),
        )

        composeRule.setContent {
            DryToastTheme {
                DryToastSettingsScreen(
                    uiState = stateHolder.value,
                    onBack = {},
                    onNavigateToConfigureApps = {},
                    onUpdateShowUnlocks = {},
                    onUpdateShowRest = {},
                    onUpdateRequireFullTyping = {},
                    onUpdateDefaultFriction = {},
                    onAddQuickAction = {},
                    onRemoveQuickAction = {},
                    onMoveQuickActionUp = { item ->
                        stateHolder.value = stateHolder.value.copy(
                            baseProfile = stateHolder.value.baseProfile.withQuickActionMoved(
                                item.quickActionKey,
                                offset = -1,
                            ),
                        )
                    },
                    onMoveQuickActionDown = { item ->
                        stateHolder.value = stateHolder.value.copy(
                            baseProfile = stateHolder.value.baseProfile.withQuickActionMoved(
                                item.quickActionKey,
                                offset = 1,
                            ),
                        )
                    },
                    hapticEngine = spyHaptics,
                )
            }
        }

        val chromeUp = composeRule.onNodeWithTag(SettingsTestTags.quickActionMoveUp(chromeApp.quickActionKey))
        val chromeDown = composeRule.onNodeWithTag(SettingsTestTags.quickActionMoveDown(chromeApp.quickActionKey))
        val mapsUp = composeRule.onNodeWithTag(SettingsTestTags.quickActionMoveUp(mapsApp.quickActionKey))
        val mapsDown = composeRule.onNodeWithTag(SettingsTestTags.quickActionMoveDown(mapsApp.quickActionKey))

        chromeUp.assertIsNotEnabled()
        chromeDown.assertIsEnabled()
        mapsUp.assertIsEnabled()
        mapsDown.assertIsNotEnabled()

        with(composeRule.density) {
            assertThat(chromeDown.fetchSemanticsNode().boundsInRoot.width.toDp().value).isAtLeast(48f)
            assertThat(chromeDown.fetchSemanticsNode().boundsInRoot.height.toDp().value).isAtLeast(48f)
            assertThat(mapsUp.fetchSemanticsNode().boundsInRoot.width.toDp().value).isAtLeast(48f)
            assertThat(mapsUp.fetchSemanticsNode().boundsInRoot.height.toDp().value).isAtLeast(48f)
        }

        // Move Maps up twice -> Maps becomes slot 01 (move-up disabled, move-down enabled)
        mapsUp.performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(SettingsTestTags.quickActionMoveUp(mapsApp.quickActionKey)).performClick()
        composeRule.waitForIdle()

        assertThat(stateHolder.value.baseProfile.quickActions)
            .containsExactly(mapsApp, chromeApp, clockApp)
            .inOrder()
        assertThat(rotaryCount).isEqualTo(2)
        composeRule.onNodeWithTag(SettingsTestTags.quickActionMoveUp(mapsApp.quickActionKey))
            .assertIsNotEnabled()
        composeRule.onNodeWithTag(SettingsTestTags.quickActionMoveDown(clockApp.quickActionKey))
            .assertIsNotEnabled()
    }
}
