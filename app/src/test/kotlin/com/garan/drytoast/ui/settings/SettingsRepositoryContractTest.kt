package com.garan.drytoast.ui.settings

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.garan.drytoast.core.model.AppAssignment
import com.garan.drytoast.core.model.AppShortcut
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.CustomProfile
import com.garan.drytoast.core.model.DayOfWeek
import com.garan.drytoast.core.model.GeneralSettings
import com.garan.drytoast.core.model.GeoTrigger
import com.garan.drytoast.core.model.GeoTriggerMode
import com.garan.drytoast.core.model.InstalledApp
import com.garan.drytoast.core.model.NfcDailyUsage
import com.garan.drytoast.core.model.NfcLatchState
import com.garan.drytoast.core.model.NfcTagEntry
import com.garan.drytoast.core.model.NfcTrigger
import com.garan.drytoast.core.model.NfcTriggerMode
import com.garan.drytoast.core.model.ProfileDefaultRule
import com.garan.drytoast.core.model.ProfileTrigger
import com.garan.drytoast.core.model.RatingPromptState
import com.garan.drytoast.core.model.RestrictionOverride
import com.garan.drytoast.core.model.RestrictionValue
import com.garan.drytoast.core.model.SavedTrigger
import com.garan.drytoast.core.model.SavedUrlList
import com.garan.drytoast.core.model.ScheduleTrigger
import com.garan.drytoast.core.model.StagedSettingsSnapshot
import com.garan.drytoast.core.model.ThemeMode
import com.garan.drytoast.core.model.TimeOfDay
import com.garan.drytoast.core.model.TriggerRule
import com.garan.drytoast.core.onboarding.StarterProfileLabels
import com.garan.drytoast.core.onboarding.StarterProfilesFactory
import com.garan.drytoast.core.port.SettingsRepository
import com.garan.drytoast.core.restrictions.AppRestrictionLimits
import com.garan.drytoast.core.restrictions.RestrictionsJson
import com.garan.drytoast.data.settings.AndroidSettingsRepository
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Shared contract test suite executed against both [AndroidSettingsRepository] and
 * [FakeSettingsRepository] to guarantee zero behavioral drift between host ViewModel tests
 * and DataStore persistence.
 */
@OptIn(ExperimentalCoroutinesApi::class)
abstract class SettingsRepositoryContractTest {

    protected val testDispatcher: TestDispatcher = UnconfinedTestDispatcher()
    protected var currentBootCount: Int = 100
    protected lateinit var repository: SettingsRepository

    protected abstract fun createRepository(): SettingsRepository

    @Before
    fun setUpContract() {
        currentBootCount = 100
        repository = createRepository()
    }

    @Test
    fun legacyInlineTriggerProfile_migratesToSynthesizedSavedTriggerAndSingleActivationRule() =
        runTest(testDispatcher) {
            val schedule = ScheduleTrigger(
                days = setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY),
                startTime = TimeOfDay(9, 0),
                endTime = TimeOfDay(17, 0),
            )
            val legacyProfile = CustomProfile(
                id = "deep-work",
                name = "Deep Work",
                priority = 0,
                enabled = true,
                trigger = ProfileTrigger.Schedule(schedule),
                activationRules = emptyList(),
                appAssignments = mapOf(
                    ComponentKey("com.social.app", "Main") to AppAssignment.Blocked,
                ),
            )

            repository.saveCustomProfile(legacyProfile)

            val settings = repository.getSettings()
            assertThat(settings.savedTriggers).containsExactly(
                SavedTrigger(
                    id = "trigger-deep-work",
                    name = "Deep Work",
                    trigger = ProfileTrigger.Schedule(schedule),
                ),
            )
            val migratedProfile = settings.customProfiles.single()
            assertThat(migratedProfile.activationRules).containsExactly(
                TriggerRule(listOf("trigger-deep-work")),
            )
        }

    @Test
    fun customProfiles_areReturnedSortedByAscendingPriority() = runTest(testDispatcher) {
        val pLow = CustomProfile(id = "low", name = "Low Priority", priority = 5)
        val pHigh = CustomProfile(id = "high", name = "High Priority", priority = 0)
        val pMid = CustomProfile(id = "mid", name = "Mid Priority", priority = 2)

        repository.updateCustomProfiles(listOf(pLow, pHigh, pMid))

        val loadedIds = repository.getSettings().customProfiles.map { it.id }
        assertThat(loadedIds).containsExactly("high", "mid", "low").inOrder()
    }

    @Test
    fun updateGeneralSettings_commitsAtomicallyInSingleFlowEmission_andNormalizesStringFields() =
        runTest(testDispatcher) {
            val emissions = mutableListOf<GeneralSettings>()
            val collectJob = launch(testDispatcher) {
                repository.observeSettings().collect { emissions.add(it.general) }
            }
            assertThat(emissions).hasSize(1)
            emissions.clear()

            repository.updateGeneralSettings(
                GeneralSettings(
                    showUnlocks = false,
                    showRest = false,
                    hasSeenFirstRunHint = true,
                    hasCompletedOnboarding = true,
                    hardenedOwnerName = "   ",
                    hardenedLockScreenInfo = "  If found, call 555-0199  ",
                    breakGlassTagUid = "04aabbcc",
                ),
            )

            // Must emit exactly ONCE (no intermediate split between general fields and onboarding/hint flags)
            assertThat(emissions).hasSize(1)
            val emitted = emissions.single()
            assertThat(emitted.showUnlocks).isFalse()
            assertThat(emitted.showRest).isFalse()
            assertThat(emitted.hasSeenFirstRunHint).isTrue()
            assertThat(emitted.hasCompletedOnboarding).isTrue()
            assertThat(emitted.hardenedOwnerName).isEqualTo(GeneralSettings.DEFAULT_HARDENED_OWNER_NAME)
            assertThat(emitted.hardenedLockScreenInfo).isEqualTo("If found, call 555-0199")
            assertThat(emitted.breakGlassTagUid).isEqualTo("04:AA:BB:CC")

            collectJob.cancel()
        }

    @Test
    fun triggersDpcAndLatches_normalizeTrimmedFieldsTagUidsAndFilterInvalidEntries() = runTest(testDispatcher) {
        repository.saveTrigger(
            SavedTrigger(
                id = "  t-desk  ",
                name = "  Desk NFC  ",
                trigger = ProfileTrigger.Nfc(
                    NfcTrigger(
                        tags = listOf(NfcTagEntry(uid = "04ddee11", label = "Desk")),
                        mode = NfcTriggerMode.TOGGLE_ON_TAP,
                    ),
                ),
            ),
        )
        repository.saveTrigger(
            SavedTrigger(
                id = "  t-geo  ",
                name = "  Office Geo  ",
                trigger = ProfileTrigger.Geo(
                    GeoTrigger(
                        latitude = 51.5074,
                        longitude = -0.1278,
                        radiusMeters = 250,
                        mode = GeoTriggerMode.INSIDE,
                    ),
                ),
            ),
        )
        repository.updateDpcSuspendedPackages(setOf("com.b.app", "", "   ", "com.a.app"))
        repository.updateNfcLatches(
            latches = mapOf(
                "t-desk" to NfcLatchState(
                    triggerId = "t-desk",
                    latchedAtEpochMillis = 1_000L,
                    latchedByTagUid = "04ddee11",
                ),
                "" to NfcLatchState(triggerId = "", latchedAtEpochMillis = 1_000L),
            ),
        )

        val settings = repository.getSettings()
        val deskTrigger = settings.savedTriggers.first { it.id == "t-desk" }
        assertThat(deskTrigger.name).isEqualTo("Desk NFC")
        val nfcTags = (deskTrigger.trigger as ProfileTrigger.Nfc).nfc.tags
        assertThat(nfcTags.single().uid).isEqualTo("04:DD:EE:11")

        val geoTrigger = settings.savedTriggers.first { it.id == "t-geo" }
        assertThat(geoTrigger.name).isEqualTo("Office Geo")
        val geo = (geoTrigger.trigger as ProfileTrigger.Geo).geo
        assertThat(geo.latitude).isEqualTo(51.5074)
        assertThat(geo.longitude).isEqualTo(-0.1278)
        assertThat(geo.radiusMeters).isEqualTo(250)

        assertThat(settings.dpcSuspendedPackages).containsExactly("com.a.app", "com.b.app")
        assertThat(settings.nfcLatches.keys).containsExactly("t-desk")
        assertThat(settings.nfcLatches.getValue("t-desk").latchedByTagUid).isEqualTo("04:DD:EE:11")
    }

    @Test
    fun stagedShadow_promotesAutomaticallyWhenBootCountAdvances_andOnExplicitPromote() = runTest(testDispatcher) {
        repository.updateGeneralSettings(
            GeneralSettings(
                showUnlocks = true,
                requireRebootForSettingsChange = true,
            ),
        )

        // Stage turning showUnlocks OFF at bootCount = 100
        repository.transformGeneralSettings { it.copy(showUnlocks = false) }

        val beforeReboot = repository.getSettings()
        assertThat(beforeReboot.general.showUnlocks).isTrue()
        assertThat(beforeReboot.stagedShadow).isNotNull()
        assertThat(beforeReboot.editableSnapshot.general.showUnlocks).isFalse()

        // Simulate OS reboot incrementing Settings.Global.BOOT_COUNT (100 -> 101)
        currentBootCount = 101

        val afterBootCountIncrement = repository.getSettings()
        assertThat(afterBootCountIncrement.general.showUnlocks).isFalse()
        assertThat(afterBootCountIncrement.stagedShadow).isNull()
    }

    @Test
    fun nfcDailyUsage_rejectsNonPositiveOrBlankEntries_andPrunesOrphanedTriggersOnDelete() = runTest(testDispatcher) {
        val triggerKeep = SavedTrigger(
            id = "t-keep",
            name = "Keep",
            trigger = ProfileTrigger.Nfc(
                NfcTrigger(
                    tags = listOf(NfcTagEntry(uid = "04:11:22:33", label = "Keep")),
                    mode = NfcTriggerMode.TIMED_SESSION,
                ),
            ),
        )
        val triggerDrop = SavedTrigger(
            id = "t-drop",
            name = "Drop",
            trigger = ProfileTrigger.Nfc(
                NfcTrigger(
                    tags = listOf(NfcTagEntry(uid = "04:44:55:66", label = "Drop")),
                    mode = NfcTriggerMode.TIMED_SESSION,
                ),
            ),
        )
        repository.saveTrigger(triggerKeep)
        repository.saveTrigger(triggerDrop)

        repository.updateNfcLatches(
            latches = emptyMap(),
            dailyUsage = mapOf(
                "t-keep" to NfcDailyUsage(localDate = "2026-11-30", tapCount = 2),
                "t-drop" to NfcDailyUsage(localDate = "2026-11-30", tapCount = 1),
                "t-zero" to NfcDailyUsage(localDate = "2026-11-30", tapCount = 0),
                "t-blank-date" to NfcDailyUsage(localDate = "", tapCount = 3),
            ),
        )

        // Invalid zero/blank entries must not survive
        assertThat(repository.getSettings().nfcDailyUsage.keys)
            .containsExactly("t-keep", "t-drop")

        // Deleting t-drop prunes its daily usage entry while preserving t-keep
        repository.deleteTrigger("t-drop")
        assertThat(repository.getSettings().nfcDailyUsage.keys)
            .containsExactly("t-keep")
    }

    @Test
    fun showAppShortcutsInSearch_andPinnedShortcutQuickActions_roundTripStageAndPruneOnUninstall() =
        runTest(testDispatcher) {
            assertThat(repository.getSettings().general.showAppShortcutsInSearch).isTrue()

            val calendarComp = ComponentKey("com.example.calendar", "MainActivity", 0L)
            val slackComp = ComponentKey("com.slack", "MainActivity", 0L)
            val calendarApp = InstalledApp(calendarComp, "Calendar")
            val newEventShortcut = AppShortcut(calendarComp, "new_event", "New event", "Calendar").toQuickActionApp()
            val newDmShortcut = AppShortcut(slackComp, "new_dm", "New message", "Slack").toQuickActionApp()

            repository.transformGeneralSettings { it.copy(showAppShortcutsInSearch = false) }
            repository.transformBaseProfile {
                it.copy(quickActions = listOf(calendarApp, newEventShortcut, newDmShortcut))
            }

            val updated = repository.getSettings()
            assertThat(updated.general.showAppShortcutsInSearch).isFalse()
            assertThat(updated.baseProfile.quickActions)
                .containsExactly(calendarApp, newEventShortcut, newDmShortcut)
                .inOrder()

            // Removing Calendar package prunes BOTH Calendar app and Calendar's pinned shortcut
            repository.removeApps(setOf(calendarComp))
            assertThat(repository.getSettings().baseProfile.quickActions)
                .containsExactly(newDmShortcut)
        }

    @Test
    fun themeMode_appliesImmediatelyEvenWhenRequireRebootActive_andSurvivesPendingShadowPromotion() =
        runTest(testDispatcher) {
            repository.updateGeneralSettings(
                GeneralSettings(
                    showUnlocks = true,
                    requireRebootForSettingsChange = true,
                    themeMode = ThemeMode.DARK,
                ),
            )

            // 1. Changing themeMode alone under requireReboot applies immediately with zero pending shadow
            repository.setThemeMode(ThemeMode.LIGHT)
            val afterLight = repository.getSettings()
            assertThat(afterLight.general.themeMode).isEqualTo(ThemeMode.LIGHT)
            assertThat(afterLight.editableSnapshot.general.themeMode).isEqualTo(ThemeMode.LIGHT)
            assertThat(afterLight.stagedShadow).isNull()
            assertThat(afterLight.hasPendingRebootChanges).isFalse()

            // 2. Stage a real rule/preference change (showUnlocks = false)
            repository.transformGeneralSettings { it.copy(showUnlocks = false) }
            val withStaged = repository.getSettings()
            assertThat(withStaged.general.showUnlocks).isTrue()
            assertThat(withStaged.editableSnapshot.general.showUnlocks).isFalse()
            assertThat(withStaged.hasPendingRebootChanges).isTrue()

            // 3. Changing themeMode while stagedShadow exists updates BOTH live & editable immediately
            //    without clobbering the staged showUnlocks edit
            repository.transformGeneralSettings { it.copy(themeMode = ThemeMode.SYSTEM) }
            val afterSystemWhileStaged = repository.getSettings()
            assertThat(afterSystemWhileStaged.general.themeMode).isEqualTo(ThemeMode.SYSTEM)
            assertThat(afterSystemWhileStaged.editableSnapshot.general.themeMode).isEqualTo(ThemeMode.SYSTEM)
            assertThat(afterSystemWhileStaged.general.showUnlocks).isTrue()
            assertThat(afterSystemWhileStaged.editableSnapshot.general.showUnlocks).isFalse()
            assertThat(afterSystemWhileStaged.hasPendingRebootChanges).isTrue()

            // 4. Promoting staged shadow on boot promotes showUnlocks = false while preserving live themeMode
            val promoted = repository.promotePendingSettingsOnBoot()
            assertThat(promoted).isTrue()
            val afterPromote = repository.getSettings()
            assertThat(afterPromote.general.showUnlocks).isFalse()
            assertThat(afterPromote.general.themeMode).isEqualTo(ThemeMode.SYSTEM)
            assertThat(afterPromote.hasPendingRebootChanges).isFalse()

            // 5. Settings Lock still rejects themeMode mutations
            repository.setSettingsLocked(true)
            repository.setThemeMode(ThemeMode.DARK)
            assertThat(repository.getSettings().general.themeMode).isEqualTo(ThemeMode.SYSTEM)
        }

    @Test
    fun importConfiguration_appliesThemeModeImmediatelyEvenWhenRequireRebootActive() = runTest(testDispatcher) {
        repository.updateGeneralSettings(
            GeneralSettings(
                showRest = true,
                requireRebootForSettingsChange = true,
                themeMode = ThemeMode.DARK,
            ),
        )

        // Importing a snapshot that only changes themeMode applies immediately without staging
        val themeOnlySnapshot = StagedSettingsSnapshot(
            general = GeneralSettings(
                showRest = true,
                requireRebootForSettingsChange = true,
                themeMode = ThemeMode.LIGHT,
            ),
        )
        assertThat(repository.importConfiguration(themeOnlySnapshot)).isTrue()
        val afterThemeOnlyImport = repository.getSettings()
        assertThat(afterThemeOnlyImport.general.themeMode).isEqualTo(ThemeMode.LIGHT)
        assertThat(afterThemeOnlyImport.hasPendingRebootChanges).isFalse()

        // Importing a snapshot with both themeMode and another change applies themeMode immediately
        // while staging the other change for reboot
        val mixedSnapshot = StagedSettingsSnapshot(
            general = GeneralSettings(
                showRest = false,
                requireRebootForSettingsChange = true,
                themeMode = ThemeMode.SYSTEM,
            ),
        )
        assertThat(repository.importConfiguration(mixedSnapshot)).isTrue()
        val afterMixedImport = repository.getSettings()
        assertThat(afterMixedImport.general.themeMode).isEqualTo(ThemeMode.SYSTEM)
        assertThat(afterMixedImport.editableSnapshot.general.themeMode).isEqualTo(ThemeMode.SYSTEM)
        assertThat(afterMixedImport.general.showRest).isTrue()
        assertThat(afterMixedImport.editableSnapshot.general.showRest).isFalse()
        assertThat(afterMixedImport.hasPendingRebootChanges).isTrue()
    }

    @Test
    fun appearanceSettingsAndProfileTintOverride_applyImmediatelyAndRespectSettingsLock() = runTest(testDispatcher) {
        repository.updateGeneralSettings(GeneralSettings(requireRebootForSettingsChange = true))

        repository.transformGeneralSettings {
            it.copy(
                themeTint = com.garan.drytoast.core.model.ThemeTint.TOAST,
                homeTextAlignment = com.garan.drytoast.core.model.HomeTextAlignment.END,
                homeVerticalAnchor = com.garan.drytoast.core.model.HomeVerticalAnchor.BOTTOM,
                homeTextScale = com.garan.drytoast.core.model.HomeTextScale.LARGE,
                homeTypeface = com.garan.drytoast.core.model.HomeTypeface.MONO,
                homeTextWeight = com.garan.drytoast.core.model.HomeTextWeight.BOLD,
                homeTextItalic = true,
                showQuickActionNumbers = false,
            )
        }
        val afterEdit = repository.getSettings()
        assertThat(afterEdit.hasPendingRebootChanges).isFalse()
        assertThat(afterEdit.general.themeTint).isEqualTo(com.garan.drytoast.core.model.ThemeTint.TOAST)
        assertThat(afterEdit.general.homeTextAlignment)
            .isEqualTo(com.garan.drytoast.core.model.HomeTextAlignment.END)
        assertThat(afterEdit.general.homeVerticalAnchor)
            .isEqualTo(com.garan.drytoast.core.model.HomeVerticalAnchor.BOTTOM)
        assertThat(afterEdit.general.homeTextScale)
            .isEqualTo(com.garan.drytoast.core.model.HomeTextScale.LARGE)
        assertThat(afterEdit.general.homeTypeface)
            .isEqualTo(com.garan.drytoast.core.model.HomeTypeface.MONO)
        assertThat(afterEdit.general.homeTextWeight)
            .isEqualTo(com.garan.drytoast.core.model.HomeTextWeight.BOLD)
        assertThat(afterEdit.general.homeTextItalic).isTrue()
        assertThat(afterEdit.general.showQuickActionNumbers).isFalse()

        // Settings Lock rejects appearance mutations
        repository.setSettingsLocked(true)
        repository.transformGeneralSettings { it.withDefaultAppearance() }
        assertThat(repository.getSettings().general.themeTint)
            .isEqualTo(com.garan.drytoast.core.model.ThemeTint.TOAST)
        repository.setSettingsLocked(false)

        // Profile themeTintOverride persists cleanly
        val work = CustomProfile(
            id = "work-tint",
            name = "Work",
            priority = 0,
            themeTintOverride = com.garan.drytoast.core.model.ThemeTint.AQUA,
        )
        repository.saveCustomProfile(work)
        val storedProfile = repository.getSettings().editableSnapshot.customProfiles
            .firstOrNull { it.id == "work-tint" }
        assertThat(storedProfile?.themeTintOverride)
            .isEqualTo(com.garan.drytoast.core.model.ThemeTint.AQUA)
    }

    @Test
    fun removeApps_preservesAssignmentsAndEnabledState_acrossLiveAndShadow_whilePruningQuickActions() =
        runTest(testDispatcher) {
            val instagramComp = ComponentKey("com.instagram.android", "MainActivity", 0L)
            val tiktokComp = ComponentKey("com.zhiliaoapp.musically", "MainActivity", 0L)
            val youtubeComp = ComponentKey("com.google.android.youtube", "HomeActivity", 0L)
            val slackComp = ComponentKey("com.slack", "MainActivity", 0L)

            val instagramApp = InstalledApp(instagramComp, "Instagram")
            val instagramDmShortcut = AppShortcut(instagramComp, "dm", "Direct", "Instagram").toQuickActionApp()
            val youtubeApp = InstalledApp(youtubeComp, "YouTube")
            val slackApp = InstalledApp(slackComp, "Slack")

            // 1. Seed live settings with Base rules, Quick Actions, a single-app FALLTHROUGH profile,
            //    and a BLOCK_ALL profile with an ALLOW exception, THEN enable requireRebootForSettingsChange.
            repository.updateBaseProfile(
                com.garan.drytoast.core.model.BaseProfileSettings(
                    quickActions = listOf(instagramApp, instagramDmShortcut, slackApp),
                    appAssignments = mapOf(
                        instagramComp to AppAssignment.Blocked,
                        tiktokComp to AppAssignment.Guarded(com.garan.drytoast.core.model.FrictionChoice.DRAG_SORT),
                    ),
                ),
            )
            repository.updateCustomProfiles(
                listOf(
                    CustomProfile(
                        id = "single-app-fallthrough",
                        name = "No Insta",
                        priority = 0,
                        enabled = true,
                        defaultRule = com.garan.drytoast.core.model.ProfileDefaultRule.FALLTHROUGH,
                        appAssignments = mapOf(instagramComp to AppAssignment.Blocked),
                    ),
                    CustomProfile(
                        id = "bedtime-block-all",
                        name = "Bedtime",
                        priority = 1,
                        enabled = true,
                        defaultRule = com.garan.drytoast.core.model.ProfileDefaultRule.BLOCK_ALL,
                        appAssignments = mapOf(instagramComp to AppAssignment.Standard),
                    ),
                ),
            )
            repository.updateGeneralSettings(
                GeneralSettings(requireRebootForSettingsChange = true),
            )

            // 2. Stage pending reboot edits adding YouTube to Base assignments + Quick Actions + a staged profile rule
            repository.transformBaseProfile { current ->
                current.copy(
                    quickActions = current.quickActions + youtubeApp,
                    appAssignments = current.appAssignments + (youtubeComp to AppAssignment.Blocked),
                )
            }
            repository.transformCustomProfile("single-app-fallthrough") { profile ->
                profile.copy(appAssignments = profile.appAssignments + (youtubeComp to AppAssignment.Blocked))
            }
            assertThat(repository.getSettings().hasPendingRebootChanges).isTrue()

            // 3. Uninstall Instagram & YouTube while Require Reboot is active
            repository.removeApps(setOf(instagramComp, youtubeComp))

            val afterUninstall = repository.getSettings()
            val shadow = afterUninstall.editableSnapshot

            // Quick Actions (app + shortcut) for uninstalled packages ARE pruned in both live and shadow
            assertThat(afterUninstall.baseProfile.quickActions).containsExactly(slackApp)
            assertThat(shadow.baseProfile.quickActions).containsExactly(slackApp)

            // Live Base assignments MUST be preserved intact (uninstall is never a block bypass!)
            assertThat(afterUninstall.baseProfile.appAssignments).containsExactly(
                instagramComp,
                AppAssignment.Blocked,
                tiktokComp,
                AppAssignment.Guarded(com.garan.drytoast.core.model.FrictionChoice.DRAG_SORT),
            )
            // Staged shadow Base assignments MUST also be preserved intact
            assertThat(shadow.baseProfile.appAssignments).containsExactly(
                instagramComp,
                AppAssignment.Blocked,
                tiktokComp,
                AppAssignment.Guarded(com.garan.drytoast.core.model.FrictionChoice.DRAG_SORT),
                youtubeComp,
                AppAssignment.Blocked,
            )

            // Live & Staged FALLTHROUGH profile MUST stay enabled = true with all rules intact!
            val liveFallthrough = afterUninstall.customProfiles.first { it.id == "single-app-fallthrough" }
            assertThat(liveFallthrough.enabled).isTrue()
            assertThat(liveFallthrough.appAssignments).containsExactly(instagramComp, AppAssignment.Blocked)

            val shadowFallthrough = shadow.customProfiles.first { it.id == "single-app-fallthrough" }
            assertThat(shadowFallthrough.enabled).isTrue()
            assertThat(shadowFallthrough.appAssignments).containsExactly(
                instagramComp,
                AppAssignment.Blocked,
                youtubeComp,
                AppAssignment.Blocked,
            )

            val liveBedtime = afterUninstall.customProfiles.first { it.id == "bedtime-block-all" }
            assertThat(liveBedtime.enabled).isTrue()
            assertThat(liveBedtime.appAssignments).containsExactly(instagramComp, AppAssignment.Standard)

            assertThat(afterUninstall.hasPendingRebootChanges).isTrue()
        }

    @Test
    fun removeApps_whenAppNotInQuickActions_emitsZeroRedundantSettingsUpdates() = runTest(testDispatcher) {
        val blockedOnlyComp = ComponentKey("com.instagram.android", "MainActivity", 0L)
        val pinnedComp = ComponentKey("com.slack", "MainActivity", 0L)

        repository.updateBaseProfile(
            com.garan.drytoast.core.model.BaseProfileSettings(
                quickActions = listOf(InstalledApp(pinnedComp, "Slack")),
                appAssignments = mapOf(blockedOnlyComp to AppAssignment.Blocked),
            ),
        )

        val emissions = mutableListOf<com.garan.drytoast.core.model.DryToastSettings>()
        val collectJob = launch(testDispatcher) {
            repository.observeSettings().collect { emissions.add(it) }
        }
        assertThat(emissions).hasSize(1)
        emissions.clear()

        // Uninstalling an app that only has an assignment (not in quickActions) is a pure no-op with 0 emissions
        repository.removeApps(setOf(blockedOnlyComp))
        assertThat(emissions).isEmpty()
        assertThat(repository.getSettings().baseProfile.appAssignments)
            .containsEntry(blockedOnlyComp, AppAssignment.Blocked)

        collectJob.cancel()
    }

    @Test
    fun removeApps_isolatesUserSerialForQuickActions_andRespectsSettingsLock() = runTest(testDispatcher) {
        val personalSlack = ComponentKey("com.slack", "MainActivity", userSerial = 0L)
        val workSlack = ComponentKey("com.slack", "MainActivity", userSerial = 10L)

        repository.updateBaseProfile(
            com.garan.drytoast.core.model.BaseProfileSettings(
                quickActions = listOf(
                    InstalledApp(personalSlack, "Slack"),
                    InstalledApp(workSlack, "Slack (Work)"),
                ),
                appAssignments = mapOf(
                    personalSlack to AppAssignment.Guarded(null),
                    workSlack to AppAssignment.Blocked,
                ),
            ),
        )

        // 1. Settings Lock blocks even Quick Action pruning
        repository.setSettingsLocked(true)
        repository.removeApps(setOf(workSlack))
        assertThat(repository.getSettings().baseProfile.quickActions).hasSize(2)
        repository.setSettingsLocked(false)

        // 2. Uninstalling Work Slack (#10) prunes ONLY Work Slack quick action while preserving ALL assignments
        repository.removeApps(setOf(workSlack))
        val afterWorkRemove = repository.getSettings()
        assertThat(afterWorkRemove.baseProfile.quickActions.map { it.component })
            .containsExactly(personalSlack)
        assertThat(afterWorkRemove.baseProfile.appAssignments).containsExactly(
            personalSlack,
            AppAssignment.Guarded(null),
            workSlack,
            AppAssignment.Blocked,
        )
    }

    @Test
    fun uninstall_stageAllowUnderRequireReboot_keepsLiveBlockActiveForReinstallUntilRebootPromotes() =
        runTest(testDispatcher) {
            val instagramOld = ComponentKey("com.instagram.android", "com.instagram.android.OldActivity", 0L)
            val instagramNew = ComponentKey("com.instagram.android", "com.instagram.android.NewActivity", 0L)

            repository.updateBaseProfile(
                com.garan.drytoast.core.model.BaseProfileSettings(
                    appAssignments = mapOf(instagramOld to AppAssignment.Blocked),
                ),
            )
            repository.updateGeneralSettings(
                GeneralSettings(requireRebootForSettingsChange = true),
            )

            // 1. User uninstalls Instagram
            repository.removeApps(setOf(instagramOld))

            // 2. User clears the uninstalled tombstone rule to ALLOW in Settings while Require Reboot is ON
            repository.updateBaseAppAssignment(instagramOld, null)

            val beforeReboot = repository.getSettings()
            // Editable UI snapshot shows the rule cleared (pending reboot)...
            assertThat(beforeReboot.editableSnapshot.baseProfile.appAssignments).isEmpty()
            assertThat(beforeReboot.hasPendingRebootChanges).isTrue()
            // ...but LIVE enforcement STILL keeps Instagram Blocked if reinstalled before reboot!
            assertThat(beforeReboot.baseProfile.appAssignments)
                .containsEntry(instagramOld, AppAssignment.Blocked)
            assertThat(
                beforeReboot.baseProfile.resolveAccess(instagramNew, isDefaultDialer = false),
            ).isEqualTo(com.garan.drytoast.core.model.AppAccessState.Blocked)

            // 3. Only after an actual device reboot (bootCount 100 -> 101) does Instagram become Direct
            currentBootCount = 101
            val afterReboot = repository.getSettings()
            assertThat(afterReboot.hasPendingRebootChanges).isFalse()
            assertThat(afterReboot.baseProfile.appAssignments).isEmpty()
            assertThat(
                afterReboot.baseProfile.resolveAccess(instagramNew, isDefaultDialer = false),
            ).isEqualTo(com.garan.drytoast.core.model.AppAccessState.Direct)
        }

    @Test
    fun removeApps_componentLevelDisable_preservesSiblingAliases_whilePackageSentinelWipesAllInUserProfile() =
        runTest(testDispatcher) {
            val oldAlias = ComponentKey("org.telegram.messenger", "org.telegram.messenger.DefaultIcon", 0L)
            val newAlias = ComponentKey("org.telegram.messenger", "org.telegram.messenger.ClassicIcon", 0L)
            val stagedSibling = ComponentKey("org.telegram.messenger", "org.telegram.messenger.NightIcon", 0L)
            val workAlias = ComponentKey("org.telegram.messenger", "org.telegram.messenger.DefaultIcon", 10L)

            val oldAliasApp = InstalledApp(oldAlias, "Telegram")
            val newAliasApp = InstalledApp(newAlias, "Telegram")
            val newAliasShortcut = AppShortcut(newAlias, "saved_msgs", "Saved Messages", "Telegram").toQuickActionApp()
            val stagedSiblingApp = InstalledApp(stagedSibling, "Telegram")
            val workAliasApp = InstalledApp(workAlias, "Telegram (Work)")

            repository.updateBaseProfile(
                com.garan.drytoast.core.model.BaseProfileSettings(
                    quickActions = listOf(oldAliasApp, newAliasApp, newAliasShortcut, workAliasApp),
                ),
            )
            repository.updateGeneralSettings(
                GeneralSettings(requireRebootForSettingsChange = true),
            )
            repository.transformBaseProfile { current ->
                current.copy(quickActions = current.quickActions + stagedSiblingApp)
            }

            // 1. Disabling only `oldAlias` (<activity-alias> icon swap) MUST keep `newAlias`, its shortcut,
            //    `stagedSibling` in STAGED_SHADOW, and `workAlias` intact!
            repository.removeApps(setOf(oldAlias))

            val afterAliasSwap = repository.getSettings()
            assertThat(afterAliasSwap.baseProfile.quickActions)
                .containsExactly(newAliasApp, newAliasShortcut, workAliasApp)
                .inOrder()
            assertThat(afterAliasSwap.editableSnapshot.baseProfile.quickActions)
                .containsExactly(newAliasApp, newAliasShortcut, workAliasApp, stagedSiblingApp)
                .inOrder()

            // 2. Full package uninstall via PACKAGE_LEVEL_ACTIVITY sentinel wipes all User 0 activities & shortcuts
            //    across live and staged shadow while leaving Work Profile (userSerial = 10L) untouched!
            repository.removeApps(
                setOf(
                    ComponentKey(
                        packageName = "org.telegram.messenger",
                        activityName = com.garan.drytoast.core.port.PackageChangeEvent.Removed.PACKAGE_LEVEL_ACTIVITY,
                        userSerial = 0L,
                    ),
                ),
            )

            val afterFullUninstall = repository.getSettings()
            assertThat(afterFullUninstall.baseProfile.quickActions).containsExactly(workAliasApp)
            assertThat(afterFullUninstall.editableSnapshot.baseProfile.quickActions).containsExactly(workAliasApp)
            assertThat(afterFullUninstall.hasPendingRebootChanges).isFalse()
        }

    @Test
    fun removeApps_afterRebootBeforeBootCompleted_promotesStagedShadowAndPreventsBootResurrection() =
        runTest(testDispatcher) {
            val slackComp = ComponentKey("com.slack", "MainActivity", 0L)
            val youtubeComp = ComponentKey("com.google.android.youtube", "HomeActivity", 0L)
            val slackApp = InstalledApp(slackComp, "Slack")
            val youtubeApp = InstalledApp(youtubeComp, "YouTube")

            repository.updateBaseProfile(
                com.garan.drytoast.core.model.BaseProfileSettings(
                    quickActions = listOf(slackApp),
                ),
            )
            repository.updateGeneralSettings(
                GeneralSettings(
                    requireRebootForSettingsChange = true,
                    showUnlocks = true,
                ),
            )

            // Stage adding YouTube to Quick Actions + flipping showUnlocks = false at bootCount = 100
            repository.transformBaseProfile { current ->
                current.copy(quickActions = current.quickActions + youtubeApp)
            }
            repository.transformGeneralSettings { current ->
                current.copy(showUnlocks = false)
            }
            assertThat(repository.getSettings().hasPendingRebootChanges).isTrue()

            // Device reboots (bootCount 100 -> 101) and YouTube is uninstalled BEFORE BOOT_COMPLETED runs!
            currentBootCount = 101
            repository.removeApps(
                setOf(
                    ComponentKey(
                        packageName = youtubeComp.packageName,
                        activityName = com.garan.drytoast.core.port.PackageChangeEvent.Removed.PACKAGE_LEVEL_ACTIVITY,
                        userSerial = 0L,
                    ),
                ),
            )

            // Now BootCompletedReceiver runs promotePendingSettingsOnBoot() -> MUST NOT resurrect YouTube!
            repository.promotePendingSettingsOnBoot()

            val afterBootCompleted = repository.getSettings()
            assertThat(afterBootCompleted.hasPendingRebootChanges).isFalse()
            assertThat(afterBootCompleted.stagedShadow).isNull()
            assertThat(afterBootCompleted.general.showUnlocks).isFalse()
            assertThat(afterBootCompleted.baseProfile.quickActions).containsExactly(slackApp)
        }

    @Test
    fun moveQuickAction_and_setQuickActions_respectNormalizationRebootStagingAndSettingsLock() =
        runTest(testDispatcher) {
            val camApp = InstalledApp(ComponentKey("com.example.cam", "Main", 0L), "Camera")
            val mapsApp = InstalledApp(ComponentKey("com.example.maps", "Main", 0L), "Maps")
            val clockApp = InstalledApp(ComponentKey("com.example.clock", "Main", 0L), "Clock")

            // setQuickActions deduplicates and preserves slot order
            repository.setQuickActions(listOf(camApp, mapsApp, camApp, clockApp))
            assertThat(repository.getSettings().baseProfile.quickActions)
                .containsExactly(camApp, mapsApp, clockApp)
                .inOrder()

            // Immediate live move when requireRebootForSettingsChange is false
            repository.moveQuickAction(clockApp.quickActionKey, offset = -1)
            assertThat(repository.getSettings().baseProfile.quickActions)
                .containsExactly(camApp, clockApp, mapsApp)
                .inOrder()

            // When requireRebootForSettingsChange is true, reordering stages in stagedShadow and collapses if reverted
            repository.updateGeneralSettings(GeneralSettings(requireRebootForSettingsChange = true))
            repository.moveQuickAction(mapsApp.quickActionKey, offset = -2)

            val staged = repository.getSettings()
            assertThat(staged.hasPendingRebootChanges).isTrue()
            assertThat(staged.baseProfile.quickActions)
                .containsExactly(camApp, clockApp, mapsApp)
                .inOrder()
            assertThat(staged.editableSnapshot.baseProfile.quickActions)
                .containsExactly(mapsApp, camApp, clockApp)
                .inOrder()

            // Reverting back to live order collapses stagedShadow cleanly
            repository.moveQuickAction(mapsApp.quickActionKey, offset = 2)
            val collapsed = repository.getSettings()
            assertThat(collapsed.hasPendingRebootChanges).isFalse()
            assertThat(collapsed.stagedShadow).isNull()

            // Settings Lock rejects both moveQuickAction and setQuickActions
            repository.setSettingsLocked(true)
            repository.moveQuickAction(clockApp.quickActionKey, offset = -1)
            repository.setQuickActions(listOf(mapsApp))
            assertThat(repository.getSettings().baseProfile.quickActions)
                .containsExactly(camApp, clockApp, mapsApp)
                .inOrder()
        }

    @Test
    fun onboardingTimestamp_and_homeSetupPromptDismissal_persistAndPreserveUpgradingUsers() = runTest(testDispatcher) {
        // Upgrading existing user case: setHasCompletedOnboarding(true) without timestamp leaves timestamp null
        repository.setHasCompletedOnboarding(completed = true, completedAtEpochMillis = null)
        val upgraded = repository.getSettings()
        assertThat(upgraded.general.hasCompletedOnboarding).isTrue()
        assertThat(upgraded.general.onboardingCompletedAtEpochMillis).isNull()
        // Re-calling complete with a timestamp when ALREADY completed does not retroactively prompt upgraded users
        repository.setHasCompletedOnboarding(completed = true, completedAtEpochMillis = 5_000_000L)
        assertThat(repository.getSettings().general.onboardingCompletedAtEpochMillis).isNull()

        // Fresh onboarding completion records timestamp once and preserves it across subsequent calls
        repository.setHasCompletedOnboarding(completed = false)
        repository.setHasCompletedOnboarding(completed = true, completedAtEpochMillis = 10_000_000L)
        val fresh = repository.getSettings()
        assertThat(fresh.general.hasCompletedOnboarding).isTrue()
        assertThat(fresh.general.onboardingCompletedAtEpochMillis).isEqualTo(10_000_000L)
        repository.setHasCompletedOnboarding(completed = true, completedAtEpochMillis = 99_000_000L)
        assertThat(repository.getSettings().general.onboardingCompletedAtEpochMillis).isEqualTo(10_000_000L)

        // Dismissal persists immediately even when requireRebootForSettingsChange is enabled
        repository.updateGeneralSettings(
            repository.getSettings().general.copy(requireRebootForSettingsChange = true),
        )
        repository.setHasDismissedHomeSetupPrompt(true)
        val afterDismiss = repository.getSettings()
        assertThat(afterDismiss.general.hasDismissedHomeSetupPrompt).isTrue()
        assertThat(afterDismiss.hasPendingRebootChanges).isFalse()

        // Debug prompt window reset clears dismissal and refreshes timestamp
        repository.resetHomeSetupPromptWindow(nowEpochMillis = 20_000_000L)
        val afterReset = repository.getSettings()
        assertThat(afterReset.general.hasDismissedHomeSetupPrompt).isFalse()
        assertThat(afterReset.general.onboardingCompletedAtEpochMillis).isEqualTo(20_000_000L)
    }

    @Test
    fun saveUrlList_and_deleteUrlList_atomicallyCascadeWithD5Semantics_liveAndStaged() = runTest(testDispatcher) {
        val list1 = SavedUrlList(id = "l1", name = "Social", entries = listOf("reddit.com", "x.com"))
        val list2 = SavedUrlList(id = "l2", name = "Video", entries = listOf("youtube.com"))
        repository.saveUrlList(list1)
        repository.saveUrlList(list2)

        repository.transformBaseProfile { base ->
            base.copy(
                appRestrictions = mapOf(
                    "com.android.chrome" to mapOf(
                        "URLBlocklist" to RestrictionValue.UrlListRefs(listIds = listOf("l1"), blockAll = false),
                    ),
                ),
            )
        }
        val profInherit = CustomProfile(
            id = "p-inherit",
            name = "Inherit Test",
            appRestrictions = mapOf(
                "com.android.chrome" to mapOf(
                    "URLBlocklist" to RestrictionOverride.Set(
                        RestrictionValue.UrlListRefs(listIds = listOf("l1"), blockAll = false),
                    ),
                ),
            ),
        )
        val profBlockAll = CustomProfile(
            id = "p-blockall",
            name = "BlockAll Test",
            appRestrictions = mapOf(
                "com.android.chrome" to mapOf(
                    "URLBlocklist" to RestrictionOverride.Set(
                        RestrictionValue.UrlListRefs(listIds = listOf("l1"), blockAll = true),
                    ),
                ),
            ),
        )
        val profMulti = CustomProfile(
            id = "p-multi",
            name = "Multi Test",
            appRestrictions = mapOf(
                "com.android.chrome" to mapOf(
                    "URLBlocklist" to RestrictionOverride.Set(
                        RestrictionValue.UrlListRefs(listIds = listOf("l1", "l2"), blockAll = false),
                    ),
                ),
            ),
        )
        repository.updateCustomProfiles(listOf(profInherit, profBlockAll, profMulti))

        // Delete l1: D5 cascade strips l1 across base + all profiles atomically
        repository.deleteUrlList("l1")
        val afterDelete1 = repository.getSettings()
        assertThat(afterDelete1.savedUrlLists).containsExactly(list2)
        assertThat(afterDelete1.baseProfile.appRestrictions).isEmpty()
        assertThat(afterDelete1.customProfiles.first { it.id == "p-inherit" }.appRestrictions).isEmpty()
        assertThat(
            afterDelete1.customProfiles.first { it.id == "p-blockall" }
                .appRestrictions["com.android.chrome"]?.get("URLBlocklist"),
        ).isEqualTo(
            RestrictionOverride.Set(RestrictionValue.UrlListRefs(listIds = emptyList(), blockAll = true)),
        )
        assertThat(
            afterDelete1.customProfiles.first { it.id == "p-multi" }
                .appRestrictions["com.android.chrome"]?.get("URLBlocklist"),
        ).isEqualTo(
            RestrictionOverride.Set(RestrictionValue.UrlListRefs(listIds = listOf("l2"), blockAll = false)),
        )

        // With Reboot-to-Apply active, deleting l2 stages into shadow without mutating live
        repository.updateGeneralSettings(
            afterDelete1.general.copy(requireRebootForSettingsChange = true),
        )
        repository.deleteUrlList("l2")
        val staged = repository.getSettings()
        assertThat(staged.hasPendingRebootChanges).isTrue()
        assertThat(staged.savedUrlLists).containsExactly(list2)
        assertThat(staged.editableSnapshot.savedUrlLists).isEmpty()
        assertThat(staged.editableSnapshot.customProfiles.first { it.id == "p-multi" }.appRestrictions).isEmpty()

        // Boot promotion applies the staged deletion
        currentBootCount += 1
        val promoted = repository.getSettings()
        assertThat(promoted.hasPendingRebootChanges).isFalse()
        assertThat(promoted.savedUrlLists).isEmpty()
        assertThat(promoted.customProfiles.first { it.id == "p-multi" }.appRestrictions).isEmpty()
    }

    @Test
    fun settingsLock_blocksUrlListAndRestrictionMutations_whileDpcRestrictedPackagesBypassesLockAndStaging() =
        runTest(testDispatcher) {
            val initialList = SavedUrlList(id = "l1", name = "Initial", entries = listOf("example.com"))
            repository.saveUrlList(initialList)
            repository.updateGeneralSettings(
                repository.getSettings().general.copy(requireRebootForSettingsChange = true),
            )
            repository.setSettingsLocked(true)

            // Locked: config mutations are rejected
            repository.saveUrlList(SavedUrlList(id = "l2", name = "Blocked", entries = listOf("blocked.com")))
            repository.deleteUrlList("l1")
            repository.transformBaseProfile { base ->
                base.copy(
                    appRestrictions = mapOf(
                        "com.android.chrome" to mapOf("ForceGoogleSafeSearch" to RestrictionValue.Bool(true)),
                    ),
                )
            }
            val afterLockedAttempts = repository.getSettings()
            assertThat(afterLockedAttempts.savedUrlLists).containsExactly(initialList)
            assertThat(afterLockedAttempts.baseProfile.appRestrictions).isEmpty()
            assertThat(afterLockedAttempts.hasPendingRebootChanges).isFalse()

            // Runtime-only dpcRestrictedPackages bypasses both Settings Lock and Reboot-to-Apply
            repository.updateDpcRestrictedPackages(setOf("com.android.chrome", " ", "org.mozilla.firefox"))
            val afterDpcUpdate = repository.getSettings()
            assertThat(afterDpcUpdate.dpcRestrictedPackages)
                .containsExactly("com.android.chrome", "org.mozilla.firefox")
            assertThat(afterDpcUpdate.hasPendingRebootChanges).isFalse()
        }

    @Test
    fun removeApps_preservesFallthroughProfilesWithAppRestrictions_liveAndShadow() = runTest(testDispatcher) {
        val chromeKey = ComponentKey("com.android.chrome", "com.google.android.apps.chrome.Main", 0L)
        val restrictionOnlyProfile = CustomProfile(
            id = "p-restrict-only",
            name = "Safe Browser",
            enabled = true,
            defaultRule = ProfileDefaultRule.FALLTHROUGH,
            appAssignments = emptyMap(),
            appRestrictions = mapOf(
                "com.android.chrome" to mapOf(
                    "ForceGoogleSafeSearch" to RestrictionOverride.Set(RestrictionValue.Bool(true)),
                ),
            ),
        )
        repository.saveCustomProfile(restrictionOnlyProfile)
        repository.updateGeneralSettings(
            repository.getSettings().general.copy(requireRebootForSettingsChange = true),
        )
        // Stage a shadow edit so both live and stagedShadow hold the profile
        repository.transformCustomProfile("p-restrict-only") { it.copy(name = "Safe Browser Staged") }

        repository.removeApps(setOf(chromeKey))

        val afterRemove = repository.getSettings()
        val liveProfile = afterRemove.customProfiles.single { it.id == "p-restrict-only" }
        assertThat(liveProfile.enabled).isTrue()
        assertThat(liveProfile.appRestrictions).containsKey("com.android.chrome")

        val stagedProfile = afterRemove.editableSnapshot.customProfiles.single { it.id == "p-restrict-only" }
        assertThat(stagedProfile.enabled).isTrue()
        assertThat(stagedProfile.appRestrictions).containsKey("com.android.chrome")
    }

    @Test
    fun concurrentSaveUrlList_and_updateNfcLatches_preserveAllWrites() = runTest(testDispatcher) {
        val jobs = buildList {
            repeat(25) { i ->
                add(
                    launch {
                        repository.saveUrlList(
                            SavedUrlList(
                                id = "list-$i",
                                name = "List $i",
                                entries = listOf("site$i.example.com"),
                            ),
                        )
                    },
                )
            }
            add(
                launch {
                    repository.updateNfcLatches(
                        latches = mapOf(
                            "trig-1" to NfcLatchState(
                                triggerId = "trig-1",
                                latchedAtEpochMillis = 1_000L,
                                expiresAtEpochMillis = 60_000L,
                            ),
                        ),
                    )
                },
            )
        }
        jobs.forEach { it.join() }

        val finalSettings = repository.getSettings()
        assertThat(finalSettings.savedUrlLists).hasSize(25)
        assertThat(finalSettings.nfcLatches).containsKey("trig-1")
    }

    @Test
    fun oversizedUrlListsAndRestrictions_writeThenRead_areCappedNotWiped_andRefsSurvive() = runTest(testDispatcher) {
        // #354 P0: 5 x 1,000 x 500-char entries (~2.5 MB) previously wrote uncapped and was wiped
        // on the next read, cascading into dropping every URLBlocklist ref (fail-open).
        val listIds = (0 until 5).map { "l$it" }
        listIds.forEachIndexed { listIndex, id ->
            repository.saveUrlList(
                SavedUrlList(
                    id = id,
                    name = "List $listIndex",
                    entries = (0 until AppRestrictionLimits.MAX_ENTRIES_PER_URL_LIST).map { entryIndex ->
                        val prefix = "site-$listIndex-$entryIndex-"
                        prefix + "a".repeat(496 - prefix.length) + ".com"
                    },
                ),
            )
        }
        val chromeRefs = mapOf(
            "com.android.chrome" to mapOf(
                "URLBlocklist" to RestrictionValue.UrlListRefs(listIds = listIds, blockAll = false),
            ),
        )
        val bigStrings = (0 until 24).associate { pkgIndex ->
            "com.example.app$pkgIndex" to (0 until 4).associate { keyIndex ->
                "key$keyIndex" to RestrictionValue.Str("v".repeat(4_000))
            }
        }
        repository.transformBaseProfile { it.copy(appRestrictions = chromeRefs + bigStrings) }
        repository.updateCustomProfiles(
            listOf(
                CustomProfile(
                    id = "p-big",
                    name = "Big",
                    appRestrictions = (chromeRefs + bigStrings).mapValues { (_, keys) ->
                        keys.mapValues { (_, value) -> RestrictionOverride.Set(value) }
                    },
                ),
            ),
        )

        val settings = repository.getSettings()

        assertThat(settings.savedUrlLists.map { it.id }).containsExactlyElementsIn(listIds).inOrder()
        assertThat(settings.savedUrlLists.first().entries).isNotEmpty()
        assertThat(RestrictionsJson.encodeUrlLists(settings.savedUrlLists).toByteArray().size)
            .isAtMost(AppRestrictionLimits.MAX_SERIALIZED_URL_LISTS_BYTES)

        val base = settings.baseProfile.appRestrictions
        assertThat(base["com.android.chrome"]).isEqualTo(chromeRefs.getValue("com.android.chrome"))
        assertThat(RestrictionsJson.encodeBaseRestrictions(base).toByteArray().size)
            .isAtMost(AppRestrictionLimits.MAX_SERIALIZED_RESTRICTIONS_BYTES)

        val profile = settings.customProfiles.single { it.id == "p-big" }.appRestrictions
        assertThat(profile["com.android.chrome"]?.get("URLBlocklist")).isEqualTo(
            RestrictionOverride.Set(RestrictionValue.UrlListRefs(listIds = listIds, blockAll = false)),
        )
        assertThat(RestrictionsJson.encodeProfileRestrictions(profile).toByteArray().size)
            .isAtMost(AppRestrictionLimits.MAX_SERIALIZED_RESTRICTIONS_BYTES)

        // A second, unrelated edit must not lose anything that already survived the cap.
        repository.saveUrlList(SavedUrlList(id = "l-extra", name = "Extra", entries = listOf("example.org")))
        val afterEdit = repository.getSettings()
        assertThat(afterEdit.savedUrlLists.map { it.id }).containsAtLeastElementsIn(listIds)
        assertThat(afterEdit.baseProfile.appRestrictions["com.android.chrome"])
            .isEqualTo(chromeRefs.getValue("com.android.chrome"))
    }

    @Test
    fun transformRatingPromptState_roundTrips_bypassesLockAndReboot_andSurvivesImportAndDiscard() =
        runTest(testDispatcher) {
            repository.updateGeneralSettings(
                GeneralSettings(requireRebootForSettingsChange = true),
            )
            repository.setSettingsLocked(true)

            val expected = RatingPromptState(
                lastActiveEpochDay = 20_100L,
                activeLauncherDays = 7,
                shownDays = 2,
                lastShownEpochDay = 20_100L,
                permanentlyDone = false,
            )
            repository.transformRatingPromptState { expected }

            val afterTransform = repository.getSettings()
            assertThat(afterTransform.ratingPromptState).isEqualTo(expected)
            assertThat(afterTransform.hasPendingRebootChanges).isFalse()

            // Preserved across importConfiguration and discardPendingChanges
            repository.setSettingsLocked(false)
            repository.updateGeneralSettings(
                afterTransform.general.copy(showUnlocks = true),
            )
            assertThat(repository.getSettings().hasPendingRebootChanges).isTrue()
            repository.discardPendingChanges()
            assertThat(repository.getSettings().ratingPromptState).isEqualTo(expected)

            repository.importConfiguration(StagedSettingsSnapshot(general = GeneralSettings(showUnlocks = true)))
            assertThat(repository.getSettings().ratingPromptState).isEqualTo(expected)
        }

    @Test
    fun seedStarterProfilesIfEmpty_seedsDisabledTemplatesOnceAndNeverClobbersExistingProfiles() =
        runTest(testDispatcher) {
            val guardedSocial = ComponentKey("com.social.feed", "MainActivity")
            repository.updateBaseAppAssignment(guardedSocial, AppAssignment.Guarded())

            repository.seedStarterProfilesIfEmpty(
                StarterProfileLabels(
                    workdayProfileName = "Workday",
                    workdayTriggerName = "Work Hours",
                    bedtimeProfileName = "Bedtime",
                    bedtimeTriggerName = "Night Hours",
                    nfcDeskProfileName = "Desk NFC Lock",
                    nfcDeskTriggerName = "Desk NFC Tag",
                ),
            )

            val seeded = repository.getSettings()
            assertThat(seeded.customProfiles.map { it.id }).containsExactly(
                StarterProfilesFactory.WORKDAY_PROFILE_ID,
                StarterProfilesFactory.BEDTIME_PROFILE_ID,
                StarterProfilesFactory.NFC_DESK_PROFILE_ID,
            ).inOrder()
            assertThat(seeded.customProfiles.all { !it.enabled }).isTrue()
            assertThat(seeded.customProfiles.first().appAssignments[guardedSocial])
                .isEqualTo(AppAssignment.Blocked)

            // Calling seedStarterProfilesIfEmpty again after user customized or deleted profiles is a no-op
            // while at least one profile or trigger exists
            repository.deleteCustomProfile(StarterProfilesFactory.NFC_DESK_PROFILE_ID)
            repository.seedStarterProfilesIfEmpty(StarterProfileLabels(workdayProfileName = "Overwritten"))
            val afterSecondSeed = repository.getSettings()
            assertThat(afterSecondSeed.customProfiles).hasSize(2)
            assertThat(afterSecondSeed.customProfiles.first().name).isEqualTo("Workday")
        }

    @Test
    fun autoLockTrigger_activeLatchSettingsLockAndTotpRelease_behaveIdenticallyAcrossRepositories() =
        runTest(testDispatcher) {
            val autoTrigger = SavedTrigger(
                id = "t-auto",
                name = "Night Fridge",
                trigger = ProfileTrigger.Nfc(
                    com.garan.drytoast.core.model.NfcTrigger(
                        tags = listOf(com.garan.drytoast.core.model.NfcTagEntry("04:A2:3F:8B", "Fridge")),
                        mode = com.garan.drytoast.core.model.NfcTriggerMode.AUTO_LOCK,
                        autoLockTime = com.garan.drytoast.core.model.TimeOfDay(22, 0),
                        autoLockEndTime = com.garan.drytoast.core.model.TimeOfDay(6, 0),
                        lockSettingsWhileActive = true,
                    ),
                ),
            )
            val nightProfile = CustomProfile(
                id = "p-night",
                name = "Night Lock",
                enabled = true,
                priority = 0,
                trigger = null,
                activationRules = listOf(com.garan.drytoast.core.model.TriggerRule(listOf("t-auto"))),
            )
            repository.saveTrigger(autoTrigger)
            repository.saveCustomProfile(nightProfile)

            // Active enforcing latch freezes configuration edits even while permanent isSettingsLocked == false
            val futureExpiry = System.currentTimeMillis() + 3_600_000L
            repository.updateNfcLatches(
                latches = mapOf(
                    "t-auto" to com.garan.drytoast.core.model.NfcLatchState(
                        triggerId = "t-auto",
                        latchedAtEpochMillis = System.currentTimeMillis() - 60_000L,
                        expiresAtEpochMillis = futureExpiry,
                        cycleAnchorEpochMillis = futureExpiry - 480 * 60_000L,
                        autoLockCycleKey = "2027-01-01T22:00",
                        isEnforcingProfile = true,
                    ),
                ),
                dailyUsage = null,
                autoLockHandledCycles = mapOf("t-auto" to "2027-01-01T22:00"),
            )

            // Attempted profile disable while latched is rejected
            repository.transformCustomProfile("p-night") { it.copy(enabled = false) }
            assertThat(repository.getSettings().customProfiles.single().enabled).isTrue()

            // setSettingsLocked(false) (Website TOTP / ADB unlock) releases the derived latch hold
            repository.setSettingsLocked(false)
            repository.transformCustomProfile("p-night") { it.copy(enabled = false) }
            assertThat(repository.getSettings().customProfiles.single().enabled).isFalse()
        }

    @Test
    fun barcodeTriggerAndBreakGlassBarcode_preserveCaseSensitiveLatchKeysAndStagedParityAcrossRepositories() =
        runTest(testDispatcher) {
            val cereal = com.garan.drytoast.core.model.BarcodeTagHasher.createRegisteredBarcode(
                rawPayload = "5000168001231",
                symbology = com.garan.drytoast.core.model.BarcodeSymbology.EAN_13,
                label = "Fridge Cereal",
                id = "cerealCaseSensitiveId",
                iterations = 1_000,
            )
            val bgQr = com.garan.drytoast.core.model.BarcodeTagHasher.createRegisteredBarcode(
                rawPayload = "https://example.org/emergency-qr",
                symbology = com.garan.drytoast.core.model.BarcodeSymbology.QR_CODE,
                id = "bgCaseSensitiveId",
                iterations = 1_000,
            )
            val barcodeTrigger = SavedTrigger(
                id = "t-bc",
                name = "Fridge Barcode",
                trigger = ProfileTrigger.Nfc(
                    com.garan.drytoast.core.model.NfcTrigger(
                        barcodeTags = listOf(cereal),
                        mode = com.garan.drytoast.core.model.NfcTriggerMode.TOGGLE_ON_TAP,
                    ),
                ),
            )
            repository.saveTrigger(barcodeTrigger)
            repository.transformGeneralSettings {
                it.copy(
                    breakGlassBarcodeTag = bgQr,
                    barcodeScanButtonVisibility = com.garan.drytoast.core.model.BarcodeScanButtonVisibility.ALWAYS,
                )
            }
            repository.updateNfcLatches(
                latches = mapOf(
                    "t-bc" to com.garan.drytoast.core.model.NfcLatchState(
                        triggerId = "t-bc",
                        latchedAtEpochMillis = 1_800_000_000_000L,
                        latchedByTagUid = cereal.tagId,
                    ),
                ),
            )

            val saved = repository.getSettings()
            assertThat(saved.general.breakGlassBarcodeTag).isEqualTo(bgQr)
            assertThat(saved.general.barcodeScanButtonVisibility)
                .isEqualTo(com.garan.drytoast.core.model.BarcodeScanButtonVisibility.ALWAYS)
            val savedNfc = (saved.savedTriggers.single().trigger as ProfileTrigger.Nfc).nfc
            assertThat(savedNfc.barcodeTags).containsExactly(cereal)
            assertThat(saved.nfcLatches["t-bc"]?.latchedByTagUid).isEqualTo("bc:cerealCaseSensitiveId")
        }
}

class FakeSettingsRepositoryContractTest : SettingsRepositoryContractTest() {
    override fun createRepository(): SettingsRepository = FakeSettingsRepository(
        bootCountProvider = { currentBootCount },
    )
}

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AndroidSettingsRepositoryContractTest : SettingsRepositoryContractTest() {

    @get:Rule
    val tmpFolder = TemporaryFolder()

    override fun createRepository(): SettingsRepository {
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val dataStore = PreferenceDataStoreFactory.create(
            scope = TestScope(testDispatcher),
            produceFile = { tmpFolder.newFile("contract_${System.nanoTime()}.preferences_pb") },
        )
        return AndroidSettingsRepository(
            dataStore = dataStore,
            ioDispatcher = testDispatcher,
            bootCountProvider = { currentBootCount },
            startupThemePrefs = context.getSharedPreferences(
                "startup_theme_contract_${System.nanoTime()}",
                android.content.Context.MODE_PRIVATE,
            ),
        )
    }

    @Test
    fun readStartupThemeMode_synchronouslyMirrorsPersistedThemeModeForColdBootFrameZero() = runTest(testDispatcher) {
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        context.getSharedPreferences(
            AndroidSettingsRepository.STARTUP_THEME_PREFS_NAME,
            android.content.Context.MODE_PRIVATE,
        ).edit().clear().commit()

        val dataStore = PreferenceDataStoreFactory.create(
            scope = TestScope(testDispatcher),
            produceFile = { tmpFolder.newFile("startup_mirror_${System.nanoTime()}.preferences_pb") },
        )
        val appRepo = AndroidSettingsRepository(
            dataStore = dataStore,
            ioDispatcher = testDispatcher,
            bootCountProvider = { currentBootCount },
            startupThemePrefs = context.getSharedPreferences(
                AndroidSettingsRepository.STARTUP_THEME_PREFS_NAME,
                android.content.Context.MODE_PRIVATE,
            ),
        )

        assertThat(AndroidSettingsRepository.readStartupThemeMode(context)).isEqualTo(ThemeMode.DARK)

        appRepo.setThemeMode(ThemeMode.LIGHT)
        assertThat(AndroidSettingsRepository.readStartupThemeMode(context)).isEqualTo(ThemeMode.LIGHT)

        appRepo.transformGeneralSettings { it.copy(themeMode = ThemeMode.SYSTEM) }
        assertThat(AndroidSettingsRepository.readStartupThemeMode(context)).isEqualTo(ThemeMode.SYSTEM)
    }
}
