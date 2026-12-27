package com.garan.drytoast.ui.home

import android.content.pm.PackageInfo
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.lifecycle.Lifecycle
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.InstalledApp
import com.garan.drytoast.core.port.AppAccessController
import com.garan.drytoast.core.port.PackageChangeEvent
import com.garan.drytoast.core.port.PackageIndexSource
import com.garan.drytoast.ui.launcher.AppLauncher
import com.garan.drytoast.ui.search.SEARCH_PLACEHOLDER_TEST_TAG
import com.garan.drytoast.ui.search.SearchViewModel
import com.garan.drytoast.ui.settings.FakeSettingsRepository
import com.garan.drytoast.ui.theme.DryToastTheme
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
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
class HomeTapDiagnosticsTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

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

    @Test
    fun tracker_tenConsecutiveTapsWithinCadence_triggersOnTenthAndResets() {
        val tracker = HomeTapDiagnosticTracker(requiredTaps = 10, maxIntervalMillis = 3_000L)

        for (i in 1..9) {
            assertThat(tracker.recordTap(uptimeMillis = i * 150L)).isFalse()
            assertThat(tracker.currentStreak).isEqualTo(i)
        }

        assertThat(tracker.recordTap(uptimeMillis = 1_500L)).isTrue()
        assertThat(tracker.currentStreak).isEqualTo(0)

        // 11th tap starts a fresh streak at 1 instead of re-triggering
        assertThat(tracker.recordTap(uptimeMillis = 1_650L)).isFalse()
        assertThat(tracker.currentStreak).isEqualTo(1)

        for (i in 2..9) {
            assertThat(tracker.recordTap(uptimeMillis = 1_500L + i * 150L)).isFalse()
        }
        assertThat(tracker.recordTap(uptimeMillis = 3_000L)).isTrue()
        assertThat(tracker.currentStreak).isEqualTo(0)
    }

    @Test
    fun tracker_gapExceedingMaxInterval_resetsStreakToOne() {
        val tracker = HomeTapDiagnosticTracker(requiredTaps = 10, maxIntervalMillis = 3_000L)

        // Even starting at uptimeMillis == 0L works cleanly
        for (i in 0 until 9) {
            assertThat(tracker.recordTap(uptimeMillis = i * 100L)).isFalse()
        }
        assertThat(tracker.currentStreak).isEqualTo(9)

        // Pause > 3,000ms after the 9th tap (at 800ms -> 3,801ms)
        assertThat(tracker.recordTap(uptimeMillis = 3_801L)).isFalse()
        assertThat(tracker.currentStreak).isEqualTo(1)

        // Needs 9 more taps within cadence to reach 10
        for (i in 1..8) {
            assertThat(tracker.recordTap(uptimeMillis = 3_801L + i * 100L)).isFalse()
        }
        assertThat(tracker.recordTap(uptimeMillis = 4_701L)).isTrue()
    }

    @Test
    fun homeScreen_tenConsecutiveBareCanvasTaps_showsVersionAndHardenedModeInactiveToast_andResets() {
        installTestPackageVersion(versionName = "1.2.3", versionCode = 104L)
        val viewModel = SearchViewModel(packageIndexSource = fakePackageIndexSource)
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
        composeTestRule.waitForIdle()
        assertThat(ShadowToast.getLatestToast()).isNull()

        composeTestRule.onNodeWithTag(HOME_HEADER_STANDARD_TEST_TAG).performClick()
        composeTestRule.waitForIdle()

        assertThat(ShadowToast.getTextOfLatestToast())
            .isEqualTo("Dry Toast 1.2.3 (104) · Hardened Mode: Not enabled")

        // Counter resets after firing: an 11th tap does not show another Toast
        ShadowToast.reset()
        composeTestRule.onNodeWithTag(HOME_HEADER_STANDARD_TEST_TAG).performClick()
        composeTestRule.waitForIdle()
        assertThat(ShadowToast.getLatestToast()).isNull()
    }

    @Test
    fun homeScreen_tenConsecutiveBareCanvasTaps_whenDeviceOwnerActive_showsHardenedModeActiveToast() {
        installTestPackageVersion(versionName = "2.0.0", versionCode = 205L)
        val deviceOwnerController = FakeDeviceOwnerController(deviceOwner = true)
        val viewModel = SearchViewModel(
            packageIndexSource = fakePackageIndexSource,
            appAccessController = deviceOwnerController,
        )
        val launcher = FakeAppLauncher()

        composeTestRule.setContent {
            DryToastTheme {
                DryToastHomeScreen(
                    viewModel = viewModel,
                    appLauncher = launcher,
                )
            }
        }

        repeat(10) {
            composeTestRule.onNodeWithTag(HOME_HEADER_STANDARD_TEST_TAG).performClick()
        }
        composeTestRule.waitForIdle()

        assertThat(ShadowToast.getTextOfLatestToast())
            .isEqualTo("Dry Toast 2.0.0 (205) · Hardened Mode: Active")
    }

    @Test
    fun homeScreen_nineBareTapsThenDialerTapThenBareTap_resetsStreakUntilTenFreshBareTaps() {
        installTestPackageVersion(versionName = "1.2.3", versionCode = 104L)
        val viewModel = SearchViewModel(packageIndexSource = fakePackageIndexSource)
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
        // Intervening tap on Dialer button resets the streak
        composeTestRule.onNodeWithTag(HOME_DIALER_BUTTON_TEST_TAG).performClick()
        composeTestRule.onNodeWithTag(HOME_HEADER_STANDARD_TEST_TAG).performClick()
        composeTestRule.waitForIdle()

        assertThat(launcher.dialerLaunchedCount).isEqualTo(1)
        assertThat(ShadowToast.getLatestToast()).isNull()

        // 9 more bare-canvas taps (completing 10 fresh consecutive bare taps) triggers the Toast
        repeat(9) {
            composeTestRule.onNodeWithTag(HOME_HEADER_STANDARD_TEST_TAG).performClick()
        }
        composeTestRule.waitForIdle()

        assertThat(ShadowToast.getTextOfLatestToast())
            .isEqualTo("Dry Toast 1.2.3 (104) · Hardened Mode: Not enabled")
    }

    @Test
    fun homeScreen_nineBareTapsThenQuickActionOrSearchTap_resetsStreak() {
        installTestPackageVersion(versionName = "1.2.3", versionCode = 104L)
        val settingsRepo = FakeSettingsRepository()
        runBlocking {
            settingsRepo.updateBaseProfile(
                settingsRepo.getSettings().baseProfile.copy(
                    quickActions = listOf(InstalledApp(cameraComponent, "Camera")),
                ),
            )
        }
        val viewModel = SearchViewModel(
            packageIndexSource = fakePackageIndexSource,
            settingsRepository = settingsRepo,
        )
        runBlocking {
            viewModel.reconcileForTesting(settingsRepo.getSettings())
        }
        val launcher = FakeAppLauncher()

        composeTestRule.setContent {
            DryToastTheme {
                DryToastHomeScreen(
                    viewModel = viewModel,
                    appLauncher = launcher,
                )
            }
        }
        composeTestRule.waitForIdle()

        // Case A: 9 bare taps -> Quick Action tap -> 1 bare tap -> no Toast
        repeat(9) {
            composeTestRule.onNodeWithTag(HOME_HEADER_STANDARD_TEST_TAG).performClick()
        }
        composeTestRule.onNodeWithText("Camera").performClick()
        composeTestRule.onNodeWithTag(HOME_HEADER_STANDARD_TEST_TAG).performClick()
        composeTestRule.waitForIdle()

        assertThat(launcher.launchedComponents).containsExactly(cameraComponent)
        assertThat(ShadowToast.getLatestToast()).isNull()

        // Case B: 8 more bare taps (9 fresh total) -> Search bar tap -> dismiss -> 1 bare tap -> no Toast
        repeat(8) {
            composeTestRule.onNodeWithTag(HOME_HEADER_STANDARD_TEST_TAG).performClick()
        }
        composeTestRule.onNodeWithTag(SEARCH_PLACEHOLDER_TEST_TAG).performClick()
        composeTestRule.waitForIdle()
        viewModel.dismissSearch()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(HOME_HEADER_STANDARD_TEST_TAG).performClick()
        composeTestRule.waitForIdle()

        assertThat(ShadowToast.getLatestToast()).isNull()

        // 9 more bare taps (10 fresh consecutive) triggers the Toast
        repeat(9) {
            composeTestRule.onNodeWithTag(HOME_HEADER_STANDARD_TEST_TAG).performClick()
        }
        composeTestRule.waitForIdle()
        assertThat(ShadowToast.getTextOfLatestToast())
            .isEqualTo("Dry Toast 1.2.3 (104) · Hardened Mode: Not enabled")
    }

    @Test
    fun homeScreen_swipeUpAndThreeSecondLongPress_remainUnaffectedAndResetPartialTapStreak() {
        installTestPackageVersion(versionName = "1.2.3", versionCode = 104L)
        val viewModel = SearchViewModel(packageIndexSource = fakePackageIndexSource)
        val launcher = FakeAppLauncher()
        var settingsOpenedCount = 0

        composeTestRule.setContent {
            DryToastTheme {
                DryToastHomeScreen(
                    viewModel = viewModel,
                    appLauncher = launcher,
                    onOpenSettings = { settingsOpenedCount++ },
                )
            }
        }

        // 9 bare taps -> upward swipe opens Search and resets streak
        repeat(9) {
            composeTestRule.onNodeWithTag(HOME_HEADER_STANDARD_TEST_TAG).performClick()
        }
        composeTestRule.onNodeWithTag(HOME_CANVAS_TEST_TAG).performTouchInput {
            swipeUp()
        }
        composeTestRule.waitForIdle()

        assertThat(viewModel.uiState.value.isSearching).isTrue()
        assertThat(ShadowToast.getLatestToast()).isNull()

        viewModel.dismissSearch()
        composeTestRule.waitForIdle()

        // 1 bare tap after dismissing search does NOT complete the earlier 9-tap streak
        composeTestRule.onNodeWithTag(HOME_HEADER_STANDARD_TEST_TAG).performClick()
        composeTestRule.waitForIdle()
        assertThat(ShadowToast.getLatestToast()).isNull()

        // Build up to 9 bare taps again -> 3-second long-press opens Settings and resets streak
        repeat(8) {
            composeTestRule.onNodeWithTag(HOME_HEADER_STANDARD_TEST_TAG).performClick()
        }
        composeTestRule.onNodeWithTag(HOME_HEADER_STANDARD_TEST_TAG).performTouchInput {
            longClick(durationMillis = 3_100L)
        }
        composeTestRule.waitForIdle()

        assertThat(settingsOpenedCount).isEqualTo(1)
        assertThat(ShadowToast.getLatestToast()).isNull()

        // Next bare tap starts fresh at 1 rather than firing on 10
        composeTestRule.onNodeWithTag(HOME_HEADER_STANDARD_TEST_TAG).performClick()
        composeTestRule.waitForIdle()
        assertThat(ShadowToast.getLatestToast()).isNull()

        repeat(9) {
            composeTestRule.onNodeWithTag(HOME_HEADER_STANDARD_TEST_TAG).performClick()
        }
        composeTestRule.waitForIdle()
        assertThat(ShadowToast.getTextOfLatestToast())
            .isEqualTo("Dry Toast 1.2.3 (104) · Hardened Mode: Not enabled")
    }

    @Test
    fun homeScreen_onStopLifecycleEvent_resetsPartialTapStreak() {
        installTestPackageVersion(versionName = "1.2.3", versionCode = 104L)
        val viewModel = SearchViewModel(packageIndexSource = fakePackageIndexSource)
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
        composeTestRule.waitForIdle()

        composeTestRule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        composeTestRule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(HOME_HEADER_STANDARD_TEST_TAG).performClick()
        composeTestRule.waitForIdle()
        assertThat(ShadowToast.getLatestToast()).isNull()

        repeat(9) {
            composeTestRule.onNodeWithTag(HOME_HEADER_STANDARD_TEST_TAG).performClick()
        }
        composeTestRule.waitForIdle()
        assertThat(ShadowToast.getTextOfLatestToast())
            .isEqualTo("Dry Toast 1.2.3 (104) · Hardened Mode: Not enabled")
    }

    private fun installTestPackageVersion(versionName: String, versionCode: Long) {
        composeTestRule.activityRule.scenario.onActivity { activity ->
            val packageInfo = PackageInfo().apply {
                packageName = activity.packageName
                this.versionName = versionName
                setLongVersionCode(versionCode)
            }
            shadowOf(activity.packageManager).installPackage(packageInfo)
        }
    }

    private class FakeDeviceOwnerController(private val deviceOwner: Boolean) : AppAccessController {
        override val isDeviceOwnerFlow: StateFlow<Boolean> = MutableStateFlow(deviceOwner)
        override fun isDeviceOwner(): Boolean = deviceOwner
    }

    private class FakeAppLauncher : AppLauncher {
        val launchedComponents = mutableListOf<ComponentKey>()
        var dialerLaunchedCount = 0
            private set

        override fun launchApp(component: ComponentKey): Boolean {
            launchedComponents.add(component)
            return true
        }

        override fun openAppInfo(component: ComponentKey): Boolean = true

        override fun launchDialer(): Boolean {
            dialerLaunchedCount++
            return true
        }
    }
}
