package com.garan.drytoast.ui.home

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.InstalledApp
import com.garan.drytoast.core.port.PackageChangeEvent
import com.garan.drytoast.core.port.PackageIndexSource
import com.garan.drytoast.ui.launcher.AppLauncher
import com.garan.drytoast.ui.search.QUICK_ACTIONS_LIST_TEST_TAG
import com.garan.drytoast.ui.search.SEARCH_INPUT_TEST_TAG
import com.garan.drytoast.ui.search.SEARCH_PLACEHOLDER_TEST_TAG
import com.garan.drytoast.ui.search.SEARCH_RESULTS_LIST_TEST_TAG
import com.garan.drytoast.ui.search.SearchViewModel
import com.garan.drytoast.ui.settings.FakeSettingsRepository
import com.garan.drytoast.ui.theme.DryToastTheme
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class HomeLandscapeSplitScreenTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    private val vmStore = ViewModelStore()

    @After
    fun tearDown() {
        vmStore.clear()
    }

    private fun createHostedSearchViewModel(
        apps: List<InstalledApp>,
        settingsRepo: FakeSettingsRepository = FakeSettingsRepository(),
    ): SearchViewModel = ViewModelProvider(
        vmStore,
        object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = SearchViewModel(
                packageIndexSource = LocalFakePackageIndexSource(apps),
                settingsRepository = settingsRepo,
            ) as T
        },
    )[SearchViewModel::class.java]

    private fun sevenQuickActionApps(): List<InstalledApp> = (1..7).map { idx ->
        InstalledApp(
            component = ComponentKey("com.example.app$idx", "MainActivity", 0L),
            label = "Quick App $idx",
        )
    }

    @Test
    @Config(sdk = [34], qualifiers = "w891dp-h390dp-land-mdpi")
    fun phoneLandscape_rendersTwoPaneSplitWithout600dpPillarbox_andPlacesFooterInLeftPane() {
        val apps = sevenQuickActionApps().take(3)
        val settingsRepo = FakeSettingsRepository()
        runBlocking {
            val base = settingsRepo.getSettings().baseProfile
            settingsRepo.updateBaseProfile(base.copy(quickActions = apps))
        }
        val viewModel = createHostedSearchViewModel(apps, settingsRepo)
        val launcher = LocalFakeAppLauncher()

        composeTestRule.setContent {
            DryToastTheme {
                DryToastHomeScreen(
                    viewModel = viewModel,
                    appLauncher = launcher,
                )
            }
        }
        composeTestRule.waitForIdle()

        val splitRoot = composeTestRule.onNodeWithTag(
            HOME_LANDSCAPE_SPLIT_ROOT_TEST_TAG,
        ).fetchSemanticsNode().boundsInRoot
        val leftPane = composeTestRule.onNodeWithTag(
            HOME_LANDSCAPE_LEFT_PANE_TEST_TAG,
        ).fetchSemanticsNode().boundsInRoot
        val divider = composeTestRule.onNodeWithTag(HOME_LANDSCAPE_DIVIDER_TEST_TAG).fetchSemanticsNode().boundsInRoot
        val rightPane = composeTestRule.onNodeWithTag(
            HOME_LANDSCAPE_RIGHT_PANE_TEST_TAG,
        ).fetchSemanticsNode().boundsInRoot

        // Uses full horizontal safe width (> 800dp on 891dp phone landscape) instead of 600dp pillarboxing
        assertThat(splitRoot.width).isGreaterThan(800f)
        assertThat(leftPane.right).isAtMost(divider.left + 1f)
        assertThat(divider.right).isAtMost(rightPane.left + 1f)

        // Left Pane owns header, search input placeholder, Dialer, and Help
        val headerBounds = composeTestRule.onNodeWithTag(HOME_HEADER_COMPACT_TEST_TAG).fetchSemanticsNode().boundsInRoot
        val placeholderBounds = composeTestRule.onNodeWithTag(
            SEARCH_PLACEHOLDER_TEST_TAG,
        ).fetchSemanticsNode().boundsInRoot
        val dialerBounds = composeTestRule.onNodeWithTag(HOME_DIALER_BUTTON_TEST_TAG).fetchSemanticsNode().boundsInRoot
        val helpBounds = composeTestRule.onNodeWithTag(HOME_HELP_BUTTON_TEST_TAG).fetchSemanticsNode().boundsInRoot
        assertThat(headerBounds.right).isAtMost(leftPane.right + 1f)
        assertThat(placeholderBounds.right).isAtMost(leftPane.right + 1f)
        assertThat(dialerBounds.right).isAtMost(leftPane.right + 1f)
        assertThat(helpBounds.right).isAtMost(leftPane.right + 1f)

        // Right Pane owns Quick Actions list
        val quickActionsBounds = composeTestRule.onNodeWithTag(
            QUICK_ACTIONS_LIST_TEST_TAG,
        ).fetchSemanticsNode().boundsInRoot
        assertThat(quickActionsBounds.left).isAtLeast(rightPane.left - 1f)
    }

    @Test
    @Config(sdk = [34], qualifiers = "w914dp-h412dp-land-mdpi")
    fun phoneLandscape_displaysAllSevenQuickActionsWithoutTruncation_with48dpTouchTargets() {
        val sevenApps = sevenQuickActionApps()
        val settingsRepo = FakeSettingsRepository()
        runBlocking {
            val base = settingsRepo.getSettings().baseProfile
            settingsRepo.updateBaseProfile(base.copy(quickActions = sevenApps))
        }
        val viewModel = createHostedSearchViewModel(sevenApps, settingsRepo)
        val launcher = LocalFakeAppLauncher()

        composeTestRule.setContent {
            DryToastTheme {
                DryToastHomeScreen(
                    viewModel = viewModel,
                    appLauncher = launcher,
                )
            }
        }
        composeTestRule.waitForIdle()

        val rootBounds = composeTestRule.onNodeWithTag(HOME_CANVAS_TEST_TAG).fetchSemanticsNode().boundsInRoot
        val rightPaneBounds = composeTestRule.onNodeWithTag(
            HOME_LANDSCAPE_RIGHT_PANE_TEST_TAG,
        ).fetchSemanticsNode().boundsInRoot
        val minTouchPx = with(composeTestRule.density) { 48.dp.toPx() } - 0.5f

        // All 7 Quick Actions must be displayed simultaneously without scrolling and meet >= 48dp touch targets
        for (slot in 1..7) {
            val slotTag = "quick_action_slot_$slot"
            composeTestRule.onNodeWithTag(slotTag).assertIsDisplayed()
            val slotNode = composeTestRule.onNodeWithTag(slotTag).fetchSemanticsNode()
            assertThat(slotNode.boundsInRoot.left).isAtLeast(rightPaneBounds.left - 1f)
            assertThat(slotNode.boundsInRoot.bottom).isAtMost(rootBounds.bottom + 0.5f)
            assertThat(slotNode.touchBoundsInRoot.height).isAtLeast(minTouchPx)
        }

        // Direct click on Quick App 7 without scrolling launches it immediately
        composeTestRule.onNodeWithText("Quick App 7").performClick()
        composeTestRule.waitForIdle()
        assertThat(launcher.launchedComponents).containsExactly(sevenApps.last().component)

        // Swiping upward directly over the non-overflowing 7 Quick Actions activates Search
        composeTestRule.onNodeWithTag(HOME_CANVAS_TEST_TAG).performTouchInput {
            down(Offset(rightPaneBounds.center.x, rightPaneBounds.bottom - 40f))
            moveTo(Offset(rightPaneBounds.center.x, rightPaneBounds.top + 40f))
            up()
        }
        composeTestRule.waitForIdle()
        assertThat(viewModel.uiState.value.isSearching).isTrue()
    }

    @Test
    @Config(sdk = [34], qualifiers = "w891dp-h390dp-land-mdpi")
    fun phoneLandscape_largeAccessibilityFontScale_scrollsAllSevenQuickActionsWithoutClipping() {
        val sevenApps = sevenQuickActionApps()
        val settingsRepo = FakeSettingsRepository()
        runBlocking {
            val base = settingsRepo.getSettings().baseProfile
            settingsRepo.updateBaseProfile(base.copy(quickActions = sevenApps))
        }
        val viewModel = createHostedSearchViewModel(sevenApps, settingsRepo)
        val launcher = LocalFakeAppLauncher()

        composeTestRule.setContent {
            val currentDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density = currentDensity.density, fontScale = 1.6f),
            ) {
                DryToastTheme {
                    DryToastHomeScreen(
                        viewModel = viewModel,
                        appLauncher = launcher,
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Quick App 7")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        composeTestRule.waitForIdle()
        assertThat(launcher.launchedComponents).containsExactly(sevenApps.last().component)
    }

    @Test
    @Config(sdk = [34], qualifiers = "w891dp-h390dp-land-mdpi")
    fun phoneLandscape_activeSearchWithIme_collapsesLeftHeader_andRendersResultsInRightPane() {
        val apps = listOf(
            InstalledApp(ComponentKey("com.android.camera", "CameraActivity", 0L), "Camera"),
            InstalledApp(ComponentKey("com.android.calculator", "CalcActivity", 0L), "Calculator"),
            InstalledApp(ComponentKey("com.android.calendar", "CalendarActivity", 0L), "Calendar"),
        )
        val viewModel = createHostedSearchViewModel(apps)
        val launcher = LocalFakeAppLauncher()

        composeTestRule.setContent {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.ForcedSize(DpSize(891.dp, 240.dp)),
            ) {
                DryToastTheme {
                    DryToastHomeScreen(
                        viewModel = viewModel,
                        appLauncher = launcher,
                        isImeVisible = true,
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(SEARCH_PLACEHOLDER_TEST_TAG).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(SEARCH_INPUT_TEST_TAG).performTextInput("ca")
        composeTestRule.waitForIdle()

        val leftPane = composeTestRule.onNodeWithTag(
            HOME_LANDSCAPE_LEFT_PANE_TEST_TAG,
        ).fetchSemanticsNode().boundsInRoot
        val rightPane = composeTestRule.onNodeWithTag(
            HOME_LANDSCAPE_RIGHT_PANE_TEST_TAG,
        ).fetchSemanticsNode().boundsInRoot

        composeTestRule.onNodeWithTag(HOME_HEADER_COMPACT_TEST_TAG).assertIsDisplayed()
        composeTestRule.onNodeWithTag(HOME_DIALER_BUTTON_TEST_TAG).assertDoesNotExist()
        composeTestRule.onNodeWithTag(HOME_HELP_BUTTON_TEST_TAG).assertDoesNotExist()

        // Search input stays in Left Pane; Search Results render across the full Right Pane height
        val inputBounds = composeTestRule.onNodeWithTag(SEARCH_INPUT_TEST_TAG).fetchSemanticsNode().boundsInRoot
        val resultsBounds = composeTestRule.onNodeWithTag(
            SEARCH_RESULTS_LIST_TEST_TAG,
        ).fetchSemanticsNode().boundsInRoot
        assertThat(inputBounds.right).isAtMost(leftPane.right + 1f)
        assertThat(resultsBounds.left).isAtLeast(rightPane.left - 1f)

        // All 3 top matching rows are simultaneously visible with non-zero height in the Right Pane
        for (label in listOf("Camera", "Calculator", "Calendar")) {
            val rowBounds = composeTestRule.onNodeWithText(label).fetchSemanticsNode().boundsInRoot
            assertThat(rowBounds.left).isAtLeast(rightPane.left - 1f)
            assertThat(rowBounds.height).isGreaterThan(36f)
        }

        composeTestRule.onNodeWithText("Camera").performClick()
        composeTestRule.waitForIdle()
        assertThat(launcher.launchedComponents).containsExactly(apps.first().component)
    }

    @Test
    @Config(sdk = [34], qualifiers = "w891dp-h390dp-land-mdpi")
    fun phoneLandscape_ultraShortSplitWithIme_hidesClockHeaderSoSearchInputNeverClips() {
        val apps = listOf(
            InstalledApp(ComponentKey("com.android.camera", "CameraActivity", 0L), "Camera"),
        )
        val viewModel = createHostedSearchViewModel(apps)
        val launcher = LocalFakeAppLauncher()

        // 100dp safe height above IME (< 120dp header threshold) hides clock header so input never clips
        composeTestRule.setContent {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.ForcedSize(DpSize(891.dp, 100.dp)),
            ) {
                DryToastTheme {
                    DryToastHomeScreen(
                        viewModel = viewModel,
                        appLauncher = launcher,
                        isImeVisible = true,
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(SEARCH_PLACEHOLDER_TEST_TAG).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(SEARCH_INPUT_TEST_TAG).performTextInput("cam")
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(HOME_HEADER_COMPACT_TEST_TAG).assertDoesNotExist()
        val inputNode = composeTestRule.onNodeWithTag(SEARCH_INPUT_TEST_TAG).fetchSemanticsNode()
        val minTouchPx = with(composeTestRule.density) { 48.dp.toPx() } - 0.5f
        assertThat(inputNode.touchBoundsInRoot.height).isAtLeast(minTouchPx)

        composeTestRule.onNodeWithText("Camera").performClick()
        composeTestRule.waitForIdle()
        assertThat(launcher.launchedComponents).containsExactly(apps.first().component)
    }

    @Test
    @Config(sdk = [34], qualifiers = "w891dp-h390dp-land-mdpi")
    fun phoneLandscape_rtlLayout_mirrorsLeftAndRightPanesCleanly() {
        val apps = sevenQuickActionApps().take(2)
        val settingsRepo = FakeSettingsRepository()
        runBlocking {
            val base = settingsRepo.getSettings().baseProfile
            settingsRepo.updateBaseProfile(base.copy(quickActions = apps))
        }
        val viewModel = createHostedSearchViewModel(apps, settingsRepo)
        val launcher = LocalFakeAppLauncher()

        composeTestRule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                DryToastTheme {
                    DryToastHomeScreen(
                        viewModel = viewModel,
                        appLauncher = launcher,
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        val primaryPane = composeTestRule.onNodeWithTag(
            HOME_LANDSCAPE_LEFT_PANE_TEST_TAG,
        ).fetchSemanticsNode().boundsInRoot
        val secondaryPane = composeTestRule.onNodeWithTag(
            HOME_LANDSCAPE_RIGHT_PANE_TEST_TAG,
        ).fetchSemanticsNode().boundsInRoot
        // In RTL, Start (primary instrument pane) sits to the right of End (Quick Actions pane)
        assertThat(primaryPane.left).isAtLeast(secondaryPane.right - 1f)
    }

    @Test
    @Config(sdk = [34], qualifiers = "w891dp-h390dp-land-mdpi")
    fun phoneLandscape_longPressAndSwipeUpGestures_workAcrossRightPaneBareSpace() {
        val viewModel = createHostedSearchViewModel(emptyList())
        val launcher = LocalFakeAppLauncher()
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
        composeTestRule.waitForIdle()

        val rightPane = composeTestRule.onNodeWithTag(
            HOME_LANDSCAPE_RIGHT_PANE_TEST_TAG,
        ).fetchSemanticsNode().boundsInRoot
        val targetX = rightPane.center.x

        // 3-second long press on bare Right Pane opens Settings
        composeTestRule.onNodeWithTag(HOME_CANVAS_TEST_TAG).performTouchInput {
            down(Offset(targetX, rightPane.center.y))
            advanceEventTime(SETTINGS_LONG_PRESS_TIMEOUT_MS + 100L)
            up()
        }
        composeTestRule.waitForIdle()
        assertThat(settingsOpenedCount).isEqualTo(1)

        // Upward swipe on bare Right Pane activates Search
        composeTestRule.onNodeWithTag(HOME_CANVAS_TEST_TAG).performTouchInput {
            down(Offset(targetX, rightPane.bottom - 40f))
            moveTo(Offset(targetX, rightPane.top + 40f))
            up()
        }
        composeTestRule.waitForIdle()
        assertThat(viewModel.uiState.value.isSearching).isTrue()
    }

    private class LocalFakeAppLauncher : AppLauncher {
        val launchedComponents = mutableListOf<ComponentKey>()
        override fun launchApp(component: ComponentKey): Boolean {
            launchedComponents += component
            return true
        }
        override fun openAppInfo(component: ComponentKey): Boolean = true
        override fun launchDialer(): Boolean = true
    }

    private class LocalFakePackageIndexSource(private val apps: List<InstalledApp>) : PackageIndexSource {
        override suspend fun getInstalledApps(): List<InstalledApp> = apps
        override fun observePackageChanges(): Flow<PackageChangeEvent> = MutableSharedFlow()
    }
}
