package com.garan.drytoast.core.settings

import com.garan.drytoast.core.cascading.AutoLockCycleEvaluator
import com.garan.drytoast.core.model.CustomProfile
import com.garan.drytoast.core.model.DryToastSettings
import com.garan.drytoast.core.model.NfcLatchState
import com.garan.drytoast.core.model.NfcTrigger
import com.garan.drytoast.core.model.NfcTriggerMode
import com.garan.drytoast.core.model.ProfileTrigger
import com.garan.drytoast.core.model.SavedTrigger
import com.garan.drytoast.core.model.StagedSettingsSnapshot
import com.garan.drytoast.core.port.LocalDayTime
import com.garan.drytoast.core.port.SystemClockSource

/**
 * Pure-Kotlin helper managing [NfcTriggerMode.AUTO_LOCK] (`Scheduled` tag mode) cycle-marker and
 * auto-latch reconciliation across configuration edits, Reboot-to-Apply (`stagedShadow`) promotion,
 * and Settings Lock release.
 */
internal object SettingsAutoLockSupport {

    /**
     * Reconciles persisted `nfcAutoLockHandledCycles` when live configuration changes:
     * - Prunes future-dated cycle markers and markers for triggers no longer in `AUTO_LOCK` mode
     *   with registered tags.
     * - Preserves an existing `handled` cycle marker across non-schedule edits (e.g. renaming a
     *   trigger or adding a backup tag after the user already unlocked today's cycle via tag scan).
     * - Clears any stale `handled` cycle marker when a trigger's schedule parameters (`mode`,
     *   `hasAnyTags` empty->non-empty, `autoLockDays`, `autoLockTime`, or `autoLockEndTime`)
     *   change, or when a referencing [CustomProfile] transitions to enabled while unlatched, so
     *   saving or enabling a `Scheduled` tag window covering `now` activates immediately.
     */
    fun reconcileEditedAutoLockCycles(
        previousSnapshot: StagedSettingsSnapshot,
        nextSnapshot: StagedSettingsSnapshot,
        existingHandledCycles: Map<String, String>,
        currentLatches: Map<String, NfcLatchState>,
        retainedTriggers: Collection<SavedTrigger>,
        now: LocalDayTime? = null,
    ): Map<String, String> {
        val retainedAutoLockTriggersById = LinkedHashMap<String, NfcTrigger>()
        for (saved in retainedTriggers) {
            val nfc = (saved.trigger as? ProfileTrigger.Nfc)?.nfc ?: continue
            if (nfc.mode == NfcTriggerMode.AUTO_LOCK && nfc.hasAnyTags) {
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
        if (result.isEmpty()) return result

        val prevTriggersById = previousSnapshot.savedTriggers.associateBy { it.id }
        val prevEnabledTriggerIds = enabledReferencedTriggerIds(previousSnapshot.customProfiles)
        val nextEnabledTriggerIds = enabledReferencedTriggerIds(nextSnapshot.customProfiles)

        for (saved in nextSnapshot.savedTriggers) {
            val nextNfc = (saved.trigger as? ProfileTrigger.Nfc)?.nfc
            if (nextNfc == null || nextNfc.mode != NfcTriggerMode.AUTO_LOCK || !nextNfc.hasAnyTags) {
                result.remove(saved.id)
                continue
            }

            val prevNfc = (prevTriggersById[saved.id]?.trigger as? ProfileTrigger.Nfc)?.nfc
            val scheduleWindowChanged = hasScheduleWindowChanged(prevNfc, nextNfc)
            val newlyEnabledWhileUnlatched =
                saved.id in nextEnabledTriggerIds &&
                    saved.id !in prevEnabledTriggerIds &&
                    saved.id !in currentLatches

            if (scheduleWindowChanged || newlyEnabledWhileUnlatched) {
                result.remove(saved.id)
            }
        }
        return result
    }

    /**
     * Prunes future-dated cycle markers and markers for triggers absent from [retainedTriggers]
     * while staging edits into `stagedShadow` without disturbing live handled cycles before reboot.
     */
    fun retainStagedAutoLockCycles(
        existingHandledCycles: Map<String, String>,
        retainedTriggers: Collection<SavedTrigger>,
        now: LocalDayTime? = null,
    ): Map<String, String> {
        if (existingHandledCycles.isEmpty()) return emptyMap()
        val retainedIds = HashSet<String>()
        for (saved in retainedTriggers) {
            val nfc = (saved.trigger as? ProfileTrigger.Nfc)?.nfc ?: continue
            if (nfc.mode == NfcTriggerMode.AUTO_LOCK && nfc.hasAnyTags) {
                retainedIds.add(saved.id)
            }
        }
        if (retainedIds.isEmpty()) return emptyMap()
        val effectiveNow = now ?: SystemClockSource.now()
        val result = LinkedHashMap<String, String>()
        for ((id, cycleKey) in AutoLockCycleEvaluator.pruneFutureHandledCycles(existingHandledCycles, effectiveNow)) {
            if (id in retainedIds) {
                result[id] = cycleKey
            }
        }
        return result
    }

    /**
     * Drops auto-initiated latches (`latchedByTagUid == null`) whose `Scheduled` (`AUTO_LOCK`)
     * window parameters changed so [AutoLockCycleEvaluator.reconcileAutoLockLatches] re-evaluates
     * the updated window cleanly (activating with the new anchor/end time if `now` is inside the
     * updated window, or deactivating immediately if the window moved into the future), while
     * preserving manual physical tag latches (`latchedByTagUid != null`).
     */
    fun pruneSupersededAutoLockLatches(
        previousSnapshot: StagedSettingsSnapshot,
        nextSnapshot: StagedSettingsSnapshot,
        reconciledLatches: Map<String, NfcLatchState>,
    ): Map<String, NfcLatchState> {
        if (reconciledLatches.isEmpty()) return reconciledLatches
        val prevTriggersById = previousSnapshot.savedTriggers.associateBy { it.id }
        var updated: LinkedHashMap<String, NfcLatchState>? = null
        for (saved in nextSnapshot.savedTriggers) {
            val existingLatch = reconciledLatches[saved.id] ?: continue
            if (existingLatch.latchedByTagUid != null) continue
            val nextNfc = (saved.trigger as? ProfileTrigger.Nfc)?.nfc ?: continue
            val prevNfc = (prevTriggersById[saved.id]?.trigger as? ProfileTrigger.Nfc)?.nfc
            if (nextNfc.mode == NfcTriggerMode.AUTO_LOCK && hasScheduleWindowChanged(prevNfc, nextNfc)) {
                val map = updated ?: LinkedHashMap(reconciledLatches).also { updated = it }
                map.remove(saved.id)
            }
        }
        return updated ?: reconciledLatches
    }

    private fun hasScheduleWindowChanged(prevNfc: NfcTrigger?, nextNfc: NfcTrigger): Boolean = prevNfc == null ||
        prevNfc.mode != NfcTriggerMode.AUTO_LOCK ||
        !prevNfc.hasAnyTags ||
        prevNfc.autoLockDays != nextNfc.autoLockDays ||
        prevNfc.autoLockTime != nextNfc.autoLockTime ||
        prevNfc.autoLockEndTime != nextNfc.autoLockEndTime

    /**
     * Computes the narrow set of [SavedTrigger] IDs that were newly armed with
     * [NfcTrigger.lockSettingsWhileActive] during the user's current open Settings visit
     * ([isSessionGraceActive]), so pre-existing scheduled triggers rolling over at their start
     * boundary or Break-Glass expiries still lock Settings immediately.
     */
    fun computeSettingsSessionGraceTriggerIds(
        isSessionGraceActive: Boolean,
        isBreakGlassCurrentlyActive: Boolean,
        existingGraceIds: Set<String>,
        previousSnapshot: StagedSettingsSnapshot,
        nextSnapshot: StagedSettingsSnapshot,
        currentLatches: Map<String, NfcLatchState>,
        retainedTriggers: Collection<SavedTrigger>,
    ): Set<String> {
        if (!isSessionGraceActive || isBreakGlassCurrentlyActive) return emptySet()
        val retainedLockingAutoLockById = HashMap<String, NfcTrigger>()
        for (saved in retainedTriggers) {
            val nfc = (saved.trigger as? ProfileTrigger.Nfc)?.nfc ?: continue
            if (nfc.mode == NfcTriggerMode.AUTO_LOCK && nfc.hasAnyTags && nfc.lockSettingsWhileActive) {
                retainedLockingAutoLockById[saved.id] = nfc
            }
        }
        if (retainedLockingAutoLockById.isEmpty()) return emptySet()

        val graceIds = LinkedHashSet<String>()
        for (existingId in existingGraceIds) {
            if (existingId in retainedLockingAutoLockById) {
                graceIds.add(existingId)
            }
        }

        val prevTriggersById = previousSnapshot.savedTriggers.associateBy { it.id }
        val prevEnabledTriggerIds = enabledReferencedTriggerIds(previousSnapshot.customProfiles)
        val nextEnabledTriggerIds = enabledReferencedTriggerIds(nextSnapshot.customProfiles)

        for (saved in nextSnapshot.savedTriggers) {
            val nextNfc = retainedLockingAutoLockById[saved.id] ?: continue
            val prevNfc = (prevTriggersById[saved.id]?.trigger as? ProfileTrigger.Nfc)?.nfc
            val scheduleChanged = hasScheduleWindowChanged(prevNfc, nextNfc)
            val lockSettingsNewlyEnabled = prevNfc?.lockSettingsWhileActive != true
            val newlyEnabledWhileUnlatched =
                saved.id in nextEnabledTriggerIds &&
                    saved.id !in prevEnabledTriggerIds &&
                    saved.id !in currentLatches
            if (scheduleChanged || lockSettingsNewlyEnabled || newlyEnabledWhileUnlatched) {
                graceIds.add(saved.id)
            }
        }
        return graceIds
    }

    /**
     * Releases both permanent [DryToastSettings.isSettingsLocked] and any active
     * [NfcTrigger.lockSettingsWhileActive] holds on currently latched triggers.
     */
    fun applySetSettingsLocked(settings: DryToastSettings, locked: Boolean): DryToastSettings {
        if (locked) {
            return if (settings.isSettingsLocked &&
                !settings.isSettingsSessionGraceActive &&
                settings.settingsSessionGraceTriggerIds.isEmpty()
            ) {
                settings
            } else {
                settings.copy(
                    isSettingsLocked = true,
                    isSettingsSessionGraceActive = false,
                    settingsSessionGraceTriggerIds = emptySet(),
                )
            }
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
