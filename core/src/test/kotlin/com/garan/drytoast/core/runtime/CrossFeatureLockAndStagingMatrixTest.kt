package com.garan.drytoast.core.runtime

import com.garan.drytoast.core.backup.ConfigBackupCodec
import com.garan.drytoast.core.backup.ConfigImportError
import com.garan.drytoast.core.backup.ConfigImportResult
import com.garan.drytoast.core.cascading.AutoLockCycleEvaluator
import com.garan.drytoast.core.cascading.CascadingResolutionEngine
import com.garan.drytoast.core.cascading.NfcTapOutcome
import com.garan.drytoast.core.cascading.ScheduleHorizonCalculator
import com.garan.drytoast.core.model.AppAccessState
import com.garan.drytoast.core.model.AppAssignment
import com.garan.drytoast.core.model.BarcodeSymbology
import com.garan.drytoast.core.model.BarcodeTagHasher
import com.garan.drytoast.core.model.BaseProfileSettings
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.CustomProfile
import com.garan.drytoast.core.model.DayOfWeek
import com.garan.drytoast.core.model.DryToastSettings
import com.garan.drytoast.core.model.GeneralSettings
import com.garan.drytoast.core.model.GeoTrigger
import com.garan.drytoast.core.model.LocationFix
import com.garan.drytoast.core.model.NfcLatchState
import com.garan.drytoast.core.model.NfcTagEntry
import com.garan.drytoast.core.model.NfcTrigger
import com.garan.drytoast.core.model.NfcTriggerMode
import com.garan.drytoast.core.model.ProfileTrigger
import com.garan.drytoast.core.model.SavedTrigger
import com.garan.drytoast.core.model.ScannedTag
import com.garan.drytoast.core.model.ScheduleTrigger
import com.garan.drytoast.core.model.StagedSettingsSnapshot
import com.garan.drytoast.core.model.TimeOfDay
import com.garan.drytoast.core.model.TriggerRule
import com.garan.drytoast.core.port.LocalDayTime
import com.garan.drytoast.core.settings.SettingsNormalizer
import com.garan.drytoast.core.settings.SettingsStateReducer
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class CrossFeatureLockAndStagingMatrixTest {

    private val fridgeTag = NfcTagEntry(uid = "04:A2:3F:8B", label = "Fridge")
    private val deskTag = NfcTagEntry(uid = "04:B1:22:99", label = "Desk")
    private val socialApp = ComponentKey("com.example.social", "com.example.social.MainActivity")

    @Test
    fun dstSpringForwardAndFallBack_2200To0700AutoLock_expiresAtExact0700LocalWallClockAndSchedulesHorizon() {
        val nyZone = ZoneId.of("America/New_York")
        val nfc = NfcTrigger(
            tags = listOf(fridgeTag),
            mode = NfcTriggerMode.AUTO_LOCK,
            autoLockTime = TimeOfDay(22, 0),
            autoLockEndTime = TimeOfDay(7, 0),
        )
        val saved = SavedTrigger(id = "nfc-sleep", name = "Sleep", trigger = ProfileTrigger.Nfc(nfc))
        val profile = CustomProfile(
            id = "sleep",
            name = "Sleep",
            enabled = true,
            trigger = null,
            activationRules = listOf(TriggerRule(listOf("nfc-sleep"))),
        )

        // 1. DST Spring-Forward (Sat 2026-03-07 22:00 EST -> Sun 2026-03-08 07:00 EDT = 8 real hours, NOT 08:00 EDT!)
        val sat2200Est = ZonedDateTime.of(2026, 3, 7, 22, 0, 0, 0, nyZone).toInstant().toEpochMilli()
        val sun0700Edt = ZonedDateTime.of(2026, 3, 8, 7, 0, 0, 0, nyZone).toInstant().toEpochMilli()
        assertThat(sun0700Edt - sat2200Est).isEqualTo(8 * 60 * 60_000L)

        val springLatched = AutoLockCycleEvaluator.reconcileAutoLockLatches(
            savedTriggers = listOf(saved),
            customProfiles = listOf(profile),
            currentLatches = emptyMap(),
            handledCycles = emptyMap(),
            now = LocalDayTime(DayOfWeek.SATURDAY, TimeOfDay(22, 0), "2026-03-07"),
            nowEpochMillis = sat2200Est,
            zoneId = nyZone,
        )
        assertThat(springLatched.updatedLatches["nfc-sleep"]?.expiresAtEpochMillis).isEqualTo(sun0700Edt)

        // 2. DST Fall-Back (Sat 2026-10-31 22:00 EDT -> Sun 2026-11-01 07:00 EST = 10 real hours, NOT 06:00 EST!)
        val sat2200Edt = ZonedDateTime.of(2026, 10, 31, 22, 0, 0, 0, nyZone).toInstant().toEpochMilli()
        val sun0700Est = ZonedDateTime.of(2026, 11, 1, 7, 0, 0, 0, nyZone).toInstant().toEpochMilli()
        assertThat(sun0700Est - sat2200Edt).isEqualTo(10 * 60 * 60_000L)

        val fallLatched = AutoLockCycleEvaluator.reconcileAutoLockLatches(
            savedTriggers = listOf(saved),
            customProfiles = listOf(profile),
            currentLatches = emptyMap(),
            handledCycles = emptyMap(),
            now = LocalDayTime(DayOfWeek.SATURDAY, TimeOfDay(22, 0), "2026-10-31"),
            nowEpochMillis = sat2200Edt,
            zoneId = nyZone,
        )
        assertThat(fallLatched.updatedLatches["nfc-sleep"]?.expiresAtEpochMillis).isEqualTo(sun0700Est)

        // ScheduleHorizonCalculator emits exact 07:00 Sunday wall-clock boundary for AUTO_LOCK
        val nextAlarmMillis = ScheduleHorizonCalculator().findNextTransitionEpochMillis(
            customProfiles = listOf(profile),
            now = ZonedDateTime.of(2026, 10, 31, 22, 1, 0, 0, nyZone),
            savedTriggers = listOf(saved),
        )
        assertThat(nextAlarmMillis).isEqualTo(sun0700Est)
    }

    @Test
    fun lunchBreakMidCycleManualRescanAt1300_on0900To1700AutoLock_expiresAt1700Not2100() {
        val utc = ZoneId.of("UTC")
        val engine = CascadingResolutionEngine()
        val nfc = NfcTrigger(
            tags = listOf(deskTag),
            mode = NfcTriggerMode.AUTO_LOCK,
            autoLockTime = TimeOfDay(9, 0),
            autoLockEndTime = TimeOfDay(17, 0),
        )
        val saved = SavedTrigger(id = "nfc-work", name = "Work", trigger = ProfileTrigger.Nfc(nfc))
        val profile = CustomProfile(
            id = "work",
            name = "Work",
            enabled = true,
            trigger = null,
            activationRules = listOf(TriggerRule(listOf("nfc-work"))),
        )

        val millis1300 = ZonedDateTime.of(2027, 1, 4, 13, 0, 0, 0, utc).toInstant().toEpochMilli()
        val millis1700 = ZonedDateTime.of(2027, 1, 4, 17, 0, 0, 0, utc).toInstant().toEpochMilli()

        val tapOutcome = engine.processTagScan(
            scannedTag = ScannedTag.Nfc(deskTag.normalizedUid),
            savedTriggers = listOf(saved),
            customProfiles = listOf(profile),
            currentDay = DayOfWeek.MONDAY,
            currentTime = TimeOfDay(13, 0),
            currentNfcLatches = emptyMap(),
            nowEpochMillis = millis1300,
            currentDailyUsage = emptyMap(),
            currentLocalDate = "2027-01-04",
            zoneId = utc,
        )
        assertThat(tapOutcome.outcome).isEqualTo(NfcTapOutcome.LATCHED_ON)
        assertThat(tapOutcome.updatedLatches["nfc-work"]?.expiresAtEpochMillis).isEqualTo(millis1700)
    }

    @Test
    fun powerOff2155To2205_blocksColdBootStagedPromotionAcrossUnhandledAutoLockStart_andCommitsPermanentlyOnUnlock() {
        val utc = ZoneId.of("UTC")
        val millis2150 = ZonedDateTime.of(2027, 1, 1, 21, 50, 0, 0, utc).toInstant().toEpochMilli()
        val millis2205 = ZonedDateTime.of(2027, 1, 1, 22, 5, 0, 0, utc).toInstant().toEpochMilli()
        val now2150 = LocalDayTime(DayOfWeek.FRIDAY, TimeOfDay(21, 50), "2027-01-01")
        val now2205 = LocalDayTime(DayOfWeek.FRIDAY, TimeOfDay(22, 5), "2027-01-01")

        val nightTrigger = SavedTrigger(
            id = "nfc-night",
            name = "Fridge",
            trigger = ProfileTrigger.Nfc(
                NfcTrigger(
                    tags = listOf(fridgeTag),
                    mode = NfcTriggerMode.AUTO_LOCK,
                    autoLockTime = TimeOfDay(22, 0),
                    autoLockEndTime = TimeOfDay(6, 0),
                    lockSettingsWhileActive = true,
                ),
            ),
        )
        val nightProfile = CustomProfile(
            id = "p-night",
            name = "Night",
            enabled = true,
            trigger = null,
            activationRules = listOf(TriggerRule(listOf("nfc-night"))),
        )

        // 1. At 21:50 (bootCount = 10, requireRebootForSettingsChange = true), user stages disabling Night profile
        var state = SettingsStateReducer.createInitialState(
            DryToastSettings(
                general = GeneralSettings(requireRebootForSettingsChange = true),
                customProfiles = listOf(nightProfile),
                savedTriggers = listOf(nightTrigger),
            ),
            currentBootCount = 10,
        )
        state = SettingsStateReducer.saveCustomProfile(
            state = state,
            currentBootCount = 10,
            profile = nightProfile.copy(enabled = false),
            now = now2150,
            nowEpochMillis = millis2150,
        )
        assertThat(state.settings.hasPendingRebootChanges).isTrue()

        // 2. User powers off at 21:55 and cold-boots at 22:05 (bootCount = 11) BEFORE coordinator has written latches!
        //    Both resolveForRead AND promotePendingSettingsOnBoot MUST refuse to promote stagedShadow!
        val readBeforeReconcile = SettingsStateReducer.resolveForRead(
            state = state,
            currentBootCount = 11,
            now = now2205,
            nowEpochMillis = millis2205,
        )
        assertThat(readBeforeReconcile.customProfiles.single().enabled).isTrue()
        val (afterBootAttempt, didPromoteOnBoot) = SettingsStateReducer.promotePendingSettingsOnBoot(
            state = state,
            now = now2205,
            nowEpochMillis = millis2205,
        )
        assertThat(didPromoteOnBoot).isFalse()
        assertThat(afterBootAttempt.settings.customProfiles.single().enabled).isTrue()

        // 3. Coordinator reconciles and writes the active 22:00 latch
        val activeLatch = NfcLatchState(
            triggerId = "nfc-night",
            latchedAtEpochMillis = millis2205,
            expiresAtEpochMillis = millis2205 + 475 * 60_000L,
            autoLockCycleKey = "2027-01-01T22:00",
            isEnforcingProfile = true,
        )
        state = SettingsStateReducer.updateNfcLatches(
            state = afterBootAttempt,
            latches = mapOf("nfc-night" to activeLatch),
            dailyUsage = null,
            autoLockHandledCycles = mapOf("nfc-night" to "2027-01-01T22:00"),
            now = now2205,
            nowEpochMillis = millis2205,
            currentBootCount = 11,
        )
        assertThat(state.settings.customProfiles.single().enabled).isTrue()
        assertThat(state.stagedAtBootCount).isEqualTo(10)

        // 4. User taps Break-Glass at 22:10 -> stagedShadow commits PERMANENTLY (stagedAtBootCount = null)
        //    so when Break-Glass expires at 22:25, settings do NOT oscillate back to enabled = true!
        val millis2210 = millis2205 + 5 * 60_000L
        val millis2225 = millis2210 + 15 * 60_000L
        state = SettingsStateReducer.updateBreakGlassUntil(
            state = state,
            untilEpochMillis = millis2225,
            currentBootCount = 11,
            now = LocalDayTime(DayOfWeek.FRIDAY, TimeOfDay(22, 10), "2027-01-01"),
            nowEpochMillis = millis2210,
        )
        assertThat(state.stagedAtBootCount).isNull()
        assertThat(state.settings.stagedShadow).isNull()
        assertThat(state.settings.customProfiles.single().enabled).isFalse()

        val afterBreakGlassExpiry = SettingsStateReducer.resolveForRead(
            state = state,
            currentBootCount = 11,
            now = LocalDayTime(DayOfWeek.FRIDAY, TimeOfDay(22, 26), "2027-01-01"),
            nowEpochMillis = millis2225 + 60_000L,
        )
        assertThat(afterBreakGlassExpiry.customProfiles.single().enabled).isFalse()
    }

    @Test
    fun triggerScopedSessionGrace_allowsOnlyNewlyArmedTriggerWhilePreExistingRolloverAndBreakGlassExpiryStillLock() {
        val utc = ZoneId.of("UTC")
        val millis1100 = ZonedDateTime.of(2027, 1, 2, 11, 0, 0, 0, utc).toInstant().toEpochMilli()
        val now1100 = LocalDayTime(DayOfWeek.SATURDAY, TimeOfDay(11, 0), "2027-01-02")

        val preExistingNightTrigger = SavedTrigger(
            id = "nfc-preexisting",
            name = "Night Fridge",
            trigger = ProfileTrigger.Nfc(
                NfcTrigger(
                    tags = listOf(fridgeTag),
                    mode = NfcTriggerMode.AUTO_LOCK,
                    autoLockTime = TimeOfDay(22, 0),
                    autoLockEndTime = TimeOfDay(6, 0),
                    lockSettingsWhileActive = true,
                ),
            ),
        )
        val preExistingNightProfile = CustomProfile(
            id = "night",
            name = "Night",
            enabled = true,
            trigger = null,
            activationRules = listOf(TriggerRule(listOf("nfc-preexisting"))),
        )

        // User opens Settings while unlocked (isSettingsSessionGraceActive = true, graceIds = empty)
        var state = SettingsStateReducer.createInitialState(
            DryToastSettings(
                customProfiles = listOf(preExistingNightProfile),
                savedTriggers = listOf(preExistingNightTrigger),
                isSettingsSessionGraceActive = true,
            ),
            currentBootCount = 1,
        )

        // 1. User creates & enables a new 09:00-17:00 Scheduled trigger at 11:00 -> ONLY "nfc-new" gets grace!
        val newWorkTrigger = SavedTrigger(
            id = "nfc-new",
            name = "Desk",
            trigger = ProfileTrigger.Nfc(
                NfcTrigger(
                    tags = listOf(deskTag),
                    mode = NfcTriggerMode.AUTO_LOCK,
                    autoLockTime = TimeOfDay(9, 0),
                    autoLockEndTime = TimeOfDay(17, 0),
                    lockSettingsWhileActive = true,
                ),
            ),
        )
        val newWorkProfile = CustomProfile(
            id = "work",
            name = "Work",
            enabled = true,
            trigger = null,
            activationRules = listOf(TriggerRule(listOf("nfc-new"))),
        )
        state = SettingsStateReducer.saveTrigger(state, 1, newWorkTrigger, now1100, millis1100)
        state = SettingsStateReducer.saveCustomProfile(state, 1, newWorkProfile, now1100, millis1100)
        assertThat(state.settings.settingsSessionGraceTriggerIds).containsExactly("nfc-new")

        // Coordinator latches "nfc-new" -> Settings stays unlocked for follow-up edits during this visit
        val workLatch = NfcLatchState(
            triggerId = "nfc-new",
            latchedAtEpochMillis = millis1100,
            expiresAtEpochMillis = millis1100 + 360 * 60_000L,
            isEnforcingProfile = true,
        )
        state = SettingsStateReducer.updateNfcLatches(state, mapOf("nfc-new" to workLatch), null)
        assertThat(state.settings.isEffectivelySettingsLocked(millis1100)).isFalse()

        // 2. If pre-existing "nfc-preexisting" rolls over and latches while Settings was left open -> LOCKS IMMEDIATELY!
        val nightLatch = NfcLatchState(
            triggerId = "nfc-preexisting",
            latchedAtEpochMillis = millis1100 + 60_000L,
            expiresAtEpochMillis = millis1100 + 480 * 60_000L,
            isEnforcingProfile = true,
        )
        state = SettingsStateReducer.updateNfcLatches(
            state,
            mapOf("nfc-new" to workLatch, "nfc-preexisting" to nightLatch),
            null,
        )
        assertThat(state.settings.isEffectivelySettingsLocked(millis1100 + 60_000L)).isTrue()
    }

    @Test
    fun orRuleGeoHysteresisIsolation_toggleGeoNullLocationRetention_andMultiActivityPackageSuspensionSafety() {
        val engine = CascadingResolutionEngine()
        val officeCenter = LocationFix(51.5000, -0.1000)
        // ~111m north of officeCenter -> outside 100m entry radius, inside 125m exit-hysteresis radius!
        val inHysteresisBand = LocationFix(51.5010, -0.1000)

        val scheduleTrigger = SavedTrigger(
            id = "sched-morning",
            name = "Morning",
            trigger = ProfileTrigger.Schedule(
                ScheduleTrigger(
                    days = setOf(DayOfWeek.MONDAY),
                    startTime = TimeOfDay(9, 0),
                    endTime = TimeOfDay(12, 0),
                ),
            ),
        )
        val geoTrigger = SavedTrigger(
            id = "geo-office",
            name = "Office",
            trigger = ProfileTrigger.Geo(
                GeoTrigger(latitude = officeCenter.latitude, longitude = officeCenter.longitude, radiusMeters = 100),
            ),
        )
        val orProfile = CustomProfile(
            id = "work-or",
            name = "Work OR",
            enabled = true,
            trigger = null,
            activationRules = listOf(
                TriggerRule(listOf("sched-morning")),
                TriggerRule(listOf("geo-office")),
            ),
        )

        // 1. At 11:59 Monday while 111m away (never entered 100m radius!), profile is active ONLY via sched-morning
        val at1159 = engine.resolveWorkingSet(
            baseProfile = BaseProfileSettings(),
            customProfiles = listOf(orProfile),
            savedTriggers = listOf(scheduleTrigger, geoTrigger),
            defaultDialerPackage = "com.android.dialer",
            currentDay = DayOfWeek.MONDAY,
            currentTime = TimeOfDay(11, 59),
            currentLocation = inHysteresisBand,
        )
        assertThat(at1159.activeProfiles).hasSize(1)
        assertThat(at1159.activeTriggerIds).containsExactly("sched-morning")

        // 2. At 12:01 Monday (schedule ended), 111m away MUST NOT falsely stay active via Geo exit hysteresis!
        val at1201 = engine.resolveWorkingSet(
            baseProfile = BaseProfileSettings(),
            customProfiles = listOf(orProfile),
            savedTriggers = listOf(scheduleTrigger, geoTrigger),
            defaultDialerPackage = "com.android.dialer",
            currentDay = DayOfWeek.MONDAY,
            currentTime = TimeOfDay(12, 1),
            currentLocation = inHysteresisBand,
            previouslyActiveProfileIds = setOf("work-or"),
            previouslyActiveTriggerIds = at1159.activeTriggerIds,
        )
        assertThat(at1201.activeProfiles).isEmpty()

        // 3. TOGGLE_ON_TAP + Geo AND rule retains its physical latch across transient null GPS fix
        val toggleTrigger = SavedTrigger(
            id = "nfc-toggle",
            name = "Toggle",
            trigger = ProfileTrigger.Nfc(
                NfcTrigger(tags = listOf(deskTag), mode = NfcTriggerMode.TOGGLE_ON_TAP),
            ),
        )
        val toggleGeoProfile = CustomProfile(
            id = "office-toggle",
            name = "Office Toggle",
            enabled = true,
            trigger = null,
            activationRules = listOf(TriggerRule(listOf("nfc-toggle", "geo-office"))),
        )
        val reconciledOnNullGps = engine.resolveWorkingSet(
            baseProfile = BaseProfileSettings(),
            customProfiles = listOf(toggleGeoProfile),
            savedTriggers = listOf(toggleTrigger, geoTrigger),
            defaultDialerPackage = "com.android.dialer",
            currentDay = DayOfWeek.MONDAY,
            currentTime = TimeOfDay(10, 0),
            currentLocation = null,
            nfcLatchStates = mapOf("nfc-toggle" to NfcLatchState("nfc-toggle", latchedAtEpochMillis = 1_000L)),
            nowEpochMillis = 2_000L,
        )
        assertThat(reconciledOnNullGps.activeProfiles).isEmpty()
        assertThat(reconciledOnNullGps.activeNfcLatches).containsKey("nfc-toggle")

        // 4. Multi-activity package where Activity A is Blocked and Activity B is Standard:
        //    Activity A stays hidden/Blocked in Dry Toast, while package is NOT OS-suspended in blockedComponents!
        val suiteA = ComponentKey("com.example.suite", "com.example.suite.VideoActivity")
        val suiteB = ComponentKey("com.example.suite", "com.example.suite.DocsActivity")
        val dialerMixedCase = ComponentKey("com.android.dialer", "com.android.dialer.DialtactsActivity")
        val multiActWorkingSet = engine.resolveWorkingSet(
            baseProfile = BaseProfileSettings(
                appAssignments = mapOf(
                    suiteA to AppAssignment.Blocked,
                    suiteB to AppAssignment.Standard,
                    dialerMixedCase to AppAssignment.Blocked,
                ),
            ),
            customProfiles = emptyList(),
            additionalComponents = listOf(suiteA, suiteB, dialerMixedCase),
            defaultDialerPackage = "COM.ANDROID.DIALER",
            currentDay = DayOfWeek.MONDAY,
            currentTime = TimeOfDay(10, 0),
        )
        assertThat(multiActWorkingSet.effectiveProfile.resolveAccess(suiteA, isDefaultDialer = false))
            .isEqualTo(AppAccessState.Blocked)
        assertThat(multiActWorkingSet.effectiveProfile.resolveAccess(suiteB, isDefaultDialer = false))
            .isEqualTo(AppAccessState.Direct)
        assertThat(multiActWorkingSet.effectiveProfile.resolveAccess(dialerMixedCase, isDefaultDialer = false))
            .isEqualTo(AppAccessState.Direct)
        assertThat(multiActWorkingSet.blockedComponents.map { it.packageName }).doesNotContain("com.example.suite")
    }

    @Test
    fun backupCodecAndExportSanitizer_enforceBreakGlassBarcodeNonCollisionSingleNfcPerAndRuleAndCleanDanglingExport() {
        val codec = ConfigBackupCodec(pbkdf2Iterations = 1_000)
        val cereal = BarcodeTagHasher.createRegisteredBarcode(
            rawPayload = "5000168001234",
            symbology = BarcodeSymbology.EAN_13,
            iterations = 1_000,
        )
        val collidingTrigger = SavedTrigger(
            id = "t-bc",
            name = "Barcode 1",
            trigger = ProfileTrigger.Nfc(NfcTrigger(barcodeTags = listOf(cereal))),
        )
        val secondTagTrigger = SavedTrigger(
            id = "t-nfc2",
            name = "Tag 2",
            trigger = ProfileTrigger.Nfc(NfcTrigger(tags = listOf(deskTag))),
        )

        // 1. Break-Glass barcode collision rejected on decode
        val collidingSnap = StagedSettingsSnapshot(
            general = GeneralSettings(breakGlassBarcodeTag = cereal),
            savedTriggers = listOf(collidingTrigger),
        )
        val collidingDecoded = codec.decode(codec.encode(collidingSnap))
        assertThat(collidingDecoded).isInstanceOf(ConfigImportResult.Error::class.java)
        assertThat((collidingDecoded as ConfigImportResult.Error).reason)
            .isEqualTo(ConfigImportError.INVALID_CONFIG_VALUES)

        // 2. Two Tag triggers in a single AND rule rejected on decode
        val twoTagAndSnap = StagedSettingsSnapshot(
            savedTriggers = listOf(collidingTrigger, secondTagTrigger),
            customProfiles = listOf(
                CustomProfile(
                    id = "p-and",
                    name = "Invalid AND",
                    trigger = null,
                    activationRules = listOf(TriggerRule(listOf("t-bc", "t-nfc2"))),
                ),
            ),
        )
        val twoTagDecoded = codec.decode(codec.encode(twoTagAndSnap))
        assertThat(twoTagDecoded).isInstanceOf(ConfigImportResult.Error::class.java)
        assertThat((twoTagDecoded as ConfigImportResult.Error).reason)
            .isEqualTo(ConfigImportError.INVALID_CONFIG_VALUES)

        // 3. sanitizeSnapshotForExport cleans dangling trigger IDs so exported backups always re-import cleanly
        val danglingSnap = StagedSettingsSnapshot(
            savedTriggers = listOf(secondTagTrigger),
            customProfiles = listOf(
                CustomProfile(
                    id = "p-dangling",
                    name = "Dangling",
                    enabled = true,
                    trigger = null,
                    activationRules = listOf(TriggerRule(listOf("ghost-trigger"))),
                    appAssignments = mapOf(socialApp to AppAssignment.Blocked),
                ),
            ),
        )
        val sanitized = SettingsNormalizer.sanitizeSnapshotForExport(danglingSnap)
        val roundTripped = codec.decode(codec.encode(sanitized))
        assertThat(roundTripped).isInstanceOf(ConfigImportResult.Success::class.java)
        val importedProfile = (roundTripped as ConfigImportResult.Success).snapshot.customProfiles.single()
        assertThat(importedProfile.enabled).isFalse()
        assertThat(importedProfile.activationRules).isEmpty()
    }
}
