package com.garan.drytoast.core.settings

import com.garan.drytoast.core.cascading.AutoLockCycleEvaluator
import com.garan.drytoast.core.model.AppAssignment
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.CustomProfile
import com.garan.drytoast.core.model.DayOfWeek
import com.garan.drytoast.core.model.DryToastSettings
import com.garan.drytoast.core.model.GeneralSettings
import com.garan.drytoast.core.model.NfcLatchState
import com.garan.drytoast.core.model.NfcTagEntry
import com.garan.drytoast.core.model.NfcTrigger
import com.garan.drytoast.core.model.NfcTriggerMode
import com.garan.drytoast.core.model.ProfileDefaultRule
import com.garan.drytoast.core.model.ProfileTrigger
import com.garan.drytoast.core.model.SavedTrigger
import com.garan.drytoast.core.model.StagedSettingsSnapshot
import com.garan.drytoast.core.model.TimeOfDay
import com.garan.drytoast.core.model.TriggerRule
import com.garan.drytoast.core.port.LocalDayTime
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class SettingsAutoLockAndActiveLatchLockTest {

    private val fridgeTag = NfcTagEntry(uid = "04:A2:3F:8B", label = "Fridge")
    private val backupTag = NfcTagEntry(uid = "04:11:22:33", label = "Backup")
    private val socialComp = ComponentKey("com.social.app", "com.social.app.MainActivity")

    @Test
    fun lockSettingsWhileActive_blocksAllSevenConfigWeakeningMutationsAndReleasesOnTagUnlatchOrTotpUnlock() {
        val trigger = SavedTrigger(
            id = "nfc-night",
            name = "Night Fridge",
            trigger = ProfileTrigger.Nfc(
                NfcTrigger(
                    tags = listOf(fridgeTag),
                    mode = NfcTriggerMode.AUTO_LOCK,
                    autoLockTime = TimeOfDay(22, 0),
                    lockSettingsWhileActive = true,
                ),
            ),
        )
        val profile = CustomProfile(
            id = "night-lock",
            name = "Night Lock",
            enabled = true,
            priority = 0,
            trigger = null,
            activationRules = listOf(TriggerRule(listOf("nfc-night"))),
            appAssignments = mapOf(socialComp to AppAssignment.Blocked),
        )
        val nowMillis = 500_000_000L
        val activeLatch = NfcLatchState(
            triggerId = "nfc-night",
            latchedAtEpochMillis = nowMillis - 60_000L,
            expiresAtEpochMillis = nowMillis + 3_600_000L,
            isEnforcingProfile = true,
        )
        val lockedState = SettingsStateReducer.createInitialState(
            DryToastSettings(
                customProfiles = listOf(profile),
                savedTriggers = listOf(trigger),
                nfcLatches = mapOf("nfc-night" to activeLatch),
                isSettingsLocked = false,
            ),
        )

        assertThat(lockedState.settings.isEffectivelySettingsLocked(nowMillis)).isTrue()

        // 1. Disabling or deleting the active profile is rejected
        assertThat(
            SettingsStateReducer.transformCustomProfile(
                state = lockedState,
                currentBootCount = 1,
                profileId = "night-lock",
                nowEpochMillis = nowMillis,
            ) { it.copy(enabled = false) },
        ).isEqualTo(lockedState)
        assertThat(
            SettingsStateReducer.deleteCustomProfile(lockedState, 1, "night-lock", nowEpochMillis = nowMillis),
        ).isEqualTo(lockedState)

        // 2. Editing or deleting the latched trigger is rejected
        assertThat(
            SettingsStateReducer.saveTrigger(
                state = lockedState,
                currentBootCount = 1,
                trigger = trigger.copy(trigger = ProfileTrigger.Nfc(NfcTrigger(tags = emptyList()))),
                nowEpochMillis = nowMillis,
            ),
        ).isEqualTo(lockedState)
        assertThat(
            SettingsStateReducer.deleteTrigger(lockedState, 1, "nfc-night", nowEpochMillis = nowMillis),
        ).isEqualTo(lockedState)

        // 3. Adding or reordering a higher-priority ALLOW_ALL profile is rejected
        val allowAllProfile = CustomProfile(
            id = "bypass",
            name = "Bypass",
            enabled = true,
            priority = 0,
            defaultRule = ProfileDefaultRule.ALLOW_ALL,
        )
        assertThat(
            SettingsStateReducer.saveCustomProfile(lockedState, 1, allowAllProfile, nowEpochMillis = nowMillis),
        ).isEqualTo(lockedState)
        assertThat(
            SettingsStateReducer.updateCustomProfiles(
                lockedState,
                1,
                listOf(allowAllProfile, profile.copy(priority = 1)),
                nowEpochMillis = nowMillis,
            ),
        ).isEqualTo(lockedState)

        // 4. Editing BaseProfile or GeneralSettings is rejected
        assertThat(
            SettingsStateReducer.transformBaseProfile(lockedState, 1, nowEpochMillis = nowMillis) {
                it.copy(appAssignments = mapOf(socialComp to AppAssignment.Standard))
            },
        ).isEqualTo(lockedState)
        assertThat(
            SettingsStateReducer.transformGeneralSettings(lockedState, 1, nowEpochMillis = nowMillis) {
                it.copy(showSettingsIcon = true)
            },
        ).isEqualTo(lockedState)

        // 5. Importing a backup configuration is rejected
        val (_, imported) = SettingsStateReducer.importConfiguration(
            state = lockedState,
            currentBootCount = 1,
            snapshot = StagedSettingsSnapshot(),
            nowEpochMillis = nowMillis,
        )
        assertThat(imported).isFalse()

        // 6. Active Break-Glass temporarily lifts the derived latch lock
        val withBreakGlass = SettingsStateReducer.updateBreakGlassUntil(lockedState, nowMillis + 600_000L)
        assertThat(withBreakGlass.settings.isEffectivelySettingsLocked(nowMillis)).isFalse()

        // 7. Website TOTP / ADB `setSettingsLocked(false)` clears derived latch hold even when isSettingsLocked == false
        val totpUnlocked = SettingsStateReducer.setSettingsLocked(lockedState, locked = false)
        assertThat(totpUnlocked.settings.isSettingsLocked).isFalse()
        assertThat(totpUnlocked.settings.isEffectivelySettingsLocked(nowMillis)).isFalse()
        assertThat(totpUnlocked.settings.nfcLatches["nfc-night"]?.settingsLockCleared).isTrue()
        val editedAfterTotp = SettingsStateReducer.transformCustomProfile(
            state = totpUnlocked,
            currentBootCount = 1,
            profileId = "night-lock",
            nowEpochMillis = nowMillis,
        ) { it.copy(enabled = false) }
        assertThat(editedAfterTotp.settings.customProfiles.single().enabled).isFalse()
    }

    @Test
    fun savingOrEnablingScheduledTagTriggerMidWindow_activatesImmediatelyAndExpiresAtEndTime() {
        val zone = ZoneId.of("UTC")
        val nowAt1100 = LocalDayTime(DayOfWeek.SATURDAY, TimeOfDay(11, 0), "2027-01-02")
        val millis0900 = ZonedDateTime.of(2027, 1, 2, 9, 0, 0, 0, zone).toInstant().toEpochMilli()
        val millis1100 = millis0900 + 120 * 60_000L
        val millis1102 = millis0900 + 122 * 60_000L

        val scheduledTrigger = SavedTrigger(
            id = "tag-work",
            name = "Desk Tag",
            trigger = ProfileTrigger.Nfc(
                NfcTrigger(
                    tags = listOf(fridgeTag),
                    mode = NfcTriggerMode.AUTO_LOCK,
                    autoLockTime = TimeOfDay(9, 0),
                    autoLockEndTime = TimeOfDay(11, 2), // 09:00 -> 11:02
                    lockSettingsWhileActive = true,
                ),
            ),
        )
        val profile = CustomProfile(
            id = "plop",
            name = "Plop",
            enabled = true,
            trigger = null,
            activationRules = listOf(TriggerRule(listOf("tag-work"))),
            appAssignments = mapOf(socialComp to AppAssignment.Blocked),
        )

        var state = SettingsStateReducer.createInitialState(DryToastSettings(), currentBootCount = 1)
        state =
            SettingsStateReducer.saveTrigger(state, 1, scheduledTrigger, now = nowAt1100, nowEpochMillis = millis1100)
        state = SettingsStateReducer.saveCustomProfile(state, 1, profile, now = nowAt1100, nowEpochMillis = millis1100)

        // Cycle MUST NOT be pre-marked as handled when saved at 11:00 inside [09:00, 11:02)
        assertThat(state.settings.nfcAutoLockHandledCycles).doesNotContainKey("tag-work")

        // Immediate runtime evaluation at 11:00 latches ON anchored to 09:00 and expiring at 11:02
        val evalAt1100 = AutoLockCycleEvaluator.reconcileAutoLockLatches(
            savedTriggers = state.settings.savedTriggers,
            customProfiles = state.settings.customProfiles,
            currentLatches = state.settings.nfcLatches,
            handledCycles = state.settings.nfcAutoLockHandledCycles,
            now = nowAt1100,
            nowEpochMillis = millis1100,
            zoneId = zone,
        )
        assertThat(evalAt1100.updatedLatches["tag-work"]?.expiresAtEpochMillis).isEqualTo(millis1102)
        assertThat(evalAt1100.updatedHandledCycles["tag-work"]).isEqualTo("2027-01-02T09:00")

        // At 11:02, the latch expires cleanly and does NOT re-latch for the completed 09:00 cycle
        val evalAt1102 = AutoLockCycleEvaluator.reconcileAutoLockLatches(
            savedTriggers = state.settings.savedTriggers,
            customProfiles = state.settings.customProfiles,
            currentLatches = evalAt1100.updatedLatches,
            handledCycles = evalAt1100.updatedHandledCycles,
            now = LocalDayTime(DayOfWeek.SATURDAY, TimeOfDay(11, 2), "2027-01-02"),
            nowEpochMillis = millis1102,
            zoneId = zone,
        )
        assertThat(evalAt1102.updatedLatches).isEmpty()
    }

    @Test
    fun unlockedCycleStaysUnlockedOnRenameOrBackupTagAdd_butReActivatesWhenScheduleWindowEditedOrProfileReEnabled() {
        val zone = ZoneId.of("UTC")
        val nowAt1100 = LocalDayTime(DayOfWeek.SATURDAY, TimeOfDay(11, 0), "2027-01-02")
        val millis1100 = ZonedDateTime.of(2027, 1, 2, 11, 0, 0, 0, zone).toInstant().toEpochMilli()

        val baseNfc = NfcTrigger(
            tags = listOf(fridgeTag),
            mode = NfcTriggerMode.AUTO_LOCK,
            autoLockTime = TimeOfDay(9, 0),
            autoLockEndTime = TimeOfDay(17, 0), // 09:00 -> 17:00
            lockSettingsWhileActive = false,
        )
        val trigger = SavedTrigger(id = "tag-work", name = "Desk Tag", trigger = ProfileTrigger.Nfc(baseNfc))
        val profile = CustomProfile(
            id = "plop",
            name = "Plop",
            enabled = true,
            trigger = null,
            activationRules = listOf(TriggerRule(listOf("tag-work"))),
        )

        // Start from a state where today's 09:00 cycle already fired and was unlocked via tag scan at 10:00
        var state = SettingsStateReducer.createInitialState(
            DryToastSettings(
                customProfiles = listOf(profile),
                savedTriggers = listOf(trigger),
                nfcLatches = emptyMap(),
                nfcAutoLockHandledCycles = mapOf("tag-work" to "2027-01-02T09:00"),
            ),
            currentBootCount = 1,
        )

        // 1. Renaming the trigger and adding a backup tag without changing the schedule keeps today's unlock intact
        val renamedWithBackup = trigger.copy(
            name = "Kitchen Tag",
            trigger = ProfileTrigger.Nfc(baseNfc.copy(tags = listOf(fridgeTag, backupTag))),
        )
        state =
            SettingsStateReducer.saveTrigger(state, 1, renamedWithBackup, now = nowAt1100, nowEpochMillis = millis1100)
        assertThat(state.settings.nfcAutoLockHandledCycles["tag-work"]).isEqualTo("2027-01-02T09:00")

        // 2. Editing the schedule window (09:00 -> 17:00 changed to 09:00 -> 11:02) clears the handled cycle
        //    so the newly saved interval activates immediately at 11:00!
        val shortenedWindow = renamedWithBackup.copy(
            trigger = ProfileTrigger.Nfc(
                baseNfc.copy(tags = listOf(fridgeTag, backupTag), autoLockEndTime = TimeOfDay(11, 2)),
            ),
        )
        state =
            SettingsStateReducer.saveTrigger(state, 1, shortenedWindow, now = nowAt1100, nowEpochMillis = millis1100)
        assertThat(state.settings.nfcAutoLockHandledCycles).doesNotContainKey("tag-work")

        // 3. Likewise, if unlocked again and the user toggles the profile OFF and back ON mid-window,
        //    re-enabling clears the handled marker so the profile turns ON immediately.
        state = SettingsStateReducer.updateNfcLatches(
            state = state,
            latches = emptyMap(),
            dailyUsage = null,
            autoLockHandledCycles = mapOf("tag-work" to "2027-01-02T09:00"),
            now = nowAt1100,
            nowEpochMillis = millis1100,
        )
        state = SettingsStateReducer.saveCustomProfile(
            state,
            1,
            profile.copy(enabled = false),
            now = nowAt1100,
            nowEpochMillis = millis1100,
        )
        state = SettingsStateReducer.saveCustomProfile(
            state,
            1,
            profile.copy(enabled = true),
            now = nowAt1100,
            nowEpochMillis = millis1100,
        )
        assertThat(state.settings.nfcAutoLockHandledCycles).doesNotContainKey("tag-work")
    }

    @Test
    fun shiftingActiveAutoLatchScheduleIntoFuture_dropsAutoLatchImmediatelyWhilePreservingManualTagLatch() {
        val zone = ZoneId.of("UTC")
        val nowAt1100 = LocalDayTime(DayOfWeek.SATURDAY, TimeOfDay(11, 0), "2027-01-02")
        val millis0900 = ZonedDateTime.of(2027, 1, 2, 9, 0, 0, 0, zone).toInstant().toEpochMilli()
        val millis1100 = millis0900 + 120 * 60_000L

        val nfc0900 = NfcTrigger(
            tags = listOf(fridgeTag),
            mode = NfcTriggerMode.AUTO_LOCK,
            autoLockTime = TimeOfDay(9, 0),
            autoLockEndTime = TimeOfDay(17, 0),
            lockSettingsWhileActive = false,
        )
        val autoTrigger = SavedTrigger(id = "auto-t", name = "Auto", trigger = ProfileTrigger.Nfc(nfc0900))
        val manualTrigger = SavedTrigger(id = "manual-t", name = "Manual", trigger = ProfileTrigger.Nfc(nfc0900))

        var state = SettingsStateReducer.createInitialState(
            DryToastSettings(
                savedTriggers = listOf(autoTrigger, manualTrigger),
                nfcLatches = mapOf(
                    "auto-t" to NfcLatchState(
                        triggerId = "auto-t",
                        latchedAtEpochMillis = millis0900,
                        expiresAtEpochMillis = millis0900 + 480 * 60_000L,
                        latchedByTagUid = null,
                        cycleAnchorEpochMillis = millis0900,
                        autoLockCycleKey = "2027-01-02T09:00",
                    ),
                    "manual-t" to NfcLatchState(
                        triggerId = "manual-t",
                        latchedAtEpochMillis = millis1100 - 10 * 60_000L,
                        expiresAtEpochMillis = millis1100 + 470 * 60_000L,
                        latchedByTagUid = fridgeTag.normalizedUid,
                    ),
                ),
                nfcAutoLockHandledCycles = mapOf("auto-t" to "2027-01-02T09:00"),
            ),
            currentBootCount = 1,
        )

        val nfc1300 = nfc0900.copy(autoLockTime = TimeOfDay(13, 0), autoLockEndTime = TimeOfDay(17, 0))
        state = SettingsStateReducer.saveTrigger(
            state,
            1,
            autoTrigger.copy(trigger = ProfileTrigger.Nfc(nfc1300)),
            now = nowAt1100,
            nowEpochMillis = millis1100,
        )
        state = SettingsStateReducer.saveTrigger(
            state,
            1,
            manualTrigger.copy(trigger = ProfileTrigger.Nfc(nfc1300)),
            now = nowAt1100,
            nowEpochMillis = millis1100,
        )

        assertThat(state.settings.nfcLatches).doesNotContainKey("auto-t")
        assertThat(state.settings.nfcLatches).containsKey("manual-t")
    }

    @Test
    fun openSettingsSessionGrace_defersActiveLatchLockUntilSessionEndsWhileNeverBypassingExplicitPermanentLock() {
        val nowMillis = 600_000_000L
        val trigger = SavedTrigger(
            id = "nfc-work",
            name = "Work Tag",
            trigger = ProfileTrigger.Nfc(
                NfcTrigger(
                    tags = listOf(fridgeTag),
                    mode = NfcTriggerMode.AUTO_LOCK,
                    autoLockTime = TimeOfDay(9, 0),
                    autoLockEndTime = TimeOfDay(17, 0),
                    lockSettingsWhileActive = true,
                ),
            ),
        )
        val profile = CustomProfile(
            id = "work",
            name = "Work",
            enabled = true,
            trigger = null,
            activationRules = listOf(TriggerRule(listOf("nfc-work"))),
        )
        val activeLatch = NfcLatchState(
            triggerId = "nfc-work",
            latchedAtEpochMillis = nowMillis - 60_000L,
            expiresAtEpochMillis = nowMillis + 3_600_000L,
            isEnforcingProfile = true,
        )

        val inOpenSession = SettingsStateReducer.createInitialState(
            DryToastSettings(
                customProfiles = listOf(profile),
                savedTriggers = listOf(trigger),
                nfcLatches = mapOf("nfc-work" to activeLatch),
                isSettingsSessionGraceActive = true,
                settingsSessionGraceTriggerIds = setOf("nfc-work"),
            ),
            currentBootCount = 1,
        )
        assertThat(inOpenSession.settings.hasActiveLatchSettingsLock(nowMillis)).isTrue()
        assertThat(inOpenSession.settings.isEffectivelySettingsLocked(nowMillis)).isFalse()

        // Follow-up Configure Apps assignment succeeds while still inside the open Settings visit
        val withAssignedApp = SettingsStateReducer.transformCustomProfile(
            state = inOpenSession,
            currentBootCount = 1,
            profileId = "work",
            nowEpochMillis = nowMillis,
        ) { it.copy(appAssignments = mapOf(socialComp to AppAssignment.Blocked)) }
        assertThat(withAssignedApp.settings.customProfiles.single().appAssignments)
            .containsEntry(socialComp, AppAssignment.Blocked)

        // Exiting Settings or screen off ends session grace -> mutations are now blocked immediately
        val afterExitSettings = withAssignedApp.copy(
            settings = withAssignedApp.settings.copy(isSettingsSessionGraceActive = false),
        )
        assertThat(afterExitSettings.settings.isEffectivelySettingsLocked(nowMillis)).isTrue()
        assertThat(
            SettingsStateReducer.transformCustomProfile(afterExitSettings, 1, "work", nowEpochMillis = nowMillis) {
                it.copy(enabled = false)
            },
        ).isEqualTo(afterExitSettings)

        // Explicit permanent `setSettingsLocked(true)` always locks immediately and clears grace
        val explicitlyLocked = SettingsStateReducer.setSettingsLocked(inOpenSession, locked = true)
        assertThat(explicitlyLocked.settings.isSettingsSessionGraceActive).isFalse()
        assertThat(explicitlyLocked.settings.isEffectivelySettingsLocked(nowMillis)).isTrue()
    }

    @Test
    fun rebootToApplyStagedAutoLock_preservesLiveUnlockedCycleWhileStagedAndActivatesPromotedScheduleOnBoot() {
        val zone = ZoneId.of("UTC")
        val nowAt2230 = LocalDayTime(DayOfWeek.FRIDAY, TimeOfDay(22, 30), "2027-01-01")
        val millis2200 = ZonedDateTime.of(2027, 1, 1, 22, 0, 0, 0, zone).toInstant().toEpochMilli()
        val millis2230 = millis2200 + 30 * 60_000L

        val liveTrigger = SavedTrigger(
            id = "nfc-existing",
            name = "Existing",
            trigger = ProfileTrigger.Nfc(
                NfcTrigger(
                    tags = listOf(fridgeTag),
                    mode = NfcTriggerMode.AUTO_LOCK,
                    autoLockTime = TimeOfDay(21, 0),
                    autoLockEndTime = TimeOfDay(5, 0),
                ),
            ),
        )
        val initialState = SettingsStateReducer.createInitialState(
            DryToastSettings(
                general = GeneralSettings(requireRebootForSettingsChange = true),
                savedTriggers = listOf(liveTrigger),
                nfcAutoLockHandledCycles = mapOf("nfc-existing" to "2027-01-01T21:00"),
            ),
            currentBootCount = 10,
        )

        val stagedNewTrigger = SavedTrigger(
            id = "nfc-night",
            name = "Night Fridge",
            trigger = ProfileTrigger.Nfc(
                NfcTrigger(
                    tags = listOf(backupTag),
                    mode = NfcTriggerMode.AUTO_LOCK,
                    autoLockTime = TimeOfDay(22, 0),
                    autoLockEndTime = TimeOfDay(6, 0),
                ),
            ),
        )
        val stagedProfile = CustomProfile(
            id = "night-lock",
            name = "Night Lock",
            enabled = true,
            trigger = null,
            activationRules = listOf(TriggerRule(listOf("nfc-night"))),
        )

        val afterTriggerSave = SettingsStateReducer.saveTrigger(
            state = initialState,
            currentBootCount = 10,
            trigger = stagedNewTrigger,
            now = nowAt2230,
            nowEpochMillis = millis2230,
        )
        val afterProfileSave = SettingsStateReducer.saveCustomProfile(
            state = afterTriggerSave,
            currentBootCount = 10,
            profile = stagedProfile,
            now = nowAt2230,
            nowEpochMillis = millis2230,
        )

        // Live already-unlocked cycle is untouched while staged, and staged trigger is NOT pre-suppressed
        assertThat(afterProfileSave.settings.nfcAutoLockHandledCycles["nfc-existing"])
            .isEqualTo("2027-01-01T21:00")
        assertThat(afterProfileSave.settings.nfcAutoLockHandledCycles)
            .doesNotContainKey("nfc-night")

        // User reboots at 22:35 to promote stagedShadow -> new 22:00-06:00 profile activates immediately on boot!
        val nowAt2235 = LocalDayTime(DayOfWeek.FRIDAY, TimeOfDay(22, 35), "2027-01-01")
        val millis2235 = millis2200 + 35 * 60_000L
        val (promoted, didPromote) = SettingsStateReducer.promotePendingSettingsOnBoot(
            state = afterProfileSave,
            now = nowAt2235,
            nowEpochMillis = millis2235,
        )
        assertThat(didPromote).isTrue()
        assertThat(promoted.settings.nfcAutoLockHandledCycles).doesNotContainKey("nfc-night")
        val postBootEval = AutoLockCycleEvaluator.reconcileAutoLockLatches(
            savedTriggers = promoted.settings.savedTriggers,
            customProfiles = promoted.settings.customProfiles,
            currentLatches = promoted.settings.nfcLatches,
            handledCycles = promoted.settings.nfcAutoLockHandledCycles,
            now = nowAt2235,
            nowEpochMillis = millis2235,
            zoneId = zone,
        )
        assertThat(postBootEval.updatedLatches).containsKey("nfc-night")
    }

    @Test
    fun atomicReducerMerge_preservesConcurrentTotpUnlockAndTagUnlockCycleKeysAgainstStaleCoordinatorWrites() {
        val nowMillis = 1_800_000_000_000L
        val now = LocalDayTime(DayOfWeek.FRIDAY, TimeOfDay(22, 30), "2027-01-01")
        val t1 = SavedTrigger(
            id = "t1",
            name = "Night 1",
            trigger = ProfileTrigger.Nfc(
                NfcTrigger(
                    tags = listOf(NfcTagEntry("04:A2:3F:8B", "Fridge")),
                    mode = NfcTriggerMode.AUTO_LOCK,
                    autoLockTime = TimeOfDay(22, 0),
                    autoLockEndTime = TimeOfDay(6, 0),
                    lockSettingsWhileActive = true,
                ),
            ),
        )
        val t2 = SavedTrigger(
            id = "t2",
            name = "Night 2",
            trigger = ProfileTrigger.Nfc(
                NfcTrigger(
                    tags = listOf(NfcTagEntry("04:11:22:33", "Pantry")),
                    mode = NfcTriggerMode.AUTO_LOCK,
                    autoLockTime = TimeOfDay(22, 0),
                ),
            ),
        )
        val profile = CustomProfile(
            id = "p1",
            name = "Night",
            enabled = true,
            trigger = null,
            activationRules = listOf(TriggerRule(listOf("t1"))),
        )
        val activeLatch = NfcLatchState(
            triggerId = "t1",
            latchedAtEpochMillis = nowMillis - 30 * 60_000L,
            expiresAtEpochMillis = nowMillis + 7 * 60 * 60_000L,
            autoLockCycleKey = "2027-01-01T22:00",
            settingsLockCleared = false,
            isEnforcingProfile = true,
        )

        var state = SettingsStateReducer.createInitialState(
            initialSettings = DryToastSettings(
                customProfiles = listOf(profile),
                savedTriggers = listOf(t1, t2),
                nfcLatches = mapOf("t1" to activeLatch),
                nfcAutoLockHandledCycles = mapOf(
                    "t1" to "2027-01-01T22:00",
                    "t2" to "2027-01-01T22:00",
                ),
            ),
            currentBootCount = 10,
        )

        // 1. Concurrent Website TOTP / ADB unlock marks settingsLockCleared = true
        state = SettingsStateReducer.setSettingsLocked(state, locked = false)
        assertThat(state.settings.isEffectivelySettingsLocked(nowMillis)).isFalse()

        // 2. Stale in-flight coordinator reconcile commits old snapshot (t1Cleared=false, t2 missing)
        state = SettingsStateReducer.updateNfcLatches(
            state = state,
            latches = mapOf("t1" to activeLatch),
            dailyUsage = null,
            autoLockHandledCycles = mapOf("t1" to "2027-01-01T22:00"),
            now = now,
        )

        // Both concurrent TOTP release on t1 AND already-handled tag-unlock key on t2 MUST survive!
        assertThat(state.settings.nfcLatches["t1"]?.settingsLockCleared).isTrue()
        assertThat(state.settings.isEffectivelySettingsLocked(nowMillis)).isFalse()
        assertThat(state.settings.nfcAutoLockHandledCycles["t2"]).isEqualTo("2027-01-01T22:00")
    }

    @Test
    fun stagedRebootChanges_deferPromotionWhileActiveAutoLockLatchLocksSettings_thenPromoteOnceUnlocked() {
        val nowMillis = 1_800_000_000_000L
        val t1 = SavedTrigger(
            id = "t1",
            name = "Fridge",
            trigger = ProfileTrigger.Nfc(
                NfcTrigger(
                    tags = listOf(NfcTagEntry("04:A2:3F:8B", "Fridge")),
                    mode = NfcTriggerMode.AUTO_LOCK,
                    autoLockTime = TimeOfDay(22, 0),
                    autoLockEndTime = TimeOfDay(6, 0),
                    lockSettingsWhileActive = true,
                ),
            ),
        )
        val profile = CustomProfile(
            id = "p1",
            name = "Night",
            enabled = true,
            trigger = null,
            activationRules = listOf(TriggerRule(listOf("t1"))),
        )

        // 1. Afternoon (15:00, unlocked, requireReboot = true): user stages "disable Night profile" at bootCount = 10
        var state = SettingsStateReducer.createInitialState(
            initialSettings = DryToastSettings(
                general = GeneralSettings(requireRebootForSettingsChange = true),
                customProfiles = listOf(profile),
                savedTriggers = listOf(t1),
            ),
            currentBootCount = 10,
        )
        state = SettingsStateReducer.saveCustomProfile(
            state = state,
            currentBootCount = 10,
            profile = profile.copy(enabled = false),
            now = LocalDayTime(DayOfWeek.FRIDAY, TimeOfDay(15, 0), "2027-01-01"),
            nowEpochMillis = nowMillis - 7 * 60 * 60_000L,
        )
        assertThat(state.settings.stagedShadow).isNotNull()

        // 2. Night (22:05): live Night profile auto-latches ON, locking Settings
        state = SettingsStateReducer.updateNfcLatches(
            state = state,
            latches = mapOf(
                "t1" to NfcLatchState(
                    triggerId = "t1",
                    latchedAtEpochMillis = nowMillis - 5 * 60_000L,
                    expiresAtEpochMillis = nowMillis + 8 * 60 * 60_000L,
                    autoLockCycleKey = "2027-01-01T22:00",
                    isEnforcingProfile = true,
                ),
            ),
            dailyUsage = null,
            autoLockHandledCycles = mapOf("t1" to "2027-01-01T22:00"),
        )
        assertThat(state.settings.hasActiveLatchSettingsLock(nowMillis)).isTrue()

        // 3. User reboots at 22:06 (bootCount = 11) trying to promote "disable Night profile" to escape lock!
        //    Promotion MUST be deferred while the active latch locks Settings!
        val readWhileLatched = SettingsStateReducer.resolveForRead(
            state = state,
            currentBootCount = 11,
            nowEpochMillis = nowMillis,
        )
        assertThat(readWhileLatched.customProfiles.single().enabled).isTrue()

        val (afterBootAttempt, didPromoteWhileLatched) = SettingsStateReducer.promotePendingSettingsOnBoot(
            state = state,
            nowEpochMillis = nowMillis,
        )
        assertThat(didPromoteWhileLatched).isFalse()
        assertThat(afterBootAttempt.settings.customProfiles.single().enabled).isTrue()
        assertThat(afterBootAttempt.stagedAtBootCount).isEqualTo(10)

        // 4. Morning after safety expiry (nowMillis + 9h) -> active latch lock is gone, so stagedShadow promotes!
        val morningMillis = nowMillis + 9 * 60 * 60_000L
        val readInMorning = SettingsStateReducer.resolveForRead(
            state = afterBootAttempt,
            currentBootCount = 11,
            nowEpochMillis = morningMillis,
        )
        assertThat(readInMorning.customProfiles.single().enabled).isFalse()
    }

    @Test
    fun `updateNfcLatches drops stale handled cycles for deleted triggers`() {
        val nowMillis = 1_800_000_000_000L
        val t1 = SavedTrigger(
            id = "t1",
            name = "Bedtime",
            trigger = ProfileTrigger.Nfc(
                NfcTrigger(
                    tags = listOf(fridgeTag),
                    mode = NfcTriggerMode.AUTO_LOCK,
                    autoLockTime = TimeOfDay(22, 0),
                ),
            ),
        )
        var state = SettingsStateReducer.createInitialState(
            initialSettings = DryToastSettings(savedTriggers = listOf(t1)),
            currentBootCount = 5,
        )

        // Stale background evaluation tries to write a cycle key for an already-deleted trigger "deleted-trig"
        state = SettingsStateReducer.updateNfcLatches(
            state = state,
            latches = emptyMap(),
            dailyUsage = null,
            autoLockHandledCycles = mapOf(
                "t1" to "2027-01-01T22:00",
                "deleted-trig" to "2027-01-01T22:00",
            ),
            nowEpochMillis = nowMillis,
        )
        assertThat(state.settings.nfcAutoLockHandledCycles).containsExactly("t1", "2027-01-01T22:00")
        assertThat(state.settings.nfcAutoLockHandledCycles).doesNotContainKey("deleted-trig")
    }
}
