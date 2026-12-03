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
import com.garan.drytoast.core.model.ProfileTrigger
import com.garan.drytoast.core.model.SavedTrigger
import com.garan.drytoast.core.model.ScheduleTrigger
import com.garan.drytoast.core.model.StagedSettingsSnapshot
import com.garan.drytoast.core.model.ThemeMode
import com.garan.drytoast.core.model.TimeOfDay
import com.garan.drytoast.core.model.TriggerRule
import com.garan.drytoast.core.port.SettingsRepository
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
