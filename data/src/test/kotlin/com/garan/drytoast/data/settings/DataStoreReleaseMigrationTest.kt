package com.garan.drytoast.data.settings

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.garan.drytoast.core.backup.ConfigBackupCodec
import com.garan.drytoast.core.backup.ConfigImportResult
import com.garan.drytoast.core.model.AppAssignment
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.DayOfWeek
import com.garan.drytoast.core.model.FrictionChoice
import com.garan.drytoast.core.model.GeoTrigger
import com.garan.drytoast.core.model.GeoTriggerMode
import com.garan.drytoast.core.model.InstalledApp
import com.garan.drytoast.core.model.NfcTriggerMode
import com.garan.drytoast.core.model.ProfileDefaultRule
import com.garan.drytoast.core.model.ProfileTrigger
import com.garan.drytoast.core.model.ThemeMode
import com.garan.drytoast.core.model.TimeOfDay
import com.garan.drytoast.core.model.TimeWindow
import com.garan.drytoast.core.model.TriggerRule
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Layer 1 CI Release Migration Gate (#325).
 *
 * Exercises committed immutable binary `.preferences_pb` DataStore files and `.json` configuration
 * backups across Dry Toast's historical release eras (`v0.2.4` inline-trigger era, `v0.4.0`
 * previous minor release, and `v0.5.3` latest shipped release) against `HEAD`'s
 * [AndroidSettingsRepository] and [ConfigBackupCodec].
 *
 * Every test copies the immutable golden fixture into a working temp directory, verifies lossless
 * read migration, executes post-upgrade atomic RMW mutations (and reboot shadow promotion where
 * applicable), and cold-reopens a fresh DataStore instance to assert zero post-upgrade data loss.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DataStoreReleaseMigrationTest {

    @get:Rule
    val tmpFolder = TemporaryFolder()

    private fun copyGoldenResourceToWorkingFile(resourceName: String): File {
        val stream = checkNotNull(javaClass.classLoader?.getResourceAsStream("migrations/$resourceName")) {
            "Missing migration fixture migrations/$resourceName on test classpath"
        }
        val bytes = stream.use { it.readBytes() }
        assertThat(bytes).isNotEmpty()
        return tmpFolder.newFile("${System.nanoTime()}_$resourceName").apply {
            writeBytes(bytes)
        }
    }

    private fun readGoldenTextResource(resourceName: String): String {
        val stream = checkNotNull(javaClass.classLoader?.getResourceAsStream("migrations/$resourceName")) {
            "Missing migration fixture migrations/$resourceName on test classpath"
        }
        return stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    @Test
    fun v024BinaryPreferencesPb_migratesLegacyInlineTriggersDefaultsAndSurvivesPostUpgradeProfileEdits() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val workingPb = copyGoldenResourceToWorkingFile("v0_2_4.preferences_pb")
        val store = PreferenceDataStoreFactory.create(
            corruptionHandler = settingsCorruptionHandler(),
            scope = TestScope(dispatcher),
            produceFile = { workingPb },
        )
        val repo = AndroidSettingsRepository(dataStore = store, ioDispatcher = dispatcher)

        val migrated = repo.getSettings()
        assertThat(migrated.general.showUnlocks).isFalse()
        assertThat(migrated.general.showDialerIcon).isFalse()
        assertThat(migrated.general.showHelpIcon).isTrue()
        assertThat(migrated.general.showAppShortcutsInSearch).isTrue()
        assertThat(migrated.general.themeMode).isEqualTo(ThemeMode.DARK)
        assertThat(migrated.general.hardenedOwnerName).isEqualTo("Early Adopter Desk")
        assertThat(migrated.general.breakGlassTagUid).isEqualTo("04:AA:11:22")
        assertThat(migrated.baseProfile.defaultFriction).isEqualTo(FrictionChoice.CARET_TRACING)
        assertThat(
            migrated.baseProfile.appAssignments[
                ComponentKey("com.instagram.android", "com.instagram.mainactivity.InstagramMainActivity", 0L),
            ],
        ).isEqualTo(AppAssignment.Blocked)

        // Legacy inline profile trigger synthesized into SavedTrigger("trigger-v024-inline-bedtime")
        assertThat(migrated.savedTriggers.map { it.id }).containsExactly("trigger-v024-inline-bedtime")
        val bedtimeProfile = migrated.customProfiles.single()
        assertThat(bedtimeProfile.activationRules)
            .containsExactly(TriggerRule(listOf("trigger-v024-inline-bedtime")))

        // Post-upgrade profile-only edit MUST persist both CUSTOM_PROFILES and synthesized SAVED_TRIGGERS
        repo.saveCustomProfile(bedtimeProfile.copy(name = "Night Shutdown v2"))

        val coldWorkingPb = tmpFolder.newFile("cold_v0_2_4_${System.nanoTime()}.preferences_pb")
        workingPb.copyTo(coldWorkingPb, overwrite = true)
        val coldStore = PreferenceDataStoreFactory.create(
            corruptionHandler = settingsCorruptionHandler(),
            scope = TestScope(dispatcher),
            produceFile = { coldWorkingPb },
        )
        val coldReloaded = AndroidSettingsRepository(dataStore = coldStore, ioDispatcher = dispatcher).getSettings()
        assertThat(coldReloaded.customProfiles.single().name).isEqualTo("Night Shutdown v2")
        assertThat(coldReloaded.savedTriggers.map { it.id }).containsExactly("trigger-v024-inline-bedtime")
        assertThat(coldReloaded.customProfiles.single().activationRules)
            .containsExactly(TriggerRule(listOf("trigger-v024-inline-bedtime")))
    }

    @Test
    fun v040BinaryPreferencesPb_migratesPreviousMinorReleaseAndPromotesStagedRebootShadowOnNextBoot() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        var bootCount = 7
        val workingPb = copyGoldenResourceToWorkingFile("v0_4_0.preferences_pb")
        val store = PreferenceDataStoreFactory.create(
            corruptionHandler = settingsCorruptionHandler(),
            scope = TestScope(dispatcher),
            produceFile = { workingPb },
        )
        val repo = AndroidSettingsRepository(
            dataStore = store,
            ioDispatcher = dispatcher,
            bootCountProvider = { bootCount },
        )

        val beforeReboot = repo.getSettings()
        assertThat(beforeReboot.general.showHelpIcon).isFalse()
        assertThat(beforeReboot.general.showAppShortcutsInSearch).isTrue()
        assertThat(beforeReboot.general.themeMode).isEqualTo(ThemeMode.DARK)
        assertThat(beforeReboot.hasPendingRebootChanges).isTrue()
        assertThat(beforeReboot.dpcSuspendedPackages).containsExactly("com.twitter.android")
        assertThat(
            beforeReboot.baseProfile.appAssignments[
                ComponentKey("com.slack", "com.slack.ui.HomeActivity", 10L),
            ],
        ).isEqualTo(AppAssignment.Guarded(FrictionChoice.DRAG_SORT))
        assertThat(
            (beforeReboot.savedTriggersById.getValue("trig-v040-office-geo").trigger as ProfileTrigger.Geo).geo,
        ).isEqualTo(GeoTrigger(51.5237, -0.1025, 200, GeoTriggerMode.INSIDE))
        assertThat(
            (beforeReboot.savedTriggersById.getValue("trig-v040-desk-nfc").trigger as ProfileTrigger.Nfc).nfc.mode,
        ).isEqualTo(NfcTriggerMode.TIMED_SESSION)

        // Simulate device reboot after upgrade -> staged v0.4.0 shadow promotes cleanly to live settings
        bootCount = 8
        repo.promotePendingSettingsOnBoot()

        val afterReboot = repo.getSettings()
        assertThat(afterReboot.hasPendingRebootChanges).isFalse()
        assertThat(afterReboot.general.showUnlocks).isFalse()
        assertThat(afterReboot.general.showHelpIcon).isTrue()
        assertThat(afterReboot.general.guardedSessionGraceMinutes).isEqualTo(15)
        assertThat(afterReboot.general.hardenedLockScreenInfo).isEqualTo("Promoted after reboot")
        assertThat(afterReboot.baseProfile.defaultFriction).isEqualTo(FrictionChoice.RANDOM)
    }

    @Test
    fun v053BinaryPreferencesPb_migratesLatestReleaseShortcutQuickActionsThemeModeAndLatchesLosslessly() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val workingPb = copyGoldenResourceToWorkingFile("v0_5_3.preferences_pb")
        val store = PreferenceDataStoreFactory.create(
            corruptionHandler = settingsCorruptionHandler(),
            scope = TestScope(dispatcher),
            produceFile = { workingPb },
        )
        val repo = AndroidSettingsRepository(dataStore = store, ioDispatcher = dispatcher)

        val loaded = repo.getSettings()
        assertThat(loaded.general.themeMode).isEqualTo(ThemeMode.LIGHT)
        assertThat(loaded.general.showAppShortcutsInSearch).isFalse()
        assertThat(loaded.general.hardenedOwnerName).isEqualTo("Dry Toast v0.5.3")
        assertThat(loaded.breakGlassUntilEpochMillis).isEqualTo(1_950_000_000_000L)
        assertThat(loaded.dpcSuspendedPackages)
            .containsExactly("com.reddit.frontpage", "com.zhiliaoapp.musically")

        assertThat(loaded.baseProfile.quickActions).hasSize(2)
        assertThat(loaded.baseProfile.quickActions[1].shortcutId).isEqualTo("daily_note")
        assertThat(loaded.baseProfile.quickActions[1].parentAppLabel).isEqualTo("Obsidian")

        val weekendSched =
            (loaded.savedTriggersById.getValue("trig-v053-weekend-allday").trigger as ProfileTrigger.Schedule)
                .schedule
        assertThat(weekendSched.dailyWindows[DayOfWeek.SATURDAY]).isEqualTo(TimeWindow.ALL_DAY)
        assertThat(weekendSched.dailyWindows[DayOfWeek.SUNDAY])
            .isEqualTo(TimeWindow(TimeOfDay(0, 0), TimeOfDay(20, 0)))
        assertThat(loaded.customProfiles.single().defaultRule).isEqualTo(ProfileDefaultRule.BLOCK_ALL)
        assertThat(loaded.nfcLatches.getValue("trig-v053-nfc").latchedByTagUid).isEqualTo("04:11:22:33")
        assertThat(loaded.nfcDailyUsage.getValue("trig-v053-nfc").tapCount).isEqualTo(1)

        val calendarQa = InstalledApp(
            component = ComponentKey("com.android.calendar", "com.android.calendar.AllInOneActivity", 0L),
            label = "Calendar",
        )
        repo.transformBaseProfile { current -> current.copy(quickActions = current.quickActions + calendarQa) }
        assertThat(repo.getSettings().baseProfile.quickActions).hasSize(3)
    }

    @Test
    fun v024_v040_and_v053_plaintextAndEncryptedJsonBackups_importAndPersistCleanlyOnHead() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val codec = ConfigBackupCodec(pbkdf2Iterations = ConfigBackupCodec.MIN_PBKDF2_ITERATIONS)

        val v024Result = codec.decode(readGoldenTextResource("v0_2_4_backup.json"))
        assertThat(v024Result).isInstanceOf(ConfigImportResult.Success::class.java)
        val v024Snapshot = (v024Result as ConfigImportResult.Success).snapshot
        assertThat(v024Snapshot.customProfiles.single().trigger).isNotNull()
        assertThat(v024Snapshot.general.showHelpIcon).isTrue()
        assertThat(v024Snapshot.general.themeMode).isEqualTo(ThemeMode.DARK)

        val v024TargetPb = tmpFolder.newFile("imported_v024_${System.nanoTime()}.preferences_pb")
        val v024Store = PreferenceDataStoreFactory.create(
            corruptionHandler = settingsCorruptionHandler(),
            scope = TestScope(dispatcher),
            produceFile = { v024TargetPb },
        )
        val v024Repo = AndroidSettingsRepository(dataStore = v024Store, ioDispatcher = dispatcher)
        assertThat(v024Repo.importConfiguration(v024Snapshot)).isTrue()
        val v024Imported = v024Repo.getSettings()
        assertThat(v024Imported.savedTriggers.map { it.id }).containsExactly("trigger-v024-inline-bedtime")
        assertThat(v024Imported.customProfiles.single().activationRules)
            .containsExactly(TriggerRule(listOf("trigger-v024-inline-bedtime")))

        val v040Result = codec.decode(readGoldenTextResource("v0_4_0_backup.json"))
        assertThat(v040Result).isInstanceOf(ConfigImportResult.Success::class.java)
        val v040Snapshot = (v040Result as ConfigImportResult.Success).snapshot
        assertThat(v040Snapshot.general.showHelpIcon).isFalse()
        assertThat(v040Snapshot.savedTriggers).hasSize(3)
        assertThat(v040Snapshot.customProfiles.single().activationRules).hasSize(2)

        val v053PlainResult = codec.decode(readGoldenTextResource("v0_5_3_backup.json"))
        assertThat(v053PlainResult).isInstanceOf(ConfigImportResult.Success::class.java)

        val encryptedRaw = readGoldenTextResource("v0_5_3_encrypted_backup.json")
        assertThat(codec.decode(encryptedRaw)).isEqualTo(ConfigImportResult.PassphraseRequired)
        val v053EncryptedResult = codec.decode(encryptedRaw, passphrase = ENCRYPTED_FIXTURE_PASSPHRASE)
        assertThat(v053EncryptedResult).isInstanceOf(ConfigImportResult.Success::class.java)

        val importedSnapshot = (v053EncryptedResult as ConfigImportResult.Success).snapshot
        assertThat(importedSnapshot).isEqualTo((v053PlainResult as ConfigImportResult.Success).snapshot)

        val targetPb = tmpFolder.newFile("imported_${System.nanoTime()}.preferences_pb")
        val store = PreferenceDataStoreFactory.create(
            corruptionHandler = settingsCorruptionHandler(),
            scope = TestScope(dispatcher),
            produceFile = { targetPb },
        )
        val repo = AndroidSettingsRepository(dataStore = store, ioDispatcher = dispatcher)
        assertThat(repo.importConfiguration(importedSnapshot)).isTrue()

        val persisted = repo.getSettings()
        assertThat(persisted.general.themeMode).isEqualTo(ThemeMode.LIGHT)
        assertThat(persisted.baseProfile.quickActions[1].shortcutId).isEqualTo("daily_note")
        assertThat(persisted.customProfiles.single().id).isEqualTo("v053-weekend-detox")
    }

    companion object {
        private const val ENCRYPTED_FIXTURE_PASSPHRASE = "drytoast-migration-fixture"
    }
}
