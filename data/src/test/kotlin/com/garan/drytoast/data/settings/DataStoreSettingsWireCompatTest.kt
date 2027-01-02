package com.garan.drytoast.data.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.garan.drytoast.core.backup.ConfigBackupCodec
import com.garan.drytoast.core.backup.ConfigImportResult
import com.garan.drytoast.core.model.AppAssignment
import com.garan.drytoast.core.model.BaseProfileSettings
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.CustomProfile
import com.garan.drytoast.core.model.DayOfWeek
import com.garan.drytoast.core.model.FrictionChoice
import com.garan.drytoast.core.model.GeoTrigger
import com.garan.drytoast.core.model.GeoTriggerMode
import com.garan.drytoast.core.model.NfcTriggerMode
import com.garan.drytoast.core.model.ProfileDefaultRule
import com.garan.drytoast.core.model.ProfileTrigger
import com.garan.drytoast.core.model.SavedTrigger
import com.garan.drytoast.core.model.ScheduleTrigger
import com.garan.drytoast.core.model.ThemeMode
import com.garan.drytoast.core.model.TimeOfDay
import com.garan.drytoast.core.model.TimeWindow
import com.garan.drytoast.core.model.TriggerRule
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
 * Historical on-disk Preferences DataStore wire-compatibility and BUG-9 regression suite (#313).
 *
 * Seeds raw `Preferences` keys directly using exact v0.1–v0.3 key names and JSON schemas to guarantee
 * zero wire breakage across refactors and resilient recovery from legacy/corrupt payloads.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DataStoreSettingsWireCompatTest {

    @get:Rule
    val tmpFolder = TemporaryFolder()

    private val testDispatcher = UnconfinedTestDispatcher()
    private val testScope = TestScope(testDispatcher)

    private var currentBootCount = 42
    private lateinit var dataStore: DataStore<Preferences>
    private lateinit var repository: AndroidSettingsRepository

    @Before
    fun setUp() {
        currentBootCount = 42
        val pbFile = tmpFolder.newFile("wire_compat_${System.nanoTime()}.preferences_pb")
        dataStore = PreferenceDataStoreFactory.create(
            scope = testScope,
            produceFile = { pbFile },
        )
        repository = AndroidSettingsRepository(
            dataStore = dataStore,
            ioDispatcher = testDispatcher,
            bootCountProvider = { currentBootCount },
        )
    }

    @Test
    fun bug9a_stagedShadowWithLegacyInlineProfileTrigger_migratesInlineTriggerIntoEditableSnapshot() =
        runTest(testDispatcher) {
            val legacyProfilesEscaped =
                "[{\\\"id\\\":\\\"legacy-bedtime\\\",\\\"name\\\":\\\"Bedtime\\\",\\\"enabled\\\":true," +
                    "\\\"priority\\\":0,\\\"defaultRule\\\":\\\"BLOCK_ALL\\\",\\\"activationRules\\\":[]," +
                    "\\\"trigger\\\":{\\\"type\\\":\\\"SCHEDULE\\\",\\\"days\\\":[\\\"MONDAY\\\",\\\"TUESDAY\\\"]," +
                    "\\\"startHour\\\":22,\\\"startMinute\\\":0,\\\"endHour\\\":6,\\\"endMinute\\\":30," +
                    "\\\"sameScheduleEveryDay\\\":true},\\\"appAssignments\\\":\\\"\\\"}]"
            dataStore.edit { prefs ->
                prefs[booleanPreferencesKey("require_reboot_for_settings_change")] = true
                prefs[intPreferencesKey("staged_at_boot_count")] = 42
                prefs[stringPreferencesKey("staged_shadow_settings")] = """
                    {
                      "showUnlocks": true,
                      "showRest": true,
                      "showDialerIcon": true,
                      "showHelpIcon": true,
                      "showAppShortcutsInSearch": true,
                      "requireFullTyping": true,
                      "requireReboot": true,
                      "guardedSessionGraceMinutes": 5,
                      "blockNewAppInstalls": false,
                      "hardenedOwnerName": "Dry Toast",
                      "hardenedLockScreenInfo": "",
                      "breakGlassTagUid": "",
                      "breakGlassDurationMinutes": 30,
                      "defaultFriction": "TYPED_INTENTION",
                      "quickActions": "",
                      "appAssignments": "",
                      "savedTriggers": "[]",
                      "customProfiles": "$legacyProfilesEscaped"
                    }
                """.trimIndent()
            }

            val settings = repository.getSettings()
            assertThat(settings.hasPendingRebootChanges).isTrue()

            val editable = settings.editableSnapshot
            assertThat(editable.savedTriggers).hasSize(1)
            val synthesizedTrigger = editable.savedTriggers.single()
            assertThat(synthesizedTrigger.id).isEqualTo("trigger-legacy-bedtime")
            assertThat(synthesizedTrigger.name).isEqualTo("Bedtime")

            val stagedProfile = editable.customProfiles.single()
            assertThat(stagedProfile.activationRules)
                .containsExactly(TriggerRule(listOf("trigger-legacy-bedtime")))
        }

    @Test
    fun bug9b_saveCustomProfileAndSaveTrigger_withSurroundingWhitespaceIds_updateInPlaceWithoutDuplicates() =
        runTest(testDispatcher) {
            val triggerV1 = SavedTrigger(
                id = "morning-trig",
                name = "Morning v1",
                trigger = ProfileTrigger.Schedule(
                    ScheduleTrigger(
                        days = setOf(DayOfWeek.MONDAY),
                        startTime = TimeOfDay(7, 0),
                        endTime = TimeOfDay(9, 0),
                    ),
                ),
            )
            repository.saveTrigger(triggerV1)

            // Save update with accidental surrounding whitespace on ID -> must update in-place, never duplicate!
            repository.saveTrigger(
                triggerV1.copy(
                    id = "  morning-trig  ",
                    name = "  Morning v2  ",
                ),
            )

            val profileV1 = CustomProfile(
                id = "work-prof",
                name = "Work v1",
                priority = 0,
                enabled = true,
                activationRules = listOf(TriggerRule(listOf("morning-trig"))),
            )
            repository.saveCustomProfile(profileV1)
            repository.saveCustomProfile(
                profileV1.copy(
                    id = "  work-prof ",
                    name = " Work v2 ",
                    defaultRule = ProfileDefaultRule.GUARD_ALL,
                ),
            )

            val loaded = repository.getSettings()
            assertThat(loaded.savedTriggers).hasSize(1)
            assertThat(loaded.savedTriggers.single().id).isEqualTo("morning-trig")
            assertThat(loaded.savedTriggers.single().name).isEqualTo("Morning v2")

            assertThat(loaded.customProfiles).hasSize(1)
            assertThat(loaded.customProfiles.single().id).isEqualTo("work-prof")
            assertThat(loaded.customProfiles.single().name).isEqualTo("Work v2")
            assertThat(loaded.customProfiles.single().defaultRule).isEqualTo(ProfileDefaultRule.GUARD_ALL)

            // Export -> Import via ConfigBackupCodec must succeed cleanly with zero duplicate-ID errors!
            val codec = ConfigBackupCodec(pbkdf2Iterations = ConfigBackupCodec.MIN_PBKDF2_ITERATIONS)
            val exported = codec.encode(loaded.editableSnapshot)
            val imported = codec.decode(exported)
            assertThat(imported).isInstanceOf(ConfigImportResult.Success::class.java)
        }

    @Test
    fun bug9c_corruptDataStoreWithDuplicateAndOverLimitQuickActions_deduplicatesAndClampsWithoutCrashing() =
        runTest(testDispatcher) {
            // Seed 9 Quick Actions including duplicate entries and an orphaned shortcut missing parentAppLabel
            dataStore.edit { prefs ->
                prefs[stringPreferencesKey("quick_actions")] = """
                    [
                      {"component": "com.app1/com.app1.Main#0", "label": "App 1"},
                      {"component": "com.app1/com.app1.Main#0", "label": "App 1 Duplicate"},
                      {"component": "com.app1/com.app1.Main#0", "label": "Shortcut Missing Parent", "shortcutId": "s1"},
                      {"component": "com.app2/com.app2.Main#0", "label": "App 2"},
                      {"component": "com.app3/com.app3.Main#0", "label": "App 3"},
                      {"component": "com.app4/com.app4.Main#0", "label": "App 4"},
                      {"component": "com.app5/com.app5.Main#0", "label": "App 5"},
                      {"component": "com.app6/com.app6.Main#0", "label": "App 6"},
                      {"component": "com.app7/com.app7.Main#0", "label": "App 7"},
                      {"component": "com.app8/com.app8.Main#0", "label": "App 8 Overflow"},
                      {"component": "com.app9/com.app9.Main#0", "label": "App 9 Overflow"}
                    ]
                """.trimIndent()
            }

            // Previously threw IllegalArgumentException inside BaseProfileSettings.init!
            val settings = repository.getSettings()
            assertThat(settings.baseProfile.quickActions).hasSize(BaseProfileSettings.MAX_QUICK_ACTIONS)
            assertThat(settings.baseProfile.quickActions.map { it.label })
                .containsExactly("App 1", "App 2", "App 3", "App 4", "App 5", "App 6", "App 7")
                .inOrder()
        }

    @Test
    fun fullV01ToV03FlatKeysAndJsonGoldenPayload_readsAndRoundTripsEveryFieldLosslessly() = runTest(testDispatcher) {
        dataStore.edit { prefs ->
            prefs[booleanPreferencesKey("show_unlocks")] = false
            prefs[booleanPreferencesKey("show_rest")] = false
            prefs[booleanPreferencesKey("show_dialer_icon")] = false
            prefs[booleanPreferencesKey("show_help_icon")] = false
            prefs[booleanPreferencesKey("show_app_shortcuts_in_search")] = false
            prefs[booleanPreferencesKey("require_full_typing")] = true
            prefs[booleanPreferencesKey("require_reboot_for_settings_change")] = true
            prefs[booleanPreferencesKey("has_seen_first_run_hint")] = true
            prefs[booleanPreferencesKey("has_completed_onboarding")] = true
            prefs[intPreferencesKey("guarded_session_grace_minutes")] = 15
            prefs[booleanPreferencesKey("block_new_app_installs")] = true
            prefs[stringPreferencesKey("hardened_owner_name")] = "Garan Studio"
            prefs[stringPreferencesKey("hardened_lock_screen_info")] = "Return to desk"
            prefs[stringPreferencesKey("break_glass_tag_uid")] = "04a1b2c3"
            prefs[intPreferencesKey("break_glass_duration_minutes")] = 60
            prefs[stringPreferencesKey("theme_mode")] = "LIGHT"
            prefs[longPreferencesKey("break_glass_until_epoch_millis")] = 1_900_000_000_000L
            prefs[booleanPreferencesKey("settings_locked")] = false
            prefs[stringPreferencesKey("dpc_suspended_packages")] = "com.social.a;com.social.b"
            prefs[stringPreferencesKey("default_friction")] = "DRAG_SORT"
            prefs[stringPreferencesKey("quick_actions")] = """
                    [
                      {"component": "com.notes/com.notes.Main", "label": "Notes"},
                      {
                        "component": "com.notes/com.notes.Main#0",
                        "label": "New Note",
                        "shortcutId": "new_note",
                        "parentAppLabel": "Notes"
                      }
                    ]
            """.trimIndent()
            prefs[stringPreferencesKey("app_assignments")] = """
                    com.social.a/com.social.a.Main=B
                    com.social.b/com.social.b.Main#0=G:CARET_TRACING
                    com.social.c/com.social.c.Main#10=G
                    com.notes/com.notes.Main#0=S
            """.trimIndent()
            prefs[stringPreferencesKey("saved_triggers")] = """
                    [
                      {
                        "id": "trig-geo",
                        "name": "Office",
                        "trigger": {
                          "type": "GEO",
                          "latitude": 51.5074,
                          "longitude": -0.1278,
                          "radiusMeters": 250,
                          "mode": "OUTSIDE"
                        }
                      },
                      {
                        "id": "trig-nfc",
                        "name": "Desk Card",
                        "trigger": {
                          "type": "NFC",
                          "mode": "TIMED_SESSION",
                          "durationMinutes": 45,
                          "maxDailyUses": 3,
                          "tags": [{"uid": "aa:bb:cc:dd", "label": "Desk"}]
                        }
                      }
                    ]
            """.trimIndent()
            prefs[stringPreferencesKey("custom_profiles")] = """
                    [
                      {
                        "id": "prof-1",
                        "name": "Office Focus",
                        "enabled": true,
                        "priority": 0,
                        "colorIndex": 2,
                        "defaultRule": "GUARD_ALL",
                        "frictionOverride": "RANDOM",
                        "activationRules": [["trig-geo", "trig-nfc"]],
                        "appAssignments": "com.notes/com.notes.Main#0=S"
                      }
                    ]
            """.trimIndent()
            prefs[stringPreferencesKey("nfc_latches")] = """
                    [
                      {
                        "triggerId": "trig-nfc",
                        "latchedAtEpochMillis": 1000,
                        "expiresAtEpochMillis": 2701000,
                        "latchedByTagUid": "aabbccdd"
                      }
                    ]
            """.trimIndent()
            prefs[stringPreferencesKey("nfc_daily_usage")] = """
                    [
                      {"triggerId": "trig-nfc", "localDate": "2026-12-13", "tapCount": 2}
                    ]
            """.trimIndent()
            prefs[intPreferencesKey("staged_at_boot_count")] = 42
            prefs[stringPreferencesKey("staged_shadow_settings")] = """
                    {
                      "showUnlocks": true,
                      "showRest": false,
                      "showDialerIcon": false,
                      "showHelpIcon": false,
                      "showAppShortcutsInSearch": false,
                      "requireFullTyping": false,
                      "requireReboot": true,
                      "guardedSessionGraceMinutes": 5,
                      "blockNewAppInstalls": false,
                      "hardenedOwnerName": "Garan Studio",
                      "hardenedLockScreenInfo": "Return to desk",
                      "breakGlassTagUid": "04:A1:B2:C3",
                      "breakGlassDurationMinutes": 60,
                      "defaultFriction": "TYPED_INTENTION",
                      "quickActions": "[{\"component\":\"com.notes/com.notes.Main#0\",\"label\":\"Notes\"}]",
                      "appAssignments": "com.social.a/com.social.a.Main#0=B",
                      "savedTriggers": "[]",
                      "customProfiles": "[]"
                    }
            """.trimIndent()
        }

        val loaded = repository.getSettings()
        assertThat(loaded.general.showUnlocks).isFalse()
        assertThat(loaded.general.showAppShortcutsInSearch).isFalse()
        assertThat(loaded.general.requireFullTypingOfGuardedApps).isTrue()
        assertThat(loaded.general.requireRebootForSettingsChange).isTrue()
        assertThat(loaded.general.hasSeenFirstRunHint).isTrue()
        assertThat(loaded.general.hasCompletedOnboarding).isTrue()
        assertThat(loaded.general.guardedSessionGraceMinutes).isEqualTo(15)
        assertThat(loaded.general.blockNewAppInstalls).isTrue()
        assertThat(loaded.general.hardenedOwnerName).isEqualTo("Garan Studio")
        assertThat(loaded.general.hardenedLockScreenInfo).isEqualTo("Return to desk")
        assertThat(loaded.general.breakGlassTagUid).isEqualTo("04:A1:B2:C3")
        assertThat(loaded.general.breakGlassDurationMinutes).isEqualTo(60)
        assertThat(loaded.general.themeMode).isEqualTo(ThemeMode.LIGHT)
        assertThat(loaded.breakGlassUntilEpochMillis).isEqualTo(1_900_000_000_000L)
        assertThat(loaded.dpcSuspendedPackages).containsExactly("com.social.a", "com.social.b")

        assertThat(loaded.baseProfile.defaultFriction).isEqualTo(FrictionChoice.DRAG_SORT)
        assertThat(loaded.baseProfile.quickActions).hasSize(2)
        assertThat(loaded.baseProfile.quickActions[1].shortcutId).isEqualTo("new_note")
        assertThat(
            loaded.baseProfile.appAssignments[ComponentKey("com.social.b", "com.social.b.Main", 0L)],
        ).isEqualTo(AppAssignment.Guarded(FrictionChoice.CARET_TRACING))
        assertThat(
            loaded.baseProfile.appAssignments[ComponentKey("com.social.c", "com.social.c.Main", 10L)],
        ).isEqualTo(AppAssignment.Guarded(null))

        val geo = (loaded.savedTriggersById.getValue("trig-geo").trigger as ProfileTrigger.Geo).geo
        assertThat(geo).isEqualTo(GeoTrigger(51.5074, -0.1278, 250, GeoTriggerMode.OUTSIDE))
        val nfc = (loaded.savedTriggersById.getValue("trig-nfc").trigger as ProfileTrigger.Nfc).nfc
        assertThat(nfc.mode).isEqualTo(NfcTriggerMode.TIMED_SESSION)
        assertThat(nfc.durationMinutes).isEqualTo(45)
        assertThat(nfc.maxDailyUses).isEqualTo(3)
        assertThat(nfc.tags.single().normalizedUid).isEqualTo("AA:BB:CC:DD")

        val profile = loaded.customProfiles.single()
        assertThat(profile.defaultRule).isEqualTo(ProfileDefaultRule.GUARD_ALL)
        assertThat(profile.frictionOverride).isEqualTo(FrictionChoice.RANDOM)
        assertThat(profile.activationRules).containsExactly(TriggerRule(listOf("trig-geo", "trig-nfc")))
        assertThat(loaded.nfcLatches.getValue("trig-nfc").latchedByTagUid).isEqualTo("AA:BB:CC:DD")
        assertThat(loaded.nfcDailyUsage.getValue("trig-nfc").tapCount).isEqualTo(2)

        assertThat(loaded.hasPendingRebootChanges).isTrue()
        assertThat(loaded.editableSnapshot.general.showUnlocks).isTrue()
        assertThat(loaded.editableSnapshot.general.guardedSessionGraceMinutes).isEqualTo(5)
        assertThat(loaded.editableSnapshot.baseProfile.quickActions).hasSize(1)

        // Reboot promotion must write all staged fields cleanly into the exact flat DataStore keys
        currentBootCount = 43
        repository.promotePendingSettingsOnBoot()
        val reloadedRepo = AndroidSettingsRepository(
            dataStore = dataStore,
            ioDispatcher = testDispatcher,
            bootCountProvider = { currentBootCount },
        )
        val afterPromotion = reloadedRepo.getSettings()
        assertThat(afterPromotion.hasPendingRebootChanges).isFalse()
        assertThat(afterPromotion.general.showUnlocks).isTrue()
        assertThat(afterPromotion.general.guardedSessionGraceMinutes).isEqualTo(5)
        assertThat(afterPromotion.general.themeMode).isEqualTo(ThemeMode.LIGHT)
        assertThat(afterPromotion.baseProfile.quickActions).hasSize(1)
    }

    @Test
    fun allDayScheduleWindows_roundTripLosslesslyThroughDataStoreAndConfigBackupCodec() = runTest(testDispatcher) {
        val uniformWeekendAllDay = SavedTrigger(
            id = "trig-weekend-all-day",
            name = "Weekend Unplug",
            trigger = ProfileTrigger.Schedule(
                ScheduleTrigger(
                    days = setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY),
                    startTime = TimeOfDay(0, 0),
                    endTime = TimeOfDay(0, 0),
                    sameScheduleEveryDay = true,
                ),
            ),
        )
        val mixedPerDayAllDay = SavedTrigger(
            id = "trig-mixed-all-day",
            name = "Friday Night & Saturday",
            trigger = ProfileTrigger.Schedule(
                ScheduleTrigger(
                    dailyWindows = mapOf(
                        DayOfWeek.FRIDAY to TimeWindow(TimeOfDay(18, 0), TimeOfDay(23, 0)),
                        DayOfWeek.SATURDAY to TimeWindow.ALL_DAY,
                    ),
                    sameScheduleEveryDay = false,
                ),
            ),
        )

        repository.saveTrigger(uniformWeekendAllDay)
        repository.saveTrigger(mixedPerDayAllDay)

        val coldReloadedRepo = AndroidSettingsRepository(
            dataStore = dataStore,
            ioDispatcher = testDispatcher,
            bootCountProvider = { currentBootCount },
        )
        val reloaded = coldReloadedRepo.getSettings()
        val loadedUniform =
            (reloaded.savedTriggersById.getValue("trig-weekend-all-day").trigger as ProfileTrigger.Schedule)
                .schedule
        val loadedMixed =
            (reloaded.savedTriggersById.getValue("trig-mixed-all-day").trigger as ProfileTrigger.Schedule)
                .schedule

        assertThat(loadedUniform.dailyWindows[DayOfWeek.SATURDAY]).isEqualTo(TimeWindow.ALL_DAY)
        assertThat(loadedUniform.dailyWindows[DayOfWeek.SATURDAY]?.isAllDay).isTrue()
        assertThat(loadedUniform.isActive(DayOfWeek.SATURDAY, TimeOfDay(23, 59))).isTrue()
        assertThat(loadedUniform.isActive(DayOfWeek.MONDAY, TimeOfDay(0, 0))).isFalse()

        assertThat(loadedMixed.dailyWindows[DayOfWeek.FRIDAY])
            .isEqualTo(TimeWindow(TimeOfDay(18, 0), TimeOfDay(23, 0)))
        assertThat(loadedMixed.dailyWindows[DayOfWeek.SATURDAY]).isEqualTo(TimeWindow.ALL_DAY)

        val codec = ConfigBackupCodec(pbkdf2Iterations = ConfigBackupCodec.MIN_PBKDF2_ITERATIONS)
        val decoded = codec.decode(codec.encode(reloaded.editableSnapshot))
        assertThat(decoded).isInstanceOf(ConfigImportResult.Success::class.java)
        val decodedTriggers = (decoded as ConfigImportResult.Success).snapshot.savedTriggers.associateBy { it.id }
        assertThat(decodedTriggers.getValue("trig-weekend-all-day")).isEqualTo(uniformWeekendAllDay)
        assertThat(decodedTriggers.getValue("trig-mixed-all-day")).isEqualTo(mixedPerDayAllDay)
    }

    @Test
    fun legacyInlineProfileTrigger_mutatingProfileWithoutTouchingTriggers_persistsSynthesizedSavedTriggerToDisk() =
        runTest(testDispatcher) {
            // Seed v0.2.x legacy inline profile trigger with NO saved_triggers key on disk
            dataStore.edit { prefs ->
                prefs.remove(stringPreferencesKey("saved_triggers"))
                prefs[stringPreferencesKey("custom_profiles")] = """
                    [
                      {
                        "id": "legacy-focus",
                        "name": "Deep Work",
                        "enabled": true,
                        "priority": 0,
                        "defaultRule": "BLOCK_ALL",
                        "activationRules": [],
                        "trigger": {
                          "type": "SCHEDULE",
                          "days": ["MONDAY", "WEDNESDAY"],
                          "startHour": 9,
                          "startMinute": 0,
                          "endHour": 12,
                          "endMinute": 0,
                          "sameScheduleEveryDay": true
                        },
                        "appAssignments": ""
                      }
                    ]
                """.trimIndent()
            }

            val firstRead = repository.getSettings()
            assertThat(firstRead.savedTriggers.map { it.id }).containsExactly("trigger-legacy-focus")

            // Mutate ONLY customProfiles (e.g., user toggles profile disabled, then re-enables)
            repository.saveCustomProfile(firstRead.customProfiles.single().copy(enabled = false))

            // Cold-reload from the same DataStore -> synthesized savedTrigger MUST exist on disk!
            val coldRepo = AndroidSettingsRepository(
                dataStore = dataStore,
                ioDispatcher = testDispatcher,
                bootCountProvider = { currentBootCount },
            )
            val afterColdReload = coldRepo.getSettings()
            assertThat(afterColdReload.savedTriggers).hasSize(1)
            assertThat(afterColdReload.savedTriggers.single().id).isEqualTo("trigger-legacy-focus")
            assertThat(afterColdReload.customProfiles.single().activationRules)
                .containsExactly(TriggerRule(listOf("trigger-legacy-focus")))
        }

    @Test
    fun collidingBreakGlassNfcTrigger_clearingBreakGlassUid_doesNotResurrectStrippedTriggerFromRawDisk() =
        runTest(testDispatcher) {
            dataStore.edit { prefs ->
                prefs[stringPreferencesKey("break_glass_tag_uid")] = "04:A1:B2:C3"
                prefs[stringPreferencesKey("saved_triggers")] = """
                    [
                      {
                        "id": "colliding-nfc",
                        "name": "Zombie Desk Tag",
                        "trigger": {
                          "type": "NFC",
                          "mode": "TOGGLE_ON_TAP",
                          "durationMinutes": 30,
                          "tags": [{"uid": "04:A1:B2:C3", "label": "Emergency"}]
                        }
                      },
                      {
                        "id": "valid-nfc",
                        "name": "Valid Desk Tag",
                        "trigger": {
                          "type": "NFC",
                          "mode": "TOGGLE_ON_TAP",
                          "durationMinutes": 30,
                          "tags": [{"uid": "04:FF:EE:DD", "label": "Office"}]
                        }
                      }
                    ]
                """.trimIndent()
            }

            val firstReadTriggers = repository.getSettings().savedTriggersById
            assertThat((firstReadTriggers.getValue("colliding-nfc").trigger as ProfileTrigger.Nfc).nfc.tags)
                .isEmpty()
            assertThat(
                (firstReadTriggers.getValue("valid-nfc").trigger as ProfileTrigger.Nfc).nfc.tags.map {
                    it.normalizedUid
                },
            ).containsExactly("04:FF:EE:DD")

            // User clears Break-Glass NFC UID -> stripped zombie tag UID must NOT resurrect from raw disk!
            repository.transformGeneralSettings { it.copy(breakGlassTagUid = null) }

            val coldRepo = AndroidSettingsRepository(
                dataStore = dataStore,
                ioDispatcher = testDispatcher,
                bootCountProvider = { currentBootCount },
            )
            val afterClearTriggers = coldRepo.getSettings().savedTriggersById
            assertThat((afterClearTriggers.getValue("colliding-nfc").trigger as ProfileTrigger.Nfc).nfc.tags)
                .isEmpty()
            assertThat(
                (afterClearTriggers.getValue("valid-nfc").trigger as ProfileTrigger.Nfc).nfc.tags.map {
                    it.normalizedUid
                },
            ).containsExactly("04:FF:EE:DD")
        }

    @Test
    fun outOfRangeScheduleHoursAndNonFiniteGeoCoordinates_skipMalformedTriggersAndIsolateSectionsWithoutCrashing() =
        runTest(testDispatcher) {
            dataStore.edit { prefs ->
                prefs[booleanPreferencesKey("show_unlocks")] = false
                prefs[stringPreferencesKey("app_assignments")] = "com.notes/com.notes.Main#0=B"
                prefs[stringPreferencesKey("staged_shadow_settings")] = "{{not-valid-json"
                prefs[stringPreferencesKey("saved_triggers")] = """
                    [
                      {
                        "id": "bad-sched",
                        "name": "Out Of Range Hours",
                        "trigger": {
                          "type": "SCHEDULE",
                          "days": ["MONDAY"],
                          "startHour": 99,
                          "startMinute": -15,
                          "endHour": -3,
                          "endMinute": 88,
                          "sameScheduleEveryDay": true
                        }
                      },
                      {
                        "id": "nan-geo",
                        "name": "NaN Coordinates",
                        "trigger": {
                          "type": "GEO",
                          "latitude": "NaN",
                          "longitude": "Infinity",
                          "radiusMeters": 200,
                          "mode": "INSIDE"
                        }
                      },
                      {
                        "id": "valid-geo",
                        "name": "Clamped Valid Coordinates",
                        "trigger": {
                          "type": "GEO",
                          "latitude": 95.0,
                          "longitude": -195.0,
                          "radiusMeters": 200,
                          "mode": "INSIDE"
                        }
                      }
                    ]
                """.trimIndent()
            }

            val loaded = repository.getSettings()
            assertThat(loaded.general.showUnlocks).isFalse()
            assertThat(loaded.hasPendingRebootChanges).isFalse()
            assertThat(loaded.baseProfile.appAssignments)
                .containsKey(ComponentKey("com.notes", "com.notes.Main", 0L))
            assertThat(loaded.savedTriggers.map { it.id }).containsExactly("valid-geo")

            val clampedGeo = (loaded.savedTriggersById.getValue("valid-geo").trigger as ProfileTrigger.Geo).geo
            assertThat(clampedGeo.latitude).isEqualTo(90.0)
            assertThat(clampedGeo.longitude).isEqualTo(-180.0)
        }

    @Test
    fun truncatedOrGarbagePreferencesProtobufFile_selfHealsViaReplaceFileCorruptionHandlerOnReadAndEdit() =
        runTest(testDispatcher) {
            val corruptPbFile = tmpFolder.newFile("corrupt_${System.nanoTime()}.preferences_pb")
            corruptPbFile.writeBytes(byteArrayOf(0xFF.toByte(), 0x01, 0x7F, 0x3A, 0x00, 0x99.toByte()))

            val guardedStore = PreferenceDataStoreFactory.create(
                corruptionHandler = settingsCorruptionHandler(),
                scope = testScope,
                produceFile = { corruptPbFile },
            )
            val guardedRepo = AndroidSettingsRepository(
                dataStore = guardedStore,
                ioDispatcher = testDispatcher,
                bootCountProvider = { currentBootCount },
            )

            // 1. Read self-heals to default DryToastSettings instead of crashing
            val recovered = guardedRepo.getSettings()
            assertThat(recovered.general.showUnlocks).isFalse()

            // 2. Subsequent atomic RMW edit succeeds instead of throwing CorruptionException forever!
            guardedRepo.transformGeneralSettings { it.copy(showUnlocks = true, hardenedOwnerName = "Recovered") }

            val afterWrite = guardedRepo.getSettings()
            assertThat(afterWrite.general.showUnlocks).isTrue()
            assertThat(afterWrite.general.hardenedOwnerName).isEqualTo("Recovered")
        }

    @Test
    fun autoLockTriggerLatchesAndHandledCycles_roundTripAndLegacyNfcPayloadsUpgradeWithSafeDefaults() =
        runTest(testDispatcher) {
            // 1. Pre-v0.9.0 NFC trigger JSON without autoLock* keys upgrades with TOGGLE_ON_TAP / lockSettings = false
            dataStore.edit { prefs ->
                prefs[stringPreferencesKey("saved_triggers")] = """
                    [
                      {
                        "id": "legacy-nfc",
                        "name": "Desk",
                        "trigger": {
                          "type": "NFC",
                          "mode": "TOGGLE_ON_TAP",
                          "durationMinutes": 60,
                          "tags": [{"uid": "04:A2:3F:8B", "label": "Desk"}]
                        }
                      }
                    ]
                """.trimIndent()
            }
            val upgraded = (repository.getSettings().savedTriggers.single().trigger as ProfileTrigger.Nfc).nfc
            assertThat(upgraded.mode).isEqualTo(com.garan.drytoast.core.model.NfcTriggerMode.TOGGLE_ON_TAP)
            assertThat(upgraded.lockSettingsWhileActive).isFalse()
            assertThat(upgraded.autoLockEndTime).isEqualTo(com.garan.drytoast.core.model.TimeOfDay(17, 0))

            // 2. Full AUTO_LOCK trigger (both Tag-only and wall-clock end time), extended latch metadata, and handled cycles
            val tagOnlyAuto = SavedTrigger(
                id = "auto-tag-only",
                name = "Fridge",
                trigger = ProfileTrigger.Nfc(
                    com.garan.drytoast.core.model.NfcTrigger(
                        tags = listOf(com.garan.drytoast.core.model.NfcTagEntry("04:A2:3F:8B", "Fridge")),
                        mode = com.garan.drytoast.core.model.NfcTriggerMode.AUTO_LOCK,
                        autoLockDays = setOf(
                            com.garan.drytoast.core.model.DayOfWeek.MONDAY,
                            com.garan.drytoast.core.model.DayOfWeek.FRIDAY,
                        ),
                        autoLockTime = com.garan.drytoast.core.model.TimeOfDay(21, 30),
                        autoLockEndTime = null,
                        lockSettingsWhileActive = true,
                    ),
                ),
            )
            repository.saveTrigger(tagOnlyAuto)
            repository.updateNfcLatches(
                latches = mapOf(
                    "auto-tag-only" to com.garan.drytoast.core.model.NfcLatchState(
                        triggerId = "auto-tag-only",
                        latchedAtEpochMillis = 10_000L,
                        expiresAtEpochMillis = null,
                        latchedByTagUid = null,
                        cycleAnchorEpochMillis = 9_000L,
                        autoLockCycleKey = "2027-01-01T21:30",
                        settingsLockCleared = false,
                        isEnforcingProfile = false,
                    ),
                ),
                dailyUsage = null,
                autoLockHandledCycles = mapOf("auto-tag-only" to "2027-01-01T21:30"),
            )

            val freshReader = AndroidSettingsRepository(
                dataStore = dataStore,
                ioDispatcher = testDispatcher,
                bootCountProvider = { currentBootCount },
            )
            val persisted = freshReader.getSettings()
            val loadedNfc = (persisted.savedTriggersById.getValue("auto-tag-only").trigger as ProfileTrigger.Nfc).nfc
            assertThat(loadedNfc.mode).isEqualTo(com.garan.drytoast.core.model.NfcTriggerMode.AUTO_LOCK)
            assertThat(loadedNfc.autoLockDays).containsExactly(
                com.garan.drytoast.core.model.DayOfWeek.MONDAY,
                com.garan.drytoast.core.model.DayOfWeek.FRIDAY,
            ).inOrder()
            assertThat(loadedNfc.autoLockTime).isEqualTo(com.garan.drytoast.core.model.TimeOfDay(21, 30))
            assertThat(loadedNfc.autoLockEndTime).isNull()
            assertThat(loadedNfc.lockSettingsWhileActive).isTrue()

            val loadedLatch = persisted.nfcLatches.getValue("auto-tag-only")
            assertThat(loadedLatch.cycleAnchorEpochMillis).isEqualTo(9_000L)
            assertThat(loadedLatch.autoLockCycleKey).isEqualTo("2027-01-01T21:30")
            assertThat(loadedLatch.isEnforcingProfile).isFalse()
            assertThat(persisted.nfcAutoLockHandledCycles).containsEntry("auto-tag-only", "2027-01-01T21:30")
        }

    @Test
    fun barcodeTagsBreakGlassBarcodeAndLatchedBarcodeTagId_roundTripAcrossLiveAndStagedDataStore() =
        runTest(testDispatcher) {
            val cerealTag = com.garan.drytoast.core.model.BarcodeTagHasher.createRegisteredBarcode(
                rawPayload = "5000168001234",
                symbology = com.garan.drytoast.core.model.BarcodeSymbology.EAN_13,
                label = "Fridge Cereal",
                id = "cereal-1",
                iterations = 1_000,
            )
            val breakGlassQr = com.garan.drytoast.core.model.BarcodeTagHasher.createRegisteredBarcode(
                rawPayload = "https://example.org/emergency-card",
                symbology = com.garan.drytoast.core.model.BarcodeSymbology.QR_CODE,
                label = "Safe Card",
                id = "bg-qr-1",
                iterations = 1_000,
            )
            repository.transformGeneralSettings {
                it.copy(
                    breakGlassBarcodeTag = breakGlassQr,
                    barcodeScanButtonVisibility = com.garan.drytoast.core.model.BarcodeScanButtonVisibility.ALWAYS,
                )
            }
            repository.saveTrigger(
                SavedTrigger(
                    id = "cereal-trig",
                    name = "Kitchen",
                    trigger = ProfileTrigger.Nfc(
                        com.garan.drytoast.core.model.NfcTrigger(
                            barcodeTags = listOf(cerealTag),
                            mode = com.garan.drytoast.core.model.NfcTriggerMode.TOGGLE_ON_TAP,
                        ),
                    ),
                ),
            )
            repository.updateNfcLatches(
                latches = mapOf(
                    "cereal-trig" to com.garan.drytoast.core.model.NfcLatchState(
                        triggerId = "cereal-trig",
                        latchedAtEpochMillis = 5_000L,
                        latchedByTagUid = cerealTag.tagId, // "bc:cereal-1" (mixed/lower case must be preserved!)
                    ),
                ),
                dailyUsage = emptyMap(),
            )

            val freshReader = AndroidSettingsRepository(
                dataStore = dataStore,
                ioDispatcher = testDispatcher,
                bootCountProvider = { currentBootCount },
            )
            val loaded = freshReader.getSettings()
            assertThat(loaded.general.breakGlassBarcodeTag).isEqualTo(breakGlassQr)
            assertThat(loaded.general.barcodeScanButtonVisibility)
                .isEqualTo(com.garan.drytoast.core.model.BarcodeScanButtonVisibility.ALWAYS)
            val loadedNfc = (loaded.savedTriggersById.getValue("cereal-trig").trigger as ProfileTrigger.Nfc).nfc
            assertThat(loadedNfc.barcodeTags).containsExactly(cerealTag)
            val loadedLatch = loaded.nfcLatches.getValue("cereal-trig")
            assertThat(loadedLatch.latchedByTagUid).isEqualTo("bc:cereal-1")
            assertThat(loadedLatch.reconcileWith(loadedNfc, 6_000L)).isNotNull()

            // Verify legacy barcode JSON without kdfIterations defaults to DEFAULT_ITERATIONS (10_000)
            // and out-of-bounds kdfIterations JSON drops cleanly without crashing
            val legacyTagJson = org.json.JSONObject().apply {
                put("id", "legacy-bc")
                put("symbology", "EAN_13")
                put("saltBase64", cerealTag.saltBase64)
                put("verifierHashBase64", cerealTag.verifierHashBase64)
                put("maskedTail", "••••1234")
                put("label", "Legacy")
            }
            val parsedLegacy = TagCodec.deserializeBarcodeTag(legacyTagJson)
            assertThat(parsedLegacy).isNotNull()
            assertThat(parsedLegacy!!.kdfIterations)
                .isEqualTo(com.garan.drytoast.core.model.BarcodeTagHasher.DEFAULT_ITERATIONS)

            val outOfBoundsJson = org.json.JSONObject(legacyTagJson.toString()).apply {
                put("kdfIterations", 999_999_999)
            }
            assertThat(TagCodec.deserializeBarcodeTag(outOfBoundsJson)).isNull()
        }
}
