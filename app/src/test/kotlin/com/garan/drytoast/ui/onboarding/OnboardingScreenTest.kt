package com.garan.drytoast.ui.onboarding

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import com.garan.drytoast.DryToastAppContainer
import com.garan.drytoast.MainActivity
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.FrictionChoice
import com.garan.drytoast.core.model.HomeSetupPromptResolver
import com.garan.drytoast.core.model.InstalledApp
import com.garan.drytoast.core.port.HapticEngine
import com.garan.drytoast.ui.home.HOME_CANVAS_TEST_TAG
import com.garan.drytoast.ui.home.HOME_SETUP_PROMPT_ACTION_TEST_TAG
import com.garan.drytoast.ui.home.HOME_SETUP_PROMPT_DISMISS_TEST_TAG
import com.garan.drytoast.ui.home.HOME_SETUP_PROMPT_ROOT_TEST_TAG
import com.garan.drytoast.ui.settings.ProfilesTestTags
import com.garan.drytoast.ui.settings.SettingsTestTags
import com.garan.drytoast.ui.theme.DryToastTheme
import com.google.common.truth.Truth.assertThat
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OnboardingScreenTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun onboardingScreen_stepsThroughAllFivePagesWithRotaryHaptics() {
        val haptic = RecordingHapticEngine()

        composeRule.setContent {
            DryToastTheme {
                OnboardingScreen(
                    isDefaultLauncher = false,
                    onRequestDefaultLauncher = {},
                    onCompleteOnboarding = {},
                    hapticEngine = haptic,
                )
            }
        }

        // Page 01 / 05: DRY TOAST
        composeRule.onNodeWithTag(OnboardingTestTags.STEP_INDICATOR)
            .assertTextContains("01 / 05")
        composeRule.onNodeWithText("DRY TOAST").assertIsDisplayed()
        composeRule.onNodeWithText("Quiet by default.").assertIsDisplayed()

        // Page 02 / 05: INTENTIONAL FRICTION
        composeRule.onNodeWithTag(OnboardingTestTags.NEXT_BUTTON).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(OnboardingTestTags.STEP_INDICATOR)
            .assertTextContains("02 / 05")
        composeRule.onNodeWithText("INTENTIONAL FRICTION").assertIsDisplayed()
        assertThat(haptic.rotaryDetentCount).isAtLeast(1)

        // Page 03 / 05: PROFILES & SAFEGUARDS (condensed)
        composeRule.onNodeWithTag(OnboardingTestTags.NEXT_BUTTON).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(OnboardingTestTags.STEP_INDICATOR)
            .assertTextContains("03 / 05")
        composeRule.onNodeWithText("PROFILES & SAFEGUARDS").assertIsDisplayed()

        // Page 04 / 05: PIN DAILY TOOLS
        composeRule.onNodeWithTag(OnboardingTestTags.NEXT_BUTTON).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(OnboardingTestTags.STEP_INDICATOR)
            .assertTextContains("04 / 05")
        composeRule.onNodeWithText("PIN DAILY TOOLS").assertIsDisplayed()
        composeRule.onNodeWithTag(OnboardingTestTags.SKIP_BUTTON).assertIsDisplayed()

        // Page 05 / 05: SET DEFAULT LAUNCHER
        composeRule.onNodeWithTag(OnboardingTestTags.NEXT_BUTTON).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(OnboardingTestTags.STEP_INDICATOR)
            .assertTextContains("05 / 05")
        composeRule.onNodeWithText("SET DEFAULT LAUNCHER").assertIsDisplayed()
        composeRule.onNodeWithTag(OnboardingTestTags.SET_DEFAULT_LAUNCHER_BUTTON).assertIsDisplayed()
    }

    @Test
    fun onboardingScreen_pageTwo_interactiveToggleAndCheckpointChipsFireHapticsAndUpdatePreview() {
        val haptic = RecordingHapticEngine()

        composeRule.setContent {
            DryToastTheme {
                OnboardingScreen(
                    isDefaultLauncher = false,
                    onRequestDefaultLauncher = {},
                    onCompleteOnboarding = {},
                    hapticEngine = haptic,
                )
            }
        }

        // Advance to Page 02 / 05
        composeRule.onNodeWithTag(OnboardingTestTags.NEXT_BUTTON).performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(OnboardingTestTags.INTERACTIVE_TOGGLE_STATUS)
            .assertTextContains("GUARD: Pauses launch behind a deliberate cognitive checkpoint", substring = true)

        // Tap ALLOW segment on interactive toggle -> rotary detent
        val rotaryBeforeAllow = haptic.rotaryDetentCount
        composeRule.onNodeWithText("ALLOW").performClick()
        composeRule.waitForIdle()
        assertThat(haptic.rotaryDetentCount).isGreaterThan(rotaryBeforeAllow)
        composeRule.onNodeWithTag(OnboardingTestTags.INTERACTIVE_TOGGLE_STATUS)
            .assertTextContains("ALLOW: Launches immediately from search and quick actions", substring = true)

        // Tap BLOCK segment on interactive toggle -> resistance detent
        val resistanceBeforeBlock = haptic.resistanceDetentCount
        composeRule.onNodeWithText("BLOCK").performClick()
        composeRule.waitForIdle()
        assertThat(haptic.resistanceDetentCount).isGreaterThan(resistanceBeforeBlock)
        composeRule.onNodeWithTag(OnboardingTestTags.INTERACTIVE_TOGGLE_STATUS)
            .assertTextContains("BLOCK: Hidden from search results and disabled in quick actions.", substring = true)

        // Tap Drag-to-Match checkpoint chip -> updates preview description and hosts embedded DragSortSurface
        composeRule.onNodeWithTag(OnboardingTestTags.FRICTION_CHIP_PREFIX + FrictionChoice.DRAG_SORT.name)
            .performScrollTo()
            .performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(OnboardingTestTags.FRICTION_PREVIEW_DESCRIPTION)
            .performScrollTo()
            .assertTextContains("Drag geometric glyph pairs", substring = true)
        composeRule.onNodeWithTag("drag_sort_surface")
            .performScrollTo()
            .assertIsDisplayed()

        // Tap Caret Tracing checkpoint chip -> updates preview description and hosts embedded CaretTracingSurface
        composeRule.onNodeWithTag(OnboardingTestTags.FRICTION_CHIP_PREFIX + FrictionChoice.CARET_TRACING.name)
            .performScrollTo()
            .performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(OnboardingTestTags.FRICTION_PREVIEW_DESCRIPTION)
            .performScrollTo()
            .assertTextContains("Hold the toaster lever down until all eight slices pop", substring = true)
        composeRule.onNodeWithTag("caret_tracing_surface")
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun onboardingScreen_pageFive_requiresDefaultLauncherRoleBeforeEnablingCompletion() {
        var isDefault by mutableStateOf(false)
        var showWarning by mutableStateOf(false)
        var requestedDefaultCount = 0
        var completedCount = 0

        composeRule.setContent {
            DryToastTheme {
                OnboardingScreen(
                    isDefaultLauncher = isDefault,
                    onRequestDefaultLauncher = {
                        requestedDefaultCount++
                        showWarning = true
                    },
                    onCompleteOnboarding = { completedCount++ },
                    showRoleRequiredWarning = showWarning,
                )
            }
        }

        // Advance to Page 05 / 05
        repeat(4) {
            composeRule.onNodeWithTag(OnboardingTestTags.NEXT_BUTTON).performClick()
            composeRule.waitForIdle()
        }

        // Not default launcher yet -> shows Set Dry Toast as Default Launcher CTA
        composeRule.onNodeWithTag(OnboardingTestTags.SET_DEFAULT_LAUNCHER_BUTTON)
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()

        assertThat(requestedDefaultCount).isEqualTo(1)
        assertThat(completedCount).isEqualTo(0)
        composeRule.onNodeWithTag(OnboardingTestTags.ROLE_REQUIRED_WARNING).assertIsDisplayed()

        // Grant default launcher role -> CTA transitions to "Enter Dry Toast"
        isDefault = true
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(OnboardingTestTags.FINISH_BUTTON)
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()

        assertThat(completedCount).isEqualTo(1)
    }

    @Test
    fun mainActivity_whenDefaultLauncherRoleNotGranted_rerunsOnboardingOnReopenUntilRoleGranted() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val container = DryToastAppContainer.from(context)
        container.defaultLauncherOverrideForTesting = false
        runBlocking {
            container.settingsRepository.setHasCompletedOnboarding(false)
            container.settingsRepository.setHasSeenFirstRunHint(false)
        }

        try {
            Robolectric.buildActivity(MainActivity::class.java).use { controller ->
                controller.setup()
                val activity = controller.get()

                // 1. Starts in Onboarding because Dry Toast is not the default launcher
                assertThat(activity.searchViewModel.uiState.value.generalSettings.hasCompletedOnboarding).isFalse()

                // 2. Simulate user dismissing system ROLE_HOME dialog without selecting Dry Toast
                activity.handleDefaultLauncherRoleResult()
                assertThat(activity.searchViewModel.uiState.value.generalSettings.hasCompletedOnboarding).isFalse()

                // 3. Simulate reopening the app while still not default launcher -> still in Onboarding
                controller.newIntent(Intent(context, MainActivity::class.java))
                assertThat(activity.searchViewModel.uiState.value.generalSettings.hasCompletedOnboarding).isFalse()

                // 4. Simulate user granting ROLE_HOME in system dialog -> completes onboarding!
                container.defaultLauncherOverrideForTesting = true
                activity.handleDefaultLauncherRoleResult()

                composeRule.waitUntil(timeoutMillis = 5_000L) {
                    runBlocking {
                        container.settingsRepository.getSettings().general.hasCompletedOnboarding
                    }
                }
                val completed = runBlocking {
                    container.settingsRepository.getSettings().general.hasCompletedOnboarding
                }
                assertThat(completed).isTrue()
            }
        } finally {
            container.pendingOnboardingRoleRequest = false
            container.defaultLauncherOverrideForTesting = true
            runBlocking {
                container.settingsRepository.setHasCompletedOnboarding(true)
            }
        }
    }

    @Test
    fun mainActivity_whenPermissionControllerStartsNewHomeTaskUponRoleGrant_entersHomeDirectly() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val container = DryToastAppContainer.from(context)
        container.pendingOnboardingRoleRequest = false
        container.defaultLauncherOverrideForTesting = false
        runBlocking {
            container.settingsRepository.setHasCompletedOnboarding(false)
            container.settingsRepository.setHasSeenFirstRunHint(false)
        }

        try {
            val launcherIntent = Intent(context, MainActivity::class.java).apply {
                action = Intent.ACTION_MAIN
                addCategory(Intent.CATEGORY_LAUNCHER)
            }
            Robolectric.buildActivity(MainActivity::class.java, launcherIntent).use { bootstrapController ->
                bootstrapController.setup()
                val bootstrapActivity = bootstrapController.get()

                // 1. User taps "Set default launcher" on Page 06 / 06 in the CATEGORY_LAUNCHER task
                bootstrapActivity.requestDefaultLauncherRole()
                assertThat(container.pendingOnboardingRoleRequest).isTrue()

                // 2. Android PermissionController grants ROLE_HOME and starts a new CATEGORY_HOME task
                // BEFORE delivering onActivityResult to the bootstrap CATEGORY_LAUNCHER task
                container.defaultLauncherOverrideForTesting = true
                val homeIntent = Intent(context, MainActivity::class.java).apply {
                    action = Intent.ACTION_MAIN
                    addCategory(Intent.CATEGORY_HOME)
                }
                Robolectric.buildActivity(MainActivity::class.java, homeIntent).use { homeController ->
                    homeController.setup()
                    val homeActivity = homeController.get()

                    // The new CATEGORY_HOME activity immediately recognizes onboarding is complete
                    assertThat(
                        homeActivity.searchViewModel.uiState.value.generalSettings.hasCompletedOnboarding,
                    ).isTrue()
                    assertThat(container.pendingOnboardingRoleRequest).isFalse()

                    // And the bootstrap CATEGORY_LAUNCHER task finishes and removes itself when stopped
                    bootstrapController.pause().stop()
                    assertThat(bootstrapActivity.isFinishing).isTrue()
                }
            }
        } finally {
            container.pendingOnboardingRoleRequest = false
            container.defaultLauncherOverrideForTesting = true
            runBlocking {
                container.settingsRepository.setHasCompletedOnboarding(true)
            }
        }
    }

    @Test
    fun homeScreen_doesNotRenderOverlappingCenterHintOverlayOnFirstRun() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val container = DryToastAppContainer.from(context)
        container.defaultLauncherOverrideForTesting = true
        runBlocking {
            container.settingsRepository.setHasCompletedOnboarding(true)
            container.settingsRepository.setHasSeenFirstRunHint(false)
        }

        val vmStore = ViewModelStore()
        try {
            val vm = androidx.lifecycle.ViewModelProvider(
                vmStore,
                object : androidx.lifecycle.ViewModelProvider.Factory {
                    @Suppress("UNCHECKED_CAST")
                    override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T =
                        com.garan.drytoast.ui.search.SearchViewModel(
                            packageIndexSource = container.packageIndexSource,
                            settingsRepository = container.settingsRepository,
                        ) as T
                },
            )[com.garan.drytoast.ui.search.SearchViewModel::class.java]

            composeRule.setContent {
                DryToastTheme {
                    com.garan.drytoast.ui.home.DryToastHomeScreen(
                        viewModel = vm,
                        appLauncher = object : com.garan.drytoast.ui.launcher.AppLauncher {
                            override fun launchApp(component: ComponentKey): Boolean = true
                            override fun openAppInfo(component: ComponentKey): Boolean = true
                        },
                    )
                }
            }

            composeRule.onNodeWithTag(HOME_CANVAS_TEST_TAG).assertIsDisplayed()
            composeRule.onNodeWithText("Press and hold to configure").assertDoesNotExist()
        } finally {
            vmStore.clear()
        }
    }

    @Test
    fun onboardingQuickActionsPage_excludesDialerAssignsTapOrderFiltersAndSupportsSkip() {
        val dialerApp = InstalledApp(ComponentKey("com.oem.customdialer", "Dial"), "Phone")
        val messagesApp = InstalledApp(ComponentKey("com.google.android.apps.messaging", "Main"), "Messages")
        val cameraApp = InstalledApp(ComponentKey("com.android.camera2", "Camera"), "Camera")
        val mapsApp = InstalledApp(ComponentKey("com.google.android.apps.maps", "Maps"), "Maps")
        val firefoxApp = InstalledApp(ComponentKey("org.mozilla.firefox", "App"), "Firefox")

        var loadAppsRequested = 0
        var selected by mutableStateOf<kotlinx.collections.immutable.ImmutableList<InstalledApp>>(
            persistentListOf(),
        )
        val haptic = RecordingHapticEngine()

        composeRule.setContent {
            DryToastTheme {
                OnboardingScreen(
                    isDefaultLauncher = true,
                    onRequestDefaultLauncher = {},
                    onCompleteOnboarding = {},
                    hapticEngine = haptic,
                    initialPage = ONBOARDING_QUICK_ACTIONS_PAGE_INDEX,
                    availableApps = persistentListOf(dialerApp, messagesApp, cameraApp, mapsApp, firefoxApp),
                    selectedQuickActions = selected,
                    dialerPackageName = "com.oem.customdialer",
                    onRequestLoadApps = { loadAppsRequested++ },
                    onQuickActionsChanged = { selected = it.toImmutableList() },
                )
            }
        }
        composeRule.waitForIdle()

        assertThat(loadAppsRequested).isEqualTo(1)
        // Dialer is strictly excluded from suggestions & list
        composeRule.onNodeWithTag(OnboardingTestTags.quickActionCandidate(dialerApp.quickActionKey))
            .assertDoesNotExist()
        composeRule.onNodeWithTag(OnboardingTestTags.QUICK_ACTIONS_COUNTER).assertTextContains("0 / 7")

        // Tap Camera first -> slot 01; tap Messages second -> slot 02 (tap order preserved)
        val cameraNode = composeRule.onNodeWithTag(OnboardingTestTags.quickActionCandidate(cameraApp.quickActionKey))
        val messagesNode = composeRule.onNodeWithTag(
            OnboardingTestTags.quickActionCandidate(messagesApp.quickActionKey),
        )
        cameraNode.performScrollTo()
        cameraNode.assertIsOff()
        cameraNode.performClick()
        composeRule.waitForIdle()
        messagesNode.performScrollTo().performClick()
        composeRule.waitForIdle()

        assertThat(selected).containsExactly(cameraApp, messagesApp).inOrder()
        cameraNode.assertIsOn()
        messagesNode.assertIsOn()
        composeRule.onNodeWithTag(OnboardingTestTags.QUICK_ACTIONS_COUNTER).assertTextContains("2 / 7")
        assertThat(haptic.targetSnapCount).isEqualTo(2)

        // Filter narrows to Firefox
        composeRule.onNodeWithTag(OnboardingTestTags.QUICK_ACTIONS_FILTER_INPUT)
            .performTextInput("Fire")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(OnboardingTestTags.quickActionCandidate(firefoxApp.quickActionKey))
            .assertIsDisplayed()
        composeRule.onNodeWithTag(OnboardingTestTags.quickActionCandidate(mapsApp.quickActionKey))
            .assertDoesNotExist()

        // Tapping Skip clears selection and advances to Page 05 / 05
        composeRule.onNodeWithTag(OnboardingTestTags.SKIP_BUTTON).performClick()
        composeRule.waitForIdle()
        assertThat(selected).isEmpty()
        composeRule.onNodeWithTag(OnboardingTestTags.STEP_INDICATOR).assertTextContains("05 / 05")
    }

    @Test
    fun homeNextStepCallout_breadcrumbedBackViaSettings_dismissal_and72HourAutoExpiry() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val container = DryToastAppContainer.from(context)
        val startEpoch = 1_750_000_000_000L
        container.nowEpochMillisOverrideForTesting = startEpoch
        container.defaultLauncherOverrideForTesting = true
        val cameraApp = InstalledApp(ComponentKey("com.android.camera2", "Camera"), "Camera")
        runBlocking {
            container.settingsRepository.setHasCompletedOnboarding(false)
            container.settingsRepository.setHasCompletedOnboarding(
                completed = true,
                completedAtEpochMillis = startEpoch,
            )
            container.settingsRepository.setHasDismissedHomeSetupPrompt(false)
            container.settingsRepository.setQuickActions(listOf(cameraApp))
            container.settingsRepository.updateCustomProfiles(emptyList())
        }

        try {
            Robolectric.buildActivity(MainActivity::class.java).use { controller ->
                controller.setup()
                val activity = controller.get()
                composeRule.waitUntil(timeoutMillis = 5_000L) {
                    activity.searchViewModel.uiState.value.homeSetupPrompt != null
                }
                composeRule.waitForIdle()

                // 1. Displays Profiles NEXT STEP callout because Quick Actions are pinned and no profiles exist
                composeRule.onNodeWithTag(HOME_SETUP_PROMPT_ROOT_TEST_TAG).assertIsDisplayed()
                composeRule.onNodeWithText("Set up a schedule, location, or NFC profile").assertIsDisplayed()

                // 2. Tap callout -> deep-links to Profiles with Settings underneath on back stack
                composeRule.onNodeWithTag(HOME_SETUP_PROMPT_ACTION_TEST_TAG).performClick()
                composeRule.waitForIdle()
                composeRule.onNodeWithTag(ProfilesTestTags.TAB_PROFILES).assertIsDisplayed()

                // 3. First Back -> lands on Settings (breadcrumbed via Settings!)
                activity.onBackPressedDispatcher.onBackPressed()
                composeRule.waitForIdle()
                composeRule.onNodeWithTag(SettingsTestTags.SETTINGS_LIST).assertIsDisplayed()

                // 4. Second Back -> returns to Home
                activity.onBackPressedDispatcher.onBackPressed()
                composeRule.waitForIdle()
                composeRule.onNodeWithTag(HOME_CANVAS_TEST_TAG).assertIsDisplayed()

                // 5. Advance clock past 72h -> auto-retires on refresh
                container.nowEpochMillisOverrideForTesting =
                    startEpoch + HomeSetupPromptResolver.HOME_SETUP_PROMPT_WINDOW_MILLIS + 1_000L
                activity.searchViewModel.refreshScheduleEvaluation()
                composeRule.waitUntil(timeoutMillis = 5_000L) {
                    activity.searchViewModel.uiState.value.homeSetupPrompt == null
                }
                composeRule.waitForIdle()
                composeRule.onNodeWithTag(HOME_SETUP_PROMPT_ROOT_TEST_TAG).assertDoesNotExist()

                // 6. Reset window back within 72h, then tap × dismiss -> permanently silences forever
                container.nowEpochMillisOverrideForTesting = startEpoch + 1_000L
                activity.searchViewModel.refreshScheduleEvaluation()
                composeRule.waitUntil(timeoutMillis = 5_000L) {
                    activity.searchViewModel.uiState.value.homeSetupPrompt != null
                }
                composeRule.waitForIdle()
                composeRule.onNodeWithTag(HOME_SETUP_PROMPT_DISMISS_TEST_TAG).performClick()
                composeRule.waitForIdle()
                composeRule.onNodeWithTag(HOME_SETUP_PROMPT_ROOT_TEST_TAG).assertDoesNotExist()
                composeRule.waitUntil(timeoutMillis = 5_000L) {
                    runBlocking {
                        container.settingsRepository.getSettings().general.hasDismissedHomeSetupPrompt
                    }
                }
            }
        } finally {
            container.nowEpochMillisOverrideForTesting = null
            container.defaultLauncherOverrideForTesting = true
            runBlocking {
                container.settingsRepository.setHasCompletedOnboarding(true)
                container.settingsRepository.setQuickActions(emptyList())
            }
        }
    }

    @Test
    fun debugOnboardingDeepLink_reentersOnboardingAtRequestedPageAndResetsPromptWindow() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val container = DryToastAppContainer.from(context)
        val nowMillis = 1_760_000_000_000L
        container.nowEpochMillisOverrideForTesting = nowMillis
        container.defaultLauncherOverrideForTesting = true
        runBlocking {
            container.settingsRepository.setHasCompletedOnboarding(true)
            container.settingsRepository.setHasDismissedHomeSetupPrompt(true)
        }

        try {
            val debugIntent = Intent(
                Intent.ACTION_VIEW,
                Uri.parse("drytoast://debug/onboarding?page=3&resetPrompt=true"),
                context,
                MainActivity::class.java,
            )
            Robolectric.buildActivity(MainActivity::class.java, debugIntent).use { controller ->
                controller.setup()
                val activity = controller.get()
                composeRule.waitUntil(timeoutMillis = 5_000L) {
                    !activity.searchViewModel.uiState.value.generalSettings.hasCompletedOnboarding
                }
                composeRule.waitForIdle()

                // Landed directly on Page 04 / 05 (PIN DAILY TOOLS) without reinstalling
                composeRule.onNodeWithTag(OnboardingTestTags.STEP_INDICATOR).assertTextContains("04 / 05")
                composeRule.onNodeWithText("PIN DAILY TOOLS").assertIsDisplayed()

                // Prompt dismissal was cleared and timestamp refreshed
                composeRule.waitUntil(timeoutMillis = 5_000L) {
                    runBlocking {
                        val gen = container.settingsRepository.getSettings().general
                        !gen.hasDismissedHomeSetupPrompt && gen.onboardingCompletedAtEpochMillis == nowMillis
                    }
                }
            }
        } finally {
            container.nowEpochMillisOverrideForTesting = null
            container.defaultLauncherOverrideForTesting = true
            runBlocking {
                container.settingsRepository.setHasCompletedOnboarding(true)
            }
        }
    }

    @Test
    fun dragSortSurface_resetsDragActiveToFalseWhenDisposed() {
        var showDragSort by mutableStateOf(true)
        var isDragActive = true

        composeRule.setContent {
            DryToastTheme {
                if (showDragSort) {
                    com.garan.drytoast.ui.friction.DragSortSurface(
                        onConfirmOpen = {},
                        onDismiss = {},
                        pairCount = 3,
                        embedded = true,
                        onDragActiveChanged = { isDragActive = it },
                    )
                }
            }
        }

        composeRule.waitForIdle()
        showDragSort = false
        composeRule.waitForIdle()

        assertThat(isDragActive).isFalse()
    }

    @Test
    @Config(sdk = [34], qualifiers = "w1280dp-h800dp-mdpi")
    fun onboardingScreen_tabletExpanded_centersHeaderPageAndFooterWithin600dp() {
        composeRule.setContent {
            DryToastTheme {
                OnboardingScreen(
                    isDefaultLauncher = false,
                    onRequestDefaultLauncher = {},
                    onCompleteOnboarding = {},
                )
            }
        }
        composeRule.waitForIdle()

        val rootBounds = composeRule.onNodeWithTag(OnboardingTestTags.ROOT).fetchSemanticsNode().boundsInRoot
        val headerBounds = composeRule.onNodeWithTag(OnboardingTestTags.HEADER_CONTAINER)
            .fetchSemanticsNode()
            .boundsInRoot
        val pageBounds = composeRule.onNodeWithTag(OnboardingTestTags.PAGE_CONTENT)
            .fetchSemanticsNode()
            .boundsInRoot
        val footerBounds = composeRule.onNodeWithTag(OnboardingTestTags.FOOTER_CONTAINER)
            .fetchSemanticsNode()
            .boundsInRoot

        assertThat(rootBounds.width).isEqualTo(1280f)
        assertThat(headerBounds.width).isAtMost(600.5f)
        assertThat(pageBounds.width).isAtMost(600.5f)
        assertThat(footerBounds.width).isAtMost(600.5f)
        assertThat(kotlin.math.abs(headerBounds.center.x - rootBounds.center.x)).isAtMost(2f)
        assertThat(kotlin.math.abs(pageBounds.center.x - rootBounds.center.x)).isAtMost(2f)
        assertThat(kotlin.math.abs(footerBounds.center.x - rootBounds.center.x)).isAtMost(2f)
    }

    private class RecordingHapticEngine : HapticEngine {
        var rotaryDetentCount = 0
            private set
        var targetSnapCount = 0
            private set
        var resistanceDetentCount = 0
            private set
        var relaySnapCount = 0
            private set

        override fun rotaryDetent() {
            rotaryDetentCount++
        }

        override fun targetSnap() {
            targetSnapCount++
        }

        override fun resistanceDetent() {
            resistanceDetentCount++
        }

        override fun relaySnap() {
            relaySnapCount++
        }
    }
}
