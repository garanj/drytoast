package com.garan.drytoast.ui.navigation

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import com.garan.drytoast.DEEP_LINK_DISABLE_HARDENED
import com.garan.drytoast.DEEP_LINK_SETTINGS_LOCK
import com.garan.drytoast.core.model.AppAssignment
import com.garan.drytoast.core.model.BaseProfileSettings
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.CustomProfile
import com.garan.drytoast.core.model.GeoTrigger
import com.garan.drytoast.core.model.InstalledApp
import com.garan.drytoast.core.model.LocationFix
import com.garan.drytoast.core.model.ProfileTrigger
import com.garan.drytoast.core.model.SavedTrigger
import com.garan.drytoast.core.model.TriggerRule
import com.garan.drytoast.core.port.AppAccessController
import com.garan.drytoast.core.port.LocationSource
import com.garan.drytoast.core.port.LocationTelemetry
import com.garan.drytoast.core.port.NoOpScheduleAlarmScheduler
import com.garan.drytoast.core.port.PackageChangeEvent
import com.garan.drytoast.core.port.PackageIndexSource
import com.garan.drytoast.core.port.ProfileCapabilityChecker
import com.garan.drytoast.ui.home.HOME_CANVAS_CONTENT_TEST_TAG
import com.garan.drytoast.ui.launcher.AppLauncher
import com.garan.drytoast.ui.search.SearchViewModel
import com.garan.drytoast.ui.settings.FakeSettingsRepository
import com.garan.drytoast.ui.settings.HardenedModeTestTags
import com.garan.drytoast.ui.settings.ProfilesTestTags
import com.garan.drytoast.ui.settings.SettingsTestTags
import com.garan.drytoast.ui.settings.SettingsViewModel
import com.garan.drytoast.ui.theme.DryToastTheme
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class DryToastNavHostIsolationTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var vmStore: ViewModelStore

    @Before
    fun setUp() {
        vmStore = ViewModelStore()
    }

    @After
    fun tearDown() {
        vmStore.clear()
    }

    private class CountingLocationSource : LocationSource {
        val mutableLocation = MutableStateFlow<LocationFix?>(null)
        val mutableTelemetry = MutableStateFlow(LocationTelemetry())
        override val currentLocation get() = mutableLocation
        override val telemetry get() = mutableTelemetry
        override suspend fun refreshLocation(): LocationFix? = mutableLocation.value
    }

    @Test
    fun navHost_scopesLocationFlowSubscriptionToProfilesEntryAndHandlesDeepLinkAndHomeReset() {
        val sampleApps = listOf(
            InstalledApp(ComponentKey("com.example.alpha", "MainActivity"), "Alpha"),
            InstalledApp(ComponentKey("com.example.beta", "MainActivity"), "Beta"),
        )
        val fakeSettings = FakeSettingsRepository()
        val geoTrigger = SavedTrigger(
            id = "office-geo",
            name = "Office",
            trigger = ProfileTrigger.Geo(GeoTrigger(latitude = 51.5074, longitude = -0.1278, radiusMeters = 250)),
        )
        runBlocking {
            fakeSettings.transformGeneralSettings {
                it.copy(hasCompletedOnboarding = true)
            }
            fakeSettings.updateBaseProfile(
                BaseProfileSettings(
                    appAssignments = mapOf(sampleApps[0].component to AppAssignment.Blocked),
                ),
            )
            fakeSettings.saveTrigger(geoTrigger)
            fakeSettings.updateCustomProfiles(
                listOf(
                    CustomProfile(
                        id = "work",
                        name = "Work",
                        priority = 0,
                        enabled = true,
                        activationRules = listOf(TriggerRule(listOf(geoTrigger.id))),
                    ),
                ),
            )
        }

        val locationSource = CountingLocationSource()
        val packageSource = object : PackageIndexSource {
            override suspend fun getInstalledApps(): List<InstalledApp> = sampleApps
            override fun observePackageChanges(): Flow<PackageChangeEvent> = MutableSharedFlow()
        }

        val provider = ViewModelProvider(
            vmStore,
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T = when {
                    modelClass.isAssignableFrom(SearchViewModel::class.java) -> SearchViewModel(
                        packageIndexSource = packageSource,
                        settingsRepository = fakeSettings,
                        capabilityChecker = ProfileCapabilityChecker { true },
                        locationSource = locationSource,
                        scheduleAlarmScheduler = NoOpScheduleAlarmScheduler,
                    ) as T
                    modelClass.isAssignableFrom(SettingsViewModel::class.java) -> SettingsViewModel(
                        packageIndexSource = packageSource,
                        settingsRepository = fakeSettings,
                        dialerPackageResolver = { "com.android.dialer" },
                    ) as T
                    else -> error("Unexpected ViewModel: $modelClass")
                }
            },
        )
        val searchViewModel = provider[SearchViewModel::class.java]
        val settingsViewModel = provider[SettingsViewModel::class.java]

        val isDefaultLauncherFlow = MutableStateFlow(true)
        var resetCounter by mutableIntStateOf(0)
        var pendingDeepLink by mutableStateOf<String?>(null)
        var deepLinkConsumedCount = 0

        composeTestRule.setContent {
            DryToastTheme {
                DryToastNavHost(
                    searchViewModel = searchViewModel,
                    settingsViewModel = settingsViewModel,
                    appLauncher = object : AppLauncher {
                        override fun launchApp(component: ComponentKey): Boolean = true
                        override fun openAppInfo(component: ComponentKey): Boolean = true
                    },
                    locationSource = locationSource,
                    isDefaultLauncherInitial = true,
                    isDefaultLauncherFlow = isDefaultLauncherFlow,
                    isPendingOnboardingRoleRequest = { false },
                    hostActions = MainActivityHostActions(),
                    resetTrigger = resetCounter,
                    pendingDeepLink = pendingDeepLink,
                    onConsumeDeepLink = {
                        deepLinkConsumedCount++
                        pendingDeepLink = null
                    },
                )
            }
        }
        composeTestRule.waitForIdle()

        // 1. On Home: telemetry StateFlow has ZERO UI collectors because only ProfilesScreen subscribes to it!
        composeTestRule.onNodeWithTag(HOME_CANVAS_CONTENT_TEST_TAG).assertIsDisplayed()
        assertThat(locationSource.mutableTelemetry.subscriptionCount.value).isEqualTo(0)

        // Emit rapid location/telemetry ticks while on Home -> Home remains displayed & telemetry stays uncollected
        locationSource.mutableLocation.value = LocationFix(51.5074, -0.1278)
        locationSource.mutableTelemetry.value = LocationTelemetry(activeChecksLastHour = 3, activeChecksLast24h = 9)
        composeTestRule.waitForIdle()
        assertThat(locationSource.mutableTelemetry.subscriptionCount.value).isEqualTo(0)

        // 2. Push SettingsLock via pendingDeepLink -> consumes deep link and shows SettingsLockScreen
        composeTestRule.runOnIdle {
            pendingDeepLink = DEEP_LINK_SETTINGS_LOCK
        }
        composeTestRule.waitForIdle()
        assertThat(deepLinkConsumedCount).isEqualTo(1)
        composeTestRule.onNodeWithTag(HardenedModeTestTags.SETTINGS_LOCK_SCREEN_ROOT).assertIsDisplayed()

        // 3. Increment resetTrigger (pressing Home button) -> collapses back stack to Home
        composeTestRule.runOnIdle {
            resetCounter++
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(HOME_CANVAS_CONTENT_TEST_TAG).assertIsDisplayed()

        // 4. Open Settings via `settings` action -> navigate to Profiles -> telemetry collector attaches (1)
        composeTestRule.runOnIdle {
            searchViewModel.updateActions(
                listOf(
                    com.garan.drytoast.core.search.ActionCandidate(
                        id = "settings",
                        label = "Dry Toast Settings",
                        shortcutKeyword = "settings",
                    ),
                ),
            )
            searchViewModel.activateSearch()
            searchViewModel.onQueryChanged("settings")
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Dry Toast Settings").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(SettingsTestTags.NAV_PROFILES).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(ProfilesTestTags.PROFILES_LIST).assertIsDisplayed()
        assertThat(locationSource.mutableTelemetry.subscriptionCount.value).isEqualTo(1)

        // Pop Profiles -> Settings -> telemetry collector detaches back to 0!
        composeTestRule.onNodeWithContentDescription("Back").performClick()
        composeTestRule.waitForIdle()
        assertThat(locationSource.mutableTelemetry.subscriptionCount.value).isEqualTo(0)

        // 5. Verify ConfigureAppsRoute preserves baseConfigureAppsFilter within Settings hierarchy
        composeTestRule.onNodeWithTag(SettingsTestTags.NAV_CONFIGURE_APPS).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("BLOCKED (1)").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Alpha").assertIsDisplayed()

        // Pop back to Settings and re-open ConfigureApps -> BLOCKED filter is still active
        composeTestRule.onNodeWithContentDescription("Go back").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(SettingsTestTags.NAV_CONFIGURE_APPS).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Alpha").assertIsDisplayed()
    }

    @Test
    fun navHost_singlePaneToTwoPaneTransitionThenStateRestoration_preservesOpenTriggerEditorDraft() {
        val fakeSettings = FakeSettingsRepository()
        runBlocking {
            fakeSettings.transformGeneralSettings { it.copy(hasCompletedOnboarding = true) }
        }
        val locationSource = CountingLocationSource()
        val packageSource = object : PackageIndexSource {
            override suspend fun getInstalledApps(): List<InstalledApp> = emptyList()
            override fun observePackageChanges(): Flow<PackageChangeEvent> = MutableSharedFlow()
        }
        val searchViewModel = ViewModelProvider(
            vmStore,
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T = SearchViewModel(
                    packageIndexSource = packageSource,
                    settingsRepository = fakeSettings,
                    ioDispatcher = kotlinx.coroutines.Dispatchers.Unconfined,
                    actions = listOf(
                        com.garan.drytoast.core.search.ActionCandidate("settings", "Dry Toast Settings", "settings"),
                    ),
                ) as T
            },
        )[SearchViewModel::class.java]
        val settingsViewModel = ViewModelProvider(
            vmStore,
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T = SettingsViewModel(
                    packageIndexSource = packageSource,
                    settingsRepository = fakeSettings,
                    dialerPackageResolver = { "com.android.dialer" },
                    ioDispatcher = kotlinx.coroutines.Dispatchers.Unconfined,
                ) as T
            },
        )[SettingsViewModel::class.java]

        val isDefaultFlow = MutableStateFlow(true)
        var viewportWidth by mutableStateOf(411.dp)
        val restorationTester = StateRestorationTester(composeTestRule)

        restorationTester.setContent {
            DryToastTheme {
                DryToastNavHost(
                    modifier = Modifier.width(viewportWidth).height(800.dp),
                    searchViewModel = searchViewModel,
                    settingsViewModel = settingsViewModel,
                    appLauncher = object : AppLauncher {
                        override fun launchApp(component: ComponentKey): Boolean = true
                        override fun openAppInfo(component: ComponentKey): Boolean = true
                    },
                    locationSource = locationSource,
                    isDefaultLauncherInitial = true,
                    isDefaultLauncherFlow = isDefaultFlow,
                    isPendingOnboardingRoleRequest = { false },
                    hostActions = MainActivityHostActions(),
                    resetTrigger = 0,
                    pendingDeepLink = null,
                    onConsumeDeepLink = {},
                )
            }
        }

        composeTestRule.runOnIdle {
            searchViewModel.activateSearch()
            searchViewModel.onQueryChanged("settings")
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Dry Toast Settings").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(SettingsTestTags.NAV_PROFILES).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(ProfilesTestTags.TAB_TRIGGERS)
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(ProfilesTestTags.ADD_TRIGGER_BUTTON)
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(ProfilesTestTags.TRIGGER_EDITOR_NAME_INPUT)
            .assertIsDisplayed()

        // Simulate wm size expanding viewport first (<600dp -> >=600dp), letting SinglePaneScene finish exiting
        // AnimatedContent, and THEN Activity recreation (wm density)!
        viewportWidth = 840.dp
        composeTestRule.waitForIdle()

        restorationTester.emulateSavedInstanceStateRestore()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(ProfilesTestTags.TRIGGER_EDITOR_NAME_INPUT)
            .assertIsDisplayed()
    }

    @Test
    fun navHost_coldMountWithSettingsLockedAndDisableDeepLink_doesNotPopDisableScreen() {
        val fakeSettings = FakeSettingsRepository()
        runBlocking {
            fakeSettings.transformGeneralSettings { it.copy(hasCompletedOnboarding = true) }
            fakeSettings.setSettingsLocked(true)
        }
        val deviceOwnerFlow = MutableStateFlow(true)
        val fakeDpcController = object : AppAccessController {
            override val isDeviceOwnerFlow = deviceOwnerFlow
            override fun isDeviceOwner(): Boolean = deviceOwnerFlow.value
        }
        val packageSource = object : PackageIndexSource {
            override suspend fun getInstalledApps(): List<InstalledApp> = emptyList()
            override fun observePackageChanges(): Flow<PackageChangeEvent> = MutableSharedFlow()
        }

        val provider = ViewModelProvider(
            vmStore,
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T = when {
                    modelClass.isAssignableFrom(SearchViewModel::class.java) -> SearchViewModel(
                        packageIndexSource = packageSource,
                        settingsRepository = fakeSettings,
                        capabilityChecker = ProfileCapabilityChecker { true },
                        scheduleAlarmScheduler = NoOpScheduleAlarmScheduler,
                        appAccessController = fakeDpcController,
                    ) as T
                    modelClass.isAssignableFrom(SettingsViewModel::class.java) -> SettingsViewModel(
                        packageIndexSource = packageSource,
                        settingsRepository = fakeSettings,
                        dialerPackageResolver = { "com.android.dialer" },
                        appAccessController = fakeDpcController,
                    ) as T
                    else -> error("Unexpected ViewModel: $modelClass")
                }
            },
        )
        val searchViewModel = provider[SearchViewModel::class.java]
        val settingsViewModel = provider[SettingsViewModel::class.java]

        var lockedToastCount = 0
        var pendingDeepLink by mutableStateOf<String?>(DEEP_LINK_DISABLE_HARDENED)

        composeTestRule.setContent {
            DryToastTheme {
                DryToastNavHost(
                    searchViewModel = searchViewModel,
                    settingsViewModel = settingsViewModel,
                    appLauncher = object : AppLauncher {
                        override fun launchApp(component: ComponentKey): Boolean = true
                        override fun openAppInfo(component: ComponentKey): Boolean = true
                    },
                    locationSource = CountingLocationSource(),
                    isDefaultLauncherInitial = true,
                    isDefaultLauncherFlow = MutableStateFlow(true),
                    isPendingOnboardingRoleRequest = { false },
                    hostActions = MainActivityHostActions(
                        onShowSettingsLockedToast = { lockedToastCount++ },
                    ),
                    pendingDeepLink = pendingDeepLink,
                    onConsumeDeepLink = { pendingDeepLink = null },
                )
            }
        }
        composeTestRule.waitForIdle()

        assertThat(pendingDeepLink).isNull()
        assertThat(lockedToastCount).isEqualTo(0)
        composeTestRule.onNodeWithTag(HardenedModeTestTags.DISABLE_SCREEN_ROOT).assertIsDisplayed()
        composeTestRule.onNodeWithTag(HardenedModeTestTags.CHALLENGE_CODE_VALUE).assertIsDisplayed()
    }
}
