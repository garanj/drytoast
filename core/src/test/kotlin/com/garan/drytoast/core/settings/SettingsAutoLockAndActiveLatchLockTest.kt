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
}
