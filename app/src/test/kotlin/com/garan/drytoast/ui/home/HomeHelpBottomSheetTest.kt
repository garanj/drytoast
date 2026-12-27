package com.garan.drytoast.ui.home

import android.content.pm.PackageInfo
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.InstalledApp
import com.garan.drytoast.core.port.HapticEngine
import com.garan.drytoast.core.port.PackageChangeEvent
import com.garan.drytoast.core.port.PackageIndexSource
import com.garan.drytoast.core.port.SettingsRepository
import com.garan.drytoast.ui.launcher.AppLauncher
import com.garan.drytoast.ui.search.SEARCH_PLACEHOLDER_TEST_TAG
import com.garan.drytoast.ui.search.SearchViewModel
import com.garan.drytoast.ui.settings.FakeSettingsRepository
import com.garan.drytoast.ui.theme.DryToastTheme
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HomeHelpBottomSheetTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    private val vmStore = ViewModelStore()

    private val cameraComponent = ComponentKey("com.android.camera", "com.android.camera.CameraActivity", 0L)

    private val fakePackageIndexSource = object : PackageIndexSource {
        override suspend fun getInstalledApps(): List<InstalledApp> = listOf(
            InstalledApp(cameraComponent, "Camera"),
        )
        override fun observePackageChanges(): Flow<PackageChangeEvent> = MutableSharedFlow()
    }

    @Before
    fun setUp() {
        ShadowToast.reset()
    }

    @After
    fun tearDown() {
        vmStore.clear()
    }

    private fun createSearchViewModel(settingsRepository: SettingsRepository? = null): SearchViewModel =
        ViewModelProvider(
            vmStore,
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T = SearchViewModel(
                    packageIndexSource = fakePackageIndexSource,
                    settingsRepository = settingsRepository,
                ) as T
            },
        )["search_vm_${System.nanoTime()}", SearchViewModel::class.java]

    @Test
    fun homeScreen_helpButtonDisplayedByDefault_meets48dpTouchTarget_andDoesNotOverlapDialer() {
        val viewModel = createSearchViewModel()
        val launcher = FakeAppLauncher()

        composeTestRule.setContent {
            DryToastTheme {
                DryToastHomeScreen(
                    viewModel = viewModel,
                    appLauncher = launcher,
                )
            }
        }

        val helpNode = composeTestRule.onNodeWithTag(HOME_HELP_BUTTON_TEST_TAG)
        val dialerNode = composeTestRule.onNodeWithTag(HOME_DIALER_BUTTON_TEST_TAG)
        helpNode.assertIsDisplayed()
        dialerNode.assertIsDisplayed()

        val density = composeTestRule.density
        val minTouchPx = with(density) { 48.dp.toPx() } - 0.5f
        val helpTouchBounds = helpNode.fetchSemanticsNode().touchBoundsInRoot
        val dialerTouchBounds = dialerNode.fetchSemanticsNode().touchBoundsInRoot

        assertThat(helpTouchBounds.width).isAtLeast(minTouchPx)
        assertThat(helpTouchBounds.height).isAtLeast(minTouchPx)
        assertThat(helpTouchBounds.overlaps(dialerTouchBounds)).isFalse()
    }

    @Test
    fun homeScreen_helpButtonHidesWhileSearching_andWhenShowHelpIconDisabled() {
        val fakeSettingsRepo = FakeSettingsRepository()
        val viewModel = createSearchViewModel(settingsRepository = fakeSettingsRepo)
        val launcher = FakeAppLauncher()

        composeTestRule.setContent {
            DryToastTheme {
                DryToastHomeScreen(
                    viewModel = viewModel,
                    appLauncher = launcher,
                )
            }
        }

        composeTestRule.onNodeWithTag(HOME_HELP_BUTTON_TEST_TAG).assertIsDisplayed()

        // Entering Search hides Help button
        composeTestRule.onNodeWithTag(SEARCH_PLACEHOLDER_TEST_TAG).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(HOME_HELP_BUTTON_TEST_TAG).assertDoesNotExist()

        // Dismissing Search restores Help button
        viewModel.dismissSearch()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(HOME_HELP_BUTTON_TEST_TAG).assertIsDisplayed()

        // Disabling showHelpIcon setting hides Help button while keeping Dialer visible
        runBlocking {
            val currentGeneral = fakeSettingsRepo.getSettings().general
            fakeSettingsRepo.updateGeneralSettings(currentGeneral.copy(showHelpIcon = false))
            viewModel.reconcileForTesting(fakeSettingsRepo.getSettings())
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(HOME_HELP_BUTTON_TEST_TAG).assertDoesNotExist()
        composeTestRule.onNodeWithTag(HOME_DIALER_BUTTON_TEST_TAG).assertIsDisplayed()
    }

    @Test
    fun homeScreen_tappingHelpButton_triggersRotaryDetent_opensQuickReferenceSheet_andInvokesDocsLink() {
        val viewModel = createSearchViewModel()
        val launcher = FakeAppLauncher()
        val haptic = RecordingHapticEngine()
        var openedDocsUrl: String? = null

        composeTestRule.setContent {
            DryToastTheme {
                DryToastHomeScreen(
                    viewModel = viewModel,
                    appLauncher = launcher,
                    hapticEngine = haptic,
                    onOpenDocumentation = { openedDocsUrl = it },
                )
            }
        }

        composeTestRule.onNodeWithTag(HOME_HELP_BUTTON_TEST_TAG).performClick()
        composeTestRule.waitForIdle()

        assertThat(haptic.rotaryDetentCount).isEqualTo(1)
        composeTestRule.onNodeWithTag(HOME_HELP_SHEET_TEST_TAG).assertIsDisplayed()
        composeTestRule.onNodeWithText("Launch & Search", substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithText("Open Settings", substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithText("Built-In Actions", substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithText("Search settings to open Settings", substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithText("wallpaper", substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithText("feedback", substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithText("Status & Badges", substring = true).performScrollTo().assertIsDisplayed()

        composeTestRule.onNodeWithTag(HOME_HELP_DOCS_BUTTON_TEST_TAG)
            .performScrollTo()
            .assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()

        assertThat(openedDocsUrl).isEqualTo("https://drytoast.app/configuration")
    }

    @Test
    fun homeScreen_helpSheetOpenState_survivesSavedInstanceStateRecreation() {
        val viewModel = createSearchViewModel()
        val launcher = FakeAppLauncher()
        val restorationTester = StateRestorationTester(composeTestRule)

        restorationTester.setContent {
            DryToastTheme {
                DryToastHomeScreen(
                    viewModel = viewModel,
                    appLauncher = launcher,
                )
            }
        }

        composeTestRule.onNodeWithTag(HOME_HELP_BUTTON_TEST_TAG).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(HOME_HELP_SHEET_TEST_TAG).assertIsDisplayed()

        restorationTester.emulateSavedInstanceStateRestore()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(HOME_HELP_SHEET_TEST_TAG).assertIsDisplayed()
        composeTestRule.onNodeWithTag(HOME_HELP_CLOSE_BUTTON_TEST_TAG)
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(HOME_HELP_SHEET_TEST_TAG).assertDoesNotExist()
    }

    @Test
    @Config(sdk = [34], qualifiers = "w891dp-h390dp-land-mdpi")
    fun homeScreen_helpSheetInCompactLandscape_scrollsToDocumentationActionCleanly() {
        val viewModel = createSearchViewModel()
        val launcher = FakeAppLauncher()
        var openedDocsUrl: String? = null

        composeTestRule.setContent {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.ForcedSize(DpSize(891.dp, 390.dp)),
            ) {
                DryToastTheme {
                    DryToastHomeScreen(
                        viewModel = viewModel,
                        appLauncher = launcher,
                        onOpenDocumentation = { openedDocsUrl = it },
                    )
                }
            }
        }

        composeTestRule.onNodeWithTag(HOME_HELP_BUTTON_TEST_TAG).performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(HOME_HELP_DOCS_BUTTON_TEST_TAG)
            .performScrollTo()
            .assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()

        assertThat(openedDocsUrl).isEqualTo("https://drytoast.app/configuration")
    }

    @Test
    fun homeScreen_nineBareTapsThenHelpButtonTap_resetsDiagnosticTapStreak() {
        composeTestRule.activityRule.scenario.onActivity { activity ->
            val packageInfo = PackageInfo().apply {
                packageName = activity.packageName
                versionName = "1.5.0"
                setLongVersionCode(150L)
            }
            shadowOf(activity.packageManager).installPackage(packageInfo)
        }
        val viewModel = createSearchViewModel()
        val launcher = FakeAppLauncher()

        composeTestRule.setContent {
            DryToastTheme {
                DryToastHomeScreen(
                    viewModel = viewModel,
                    appLauncher = launcher,
                )
            }
        }

        repeat(9) {
            composeTestRule.onNodeWithTag(HOME_HEADER_STANDARD_TEST_TAG).performClick()
        }
        composeTestRule.onNodeWithTag(HOME_HELP_BUTTON_TEST_TAG).performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(HOME_HELP_CLOSE_BUTTON_TEST_TAG)
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()

        // 1 bare tap after closing Help sheet must NOT complete the earlier 9-tap streak
        composeTestRule.onNodeWithTag(HOME_HEADER_STANDARD_TEST_TAG).performClick()
        composeTestRule.waitForIdle()
        assertThat(ShadowToast.getLatestToast()).isNull()

        // 9 more bare taps (10 fresh consecutive) triggers the diagnostic Toast
        repeat(9) {
            composeTestRule.onNodeWithTag(HOME_HEADER_STANDARD_TEST_TAG).performClick()
        }
        composeTestRule.waitForIdle()
        assertThat(ShadowToast.getTextOfLatestToast())
            .isEqualTo("Dry Toast 1.5.0 (150) · Hardened Mode: Not enabled")
    }

    @Test
    fun homeScreen_helpSheet_survivesBackToBackMultiStageRecreationsBeforeAnimationFramesTick() {
        val viewModel = createSearchViewModel()
        val launcher = FakeAppLauncher()
        val restorationTester = StateRestorationTester(composeTestRule)

        restorationTester.setContent {
            DryToastTheme {
                DryToastHomeScreen(
                    viewModel = viewModel,
                    appLauncher = launcher,
                )
            }
        }

        composeTestRule.onNodeWithTag(HOME_HELP_BUTTON_TEST_TAG).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(HOME_HELP_SHEET_TEST_TAG).assertIsDisplayed()

        composeTestRule.mainClock.autoAdvance = false
        try {
            restorationTester.emulateSavedInstanceStateRestore()
            restorationTester.emulateSavedInstanceStateRestore()

            composeTestRule.onNodeWithTag(HOME_HELP_SHEET_TEST_TAG).assertIsDisplayed()
            composeTestRule.onNodeWithText("Launch & Search", substring = true).assertIsDisplayed()
        } finally {
            composeTestRule.mainClock.autoAdvance = true
        }
    }

    @Test
    fun homeScreen_helpSheetSettingsAction_wrapsCleanlyAtLargeFontScale_dismissesSheet_andOpensSettings() {
        val viewModel = createSearchViewModel()
        val launcher = FakeAppLauncher()
        val haptic = RecordingHapticEngine()
        var openedSettingsCount = 0

        composeTestRule.setContent {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.ForcedSize(DpSize(320.dp, 640.dp)),
            ) {
                DeviceConfigurationOverride(
                    DeviceConfigurationOverride.FontScale(1.8f),
                ) {
                    DryToastTheme {
                        DryToastHomeScreen(
                            viewModel = viewModel,
                            appLauncher = launcher,
                            hapticEngine = haptic,
                            onOpenSettings = { openedSettingsCount++ },
                        )
                    }
                }
            }
        }

        composeTestRule.onNodeWithTag(HOME_HELP_BUTTON_TEST_TAG).performClick()
        composeTestRule.waitForIdle()
        assertThat(haptic.rotaryDetentCount).isEqualTo(1)

        val closeNode = composeTestRule.onNodeWithTag(HOME_HELP_CLOSE_BUTTON_TEST_TAG).performScrollTo()
        val docsNode = composeTestRule.onNodeWithTag(HOME_HELP_DOCS_BUTTON_TEST_TAG).performScrollTo()
        val settingsNode = composeTestRule.onNodeWithTag(HOME_HELP_SETTINGS_BUTTON_TEST_TAG).performScrollTo()

        closeNode.assertIsDisplayed()
        docsNode.assertIsDisplayed()
        settingsNode.assertIsDisplayed()

        val minTouchPx = with(composeTestRule.density) { 48.dp.toPx() } - 0.5f
        val settingsTouchBounds = settingsNode.fetchSemanticsNode().touchBoundsInRoot
        val docsBounds = docsNode.fetchSemanticsNode().boundsInRoot
        val settingsBounds = settingsNode.fetchSemanticsNode().boundsInRoot
        assertThat(settingsTouchBounds.width).isAtLeast(minTouchPx)
        assertThat(settingsTouchBounds.height).isAtLeast(minTouchPx)
        assertThat(settingsBounds.overlaps(docsBounds)).isFalse()

        settingsNode.performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()

        assertThat(openedSettingsCount).isEqualTo(1)
        assertThat(haptic.rotaryDetentCount).isEqualTo(2)
        composeTestRule.onNodeWithTag(HOME_HELP_SHEET_TEST_TAG).assertDoesNotExist()
    }

    private class RecordingHapticEngine : HapticEngine {
        var rotaryDetentCount = 0
            private set

        override fun rotaryDetent() {
            rotaryDetentCount++
        }

        override fun targetSnap() = Unit
        override fun resistanceDetent() = Unit
        override fun relaySnap() = Unit
    }

    private class FakeAppLauncher : AppLauncher {
        override fun launchApp(component: ComponentKey): Boolean = true
        override fun openAppInfo(component: ComponentKey): Boolean = true
        override fun launchDialer(): Boolean = true
    }
}
