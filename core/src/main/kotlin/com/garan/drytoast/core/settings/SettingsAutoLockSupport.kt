package com.garan.drytoast.core.settings

import com.garan.drytoast.core.cascading.AutoLockCycleEvaluator
import com.garan.drytoast.core.model.CustomProfile
import com.garan.drytoast.core.model.DryToastSettings
import com.garan.drytoast.core.model.NfcTrigger
import com.garan.drytoast.core.model.NfcTriggerMode
import com.garan.drytoast.core.model.ProfileTrigger
import com.garan.drytoast.core.model.SavedTrigger
import com.garan.drytoast.core.model.StagedSettingsSnapshot
import com.garan.drytoast.core.port.LocalDayTime
import com.garan.drytoast.core.port.SystemClockSource
import java.time.ZoneId

/**
 * Pure-Kotlin helper managing [NfcTriggerMode.AUTO_LOCK] pre-arming across configuration edits,
 * Reboot-to-Apply (`stagedShadow`) staging/promotion, and Settings Lock release.
 */
internal object SettingsAutoLockSupport {

    /**
     * Marks any already-passed [NfcTriggerMode.AUTO_LOCK] cycle slot as pre-armed (`handled`) when:
     * 1. A trigger is newly created in [NfcTriggerMode.AUTO_LOCK] or switched into `AUTO_LOCK`,
     * 2. An existing `AUTO_LOCK` trigger's `autoLockDays`, `autoLockTime`, or empty->non-empty
     *    `tags` change, or
     * 3. A [CustomProfile] referencing that `AUTO_LOCK` trigger transitions from disabled/unlinked
     *    to enabled+linked.
     *
     * Prevents mid-setup self-lockout when a user creates or enables a `22:00` `Auto-lock` profile
     * at `22:30` before assigning apps in `Configure Apps`, while manual physical tag taps still
     * latch immediately.
     */
    fun preArmEditedAutoLockCycles(
        previousSnapshot: StagedSettingsSnapshot,
        nextSnapshot: StagedSettingsSnapshot,
        existingHandledCycles: Map<String, String>,
        retainedTriggers: Collection<SavedTrigger>,
        now: LocalDayTime? = null,
        nowEpochMillis: Long = 0L,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): Map<String, String> {
        val retainedAutoLockTriggersById = LinkedHashMap<String, NfcTrigger>()
        for (saved in retainedTriggers) {
            val nfc = (saved.trigger as? ProfileTrigger.Nfc)?.nfc ?: continue
            if (nfc.mode == NfcTriggerMode.AUTO_LOCK) {
                retainedAutoLockTriggersById[saved.id] = nfc
            }
        }
        val effectiveNow = now ?: SystemClockSource.now()
        val result = LinkedHashMap<String, String>()
        for ((id, cycleKey) in AutoLockCycleEvaluator.pruneFutureHandledCycles(existingHandledCycles, effectiveNow)) {
            if (id in retainedAutoLockTriggersById) {
                result[id] = cycleKey
            }
        }
        if (retainedAutoLockTriggersById.isEmpty()) return result

        val prevTriggersById = previousSnapshot.savedTriggers.associateBy { it.id }
        val prevEnabledTriggerIds = enabledReferencedTriggerIds(previousSnapshot.customProfiles)
        val nextEnabledTriggerIds = enabledReferencedTriggerIds(nextSnapshot.customProfiles)

        for (saved in nextSnapshot.savedTriggers) {
            val nextNfc = (saved.trigger as? ProfileTrigger.Nfc)?.nfc ?: continue
            if (nextNfc.mode != NfcTriggerMode.AUTO_LOCK || nextNfc.tags.isEmpty()) continue

            val prevNfc = (prevTriggersById[saved.id]?.trigger as? ProfileTrigger.Nfc)?.nfc
            val triggerScheduleArmedOrChanged = prevNfc == null ||
                prevNfc.mode != NfcTriggerMode.AUTO_LOCK ||
                prevNfc.tags.isEmpty() ||
                prevNfc.autoLockDays != nextNfc.autoLockDays ||
                prevNfc.autoLockTime != nextNfc.autoLockTime
            val newlyEnabledOnProfile = saved.id in nextEnabledTriggerIds && saved.id !in prevEnabledTriggerIds

            if (triggerScheduleArmedOrChanged || newlyEnabledOnProfile) {
                val activeCycle = AutoLockCycleEvaluator.findActiveCycle(
                    nfc = nextNfc,
                    now = effectiveNow,
                    nowEpochMillis = nowEpochMillis,
                    zoneId = zoneId,
                )
                if (activeCycle != null) {
                    result[saved.id] = activeCycle.cycleKey
                }
            }
        }
        return result
    }

    /**
     * Releases both permanent [DryToastSettings.isSettingsLocked] and any active
     * [NfcTrigger.lockSettingsWhileActive] holds on currently latched triggers.
     */
    fun applySetSettingsLocked(settings: DryToastSettings, locked: Boolean): DryToastSettings {
        if (locked) {
            return if (settings.isSettingsLocked) settings else settings.copy(isSettingsLocked = true)
        }
        val clearedLatches = if (settings.nfcLatches.any { !it.value.settingsLockCleared }) {
            settings.nfcLatches.mapValues { (_, latch) ->
                if (latch.settingsLockCleared) latch else latch.copy(settingsLockCleared = true)
            }
        } else {
            settings.nfcLatches
        }
        if (!settings.isSettingsLocked && clearedLatches == settings.nfcLatches) {
            return settings
        }
        return settings.copy(
            isSettingsLocked = false,
            nfcLatches = clearedLatches,
        )
    }

    private fun enabledReferencedTriggerIds(profiles: List<CustomProfile>): Set<String> {
        val ids = HashSet<String>()
        for (profile in profiles) {
            if (!profile.enabled) continue
            ids.addAll(profile.referencedTriggerIds)
            if (profile.activationRules.isEmpty() && profile.trigger != null) {
                ids.add("trigger-${profile.id}")
            }
        }
        return ids
    }
}
