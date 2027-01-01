package com.garan.drytoast.core.settings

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

class SettingsAutoLockAndActiveLatchLockTest {

    private val fridgeTag = NfcTagEntry(uid = "04:A2:3F:8B", label = "Fridge")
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
    fun creatingOrEnablingAutoLockAfter2200_preArmsCurrentSlotIncludingAcrossRebootToApplyStagedShadow() {
        val nowAt2230 = LocalDayTime(DayOfWeek.FRIDAY, TimeOfDay(22, 30), "2027-01-01")
        val nowMillis = 800_000_000L

        val initialState = SettingsStateReducer.createInitialState(
            DryToastSettings(
                general = GeneralSettings(requireRebootForSettingsChange = true),
            ),
            currentBootCount = 10,
        )

        val autoLockTrigger = SavedTrigger(
            id = "nfc-night",
            name = "Night Fridge",
            trigger = ProfileTrigger.Nfc(
                NfcTrigger(
                    tags = listOf(fridgeTag),
                    mode = NfcTriggerMode.AUTO_LOCK,
                    autoLockTime = TimeOfDay(22, 0),
                ),
            ),
        )
        val profile = CustomProfile(
            id = "night-lock",
            name = "Night Lock",
            enabled = true,
            trigger = null,
            activationRules = listOf(TriggerRule(listOf("nfc-night"))),
        )

        // Stage trigger + profile at 22:30 while Reboot-to-Apply is active
        val afterTriggerSave = SettingsStateReducer.saveTrigger(
            state = initialState,
            currentBootCount = 10,
            trigger = autoLockTrigger,
            now = nowAt2230,
            nowEpochMillis = nowMillis,
        )
        val afterProfileSave = SettingsStateReducer.saveCustomProfile(
            state = afterTriggerSave,
            currentBootCount = 10,
            profile = profile,
            now = nowAt2230,
            nowEpochMillis = nowMillis,
        )

        // Pre-armed cycle key MUST be retained even though trigger only exists in stagedShadow so far!
        assertThat(afterProfileSave.settings.nfcAutoLockHandledCycles["nfc-night"])
            .isEqualTo("2027-01-01T22:00")

        // User reboots at 22:35 to promote stagedShadow -> pre-armed cycle key survives promotion!
        val nowAt2235 = LocalDayTime(DayOfWeek.FRIDAY, TimeOfDay(22, 35), "2027-01-01")
        val (promoted, didPromote) = SettingsStateReducer.promotePendingSettingsOnBoot(
            state = afterProfileSave,
            now = nowAt2235,
            nowEpochMillis = nowMillis + 5 * 60_000L,
        )
        assertThat(didPromote).isTrue()
        assertThat(promoted.settings.nfcAutoLockHandledCycles["nfc-night"])
            .isEqualTo("2027-01-01T22:00")
    }

    @Test
    fun atomicReducerMerge_preservesConcurrentTotpUnlockAndPreArmKeysAgainstStaleCoordinatorLatchWrites() {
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
                    autoLockSafetyMinutes = 480,
                    lockSettingsWhileActive = true,
                ),
            ),
        )
        val profile = CustomProfile(
            id = "p1",
            name = "Night",
            enabled = true,
            trigger = null,
            activationRules = listOf(com.garan.drytoast.core.model.TriggerRule(listOf("t1"))),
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
                savedTriggers = listOf(t1),
                nfcLatches = mapOf("t1" to activeLatch),
                nfcAutoLockHandledCycles = mapOf("t1" to "2027-01-01T22:00"),
            ),
            currentBootCount = 10,
        )

        // 1. Concurrent Website TOTP / ADB unlock marks settingsLockCleared = true
        state = SettingsStateReducer.setSettingsLocked(state, locked = false)
        assertThat(state.settings.isEffectivelySettingsLocked(nowMillis)).isFalse()

        // 2. Now user creates a second 22:00 Auto-lock trigger t2 at 22:30 -> pre-arms t2 for tonight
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
        state =
            SettingsStateReducer.saveTrigger(
                state,
                currentBootCount = 10,
                trigger = t2,
                now = now,
                nowEpochMillis = nowMillis,
            )
        assertThat(state.settings.nfcAutoLockHandledCycles["t2"]).isEqualTo("2027-01-01T22:00")

        // 3. Stale in-flight coordinator reconcile commits old snapshot (t1Cleared=false, t2 missing)
        state = SettingsStateReducer.updateNfcLatches(
            state = state,
            latches = mapOf("t1" to activeLatch), // stale settingsLockCleared = false!
            dailyUsage = null,
            autoLockHandledCycles = mapOf("t1" to "2027-01-01T22:00"), // stale missing t2!
            now = now,
        )

        // Both concurrent TOTP release on t1 AND pre-arm key on t2 MUST survive!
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
                    autoLockSafetyMinutes = 480,
                    lockSettingsWhileActive = true,
                ),
            ),
        )
        val profile = CustomProfile(
            id = "p1",
            name = "Night",
            enabled = true,
            trigger = null,
            activationRules = listOf(com.garan.drytoast.core.model.TriggerRule(listOf("t1"))),
        )

        // 1. Afternoon (15:00, unlocked, requireReboot = true): user stages "disable Night profile" at bootCount = 10
        var state = SettingsStateReducer.createInitialState(
            initialSettings = DryToastSettings(
                general = com.garan.drytoast.core.model.GeneralSettings(requireRebootForSettingsChange = true),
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
