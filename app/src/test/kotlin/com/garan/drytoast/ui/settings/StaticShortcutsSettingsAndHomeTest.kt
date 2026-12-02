package com.garan.drytoast.ui.settings

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.garan.drytoast.core.model.AppAssignment
import com.garan.drytoast.core.model.AppShortcut
import com.garan.drytoast.core.model.BaseProfileSettings
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.DryToastSettings
import com.garan.drytoast.core.model.FrictionChoice
import com.garan.drytoast.core.model.InstalledApp
import com.garan.drytoast.core.port.NoOpHapticEngine
import com.garan.drytoast.core.port.PackageChangeEvent
import com.garan.drytoast.core.port.PackageIndexSource
import com.garan.drytoast.ui.home.DryToastHomeScreen
import com.garan.drytoast.ui.launcher.AppLauncher
import com.garan.drytoast.ui.search.SEARCH_PLACEHOLDER_TEST_TAG
import com.garan.drytoast.ui.search.SearchViewModel
import com.garan.drytoast.ui.theme.DryToastTheme
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StaticShortcutsSettingsAndHomeTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val calendarComp = ComponentKey("com.example.calendar", "MainActivity", 0L)
    private val socialComp = ComponentKey("com.example.social", "MainActivity", 0L)
    private val calendarApp = InstalledApp(calendarComp, "Calendar")
    private val socialApp = InstalledApp(socialComp, "Social Feed")
    private val newEventShortcut = AppShortcut(calendarComp, "new_event", "New event", "Calendar")
    private val newPostShortcut = AppShortcut(socialComp, "new_post", "New post", "Social Feed")

    private val indexSource = object : PackageIndexSource {
        override suspend fun getInstalledApps(): List<InstalledApp> = listOf(calendarApp, socialApp)
        override suspend fun getStaticShortcuts(): List<AppShortcut> = listOf(newEventShortcut, newPostShortcut)
        override fun observePackageChanges(): Flow<PackageChangeEvent> = emptyFlow()
    }

    @Test
    fun configureAppsScreen_excludesStaticShortcutsFromAppRulesList() {
        val vmStore = ViewModelStore()
        try {
            val repo = FakeSettingsRepository()
            val settingsVm = ViewModelProvider(
                vmStore,
                object : ViewModelProvider.Factory {
                    @Suppress("UNCHECKED_CAST")
                    override fun <T : ViewModel> create(modelClass: Class<T>): T = SettingsViewModel(
                        packageIndexSource = indexSource,
                        settingsRepository = repo,
                        dialerPackageResolver = { "com.android.dialer" },
                        ioDispatcher = Dispatchers.Unconfined,
                    ) as T
                },
            )[SettingsViewModel::class.java]
            settingsVm.ensureLoaded()

            assertThat(settingsVm.uiState.value.availableApps).containsExactly(calendarApp, socialApp)
            composeRule.setContent {
                val state by settingsVm.uiState.collectAsStateWithLifecycle()
                DryToastTheme {
                    ConfigureAppsRoute(
                        profileId = null,
                        settingsUiState = state,
                        settingsViewModel = settingsVm,
                        hapticEngine = NoOpHapticEngine,
                        baseConfigureAppsFilter = AppListFilter.ALL,
                        onBaseConfigureAppsFilterChange = {},
                        baseConfigureAppsExpandedAppId = null,
                        onBaseConfigureAppsExpandedAppIdChange = {},
                        onBack = {},
                    )
                }
            }
            composeRule.onNodeWithText("Calendar").assertIsDisplayed()
            composeRule.onNodeWithText("Social Feed").assertIsDisplayed()
            assertThat(composeRule.onAllNodes(hasText("New event")).fetchSemanticsNodes()).isEmpty()
            assertThat(composeRule.onAllNodes(hasText("New post")).fetchSemanticsNodes()).isEmpty()
        } finally {
            vmStore.clear()
        }
    }

    @Test
    fun settingsRoute_togglesShowAppShortcutsAndPinsShortcutAlongsideParentApp() {
        val vmStore = ViewModelStore()
        try {
            val repo = FakeSettingsRepository(
                DryToastSettings(
                    baseProfile = BaseProfileSettings(quickActions = listOf(calendarApp)),
                ),
            )
            val settingsVm = ViewModelProvider(
                vmStore,
                object : ViewModelProvider.Factory {
                    @Suppress("UNCHECKED_CAST")
                    override fun <T : ViewModel> create(modelClass: Class<T>): T = SettingsViewModel(
                        packageIndexSource = indexSource,
                        settingsRepository = repo,
                        dialerPackageResolver = { "com.android.dialer" },
                        ioDispatcher = Dispatchers.Unconfined,
                    ) as T
                },
            )[SettingsViewModel::class.java]
            settingsVm.ensureLoaded()

            composeRule.setContent {
                val state by settingsVm.uiState.collectAsStateWithLifecycle()
                DryToastTheme {
                    SettingsRoute(
                        settingsUiState = state,
                        settingsViewModel = settingsVm,
                        onBack = {},
                        onNavigateToConfigureApps = {},
                        onNavigateToProfiles = {},
                        onNavigateToHardenedMode = {},
                        onNavigateToBreakGlass = {},
                        onApplyPureBlackWallpaperAsync = { true },
                        onSendFeedback = {},
                    )
                }
            }
            composeRule.waitForIdle()

            // Open Add Quick Action sheet: Calendar is already pinned, yet Calendar's "New event" shortcut IS eligible!
            val expectedShortcutQuickAction = newEventShortcut.toQuickActionApp()
            composeRule.onNodeWithTag(SettingsTestTags.ADD_QUICK_ACTION).performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("add_quick_action_item_${expectedShortcutQuickAction.quickActionKey}")
                .assertIsDisplayed()
                .performSemanticsAction(SemanticsActions.OnClick)
            composeRule.waitForIdle()

            assertThat(runBlocking { repo.getSettings().baseProfile.quickActions })
                .containsExactly(calendarApp, expectedShortcutQuickAction)
                .inOrder()

            // Scroll to Show app shortcuts in search toggle -> defaults ON -> toggle OFF
            composeRule.onNodeWithTag(SettingsTestTags.SETTINGS_LIST)
                .performScrollToNode(hasTestTag(SettingsTestTags.TOGGLE_SHOW_APP_SHORTCUTS))
            composeRule.onNodeWithTag(SettingsTestTags.TOGGLE_SHOW_APP_SHORTCUTS)
                .assertIsDisplayed()
                .assertIsOn()
                .performClick()
            composeRule.waitForIdle()

            composeRule.onNodeWithTag(SettingsTestTags.TOGGLE_SHOW_APP_SHORTCUTS).assertIsOff()
            assertThat(runBlocking { repo.getSettings().general.showAppShortcutsInSearch }).isFalse()
        } finally {
            vmStore.clear()
        }
    }

    @Test
    fun homeScreen_launchesDirectShortcutAndGatesGuardedShortcutBehindParentAppFrictionEndToEnd() {
        val vmStore = ViewModelStore()
        try {
            val repo = FakeSettingsRepository(
                DryToastSettings(
                    baseProfile = BaseProfileSettings(
                        defaultFriction = FrictionChoice.DRAG_SORT,
                        appAssignments = mapOf(socialComp to AppAssignment.Guarded(FrictionChoice.TYPED_INTENTION)),
                    ),
                ),
            )
            val searchVm = ViewModelProvider(
                vmStore,
                object : ViewModelProvider.Factory {
                    @Suppress("UNCHECKED_CAST")
                    override fun <T : ViewModel> create(modelClass: Class<T>): T = SearchViewModel(
                        packageIndexSource = indexSource,
                        settingsRepository = repo,
                        ioDispatcher = Dispatchers.Unconfined,
                    ) as T
                },
            )[SearchViewModel::class.java]

            val launchedShortcuts = mutableListOf<Pair<ComponentKey, String>>()
            val fakeLauncher = object : AppLauncher {
                override fun launchApp(component: ComponentKey): Boolean = true
                override fun launchShortcut(parentComponent: ComponentKey, shortcutId: String): Boolean {
                    launchedShortcuts.add(parentComponent to shortcutId)
                    return true
                }
                override fun openAppInfo(component: ComponentKey): Boolean = true
            }

            composeRule.setContent {
                DryToastTheme {
                    DryToastHomeScreen(
                        viewModel = searchVm,
                        appLauncher = fakeLauncher,
                    )
                }
            }

            // 1. Direct shortcut ("New event") launches immediately via AppLauncher.launchShortcut
            composeRule.onNodeWithTag(SEARCH_PLACEHOLDER_TEST_TAG).performClick()
            composeRule.runOnIdle { searchVm.onQueryChanged("new") }
            composeRule.waitForIdle()

            composeRule.onNodeWithText("New event").performClick()
            composeRule.waitForIdle()
            assertThat(launchedShortcuts).containsExactly(calendarComp to "new_event")

            // 2. Guarded shortcut ("New post") opens Typed Intention checkpoint for parent app "Social Feed",
            // and completing the phrase dispatches launchShortcut(socialComp, "new_post")!
            composeRule.onNodeWithTag(SEARCH_PLACEHOLDER_TEST_TAG).performClick()
            composeRule.runOnIdle { searchVm.onQueryChanged("new") }
            composeRule.waitForIdle()

            composeRule.onNodeWithText("New post").performClick()
            composeRule.waitForIdle()
            assertThat(launchedShortcuts).hasSize(1)
            assertThat(searchVm.uiState.value.activeFriction?.app?.label).isEqualTo("Social Feed")
            assertThat(searchVm.uiState.value.activeFriction?.shortcutId).isEqualTo("new_post")

            val targetPhrase = composeRule
                .onNodeWithTag("typed_intention_phrase", useUnmergedTree = true)
                .fetchSemanticsNode()
                .config[SemanticsProperties.Text]
                .joinToString("") { it.text }
            for (ch in targetPhrase) {
                composeRule.onNode(hasSetTextAction()).performTextInput(ch.toString())
            }
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Open").performClick()
            composeRule.waitForIdle()

            assertThat(launchedShortcuts).containsExactly(
                calendarComp to "new_event",
                socialComp to "new_post",
            ).inOrder()
        } finally {
            vmStore.clear()
        }
    }
}
