package com.garan.drytoast.core.model

import com.garan.drytoast.core.cascading.AutoLockCycleEvaluator
import com.garan.drytoast.core.port.LocalDayTime

/**
 * Snapshot of staged user configuration changes awaiting a device reboot when
 * [GeneralSettings.requireRebootForSettingsChange] is active on the live settings.
 */
data class StagedSettingsSnapshot(
    val general: GeneralSettings = GeneralSettings(),
    val baseProfile: BaseProfileSettings = BaseProfileSettings(),
    val customProfiles: List<CustomProfile> = emptyList(),
    val savedTriggers: List<SavedTrigger> = emptyList(),
    val savedUrlLists: List<SavedUrlList> = emptyList(),
)

/**
 * Top-level application settings encapsulating general preferences, base profile configurations,
 * reusable triggers, and user-defined custom profiles.
 *
 * When [GeneralSettings.requireRebootForSettingsChange] is enabled on the active live settings,
 * user configuration edits are staged in [stagedShadow] until the next device reboot, while
 * runtime enforcement continues reading [general], [baseProfile], [customProfiles], and [savedTriggers].
 */
data class DryToastSettings(
    val general: GeneralSettings = GeneralSettings(),
    val baseProfile: BaseProfileSettings = BaseProfileSettings(),
    val customProfiles: List<CustomProfile> = emptyList(),
    val savedTriggers: List<SavedTrigger> = emptyList(),
    val savedUrlLists: List<SavedUrlList> = emptyList(),
    val nfcLatches: Map<String, NfcLatchState> = emptyMap(),
    val nfcDailyUsage: Map<String, NfcDailyUsage> = emptyMap(),
    val nfcAutoLockHandledCycles: Map<String, String> = emptyMap(),
    val stagedShadow: StagedSettingsSnapshot? = null,
    val isSettingsLocked: Boolean = false,
    val dpcSuspendedPackages: Set<String> = emptySet(),
    val dpcRestrictedPackages: Set<String> = emptySet(),
    val breakGlassUntilEpochMillis: Long? = null,
    val ratingPromptState: RatingPromptState = RatingPromptState(),
    val isSettingsSessionGraceActive: Boolean = false,
    val settingsSessionGraceTriggerIds: Set<String> = emptySet(),
) {
    /**
     * Returns `true` when an NFC Break-Glass override session is currently active at [nowEpochMillis].
     */
    fun isBreakGlassActive(nowEpochMillis: Long): Boolean {
        val until = breakGlassUntilEpochMillis ?: return false
        return nowEpochMillis < until
    }

    /**
     * Returns the remaining whole minutes (rounded up, minimum `1`) while Break-Glass is active,
     * or `0` when inactive/expired.
     */
    fun breakGlassRemainingMinutes(nowEpochMillis: Long): Int {
        val until = breakGlassUntilEpochMillis ?: return 0
        val remainingMillis = until - nowEpochMillis
        if (remainingMillis <= 0L) return 0
        return ((remainingMillis + 59_999L) / 60_000L).toInt().coerceAtLeast(1)
    }
    val savedTriggersById: Map<String, SavedTrigger> =
        savedTriggers.associateBy { it.id }

    /**
     * Returns `true` when at least one currently active, enabled profile is latched by a tag trigger
     * configured with [NfcTrigger.lockSettingsWhileActive] (unless Break-Glass is active or
     * [NfcLatchState.settingsLockCleared] was set via Website TOTP / ADB unlock).
     */
    fun hasActiveLatchSettingsLock(nowEpochMillis: Long = 0L, ignoredTriggerIds: Set<String> = emptySet()): Boolean {
        if (nfcLatches.isEmpty()) return false
        if (nowEpochMillis > 0L && isBreakGlassActive(nowEpochMillis)) return false
        val evalNow = if (nowEpochMillis > 0L) nowEpochMillis else Long.MIN_VALUE
        return nfcLatches.any { (triggerId, latch) ->
            if (triggerId in ignoredTriggerIds) return@any false
            if (latch.settingsLockCleared || !latch.isEnforcingProfile) return@any false
            val nfc = (savedTriggersById[triggerId]?.trigger as? ProfileTrigger.Nfc)?.nfc ?: return@any false
            if (!nfc.lockSettingsWhileActive) return@any false
            val reconciled = latch.reconcileWith(nfc, evalNow) ?: return@any false
            if (nowEpochMillis > 0L && !reconciled.isActiveAt(nowEpochMillis)) return@any false
            customProfiles.any { profile ->
                profile.enabled &&
                    (
                        triggerId in profile.referencedTriggerIds ||
                            (profile.activationRules.isEmpty() && triggerId == "trigger-${profile.id}")
                        )
            }
        }
    }

    /**
     * Returns `true` when either an active latch already holds Settings locked or an unhandled
     * active [NfcTriggerMode.AUTO_LOCK] (`lockSettingsWhileActive = true`) window is currently in
     * progress at [now] / [nowEpochMillis] (preventing cold-boot `stagedShadow` promotion when the
     * device was powered off across an `AUTO_LOCK` start boundary).
     */
    fun hasActiveOrUnhandledAutoLockSettingsLock(now: LocalDayTime? = null, nowEpochMillis: Long = 0L): Boolean {
        if (hasActiveLatchSettingsLock(nowEpochMillis)) return true
        if (now == null) return false
        if (nowEpochMillis > 0L && isBreakGlassActive(nowEpochMillis)) return false
        return AutoLockCycleEvaluator.hasUnhandledActiveAutoLockWithSettingsLock(
            savedTriggers = savedTriggers,
            customProfiles = customProfiles,
            currentLatches = nfcLatches,
            handledCycles = nfcAutoLockHandledCycles,
            now = now,
            nowEpochMillis = nowEpochMillis,
        )
    }

    /**
     * Unified Settings Lock check combining permanent [isSettingsLocked] and derived
     * [hasActiveLatchSettingsLock] (deferring only [settingsSessionGraceTriggerIds] newly armed
     * during an already-open unlocked Settings visit while [isSettingsSessionGraceActive] holds).
     */
    fun isEffectivelySettingsLocked(nowEpochMillis: Long = 0L): Boolean {
        if (isSettingsLocked) return true
        val graceIds = if (isSettingsSessionGraceActive) settingsSessionGraceTriggerIds else emptySet()
        return hasActiveLatchSettingsLock(nowEpochMillis, ignoredTriggerIds = graceIds)
    }

    /**
     * Extracts the active live configuration as a [StagedSettingsSnapshot].
     */
    fun toStagedSnapshot(): StagedSettingsSnapshot = StagedSettingsSnapshot(
        general = general,
        baseProfile = baseProfile,
        customProfiles = customProfiles,
        savedTriggers = savedTriggers,
        savedUrlLists = savedUrlLists,
    )

    /**
     * Returns `true` if [snapshot] has the exact same user-configurable settings as the active live configuration.
     *
     * Delegates to [StagedSettingsSnapshot] data-class equality after normalizing runtime-only flags so
     * any future field added to [StagedSettingsSnapshot] is compared automatically.
     */
    fun hasSameConfigurationAs(snapshot: StagedSettingsSnapshot): Boolean = toStagedSnapshot().copy(
        general = general.normalizedConfig().withRuntimeFlagsFrom(snapshot.general),
    ) == snapshot.copy(
        general = snapshot.general.normalizedConfig(),
    )

    /**
     * `true` when [stagedShadow] is present and differs from the active live configuration.
     */
    val hasPendingRebootChanges: Boolean =
        stagedShadow != null && !hasSameConfigurationAs(stagedShadow)

    /**
     * The configuration snapshot displayed and edited in the Settings UI
     * ([stagedShadow] when pending changes exist, otherwise the active live configuration).
     */
    val editableSnapshot: StagedSettingsSnapshot
        get() = if (hasPendingRebootChanges && stagedShadow != null) stagedShadow else toStagedSnapshot()
}
