package com.garan.drytoast

import android.graphics.BitmapFactory
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.scene.SinglePaneSceneStrategy
import androidx.navigation3.ui.NavDisplay
import com.garan.drytoast.core.model.AppAccessState
import com.garan.drytoast.core.model.AppAssignment
import com.garan.drytoast.core.model.BaseProfileSettings
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.CustomProfile
import com.garan.drytoast.core.model.DayOfWeek
import com.garan.drytoast.core.model.FrictionChoice
import com.garan.drytoast.core.model.FrictionPolicy
import com.garan.drytoast.core.model.GeneralSettings
import com.garan.drytoast.core.model.InstalledApp
import com.garan.drytoast.core.model.ProfileDefaultRule
import com.garan.drytoast.core.model.ProfileTrigger
import com.garan.drytoast.core.model.SavedTrigger
import com.garan.drytoast.core.model.ScheduleTrigger
import com.garan.drytoast.core.model.TimeOfDay
import com.garan.drytoast.core.model.TriggerRule
import com.garan.drytoast.core.search.MatchType
import com.garan.drytoast.core.search.SearchItem
import com.garan.drytoast.core.search.SearchResult
import com.garan.drytoast.ui.home.DryToastHomeCanvas
import com.garan.drytoast.ui.search.DryToastSearchSurface
import com.garan.drytoast.ui.search.QuickActionUiItem
import com.garan.drytoast.ui.settings.ConfigureAppsScreen
import com.garan.drytoast.ui.settings.DryToastSettingsScreen
import com.garan.drytoast.ui.settings.ProfilesScreen
import com.garan.drytoast.ui.settings.SettingsDetailSection
import com.garan.drytoast.ui.settings.SettingsTwoPaneSceneStrategy
import com.garan.drytoast.ui.settings.SettingsUiState
import com.garan.drytoast.ui.settings.rememberSettingsTwoPaneSceneStrategy
import com.garan.drytoast.ui.theme.DryToastTheme
import com.github.takahirom.roborazzi.captureRoboImage
import com.google.common.truth.Truth.assertThat
import kotlinx.collections.immutable.persistentListOf
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Generates and verifies high-resolution Google Play Console store listing screenshots for:
 * - **7-inch Tablet:** `1920 × 1200` px (`16:10`, `w960dp-h600dp-xhdpi`)
 * - **10-inch Tablet:** `2560 × 1600` px (`16:10`, `w1280dp-h800dp-xhdpi`)
 * - **Foldable (Play Console 3–8 requirement):**
 *   - Unfolded `1:1` (`2160 × 2160` px, `w720dp-h720dp-xxhdpi`)
 *   - Unfolded `4:3` (`2520 × 1890` px, `w840dp-h630dp-xxhdpi`)
 *   - Outer folded portrait `10:16` (`1200 × 1920` px, `w400dp-h640dp-xxhdpi`)
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class PlayStoreAssetsScreenshotTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    private val cameraKey = ComponentKey("com.android.camera", "CameraActivity")
    private val chromeKey = ComponentKey("com.android.chrome", "Main")
    private val clockKey = ComponentKey("com.google.android.deskclock", "DeskClock")
    private val gmailKey = ComponentKey("com.google.android.gm", "ConversationListActivityGmail")
    private val mapsKey = ComponentKey("com.google.android.apps.maps", "MapsActivity")
    private val socialKey = ComponentKey("com.instagram.android", "MainActivity")
    private val videoKey = ComponentKey("com.google.android.youtube", "HomeActivity")

    private val sampleApps = persistentListOf(
        InstalledApp(cameraKey, "Camera"),
        InstalledApp(chromeKey, "Chrome"),
        InstalledApp(clockKey, "Clock"),
        InstalledApp(gmailKey, "Gmail"),
        InstalledApp(socialKey, "Instagram"),
        InstalledApp(mapsKey, "Maps"),
        InstalledApp(videoKey, "YouTube"),
    )

    private val baseAssignments = mapOf(
        chromeKey to AppAssignment.Guarded(),
        gmailKey to AppAssignment.Guarded(),
        socialKey to AppAssignment.Blocked,
        videoKey to AppAssignment.Blocked,
    )

    private val quickActions = persistentListOf(
        QuickActionUiItem(1, cameraKey, "Camera", AppAccessState.Direct),
        QuickActionUiItem(2, gmailKey, "Gmail", AppAccessState.Guarded(FrictionPolicy.TypedIntention)),
        QuickActionUiItem(3, mapsKey, "Maps", AppAccessState.Direct),
    )

    private val workTrigger = SavedTrigger(
        id = "t-work",
        name = "Workday Focus",
        trigger = ProfileTrigger.Schedule(
            ScheduleTrigger(
                days = setOf(
                    DayOfWeek.MONDAY,
                    DayOfWeek.TUESDAY,
                    DayOfWeek.WEDNESDAY,
                    DayOfWeek.THURSDAY,
                    DayOfWeek.FRIDAY,
                ),
                startTime = TimeOfDay(9, 0),
                endTime = TimeOfDay(17, 0),
            ),
        ),
    )

    private val bedtimeTrigger = SavedTrigger(
        id = "t-bedtime",
        name = "Evening Wind-Down",
        trigger = ProfileTrigger.Schedule(
            ScheduleTrigger(
                days = DayOfWeek.entries.toSet(),
                startTime = TimeOfDay(22, 0),
                endTime = TimeOfDay(6, 30),
            ),
        ),
    )

    private val sampleProfiles = persistentListOf(
        CustomProfile(
            id = "work",
            name = "Deep Work",
            priority = 0,
            enabled = true,
            colorIndex = 0,
            activationRules = listOf(TriggerRule(listOf("t-work"))),
            appAssignments = mapOf(
                socialKey to AppAssignment.Blocked,
                videoKey to AppAssignment.Blocked,
                chromeKey to AppAssignment.Guarded(),
            ),
        ),
        CustomProfile(
            id = "bedtime",
            name = "Bedtime",
            priority = 1,
            enabled = true,
            colorIndex = 2,
            activationRules = listOf(TriggerRule(listOf("t-bedtime"))),
            defaultRule = ProfileDefaultRule.BLOCK_ALL,
            appAssignments = mapOf(clockKey to AppAssignment.Standard),
        ),
    )

    private fun capturePlayAsset(relativePath: String, expectedWidth: Int, expectedHeight: Int) {
        val assetFile = File("../docs/play-store/$relativePath")
        assetFile.parentFile?.mkdirs()
        composeTestRule.onRoot().captureRoboImage(assetFile)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(assetFile.absolutePath, bounds)
        assertThat(bounds.outWidth).isEqualTo(expectedWidth)
        assertThat(bounds.outHeight).isEqualTo(expectedHeight)
        assertThat(bounds.outWidth).isIn(960..3840)
        assertThat(bounds.outHeight).isIn(960..3840)
    }

    @Test
    @Config(sdk = [34], qualifiers = "w960dp-h600dp-xhdpi")
    fun playStore_tablet7in_01_homeCanvas() {
        composeTestRule.setContent {
            DryToastTheme {
                DryToastHomeCanvas(
                    timeText = "10:09",
                    dateText = "Monday, November 2",
                    statusText = "REST 48M  ·  2 UNLOCKS",
                    activeProfiles = persistentListOf(sampleProfiles[0]),
                    contentTopSpacing = 24.dp,
                ) {
                    DryToastSearchSurface(
                        query = "",
                        onQueryChange = {},
                        results = persistentListOf(),
                        onItemClick = {},
                        quickActions = quickActions,
                    )
                }
            }
        }
        capturePlayAsset("tablet-7in/01_home_canvas_1920x1200.png", expectedWidth = 1920, expectedHeight = 1200)
    }

    @Test
    @Config(sdk = [34], qualifiers = "w960dp-h600dp-xhdpi")
    fun playStore_tablet7in_02_settingsMasterDetail() {
        val uiState = sampleSettingsUiState()
        composeTestRule.setContent {
            val backStack = remember {
                mutableStateListOf<DryToastRoute>(DryToastRoute.Home, DryToastRoute.Settings)
            }
            val twoPaneStrategy = rememberSettingsTwoPaneSceneStrategy<DryToastRoute>(isExpanded = true) {
                ConfigureAppsScreen(
                    availableApps = sampleApps,
                    initialAssignments = baseAssignments,
                    defaultFriction = FrictionChoice.TYPED_INTENTION,
                    onSave = {},
                    onBack = {},
                )
            }
            DryToastTheme {
                NavDisplay(
                    backStack = backStack,
                    sceneStrategies = listOf(twoPaneStrategy, SinglePaneSceneStrategy()),
                    onBack = {},
                    entryProvider = entryProvider {
                        entry<DryToastRoute.Home> {}
                        entry<DryToastRoute.Settings>(metadata = SettingsTwoPaneSceneStrategy.masterMetadata()) {
                            DryToastSettingsScreen(
                                uiState = uiState,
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
                    },
                )
            }
        }
        capturePlayAsset(
            "tablet-7in/02_settings_master_detail_1920x1200.png",
            expectedWidth = 1920,
            expectedHeight = 1200,
        )
    }

    @Test
    @Config(sdk = [34], qualifiers = "w1280dp-h800dp-xhdpi")
    fun playStore_tablet10in_01_homeSearch() {
        val results = sampleSearchResults()
        composeTestRule.setContent {
            DryToastTheme {
                DryToastHomeCanvas(
                    timeText = "10:09",
                    dateText = "Monday, November 2",
                    statusText = "REST 48M  ·  2 UNLOCKS",
                    activeProfiles = persistentListOf(sampleProfiles[0]),
                    showDialerIcon = false,
                    showHelpIcon = false,
                    contentTopSpacing = 24.dp,
                ) {
                    DryToastSearchSurface(
                        query = "ch",
                        onQueryChange = {},
                        results = results,
                        onItemClick = {},
                    )
                }
            }
        }
        capturePlayAsset("tablet-10in/01_home_canvas_2560x1600.png", expectedWidth = 2560, expectedHeight = 1600)
    }

    @Test
    @Config(sdk = [34], qualifiers = "w1280dp-h800dp-xhdpi")
    fun playStore_tablet10in_02_settingsMasterDetailProfilesGrid() {
        val uiState = sampleSettingsUiState()
        composeTestRule.setContent {
            val backStack = remember {
                mutableStateListOf<DryToastRoute>(
                    DryToastRoute.Home,
                    DryToastRoute.Settings,
                    DryToastRoute.Profiles,
                )
            }
            val twoPaneStrategy = rememberSettingsTwoPaneSceneStrategy<DryToastRoute>(isExpanded = true) {
                ConfigureAppsScreen(
                    availableApps = sampleApps,
                    initialAssignments = baseAssignments,
                    defaultFriction = FrictionChoice.TYPED_INTENTION,
                    onSave = {},
                    onBack = {},
                )
            }
            DryToastTheme {
                NavDisplay(
                    backStack = backStack,
                    sceneStrategies = listOf(twoPaneStrategy, SinglePaneSceneStrategy()),
                    onBack = {},
                    entryProvider = entryProvider {
                        entry<DryToastRoute.Home> {}
                        entry<DryToastRoute.Settings>(metadata = SettingsTwoPaneSceneStrategy.masterMetadata()) {
                            DryToastSettingsScreen(
                                uiState = uiState,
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
                        entry<DryToastRoute.Profiles>(
                            metadata = SettingsTwoPaneSceneStrategy.detailMetadata(SettingsDetailSection.PROFILES),
                        ) {
                            ProfilesScreen(
                                profiles = uiState.customProfiles,
                                savedTriggers = uiState.savedTriggers,
                                onSaveProfile = {},
                                onDeleteProfile = {},
                                onReorderProfiles = {},
                                onConfigureProfileApps = {},
                                onBack = {},
                            )
                        }
                    },
                )
            }
        }
        capturePlayAsset(
            "tablet-10in/02_settings_master_detail_2560x1600.png",
            expectedWidth = 2560,
            expectedHeight = 1600,
        )
    }

    @Test
    @Config(sdk = [34], qualifiers = "w720dp-h720dp-xxhdpi")
    fun playStore_foldable_01_homeUnfolded1x1() {
        composeTestRule.setContent {
            DryToastTheme {
                DryToastHomeCanvas(
                    timeText = "10:09",
                    dateText = "Monday, November 2",
                    statusText = "REST 48M  ·  2 UNLOCKS",
                    activeProfiles = persistentListOf(sampleProfiles[0]),
                ) {
                    Spacer(modifier = Modifier.height(24.dp))
                    DryToastSearchSurface(
                        query = "",
                        onQueryChange = {},
                        results = persistentListOf(),
                        onItemClick = {},
                        quickActions = quickActions,
                    )
                }
            }
        }
        capturePlayAsset(
            "foldable/01_home_unfolded_1x1_2160x2160.png",
            expectedWidth = 2160,
            expectedHeight = 2160,
        )
    }

    @Test
    @Config(sdk = [34], qualifiers = "w840dp-h630dp-xxhdpi")
    fun playStore_foldable_02_settingsUnfolded4x3() {
        val uiState = sampleSettingsUiState()
        composeTestRule.setContent {
            val backStack = remember {
                mutableStateListOf<DryToastRoute>(DryToastRoute.Home, DryToastRoute.Settings)
            }
            val twoPaneStrategy = rememberSettingsTwoPaneSceneStrategy<DryToastRoute>(isExpanded = true) {
                ConfigureAppsScreen(
                    availableApps = sampleApps,
                    initialAssignments = baseAssignments,
                    defaultFriction = FrictionChoice.TYPED_INTENTION,
                    onSave = {},
                    onBack = {},
                )
            }
            DryToastTheme {
                NavDisplay(
                    backStack = backStack,
                    sceneStrategies = listOf(twoPaneStrategy, SinglePaneSceneStrategy()),
                    onBack = {},
                    entryProvider = entryProvider {
                        entry<DryToastRoute.Home> {}
                        entry<DryToastRoute.Settings>(metadata = SettingsTwoPaneSceneStrategy.masterMetadata()) {
                            DryToastSettingsScreen(
                                uiState = uiState,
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
                    },
                )
            }
        }
        capturePlayAsset(
            "foldable/02_settings_unfolded_4x3_2520x1890.png",
            expectedWidth = 2520,
            expectedHeight = 1890,
        )
    }

    @Test
    @Config(sdk = [34], qualifiers = "w400dp-h640dp-xxhdpi")
    fun playStore_foldable_03_outerFolded10x16() {
        val results = sampleSearchResults()
        composeTestRule.setContent {
            DryToastTheme {
                DryToastHomeCanvas(
                    timeText = "10:09",
                    dateText = "Monday, November 2",
                    statusText = "REST 48M  ·  2 UNLOCKS",
                    activeProfiles = persistentListOf(sampleProfiles[0]),
                    showDialerIcon = false,
                    showHelpIcon = false,
                ) {
                    Spacer(modifier = Modifier.height(24.dp))
                    DryToastSearchSurface(
                        query = "ch",
                        onQueryChange = {},
                        results = results,
                        onItemClick = {},
                    )
                }
            }
        }
        capturePlayAsset(
            "foldable/03_home_search_outer_10x16_1200x1920.png",
            expectedWidth = 1200,
            expectedHeight = 1920,
        )
    }

    @Test
    @Config(sdk = [34], qualifiers = "w720dp-h720dp-xxhdpi")
    fun playStore_foldable_04_profilesUnfolded1x1() {
        val uiState = sampleSettingsUiState()
        composeTestRule.setContent {
            DryToastTheme {
                ProfilesScreen(
                    profiles = uiState.customProfiles,
                    savedTriggers = uiState.savedTriggers,
                    onSaveProfile = {},
                    onDeleteProfile = {},
                    onReorderProfiles = {},
                    onConfigureProfileApps = {},
                    onBack = {},
                )
            }
        }
        capturePlayAsset(
            "foldable/04_profiles_unfolded_1x1_2160x2160.png",
            expectedWidth = 2160,
            expectedHeight = 2160,
        )
    }

    private fun sampleSearchResults() = persistentListOf(
        SearchResult(
            item = SearchItem.App(
                component = chromeKey,
                label = "Chrome",
                accessState = AppAccessState.Guarded(FrictionPolicy.TypedIntention),
            ),
            score = 100,
            matchType = MatchType.PREFIX,
        ),
        SearchResult(
            item = SearchItem.App(
                component = clockKey,
                label = "Clock",
                accessState = AppAccessState.Direct,
            ),
            score = 60,
            matchType = MatchType.SUBSEQUENCE,
        ),
    )

    private fun sampleSettingsUiState(): SettingsUiState = SettingsUiState(
        general = GeneralSettings(
            showUnlocks = true,
            showRest = true,
            requireFullTypingOfGuardedApps = false,
        ),
        baseProfile = BaseProfileSettings(
            defaultFriction = FrictionChoice.TYPED_INTENTION,
            quickActions = listOf(
                InstalledApp(chromeKey, "Chrome"),
                InstalledApp(clockKey, "Clock"),
            ),
            appAssignments = baseAssignments,
        ),
        customProfiles = sampleProfiles,
        savedTriggers = persistentListOf(workTrigger, bedtimeTrigger),
        availableApps = sampleApps,
        isLoading = false,
    )
}
