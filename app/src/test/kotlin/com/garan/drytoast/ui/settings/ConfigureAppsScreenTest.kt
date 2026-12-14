package com.garan.drytoast.ui.settings

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import com.garan.drytoast.core.model.AppAssignment
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.FrictionChoice
import com.garan.drytoast.core.model.InstalledApp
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
class ConfigureAppsScreenTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val chromeKey = ComponentKey("com.android.chrome", "Main")
    private val clockKey = ComponentKey("com.google.android.deskclock", "DeskClock")
    private val socialKey = ComponentKey("com.instagram.android", "MainActivity")

    private val apps = persistentListOf(
        InstalledApp(chromeKey, "Chrome"),
        InstalledApp(clockKey, "Clock"),
        InstalledApp(socialKey, "Instagram"),
    )

    @Test
    fun initialCountsAndAppsDisplayedCorrectly() {
        val initial = mapOf(
            chromeKey to AppAssignment.Guarded(),
            socialKey to AppAssignment.Blocked,
        )

        composeTestRule.setContent {
            DryToastTheme {
                ConfigureAppsScreen(
                    availableApps = apps,
                    initialAssignments = initial,
                    defaultFriction = FrictionChoice.TYPED_INTENTION,
                    onSave = {},
                    onBack = {},
                )
            }
        }

        // Header counts
        composeTestRule.onNodeWithText("ALL (3)").assertIsDisplayed()
        composeTestRule.onNodeWithText("BLOCKED (1)").assertIsDisplayed()
        composeTestRule.onNodeWithText("GUARDED (1)").assertIsDisplayed()
        composeTestRule.onNodeWithText("ALLOW (1)").assertIsDisplayed()

        // All 3 apps visible in ALL filter
        composeTestRule.onNodeWithText("Chrome").assertIsDisplayed()
        composeTestRule.onNodeWithText("Clock").assertIsDisplayed()
        composeTestRule.onNodeWithText("Instagram").assertIsDisplayed()
    }

    @Test
    fun customProfileModeDisplaysAllAppNamesAndOverrideControls() {
        val initial = mapOf(
            chromeKey to AppAssignment.Standard,
            socialKey to AppAssignment.Blocked,
        )

        composeTestRule.setContent {
            DryToastTheme {
                ConfigureAppsScreen(
                    availableApps = apps,
                    initialAssignments = initial,
                    defaultFriction = FrictionChoice.TYPED_INTENTION,
                    onSave = {},
                    onBack = {},
                    isCustomProfile = true,
                    customProfileName = "Deep Work Overrides",
                )
            }
        }

        composeTestRule.onNodeWithText("Deep Work Overrides").assertIsDisplayed()
        composeTestRule.onNodeWithText("DEFAULT (1)").assertIsDisplayed()
        composeTestRule.onNodeWithText("Chrome").assertIsDisplayed()
        composeTestRule.onNodeWithText("Clock").assertIsDisplayed()
        composeTestRule.onNodeWithTag("configure_apps_list").performScrollToNode(hasText("Instagram"))
        composeTestRule.onNodeWithText("Instagram").assertIsDisplayed()
    }

    @Test
    fun customProfileMode_defaultRuleSelector_updatesRuleAndDescription() {
        var selectedRule by mutableStateOf(com.garan.drytoast.core.model.ProfileDefaultRule.FALLTHROUGH)
        composeTestRule.setContent {
            DryToastTheme {
                ConfigureAppsScreen(
                    availableApps = apps,
                    initialAssignments = emptyMap(),
                    defaultFriction = FrictionChoice.TYPED_INTENTION,
                    onSave = {},
                    onBack = {},
                    isCustomProfile = true,
                    customProfileName = "Bedtime",
                    profileDefaultRule = selectedRule,
                    onUpdateProfileDefaultRule = { selectedRule = it },
                )
            }
        }

        composeTestRule.onNodeWithTag("profile_default_rule_BLOCK_ALL").performClick()
        composeTestRule.waitForIdle()
        assertThat(selectedRule).isEqualTo(com.garan.drytoast.core.model.ProfileDefaultRule.BLOCK_ALL)
        composeTestRule.onNodeWithText("Unspecified apps are blocked (your phone dialer is always allowed).")
            .assertIsDisplayed()

        composeTestRule.onNodeWithTag("profile_default_rule_ALLOW_ALL").performClick()
        composeTestRule.waitForIdle()
        assertThat(selectedRule).isEqualTo(com.garan.drytoast.core.model.ProfileDefaultRule.ALLOW_ALL)

        composeTestRule.onNodeWithTag("profile_default_rule_GUARD_ALL").performClick()
        composeTestRule.waitForIdle()
        assertThat(selectedRule).isEqualTo(com.garan.drytoast.core.model.ProfileDefaultRule.GUARD_ALL)
    }

    @Test
    fun filterHeaderFiltersAppsList() {
        val initial = mapOf(
            chromeKey to AppAssignment.Guarded(),
            socialKey to AppAssignment.Blocked,
        )

        composeTestRule.setContent {
            DryToastTheme {
                ConfigureAppsScreen(
                    availableApps = apps,
                    initialAssignments = initial,
                    defaultFriction = FrictionChoice.TYPED_INTENTION,
                    onSave = {},
                    onBack = {},
                )
            }
        }

        // Click BLOCKED filter
        composeTestRule.onNodeWithText("BLOCKED (1)").performClick()
        composeTestRule.onNodeWithText("Instagram").assertIsDisplayed()
        composeTestRule.onNodeWithText("Chrome").assertDoesNotExist()
        composeTestRule.onNodeWithText("Clock").assertDoesNotExist()

        // Click GUARDED filter
        composeTestRule.onNodeWithText("GUARDED (1)").performClick()
        composeTestRule.onNodeWithText("Chrome").assertIsDisplayed()
        composeTestRule.onNodeWithText("Instagram").assertDoesNotExist()

        // Click ALLOW filter
        composeTestRule.onNodeWithText("ALLOW (1)").performClick()
        composeTestRule.onNodeWithText("Clock").assertIsDisplayed()
        composeTestRule.onNodeWithText("Chrome").assertDoesNotExist()
    }

    @Test
    fun changingAssignmentReactivelyInvokesOnSaveCallback() {
        var savedMap: Map<ComponentKey, AppAssignment>? = null

        val initial = mapOf(
            chromeKey to AppAssignment.Guarded(),
        )

        composeTestRule.setContent {
            DryToastTheme {
                ConfigureAppsScreen(
                    availableApps = apps,
                    initialAssignments = initial,
                    defaultFriction = FrictionChoice.TYPED_INTENTION,
                    onSave = { savedMap = it },
                    onBack = {},
                )
            }
        }

        // Toggling first row (Chrome) to BLOCK immediately persists via onSave
        composeTestRule.onAllNodesWithText("BLOCK")[0].performClick()

        assertThat(savedMap).isNotNull()
        assertThat(savedMap?.get(chromeKey)).isEqualTo(AppAssignment.Blocked)
    }

    @Test
    fun filterAndExpandedGuardedApp_preserveSelectionAcrossStateRestoration() {
        val restorationTester = StateRestorationTester(composeTestRule)
        val initial = mapOf(
            chromeKey to AppAssignment.Guarded(),
            socialKey to AppAssignment.Blocked,
        )

        restorationTester.setContent {
            DryToastTheme {
                ConfigureAppsScreen(
                    availableApps = apps,
                    initialAssignments = initial,
                    defaultFriction = FrictionChoice.TYPED_INTENTION,
                    onSave = {},
                    onBack = {},
                )
            }
        }

        // Select GUARDED filter and expand Chrome's friction override drawer
        composeTestRule.onNodeWithText("GUARDED (1)").performClick()
        composeTestRule.onNodeWithTag("configure_app_row_${chromeKey.id}")
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Override friction").assertIsDisplayed()
        composeTestRule.onNodeWithText("Instagram").assertDoesNotExist()

        restorationTester.emulateSavedInstanceStateRestore()

        // Both GUARDED filter and Chrome's expanded drawer remain intact
        composeTestRule.onNodeWithText("Chrome").assertIsDisplayed()
        composeTestRule.onNodeWithText("Override friction").assertIsDisplayed()
        composeTestRule.onNodeWithText("Instagram").assertDoesNotExist()
    }

    @Test
    fun rapidSequentialTapsWithLaggedAsyncStateEmission_doNotClobberInFlightSelections() {
        var displayedAssignments by mutableStateOf<Map<ComponentKey, AppAssignment>>(emptyMap())
        val backendAssignments = LinkedHashMap<ComponentKey, AppAssignment>()

        composeTestRule.setContent {
            DryToastTheme {
                ConfigureAppsScreen(
                    availableApps = apps,
                    initialAssignments = displayedAssignments,
                    defaultFriction = FrictionChoice.TYPED_INTENTION,
                    onSave = { fullMap ->
                        backendAssignments.clear()
                        backendAssignments.putAll(fullMap)
                    },
                    onBack = {},
                    onUpdateAppAssignment = { component, assignment ->
                        if (assignment == null) {
                            backendAssignments.remove(component)
                        } else {
                            backendAssignments[component] = assignment
                        }
                    },
                )
            }
        }

        // 1. User taps BLOCK on Chrome (row 0), then immediately taps BLOCK on Clock (row 1) before async DataStore emits
        composeTestRule.onAllNodesWithText("BLOCK")[0].performClick()
        val snapshotAfterFirstTap = mapOf(chromeKey to AppAssignment.Blocked)
        composeTestRule.onAllNodesWithText("BLOCK")[1].performClick()

        // 2. First async DataStore emission arrives (containing only Chrome -> Blocked while Clock write is still in flight)
        displayedAssignments = snapshotAfterFirstTap
        composeTestRule.waitForIdle()

        // 3. User immediately taps BLOCK on Instagram (row 2) — must NOT wipe Clock from backendAssignments!
        composeTestRule.onAllNodesWithText("BLOCK")[2].performClick()
        displayedAssignments = backendAssignments.toMap()
        composeTestRule.waitForIdle()

        assertThat(backendAssignments).containsExactly(
            chromeKey,
            AppAssignment.Blocked,
            clockKey,
            AppAssignment.Blocked,
            socialKey,
            AppAssignment.Blocked,
        )
    }

    @Test
    fun guardedSubtitles_useLocalizedFrictionNamesInsteadOfRawEnumStrings() {
        val initial = mapOf(
            chromeKey to AppAssignment.Guarded(frictionOverride = null),
            clockKey to AppAssignment.Guarded(frictionOverride = FrictionChoice.DRAG_SORT),
        )

        composeTestRule.setContent {
            DryToastTheme {
                ConfigureAppsScreen(
                    availableApps = apps,
                    initialAssignments = initial,
                    defaultFriction = FrictionChoice.CARET_TRACING,
                    onSave = {},
                    onBack = {},
                )
            }
        }

        composeTestRule.onNodeWithText("GUARD · default (Toaster Timer)").assertIsDisplayed()
        composeTestRule.onNodeWithText("GUARD · Drag-to-Match (override)").assertIsDisplayed()
        composeTestRule.onNodeWithText("caret tracing", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("drag sort", substring = true).assertDoesNotExist()
    }

    @Test
    fun uninstalledAppsWithRules_renderWithPackageNameAndNotInstalledSubtitle_matchCounts_andDisappearWhenCleared() {
        val uninstalledBlockedKey = ComponentKey("com.instagram.android", "MainActivity")
        val uninstalledGuardedKey = ComponentKey("com.zhiliaoapp.musically", "MainActivity")
        // Only Chrome and Clock are currently installed on the device!
        val installedOnly = persistentListOf(
            InstalledApp(chromeKey, "Chrome"),
            InstalledApp(clockKey, "Clock"),
        )
        var assignments by mutableStateOf(
            mapOf(
                uninstalledBlockedKey to AppAssignment.Blocked,
                uninstalledGuardedKey to AppAssignment.Guarded(FrictionChoice.DRAG_SORT),
            ),
        )

        composeTestRule.setContent {
            DryToastTheme {
                ConfigureAppsScreen(
                    availableApps = installedOnly,
                    initialAssignments = assignments,
                    defaultFriction = FrictionChoice.TYPED_INTENTION,
                    onSave = { assignments = it },
                    onBack = {},
                )
            }
        }

        // 1. Header counts reflect 2 installed + 2 uninstalled tombstone rules (ALL = 4, BLOCKED = 1, GUARDED = 1, ALLOW = 2)
        composeTestRule.onNodeWithText("ALL (4)").assertIsDisplayed()
        composeTestRule.onNodeWithText("BLOCKED (1)").assertIsDisplayed()
        composeTestRule.onNodeWithText("GUARDED (1)").assertIsDisplayed()
        composeTestRule.onNodeWithText("ALLOW (2)").assertIsDisplayed()

        // 2. BLOCKED filter displays uninstalled com.instagram.android with "Not installed" subtitle
        composeTestRule.onNodeWithText("BLOCKED (1)").performClick()
        composeTestRule.onNodeWithText("com.instagram.android").assertIsDisplayed()
        composeTestRule.onNodeWithText("Not installed").assertIsDisplayed()

        // 3. Tapping ALLOW on uninstalled com.instagram.android removes the tombstone rule and row disappears
        composeTestRule.onNodeWithText("ALLOW").performClick()
        composeTestRule.waitForIdle()
        assertThat(assignments).doesNotContainKey(uninstalledBlockedKey)
        composeTestRule.onNodeWithText("com.instagram.android").assertDoesNotExist()
        composeTestRule.onNodeWithText("ALL (3)").assertIsDisplayed()
        composeTestRule.onNodeWithText("BLOCKED (0)").assertIsDisplayed()

        // 4. GUARDED filter shows uninstalled com.zhiliaoapp.musically with combined Not installed + Guarded subtitle
        composeTestRule.onNodeWithText("GUARDED (1)").performClick()
        composeTestRule.onNodeWithText("com.zhiliaoapp.musically").assertIsDisplayed()
        composeTestRule.onNodeWithText("Not installed · GUARD · Drag-to-Match (override)").assertIsDisplayed()
    }

    @Test
    fun customProfileMode_uninstalledBlockedAndAllowOverrides_renderNotInstalledAndClearOnDefault() {
        val uninstalledAllowKey = ComponentKey("com.whatsapp", "Main")
        val installedOnly = persistentListOf(InstalledApp(clockKey, "Clock"))
        var assignments by mutableStateOf<Map<ComponentKey, AppAssignment>>(
            mapOf(uninstalledAllowKey to AppAssignment.Standard),
        )

        composeTestRule.setContent {
            DryToastTheme {
                ConfigureAppsScreen(
                    availableApps = installedOnly,
                    initialAssignments = assignments,
                    defaultFriction = FrictionChoice.TYPED_INTENTION,
                    onSave = { assignments = it },
                    onBack = {},
                    isCustomProfile = true,
                    customProfileName = "Monk Mode",
                    profileDefaultRule = com.garan.drytoast.core.model.ProfileDefaultRule.BLOCK_ALL,
                )
            }
        }

        composeTestRule.onNodeWithText("ALL (2)").assertIsDisplayed()
        composeTestRule.onNodeWithText("ALLOW (1)").assertIsDisplayed()
        composeTestRule.onNodeWithText("DEFAULT (1)").assertIsDisplayed()
        composeTestRule.onNodeWithText("com.whatsapp").assertIsDisplayed()
        composeTestRule.onNodeWithText("Not installed").assertIsDisplayed()

        // Tapping DEFAULT on uninstalled com.whatsapp clears the override and removes the tombstone row
        composeTestRule.onNodeWithText("ALLOW (1)").performClick()
        composeTestRule.onNodeWithText("DEFAULT").performClick()
        composeTestRule.waitForIdle()
        assertThat(assignments).isEmpty()
        composeTestRule.onNodeWithText("com.whatsapp").assertDoesNotExist()
        composeTestRule.onNodeWithText("ALL (1)").assertIsDisplayed()
    }

    @Test
    fun reinstalledAppWithRenamedLauncherActivity_showsEffectiveRuleWithoutGhostDuplicate_andMigratesOrClearsOldKey() {
        val oldInstaKey = ComponentKey("com.instagram.android", "com.instagram.android.OldSplashActivity")
        val newInstaKey = ComponentKey("com.instagram.android", "com.instagram.android.NewMainActivity")
        val installedWithNewActivity = persistentListOf(
            InstalledApp(chromeKey, "Chrome"),
            InstalledApp(newInstaKey, "Instagram"),
        )
        var assignments by mutableStateOf<Map<ComponentKey, AppAssignment>>(
            mapOf(oldInstaKey to AppAssignment.Blocked),
        )

        composeTestRule.setContent {
            DryToastTheme {
                ConfigureAppsScreen(
                    availableApps = installedWithNewActivity,
                    initialAssignments = assignments,
                    defaultFriction = FrictionChoice.TYPED_INTENTION,
                    onSave = { assignments = it },
                    onBack = {},
                    onUpdateAppAssignment = null,
                )
            }
        }

        // 1. Must NOT render a duplicate "com.instagram.android / Not installed" row — ALL is 2, BLOCKED is 1!
        composeTestRule.onNodeWithText("ALL (2)").assertIsDisplayed()
        composeTestRule.onNodeWithText("BLOCKED (1)").assertIsDisplayed()
        composeTestRule.onNodeWithText("Not installed").assertDoesNotExist()
        composeTestRule.onNodeWithText("BLOCKED (1)").performClick()
        composeTestRule.onNodeWithText("Instagram").assertIsDisplayed()

        // 2. Switching Instagram to GUARD migrates the rule to newInstaKey and prunes oldInstaKey
        composeTestRule.onNodeWithText("GUARD").performClick()
        composeTestRule.waitForIdle()
        assertThat(assignments).doesNotContainKey(oldInstaKey)
        assertThat(assignments[newInstaKey]).isInstanceOf(AppAssignment.Guarded::class.java)

        // 3. Instagram moved out of BLOCKED (0) into GUARDED (1); switch to GUARDED filter and clear to ALLOW
        composeTestRule.onNodeWithText("BLOCKED (0)").assertIsDisplayed()
        composeTestRule.onNodeWithText("GUARDED (1)").performClick()
        composeTestRule.onNodeWithText("ALLOW").performClick()
        composeTestRule.waitForIdle()
        assertThat(assignments).isEmpty()
    }

    @Test
    fun multiActivityInstalledPackage_keepsBothInstalledActivitiesIndependent() {
        val clockMain = ComponentKey("com.google.android.deskclock", "DeskClock")
        val clockStopwatch = ComponentKey("com.google.android.deskclock", "StopwatchActivity")
        val multiActivityApps = persistentListOf(
            InstalledApp(clockMain, "Clock"),
            InstalledApp(clockStopwatch, "Stopwatch"),
        )
        var assignments by mutableStateOf<Map<ComponentKey, AppAssignment>>(
            mapOf(clockMain to AppAssignment.Blocked),
        )

        composeTestRule.setContent {
            DryToastTheme {
                ConfigureAppsScreen(
                    availableApps = multiActivityApps,
                    initialAssignments = assignments,
                    defaultFriction = FrictionChoice.TYPED_INTENTION,
                    onSave = { assignments = it },
                    onBack = {},
                )
            }
        }

        // Both installed activities in the same package remain distinct: Clock is Blocked, Stopwatch is Allowed
        composeTestRule.onNodeWithText("ALL (2)").assertIsDisplayed()
        composeTestRule.onNodeWithText("BLOCKED (1)").assertIsDisplayed()
        composeTestRule.onNodeWithText("ALLOW (1)").assertIsDisplayed()
    }

    @Test
    fun workProfileUninstalledRule_staysIsolatedFromInstalledPersonalAppWithSamePackageName() {
        val personalSlack = ComponentKey("com.slack", "com.slack.MainActivity", userSerial = 0L)
        val uninstalledWorkSlack = ComponentKey("com.slack", "com.slack.MainActivity", userSerial = 10L)
        val installedPersonalOnly = persistentListOf(
            InstalledApp(personalSlack, "Slack"),
        )
        var assignments by mutableStateOf<Map<ComponentKey, AppAssignment>>(
            mapOf(uninstalledWorkSlack to AppAssignment.Blocked),
        )

        composeTestRule.setContent {
            DryToastTheme {
                ConfigureAppsScreen(
                    availableApps = installedPersonalOnly,
                    initialAssignments = assignments,
                    defaultFriction = FrictionChoice.TYPED_INTENTION,
                    onSave = { assignments = it },
                    onBack = {},
                )
            }
        }

        // Personal Slack (#0) stays ALLOW (1); uninstalled Work Slack (#10) renders separately as BLOCKED (1)
        composeTestRule.onNodeWithText("ALL (2)").assertIsDisplayed()
        composeTestRule.onNodeWithText("BLOCKED (1)").assertIsDisplayed()
        composeTestRule.onNodeWithText("ALLOW (1)").assertIsDisplayed()

        composeTestRule.onNodeWithText("BLOCKED (1)").performClick()
        composeTestRule.onNodeWithText("com.slack").assertIsDisplayed()
        composeTestRule.onNodeWithText("Not installed").assertIsDisplayed()

        // Clearing Work Slack (#10) removes only the #10 tombstone without affecting Personal Slack (#0)
        composeTestRule.onNodeWithText("ALLOW").performClick()
        composeTestRule.waitForIdle()
        assertThat(assignments).isEmpty()
        composeTestRule.onNodeWithText("ALL (1)").assertIsDisplayed()
    }

    @Test
    fun uninstalledRows_at2xFontScaleAccessibilityLayout_renderInBothBaseAndCustomProfileBranches() {
        val uninstalledGuardedKey = ComponentKey("com.zhiliaoapp.musically", "MainActivity")
        val installedOnly = persistentListOf(InstalledApp(clockKey, "Clock"))
        var isCustom by mutableStateOf(false)

        composeTestRule.setContent {
            val baseDensity = androidx.compose.ui.platform.LocalDensity.current
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(
                    density = baseDensity.density,
                    fontScale = 2.0f,
                ),
            ) {
                DryToastTheme {
                    ConfigureAppsScreen(
                        availableApps = installedOnly,
                        initialAssignments = mapOf(
                            uninstalledGuardedKey to AppAssignment.Guarded(FrictionChoice.CARET_TRACING),
                        ),
                        defaultFriction = FrictionChoice.TYPED_INTENTION,
                        onSave = {},
                        onBack = {},
                        isCustomProfile = isCustom,
                        customProfileName = if (isCustom) "Focus" else null,
                    )
                }
            }
        }

        // 1. Base compact accessibility branch (fontScale = 2.0f)
        composeTestRule.onNodeWithText("GUARDED (1)").performClick()
        composeTestRule.onNodeWithText("com.zhiliaoapp.musically").assertIsDisplayed()
        composeTestRule.onNodeWithText("Not installed · GUARD · Toaster Timer (override)").assertIsDisplayed()

        // 2. Custom Profile compact accessibility branch (fontScale = 2.0f)
        isCustom = true
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("com.zhiliaoapp.musically").assertIsDisplayed()
        composeTestRule.onNodeWithText("Not installed · GUARD · Toaster Timer (override)").assertIsDisplayed()
    }

    @Test
    fun configureAppsRoute_withRealViewModel_atomicallyPrunesOrphanedActivityKeyThroughRepository() {
        val oldInstaKey = ComponentKey("com.instagram.android", "com.instagram.android.OldSplashActivity")
        val newInstaKey = ComponentKey("com.instagram.android", "com.instagram.android.NewMainActivity")
        val repo = FakeSettingsRepository(
            com.garan.drytoast.core.model.DryToastSettings(
                baseProfile = com.garan.drytoast.core.model.BaseProfileSettings(
                    appAssignments = mapOf(oldInstaKey to AppAssignment.Blocked),
                ),
            ),
        )
        val source = object : com.garan.drytoast.core.port.PackageIndexSource {
            override suspend fun getInstalledApps(): List<InstalledApp> = listOf(
                InstalledApp(chromeKey, "Chrome"),
                InstalledApp(newInstaKey, "Instagram"),
            )
            override fun observePackageChanges() =
                kotlinx.coroutines.flow.emptyFlow<com.garan.drytoast.core.port.PackageChangeEvent>()
        }
        val vmStore = androidx.lifecycle.ViewModelStore()
        val vm = androidx.lifecycle.ViewModelProvider(
            vmStore,
            object : androidx.lifecycle.ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T = SettingsViewModel(
                    packageIndexSource = source,
                    settingsRepository = repo,
                    dialerPackageResolver = { "com.android.dialer" },
                    ioDispatcher = kotlinx.coroutines.Dispatchers.Main.immediate,
                ) as T
            },
        )[SettingsViewModel::class.java]

        try {
            var filter by mutableStateOf(AppListFilter.BLOCKED)
            var expandedId by mutableStateOf<String?>(null)
            composeTestRule.setContent {
                val state = vm.uiState.collectAsState().value
                DryToastTheme {
                    ConfigureAppsRoute(
                        profileId = null,
                        settingsUiState = state,
                        settingsViewModel = vm,
                        hapticEngine = com.garan.drytoast.core.port.NoOpHapticEngine,
                        baseConfigureAppsFilter = filter,
                        onBaseConfigureAppsFilterChange = { filter = it },
                        baseConfigureAppsExpandedAppId = expandedId,
                        onBaseConfigureAppsExpandedAppIdChange = { expandedId = it },
                        onBack = {},
                    )
                }
            }
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithText("Instagram").assertIsDisplayed()

            // Tapping ALLOW clears oldInstaKey atomically via SettingsViewModel -> SettingsRepository
            composeTestRule.onNodeWithText("ALLOW").performClick()
            composeTestRule.waitForIdle()

            assertThat(kotlinx.coroutines.runBlocking { repo.getSettings().baseProfile.appAssignments }).isEmpty()
        } finally {
            vmStore.clear()
        }
    }

    @Test
    fun configureAppsRoute_whileDeferredEnsureLoadedInFlight_neverFlashesNotInstalledAndExcludesActiveDialer() {
        val launcherA = ComponentKey("com.multi.app", "com.multi.app.LauncherA", 0L)
        val launcherB = ComponentKey("com.multi.app", "com.multi.app.LauncherB", 0L)
        val activeDialerKey = ComponentKey("com.alt.dialer", "com.alt.dialer.DialtactsActivity", 0L)
        val repo = FakeSettingsRepository(
            com.garan.drytoast.core.model.DryToastSettings(
                baseProfile = com.garan.drytoast.core.model.BaseProfileSettings(
                    appAssignments = mapOf(
                        launcherA to AppAssignment.Blocked,
                        launcherB to AppAssignment.Guarded(),
                        activeDialerKey to AppAssignment.Blocked,
                    ),
                ),
            ),
        )
        val appsGate = kotlinx.coroutines.CompletableDeferred<List<InstalledApp>>()
        val delayedIndexSource = object : com.garan.drytoast.core.port.PackageIndexSource {
            override suspend fun getInstalledApps(): List<InstalledApp> = appsGate.await()
            override fun observePackageChanges(): kotlinx.coroutines.flow.Flow<
                com.garan.drytoast.core.port.PackageChangeEvent,
                > =
                kotlinx.coroutines.flow.emptyFlow()
        }
        val vmStore = androidx.lifecycle.ViewModelStore()
        val vm = androidx.lifecycle.ViewModelProvider(
            vmStore,
            object : androidx.lifecycle.ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T = SettingsViewModel(
                    packageIndexSource = delayedIndexSource,
                    settingsRepository = repo,
                    dialerPackageResolver = { "com.alt.dialer" },
                    ioDispatcher = kotlinx.coroutines.Dispatchers.Unconfined,
                ) as T
            },
        )[SettingsViewModel::class.java]

        try {
            composeTestRule.setContent {
                val state = vm.uiState.collectAsState().value
                DryToastTheme {
                    ConfigureAppsRoute(
                        profileId = null,
                        settingsUiState = state,
                        settingsViewModel = vm,
                        hapticEngine = com.garan.drytoast.core.port.NoOpHapticEngine,
                        baseConfigureAppsFilter = AppListFilter.ALL,
                        onBaseConfigureAppsFilterChange = {},
                        baseConfigureAppsExpandedAppId = null,
                        onBaseConfigureAppsExpandedAppIdChange = {},
                        onBack = {},
                    )
                }
            }
            composeTestRule.waitForIdle()

            // 1. While package resolution is in flight, configured apps MUST NOT flash as "Not installed"!
            composeTestRule.onNodeWithText("Not installed").assertDoesNotExist()
            composeTestRule.onNodeWithText("NO APPS INSTALLED").assertDoesNotExist()

            // 2. Complete package resolution: both installed sibling activities appear, while active ROLE_DIALER
            //    ("com.alt.dialer") MUST NOT appear as "Not installed"!
            appsGate.complete(
                listOf(
                    InstalledApp(launcherA, "Multi App A"),
                    InstalledApp(launcherB, "Multi App B"),
                    InstalledApp(activeDialerKey, "Alt Phone"),
                ),
            )
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithText("Multi App A").assertIsDisplayed()
            composeTestRule.onNodeWithText("Multi App B").assertIsDisplayed()
            composeTestRule.onNodeWithText("com.alt.dialer").assertDoesNotExist()
            composeTestRule.onNodeWithText("Alt Phone").assertDoesNotExist()
            composeTestRule.onNodeWithText("Not installed").assertDoesNotExist()
        } finally {
            vmStore.clear()
        }
    }
}
