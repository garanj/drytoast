package com.garan.drytoast

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.garan.drytoast.core.model.AppAssignment
import com.garan.drytoast.core.model.BaseProfileSettings
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.FrictionChoice
import com.garan.drytoast.core.model.GeneralSettings
import com.garan.drytoast.core.model.InstalledApp
import com.garan.drytoast.ui.home.HOME_CANVAS_TEST_TAG
import com.garan.drytoast.ui.home.HOME_DEFAULT_LAUNCHER_PROMPT_ACTION_TEST_TAG
import com.garan.drytoast.ui.home.HOME_DEFAULT_LAUNCHER_PROMPT_ROOT_TEST_TAG
import com.garan.drytoast.ui.onboarding.OnboardingTestTags
import com.garan.drytoast.ui.search.SEARCH_PLACEHOLDER_TEST_TAG
import com.garan.drytoast.ui.settings.HardenedModeDeepLink
import com.garan.drytoast.ui.settings.HardenedModeTestTags
import com.garan.drytoast.ui.settings.ProfilesTestTags
import com.garan.drytoast.ui.settings.SettingsTestTags
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class MainActivityBackAndIntentLifecycleTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private lateinit var appContext: Context
    private lateinit var container: DryToastAppContainer

    private val guardedComponent = ComponentKey("com.example.social", "com.example.social.MainActivity", 0L)

    @Before
    fun setUp() {
        appContext = ApplicationProvider.getApplicationContext()
        container = DryToastAppContainer.from(appContext)
        container.pendingOnboardingRoleRequest = false
        container.defaultLauncherOverrideForTesting = true
        container.deviceOwnerOverrideForTesting = null
        runBlocking {
            container.settingsRepository.setSettingsLocked(false)
            container.settingsRepository.setHasCompletedOnboarding(true)
            container.settingsRepository.setHasSeenFirstRunHint(true)
            container.settingsRepository.updateGeneralSettings(
                GeneralSettings(
                    hasCompletedOnboarding = true,
                    hasSeenFirstRunHint = true,
                ),
            )
            container.settingsRepository.updateBaseProfile(
                BaseProfileSettings(
                    defaultFriction = FrictionChoice.TYPED_INTENTION,
                    quickActions = listOf(InstalledApp(guardedComponent, "Social Feed")),
                    appAssignments = mapOf(
                        guardedComponent to AppAssignment.Guarded(FrictionChoice.TYPED_INTENTION),
                    ),
                ),
            )
        }
    }

    @After
    fun tearDown() {
        container.pendingOnboardingRoleRequest = false
        container.defaultLauncherOverrideForTesting = null
        container.deviceOwnerOverrideForTesting = null
        runBlocking {
            container.settingsRepository.setSettingsLocked(false)
            container.settingsRepository.setHasCompletedOnboarding(true)
        }
    }

    private fun homeIntent(): Intent = Intent(appContext, MainActivity::class.java).apply {
        action = Intent.ACTION_MAIN
        addCategory(Intent.CATEGORY_HOME)
    }

    private fun launcherIntent(): Intent = Intent(appContext, MainActivity::class.java).apply {
        action = Intent.ACTION_MAIN
        addCategory(Intent.CATEGORY_LAUNCHER)
    }

    @Test
    fun backDispatcher_dispatchesAcrossHomeSearchFrictionAndNestedSettingsRoutes_withoutFinishingHome() {
        // Architectural invariant: MainActivity must NEVER override deprecated Activity.onBackPressed(),
        // ensuring ComponentActivity's API 29–32 bridge into OnBackPressedDispatcher remains intact.
        assertThat(MainActivity::class.java.declaredMethods.map { it.name })
            .doesNotContain("onBackPressed")

        Robolectric.buildActivity(MainActivity::class.java, homeIntent()).use { controller ->
            // Pre-Frame-0 guard: before Compose mounts any BackHandler, root OnBackPressedCallback
            // registered in onCreate() consumes Back so MainActivity never finishes.
            controller.create()
            val activity = controller.get()
            assertThat(activity.onBackPressedDispatcher.hasEnabledCallbacks()).isTrue()
            activity.onBackPressedDispatcher.onBackPressed()
            assertThat(activity.isFinishing).isFalse()

            controller.start().postCreate(null).resume().visible()

            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithTag(HOME_CANVAS_TEST_TAG).fetchSemanticsNodes().isNotEmpty()
            }

            // 1. Ambient Home: Back is consumed without finishing
            activity.onBackPressedDispatcher.onBackPressed()
            composeRule.waitForIdle()
            assertThat(activity.isFinishing).isFalse()

            // 2. Active Search: Back clears query and exits search mode
            composeRule.onNodeWithTag(SEARCH_PLACEHOLDER_TEST_TAG).performClick()
            composeRule.waitForIdle()
            composeRule.onNode(hasSetTextAction()).performTextInput(":set")
            composeRule.waitForIdle()
            assertThat(activity.searchViewModel.uiState.value.isSearching).isTrue()

            activity.onBackPressedDispatcher.onBackPressed()
            composeRule.waitForIdle()
            assertThat(activity.searchViewModel.uiState.value.isSearching).isFalse()
            assertThat(activity.searchViewModel.uiState.value.query).isEmpty()
            assertThat(activity.isFinishing).isFalse()

            // 3. Active Friction checkpoint: Back dismisses friction back to Home
            composeRule.onNodeWithText("Social Feed", substring = true).performClick()
            composeRule.waitForIdle()
            assertThat(activity.searchViewModel.uiState.value.activeFriction).isNotNull()

            activity.onBackPressedDispatcher.onBackPressed()
            composeRule.waitForIdle()
            assertThat(activity.searchViewModel.uiState.value.activeFriction).isNull()
            assertThat(activity.isFinishing).isFalse()

            // 4. Nested Navigation 3 routes (Home -> Settings -> Profiles -> Settings -> Home)
            composeRule.onNodeWithTag(SEARCH_PLACEHOLDER_TEST_TAG).performClick()
            composeRule.onNode(hasSetTextAction()).performTextInput("settings")
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithText("Dry Toast Settings").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("Dry Toast Settings").performClick()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithTag(SettingsTestTags.SETTINGS_LIST).fetchSemanticsNodes().isNotEmpty()
            }

            composeRule.onNodeWithTag(SettingsTestTags.NAV_PROFILES).performClick()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithTag(ProfilesTestTags.TAB_PROFILES).fetchSemanticsNodes().isNotEmpty()
            }

            // First Back pops Profiles -> Settings
            activity.onBackPressedDispatcher.onBackPressed()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithTag(SettingsTestTags.SETTINGS_LIST).fetchSemanticsNodes().isNotEmpty()
            }
            assertThat(activity.isFinishing).isFalse()

            // Second Back pops Settings -> Home
            activity.onBackPressedDispatcher.onBackPressed()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithTag(HOME_CANVAS_TEST_TAG).fetchSemanticsNodes().isNotEmpty()
            }
            assertThat(activity.isFinishing).isFalse()
        }
    }

    @Test
    fun backDispatcher_onOnboardingWizard_stepsBackBetweenPages() {
        container.defaultLauncherOverrideForTesting = false
        runBlocking {
            container.settingsRepository.setHasCompletedOnboarding(false)
        }

        Robolectric.buildActivity(MainActivity::class.java, launcherIntent()).use { controller ->
            controller.setup()
            val activity = controller.get()

            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithTag(OnboardingTestTags.NEXT_BUTTON).fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("01 / 04").assertIsDisplayed()

            composeRule.onNodeWithTag(OnboardingTestTags.NEXT_BUTTON).performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("02 / 04").assertIsDisplayed()

            activity.onBackPressedDispatcher.onBackPressed()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("01 / 04").assertIsDisplayed()
            assertThat(activity.isFinishing).isFalse()

            // Pressing Back again on Page 01 / 04 while NOT default launcher in a CATEGORY_LAUNCHER
            // preview task must NOT trap the user — it must exit cleanly!
            activity.onBackPressedDispatcher.onBackPressed()
            composeRule.waitForIdle()
            assertThat(activity.isFinishing).isTrue()
        }
    }

    @Test
    fun previewHomeFirst_showsDefaultLauncherCallout_survivesCanceledRolePrompt_andAllowsBackExit() {
        container.defaultLauncherOverrideForTesting = false
        runBlocking {
            container.settingsRepository.setHasCompletedOnboarding(false)
        }

        Robolectric.buildActivity(MainActivity::class.java, launcherIntent()).use { controller ->
            controller.setup()
            val activity = controller.get()

            composeRule.waitUntil(timeoutMillis = 5_000L) {
                activity.searchViewModel.uiState.value.isSettingsLoaded &&
                    !activity.searchViewModel.uiState.value.generalSettings.hasCompletedOnboarding &&
                    composeRule.onAllNodesWithTag(OnboardingTestTags.SKIP_BUTTON).fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.waitForIdle()
            // Tap Skip on Page 01 / 04 -> jumps to Page 04 / 04
            composeRule.onNodeWithTag(OnboardingTestTags.SKIP_BUTTON).performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("04 / 04").assertIsDisplayed()

            // Canceling ROLE_HOME on Page 04 / 04 must stay on Page 04 / 04 and show ROLE_REQUIRED_WARNING
            activity.requestDefaultLauncherRole()
            controller.pause().resume()
            activity.handleDefaultLauncherRoleResult()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("04 / 04").assertIsDisplayed()
            composeRule.onNodeWithTag(OnboardingTestTags.ROLE_REQUIRED_WARNING).assertIsDisplayed()

            // Now tap "Preview Home first" -> enters Home Preview
            composeRule.onNodeWithTag(OnboardingTestTags.PREVIEW_HOME_BUTTON)
                .performScrollTo()
                .assertIsDisplayed()
                .performClick()
            composeRule.waitForIdle()

            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithTag(HOME_CANVAS_TEST_TAG).fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag(HOME_DEFAULT_LAUNCHER_PROMPT_ROOT_TEST_TAG).assertIsDisplayed()
            composeRule.onNodeWithTag(HOME_DEFAULT_LAUNCHER_PROMPT_ACTION_TEST_TAG).assertIsDisplayed()

            // Simulate user tapping "Set as default" on Home Preview banner and canceling with onResume()
            // interleaved before onActivityResult: must remain on Home Preview without kicking back to Onboarding!
            activity.requestDefaultLauncherRole()
            controller.pause().resume()
            activity.handleDefaultLauncherRoleResult()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag(HOME_CANVAS_TEST_TAG).assertIsDisplayed()
            assertThat(activity.searchViewModel.uiState.value.generalSettings.hasCompletedOnboarding).isTrue()

            // Pressing system Back on Home Preview (not default launcher) exits cleanly to user's previous launcher
            activity.onBackPressedDispatcher.onBackPressed()
            composeRule.waitForIdle()
            assertThat(activity.isFinishing).isTrue()
        }
    }

    @Test
    fun backDispatcher_onOnboardingPageZero_doesNotFinishWhenDefaultLauncherRoleHeld() {
        container.defaultLauncherOverrideForTesting = true
        runBlocking {
            container.settingsRepository.setHasCompletedOnboarding(false)
        }

        Robolectric.buildActivity(MainActivity::class.java, homeIntent()).use { controller ->
            controller.setup()
            val activity = controller.get()

            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithTag(OnboardingTestTags.NEXT_BUTTON).fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("01 / 04").assertIsDisplayed()

            // When Dry Toast IS the default Home launcher, pressing Back on Page 01 / 04 must NOT finish Home!
            activity.onBackPressedDispatcher.onBackPressed()
            composeRule.waitForIdle()
            assertThat(activity.isFinishing).isFalse()
        }
    }

    @Test
    fun categoryLauncherTask_promotedViaHomeOnNewIntent_updatesIntentAndNeverFinishesOnStop() {
        container.defaultLauncherOverrideForTesting = false
        runBlocking {
            container.settingsRepository.setHasCompletedOnboarding(false)
        }

        Robolectric.buildActivity(MainActivity::class.java, launcherIntent()).use { controller ->
            controller.setup()
            val activity = controller.get()
            assertThat(activity.isLaunchedAsStandardAppTask()).isTrue()

            // User grants ROLE_HOME and presses Home -> singleTask delivers CATEGORY_HOME to onNewIntent
            container.defaultLauncherOverrideForTesting = true
            activity.handleDefaultLauncherRoleResult()
            controller.newIntent(homeIntent())
            composeRule.waitForIdle()

            assertThat(activity.intent.hasCategory(Intent.CATEGORY_HOME)).isTrue()
            assertThat(activity.isLaunchedAsStandardAppTask()).isFalse()

            // Even if a subsequent CATEGORY_LAUNCHER intent arrives on the promoted Home instance,
            // it must remain recognized as the Home task and never finish on stop
            controller.newIntent(launcherIntent())
            assertThat(activity.isLaunchedAsStandardAppTask()).isFalse()

            // Simulate user launching another app -> onPause / onStop must NOT finishAndRemoveTask()!
            val savedState = Bundle()
            controller.saveInstanceState(savedState).pause().stop()
            assertThat(activity.isFinishing).isFalse()
            controller.destroy()

            // Simulate foldable/config recreation where AMS re-delivers the original CATEGORY_LAUNCHER
            // ActivityRecord.intent alongside savedInstanceState: promoted Home status must survive!
            Robolectric.buildActivity(MainActivity::class.java, launcherIntent()).use { recreated ->
                recreated.setup(savedState)
                val recreatedActivity = recreated.get()
                assertThat(recreatedActivity.isLaunchedAsStandardAppTask()).isFalse()
                recreated.pause().stop()
                assertThat(recreatedActivity.isFinishing).isFalse()
            }
        }
    }

    @Test
    fun deepLinkLaunch_dismissedThenRestoredWithFreshUnmutatedAmsIntent_doesNotReopenChallengeScreen() {
        container.deviceOwnerOverrideForTesting = true

        fun freshDisableDeepLinkIntent(): Intent =
            Intent(Intent.ACTION_VIEW, Uri.parse(HardenedModeDeepLink.FULL_DISABLE_URI)).apply {
                setClass(appContext, MainActivity::class.java)
            }

        fun freshSettingsLockDeepLinkIntent(): Intent =
            Intent(Intent.ACTION_VIEW, Uri.parse(HardenedModeDeepLink.FULL_SETTINGS_LOCK_URI)).apply {
                setClass(appContext, MainActivity::class.java)
            }

        val savedState = Bundle()

        // 1. Cold-start via SettingsLock QR deep link -> opens SettingsLockScreen
        Robolectric.buildActivity(MainActivity::class.java, freshSettingsLockDeepLinkIntent()).use { controller ->
            controller.setup()
            val activity = controller.get()

            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithTag(HardenedModeTestTags.SETTINGS_LOCK_SCREEN_ROOT)
                    .fetchSemanticsNodes()
                    .isNotEmpty()
            }

            // 2. Dismiss SettingsLockScreen via Back, then navigate to Settings
            activity.onBackPressedDispatcher.onBackPressed()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithTag(HOME_CANVAS_TEST_TAG).fetchSemanticsNodes().isNotEmpty()
            }

            composeRule.onNodeWithTag(SEARCH_PLACEHOLDER_TEST_TAG).performClick()
            composeRule.onNode(hasSetTextAction()).performTextInput("settings")
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithText("Dry Toast Settings").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("Dry Toast Settings").performClick()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithTag(SettingsTestTags.SETTINGS_LIST).fetchSemanticsNodes().isNotEmpty()
            }

            // Save instance state and destroy (simulating foldable density recreation / process death)
            controller.saveInstanceState(savedState).pause().stop().destroy()
        }

        // 3. AMS restores MainActivity with a FRESH unmutated clone of the original launch Intent
        // (without EXTRA_CONSUMED) plus the saved instance state Bundle:
        // Must preserve Settings route and NOT re-trigger SettingsLockScreen!
        Robolectric.buildActivity(MainActivity::class.java, freshSettingsLockDeepLinkIntent()).use { restored ->
            restored.setup(savedState)
            composeRule.waitForIdle()

            composeRule.onNodeWithTag(SettingsTestTags.SETTINGS_LIST).assertIsDisplayed()
            assertThat(
                composeRule.onAllNodesWithTag(HardenedModeTestTags.SETTINGS_LOCK_SCREEN_ROOT).fetchSemanticsNodes(),
            ).isEmpty()

            // 4. Explicitly scanning a NEW DisableHardenedMode QR code via onNewIntent MUST still open it!
            restored.newIntent(freshDisableDeepLinkIntent())
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithTag(HardenedModeTestTags.DISABLE_SCREEN_ROOT)
                    .fetchSemanticsNodes()
                    .isNotEmpty()
            }
        }
    }
}
