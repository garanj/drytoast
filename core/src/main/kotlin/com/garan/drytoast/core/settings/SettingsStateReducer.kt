package com.garan.drytoast.core.settings

import com.garan.drytoast.core.cascading.AutoLockCycleEvaluator
import com.garan.drytoast.core.model.BaseProfileSettings
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.CustomProfile
import com.garan.drytoast.core.model.DryToastSettings
import com.garan.drytoast.core.model.GeneralSettings
import com.garan.drytoast.core.model.NfcDailyUsage
import com.garan.drytoast.core.model.NfcLatchState
import com.garan.drytoast.core.model.NfcTriggerMode
import com.garan.drytoast.core.model.ProfileTrigger
import com.garan.drytoast.core.model.RatingPromptState
import com.garan.drytoast.core.model.SavedTrigger
import com.garan.drytoast.core.model.SavedUrlList
import com.garan.drytoast.core.model.StagedSettingsSnapshot
import com.garan.drytoast.core.onboarding.StarterProfileLabels
import com.garan.drytoast.core.onboarding.StarterProfilesFactory
import com.garan.drytoast.core.port.LocalDayTime
import com.garan.drytoast.core.port.PackageChangeEvent
import com.garan.drytoast.core.restrictions.AppRestrictionResolver

/**
 * Complete persisted state envelope pairing [DryToastSettings] with the optional OS boot counter
 * recorded when [DryToastSettings.stagedShadow] was first created.
 */
data class PersistedSettingsState(
    val settings: DryToastSettings = DryToastSettings(),
    val stagedAtBootCount: Int? = null,
)

/**
 * Pure-Kotlin state machine governing all [com.garan.drytoast.core.port.SettingsRepository] reads
 * and mutations, including:
 * - `requireRebootForSettingsChange` shadow staging, auto-collapse when staged matches live, and
 *   automatic promotion when `currentBootCount > stagedAtBootCount`;
 * - `isSettingsLocked` mutation rejection (while permitting runtime session state updates such as
 *   Break-Glass expiry, NFC latches, DPC suspended package tracking, and boot promotion);
 * - Immediate propagation of non-staged flags (`hasSeenFirstRunHint`, `hasCompletedOnboarding`,
 *   and `themeMode`) across both live and staged configurations;
 * - Trimmed-ID matching on profile/trigger upserts and deletes (`BUG-9b`);
 * - `<activity-alias>` sibling preservation vs. `PACKAGE_LEVEL_ACTIVITY` pruning in [removeApps].
 */
object SettingsStateReducer {

    fun createInitialState(
        initialSettings: DryToastSettings = DryToastSettings(),
        currentBootCount: Int? = null,
    ): PersistedSettingsState {
        val normalized = SettingsNormalizer.normalizeSettings(initialSettings)
        val bootCount = if (normalized.stagedShadow != null) currentBootCount else null
        return PersistedSettingsState(
            settings = normalized,
            stagedAtBootCount = bootCount,
        )
    }

    /**
     * Resolves the externally visible [DryToastSettings] at read time without mutating storage,
     * keeping runtime flags synced onto [DryToastSettings.stagedShadow] and virtually promoting
     * [DryToastSettings.stagedShadow] as soon as [currentBootCount] advances past
     * [PersistedSettingsState.stagedAtBootCount].
     */
    fun resolveForRead(
        state: PersistedSettingsState,
        currentBootCount: Int?,
        now: LocalDayTime? = null,
        nowEpochMillis: Long = 0L,
    ): DryToastSettings {
        val raw = state.settings
        val shadow = raw.stagedShadow ?: return raw
        val syncedShadow = SettingsNormalizer.normalizeStagedSnapshot(
            snapshot = shadow,
            runtimeGeneralSource = raw.general,
        )
        val recordedBoot = state.stagedAtBootCount
        if (recordedBoot != null &&
            currentBootCount != null &&
            currentBootCount > recordedBoot &&
            !raw.hasActiveOrUnhandledAutoLockSettingsLock(now, nowEpochMillis)
        ) {
            return applyLiveSnapshotToSettings(raw, syncedShadow, now, nowEpochMillis)
        }
        return if (raw.hasSameConfigurationAs(syncedShadow)) {
            raw.copy(stagedShadow = null)
        } else {
            raw.copy(stagedShadow = syncedShadow)
        }
    }

    fun transformGeneralSettings(
        state: PersistedSettingsState,
        currentBootCount: Int?,
        nowEpochMillis: Long = 0L,
        transform: (GeneralSettings) -> GeneralSettings,
    ): PersistedSettingsState {
        if (state.settings.isEffectivelySettingsLocked(nowEpochMillis)) return state
        val promoted = promoteIfBootCountAdvanced(state, currentBootCount, now = null, nowEpochMillis = nowEpochMillis)
        var nextRuntimeFlagsSource = promoted.settings.general
        val afterConfig = mutatePromotedConfiguration(promoted, currentBootCount, null, nowEpochMillis) { snapshot ->
            val updated = transform(snapshot.general)
            nextRuntimeFlagsSource = updated
            snapshot.copy(
                general = updated.withRuntimeFlagsFrom(snapshot.general),
            )
        }
        val updatedLiveGeneral = afterConfig.settings.general.withRuntimeFlagsFrom(nextRuntimeFlagsSource)
        val updatedShadow = afterConfig.settings.stagedShadow?.let { shadow ->
            shadow.copy(
                general = shadow.general.withRuntimeFlagsFrom(nextRuntimeFlagsSource),
            )
        }
        return afterConfig.copy(
            settings = afterConfig.settings.copy(
                general = updatedLiveGeneral,
                stagedShadow = updatedShadow,
            ),
        )
    }

    fun transformBaseProfile(
        state: PersistedSettingsState,
        currentBootCount: Int?,
        nowEpochMillis: Long = 0L,
        transform: (BaseProfileSettings) -> BaseProfileSettings,
    ): PersistedSettingsState = mutateConfiguration(state, currentBootCount, null, nowEpochMillis) { snapshot ->
        snapshot.copy(baseProfile = transform(snapshot.baseProfile))
    }

    fun setHasSeenFirstRunHint(state: PersistedSettingsState, hasSeen: Boolean): PersistedSettingsState {
        val current = state.settings
        if (current.general.hasSeenFirstRunHint == hasSeen) return state
        val updatedGeneral = current.general.copy(hasSeenFirstRunHint = hasSeen)
        val updatedShadow = current.stagedShadow?.let { shadow ->
            shadow.copy(general = shadow.general.copy(hasSeenFirstRunHint = hasSeen))
        }
        return state.copy(
            settings = current.copy(
                general = updatedGeneral,
                stagedShadow = updatedShadow,
            ),
        )
    }

    fun setHasCompletedOnboarding(
        state: PersistedSettingsState,
        completed: Boolean,
        completedAtEpochMillis: Long? = null,
    ): PersistedSettingsState {
        val current = state.settings
        val prevGen = current.general
        if (prevGen.hasCompletedOnboarding == completed) return state
        val nextTimestamp = if (completed) {
            prevGen.onboardingCompletedAtEpochMillis ?: completedAtEpochMillis?.takeIf { it > 0L }
        } else {
            null
        }
        val updatedGeneral = prevGen.copy(
            hasCompletedOnboarding = completed,
            onboardingCompletedAtEpochMillis = nextTimestamp,
        )
        val updatedShadow = current.stagedShadow?.let { shadow ->
            shadow.copy(
                general = shadow.general.copy(
                    hasCompletedOnboarding = completed,
                    onboardingCompletedAtEpochMillis = nextTimestamp,
                ),
            )
        }
        return state.copy(
            settings = current.copy(
                general = updatedGeneral,
                stagedShadow = updatedShadow,
            ),
        )
    }

    fun setHasDismissedHomeSetupPrompt(state: PersistedSettingsState, dismissed: Boolean): PersistedSettingsState {
        val current = state.settings
        if (current.general.hasDismissedHomeSetupPrompt == dismissed) return state
        val updatedGeneral = current.general.copy(hasDismissedHomeSetupPrompt = dismissed)
        val updatedShadow = current.stagedShadow?.let { shadow ->
            shadow.copy(general = shadow.general.copy(hasDismissedHomeSetupPrompt = dismissed))
        }
        return state.copy(
            settings = current.copy(
                general = updatedGeneral,
                stagedShadow = updatedShadow,
            ),
        )
    }

    fun resetHomeSetupPromptWindow(state: PersistedSettingsState, nowEpochMillis: Long): PersistedSettingsState {
        val normalizedNow = nowEpochMillis.takeIf { it > 0L } ?: return state
        val current = state.settings
        val prevGen = current.general
        if (!prevGen.hasDismissedHomeSetupPrompt && prevGen.onboardingCompletedAtEpochMillis == normalizedNow) {
            return state
        }
        val updatedGeneral = prevGen.copy(
            hasDismissedHomeSetupPrompt = false,
            onboardingCompletedAtEpochMillis = normalizedNow,
        )
        val updatedShadow = current.stagedShadow?.let { shadow ->
            shadow.copy(
                general = shadow.general.copy(
                    hasDismissedHomeSetupPrompt = false,
                    onboardingCompletedAtEpochMillis = normalizedNow,
                ),
            )
        }
        return state.copy(
            settings = current.copy(
                general = updatedGeneral,
                stagedShadow = updatedShadow,
            ),
        )
    }

    fun updateCustomProfiles(
        state: PersistedSettingsState,
        currentBootCount: Int?,
        profiles: List<CustomProfile>,
        now: LocalDayTime? = null,
        nowEpochMillis: Long = 0L,
    ): PersistedSettingsState = mutateConfiguration(state, currentBootCount, now, nowEpochMillis) { snapshot ->
        snapshot.copy(customProfiles = profiles)
    }

    /**
     * Atomically seeds the three disabled-by-default Day-0 starter profiles and their reusable
     * triggers if and only if both `customProfiles` and `savedTriggers` are currently empty.
     *
     * Reads `baseProfile.appAssignments` inside the same transaction so any distractions guarded
     * during onboarding are automatically pre-assigned as `Blocked` on *Workday* and *Desk NFC Lock*.
     */
    fun seedStarterProfilesIfEmpty(
        state: PersistedSettingsState,
        currentBootCount: Int?,
        labels: StarterProfileLabels = StarterProfileLabels(),
        now: LocalDayTime? = null,
        nowEpochMillis: Long = 0L,
    ): PersistedSettingsState = mutateConfiguration(state, currentBootCount, now, nowEpochMillis) { current ->
        if (current.customProfiles.isNotEmpty() || current.savedTriggers.isNotEmpty()) {
            current
        } else {
            val bundle = StarterProfilesFactory.create(
                labels = labels,
                baseAppAssignments = current.baseProfile.appAssignments,
            )
            current.copy(
                customProfiles = bundle.profiles,
                savedTriggers = bundle.triggers,
            )
        }
    }

    fun saveCustomProfile(
        state: PersistedSettingsState,
        currentBootCount: Int?,
        profile: CustomProfile,
        now: LocalDayTime? = null,
        nowEpochMillis: Long = 0L,
    ): PersistedSettingsState = mutateConfiguration(state, currentBootCount, now, nowEpochMillis) { current ->
        val trimmedId = profile.id.trim()
        val existingIndex = current.customProfiles.indexOfFirst { it.id.trim() == trimmedId }
        val updated = if (existingIndex >= 0) {
            current.customProfiles.toMutableList().apply { set(existingIndex, profile) }
        } else {
            current.customProfiles + profile
        }
        current.copy(customProfiles = updated)
    }

    fun transformCustomProfile(
        state: PersistedSettingsState,
        currentBootCount: Int?,
        profileId: String,
        now: LocalDayTime? = null,
        nowEpochMillis: Long = 0L,
        transform: (CustomProfile) -> CustomProfile,
    ): PersistedSettingsState = mutateConfiguration(state, currentBootCount, now, nowEpochMillis) { current ->
        val trimmedId = profileId.trim()
        val existingIndex = current.customProfiles.indexOfFirst { it.id.trim() == trimmedId }
        if (existingIndex < 0) {
            current
        } else {
            val existing = current.customProfiles[existingIndex]
            val transformed = transform(existing)
            if (transformed == existing) {
                current
            } else {
                val updated = current.customProfiles.toMutableList().apply { set(existingIndex, transformed) }
                current.copy(customProfiles = updated)
            }
        }
    }

    fun deleteCustomProfile(
        state: PersistedSettingsState,
        currentBootCount: Int?,
        profileId: String,
        now: LocalDayTime? = null,
        nowEpochMillis: Long = 0L,
    ): PersistedSettingsState = mutateConfiguration(state, currentBootCount, now, nowEpochMillis) { current ->
        val trimmedId = profileId.trim()
        current.copy(customProfiles = current.customProfiles.filter { it.id.trim() != trimmedId })
    }

    fun saveTrigger(
        state: PersistedSettingsState,
        currentBootCount: Int?,
        trigger: SavedTrigger,
        now: LocalDayTime? = null,
        nowEpochMillis: Long = 0L,
    ): PersistedSettingsState = mutateConfiguration(state, currentBootCount, now, nowEpochMillis) { current ->
        val trimmedId = trigger.id.trim()
        val existingIndex = current.savedTriggers.indexOfFirst { it.id.trim() == trimmedId }
        val updated = if (existingIndex >= 0) {
            current.savedTriggers.toMutableList().apply { set(existingIndex, trigger) }
        } else {
            current.savedTriggers + trigger
        }
        val syncedProfiles = current.customProfiles.map { profile ->
            if (profile.trigger != null && trimmedId == "trigger-${profile.id.trim()}") {
                profile.copy(trigger = trigger.trigger)
            } else {
                profile
            }
        }
        current.copy(
            savedTriggers = updated,
            customProfiles = syncedProfiles,
        )
    }

    fun deleteTrigger(
        state: PersistedSettingsState,
        currentBootCount: Int?,
        triggerId: String,
        now: LocalDayTime? = null,
        nowEpochMillis: Long = 0L,
    ): PersistedSettingsState = mutateConfiguration(state, currentBootCount, now, nowEpochMillis) { current ->
        val trimmedId = triggerId.trim()
        val updatedTriggers = current.savedTriggers.filter { it.id.trim() != trimmedId }
        val updatedProfiles = current.customProfiles.map { profile ->
            if (trimmedId in profile.referencedTriggerIds) {
                profile.withoutTrigger(trimmedId)
            } else {
                profile
            }
        }
        current.copy(
            savedTriggers = updatedTriggers,
            customProfiles = updatedProfiles,
        )
    }

    fun saveUrlList(
        state: PersistedSettingsState,
        currentBootCount: Int?,
        list: SavedUrlList,
        nowEpochMillis: Long = 0L,
    ): PersistedSettingsState = mutateConfiguration(state, currentBootCount, null, nowEpochMillis) { current ->
        val trimmedId = list.id.trim()
        val existingIndex = current.savedUrlLists.indexOfFirst { it.id.trim() == trimmedId }
        val updated = if (existingIndex >= 0) {
            current.savedUrlLists.toMutableList().apply { set(existingIndex, list) }
        } else {
            current.savedUrlLists + list
        }
        current.copy(savedUrlLists = SettingsNormalizer.normalizeUrlLists(updated))
    }

    /**
     * Atomically deletes [urlListId] and strips every reference to it from Base defaults and all
     * CustomProfiles (D5: empty non-blockAll refs revert to Inherit / Not set, never `Clear`).
     */
    fun deleteUrlList(
        state: PersistedSettingsState,
        currentBootCount: Int?,
        urlListId: String,
        nowEpochMillis: Long = 0L,
    ): PersistedSettingsState = mutateConfiguration(state, currentBootCount, null, nowEpochMillis) { current ->
        val trimmedId = urlListId.trim()
        val updatedLists = current.savedUrlLists.filter { it.id.trim() != trimmedId }
        val updatedBase = current.baseProfile.copy(
            appRestrictions = AppRestrictionResolver.removeUrlListFromBase(
                baseRestrictions = current.baseProfile.appRestrictions,
                urlListId = trimmedId,
            ),
        )
        val updatedProfiles = current.customProfiles.map { profile ->
            val updatedRestrictions = AppRestrictionResolver.removeUrlListFromProfile(
                profileRestrictions = profile.appRestrictions,
                urlListId = trimmedId,
            )
            if (updatedRestrictions == profile.appRestrictions) {
                profile
            } else {
                profile.copy(appRestrictions = updatedRestrictions)
            }
        }
        current.copy(
            baseProfile = updatedBase,
            customProfiles = updatedProfiles,
            savedUrlLists = updatedLists,
        )
    }

    fun removeApps(
        state: PersistedSettingsState,
        currentBootCount: Int?,
        keys: Set<ComponentKey>,
        nowEpochMillis: Long = 0L,
    ): PersistedSettingsState {
        if (keys.isEmpty() || state.settings.isEffectivelySettingsLocked(nowEpochMillis)) return state
        val promotedState = promoteIfBootCountAdvanced(state, currentBootCount, null, nowEpochMillis)
        val wasBootPromoted = promotedState != state
        val current = promotedState.settings

        val removedPackageUsers = keys.asSequence()
            .filter { it.activityName == PackageChangeEvent.Removed.PACKAGE_LEVEL_ACTIVITY }
            .mapTo(HashSet()) { it.packageName to it.userSerial }
        fun isRemoved(comp: ComponentKey): Boolean =
            comp in keys || (comp.packageName to comp.userSerial) in removedPackageUsers

        val newQuick = current.baseProfile.quickActions.filterNot { isRemoved(it.component) }
        val liveQuickChanged = newQuick != current.baseProfile.quickActions
        val existingShadow = current.stagedShadow
        val newShadowQuick = existingShadow?.baseProfile?.quickActions?.filterNot { isRemoved(it.component) }
        val shadowQuickChanged = existingShadow != null && newShadowQuick != existingShadow.baseProfile.quickActions

        if (!liveQuickChanged && !shadowQuickChanged) {
            return if (wasBootPromoted) promotedState else state
        }

        val prunedLive = if (liveQuickChanged) {
            current.copy(
                baseProfile = current.baseProfile.copy(quickActions = newQuick),
            )
        } else {
            current
        }

        return if (existingShadow == null) {
            promotedState.copy(settings = prunedLive)
        } else {
            val prunedShadow = existingShadow.copy(
                baseProfile = existingShadow.baseProfile.copy(
                    quickActions = newShadowQuick ?: existingShadow.baseProfile.quickActions,
                ),
            )
            if (prunedLive.hasSameConfigurationAs(prunedShadow)) {
                PersistedSettingsState(
                    settings = prunedLive.copy(stagedShadow = null),
                    stagedAtBootCount = null,
                )
            } else {
                promotedState.copy(
                    settings = prunedLive.copy(stagedShadow = prunedShadow),
                )
            }
        }
    }

    fun discardPendingChanges(state: PersistedSettingsState, nowEpochMillis: Long = 0L): PersistedSettingsState {
        if (state.settings.isEffectivelySettingsLocked(nowEpochMillis)) return state
        if (state.settings.stagedShadow == null && state.stagedAtBootCount == null) return state
        val liveIds = state.settings.savedTriggers.mapTo(HashSet()) { it.id }
        val prunedCycles = state.settings.nfcAutoLockHandledCycles.filterKeys { it in liveIds }
        return PersistedSettingsState(
            settings = state.settings.copy(
                stagedShadow = null,
                nfcAutoLockHandledCycles = prunedCycles,
            ),
            stagedAtBootCount = null,
        )
    }

    fun promotePendingSettingsOnBoot(
        state: PersistedSettingsState,
        now: LocalDayTime? = null,
        nowEpochMillis: Long = 0L,
    ): Pair<PersistedSettingsState, Boolean> {
        val shadow = state.settings.stagedShadow
        if (shadow == null) {
            val cleaned = if (state.stagedAtBootCount != null) state.copy(stagedAtBootCount = null) else state
            return cleaned to false
        }
        if (state.settings.hasActiveOrUnhandledAutoLockSettingsLock(now, nowEpochMillis)) {
            return state to false
        }
        val normalizedShadow = SettingsNormalizer.normalizeStagedSnapshot(
            snapshot = shadow,
            runtimeGeneralSource = state.settings.general,
        )
        return PersistedSettingsState(
            settings = applyLiveSnapshotToSettings(state.settings, normalizedShadow, now, nowEpochMillis),
            stagedAtBootCount = null,
        ) to true
    }

    fun setSettingsLocked(
        state: PersistedSettingsState,
        locked: Boolean,
        currentBootCount: Int? = null,
        now: LocalDayTime? = null,
        nowEpochMillis: Long = 0L,
    ): PersistedSettingsState {
        val updatedSettings = SettingsAutoLockSupport.applySetSettingsLocked(state.settings, locked)
        val nextState = if (updatedSettings == state.settings) state else state.copy(settings = updatedSettings)
        return if (!locked) {
            promoteIfBootCountAdvanced(nextState, currentBootCount, now, nowEpochMillis)
        } else {
            nextState
        }
    }

    fun updateDpcSuspendedPackages(state: PersistedSettingsState, packages: Set<String>): PersistedSettingsState {
        val normalized = SettingsNormalizer.normalizeDpcSuspendedPackages(packages)
        if (state.settings.dpcSuspendedPackages == normalized) return state
        return state.copy(settings = state.settings.copy(dpcSuspendedPackages = normalized))
    }

    fun updateDpcRestrictedPackages(state: PersistedSettingsState, packages: Set<String>): PersistedSettingsState {
        val normalized = SettingsNormalizer.normalizeDpcSuspendedPackages(packages)
        if (state.settings.dpcRestrictedPackages == normalized) return state
        return state.copy(settings = state.settings.copy(dpcRestrictedPackages = normalized))
    }

    /**
     * Atomically updates runtime-only [RatingPromptState], bypassing Settings Lock and
     * Reboot-to-Apply staging (never triggers a pending-reboot banner).
     */
    fun transformRatingPromptState(
        state: PersistedSettingsState,
        transform: (RatingPromptState) -> RatingPromptState,
    ): PersistedSettingsState {
        val current = state.settings.ratingPromptState
        val updated = transform(current)
        if (updated == current) return state
        return state.copy(settings = state.settings.copy(ratingPromptState = updated))
    }

    fun updateNfcLatches(
        state: PersistedSettingsState,
        latches: Map<String, NfcLatchState>,
        dailyUsage: Map<String, NfcDailyUsage>?,
        autoLockHandledCycles: Map<String, String>? = null,
        now: LocalDayTime? = null,
        nowEpochMillis: Long = 0L,
        currentBootCount: Int? = null,
    ): PersistedSettingsState {
        val rawNormalizedLatches = SettingsNormalizer.normalizeNfcLatches(latches)
        val normalizedLatches = if (rawNormalizedLatches.isEmpty() || state.settings.nfcLatches.isEmpty()) {
            rawNormalizedLatches
        } else {
            LinkedHashMap<String, NfcLatchState>(rawNormalizedLatches.size).apply {
                for ((triggerId, incoming) in rawNormalizedLatches) {
                    val stored = state.settings.nfcLatches[triggerId]
                    val merged = if (stored != null &&
                        stored.settingsLockCleared &&
                        !incoming.settingsLockCleared &&
                        incoming.autoLockCycleKey == stored.autoLockCycleKey &&
                        incoming.latchedAtEpochMillis <= stored.latchedAtEpochMillis
                    ) {
                        incoming.copy(settingsLockCleared = true)
                    } else {
                        incoming
                    }
                    put(triggerId, merged)
                }
            }
        }
        val normalizedUsage = if (dailyUsage != null) {
            SettingsNormalizer.normalizeNfcDailyUsage(dailyUsage)
        } else {
            state.settings.nfcDailyUsage
        }
        val normalizedCycles = if (autoLockHandledCycles != null) {
            mergeAutoLockHandledCyclesAtomically(
                currentSettings = state.settings,
                incomingCycles = SettingsNormalizer.normalizeNfcAutoLockHandledCycles(autoLockHandledCycles),
                mergedLatches = normalizedLatches,
                now = now,
                nowEpochMillis = nowEpochMillis,
            )
        } else {
            state.settings.nfcAutoLockHandledCycles
        }
        val nextState = if (state.settings.nfcLatches == normalizedLatches &&
            state.settings.nfcDailyUsage == normalizedUsage &&
            state.settings.nfcAutoLockHandledCycles == normalizedCycles
        ) {
            state
        } else {
            state.copy(
                settings = state.settings.copy(
                    nfcLatches = normalizedLatches,
                    nfcDailyUsage = normalizedUsage,
                    nfcAutoLockHandledCycles = normalizedCycles,
                ),
            )
        }
        return promoteIfBootCountAdvanced(nextState, currentBootCount, now, nowEpochMillis)
    }

    private fun mergeAutoLockHandledCyclesAtomically(
        currentSettings: DryToastSettings,
        incomingCycles: Map<String, String>,
        mergedLatches: Map<String, NfcLatchState>,
        now: LocalDayTime?,
        nowEpochMillis: Long,
    ): Map<String, String> {
        val activeAutoLockById = LinkedHashMap<String, com.garan.drytoast.core.model.NfcTrigger>()
        for (saved in currentSettings.savedTriggers) {
            val nfc = (saved.trigger as? ProfileTrigger.Nfc)?.nfc ?: continue
            if (nfc.mode == NfcTriggerMode.AUTO_LOCK) {
                activeAutoLockById[saved.id] = nfc
            }
        }
        currentSettings.stagedShadow?.savedTriggers?.forEach { saved ->
            val nfc = (saved.trigger as? ProfileTrigger.Nfc)?.nfc
            if (nfc != null && nfc.mode == NfcTriggerMode.AUTO_LOCK) {
                activeAutoLockById[saved.id] = nfc
            }
        }
        if (activeAutoLockById.isEmpty()) return emptyMap()

        val merged = LinkedHashMap<String, String>()
        for ((triggerId, incomingKey) in incomingCycles) {
            if (triggerId in activeAutoLockById) {
                merged[triggerId] = incomingKey
            }
        }
        if (currentSettings.nfcAutoLockHandledCycles.isEmpty()) return merged

        val prunedStored = if (now != null) {
            AutoLockCycleEvaluator.pruneFutureHandledCycles(currentSettings.nfcAutoLockHandledCycles, now)
        } else {
            currentSettings.nfcAutoLockHandledCycles
        }
        for ((triggerId, storedKey) in prunedStored) {
            val nfc = activeAutoLockById[triggerId] ?: continue
            val priorLatch = currentSettings.nfcLatches[triggerId]
            val priorLatchExpiredAtNow = nowEpochMillis <= 0L || priorLatch?.reconcileWith(nfc, nowEpochMillis) == null
            val wasTimeoutExpiringLatchedCycle = priorLatch != null &&
                priorLatchExpiredAtNow &&
                priorLatch.autoLockCycleKey == storedKey &&
                triggerId !in mergedLatches &&
                triggerId !in merged
            if (wasTimeoutExpiringLatchedCycle) continue

            val incomingKey = merged[triggerId]
            val expectedTimeSuffix = "T${nfc.autoLockTime.formatted()}"
            val storedMatchesCurrentSchedule = storedKey.endsWith(expectedTimeSuffix)
            val incomingMatchesCurrentSchedule = incomingKey?.endsWith(expectedTimeSuffix) == true
            val preferStored = when {
                incomingKey == null -> true
                storedMatchesCurrentSchedule && !incomingMatchesCurrentSchedule -> true
                !storedMatchesCurrentSchedule && incomingMatchesCurrentSchedule -> false
                else -> storedKey > incomingKey
            }
            if (preferStored) {
                merged[triggerId] = storedKey
            }
        }
        return merged
    }

    fun updateBreakGlassUntil(
        state: PersistedSettingsState,
        untilEpochMillis: Long?,
        currentBootCount: Int? = null,
        now: LocalDayTime? = null,
        nowEpochMillis: Long = 0L,
    ): PersistedSettingsState {
        val normalized = untilEpochMillis?.takeIf { it > 0L }
        val nextState = if (state.settings.breakGlassUntilEpochMillis == normalized) {
            state
        } else {
            state.copy(settings = state.settings.copy(breakGlassUntilEpochMillis = normalized))
        }
        return promoteIfBootCountAdvanced(nextState, currentBootCount, now, nowEpochMillis)
    }

    fun importConfiguration(
        state: PersistedSettingsState,
        currentBootCount: Int?,
        snapshot: StagedSettingsSnapshot,
        now: LocalDayTime? = null,
        nowEpochMillis: Long = 0L,
    ): Pair<PersistedSettingsState, Boolean> {
        if (state.settings.isEffectivelySettingsLocked(nowEpochMillis)) return state to false
        val promoted = promoteIfBootCountAdvanced(state, currentBootCount, now, nowEpochMillis)
        val afterConfig = mutatePromotedConfiguration(promoted, currentBootCount, now, nowEpochMillis) { current ->
            snapshot.copy(
                general = snapshot.general.withRuntimeFlagsFrom(current.general),
            )
        }
        val updatedSettings = afterConfig.settings.copy(
            general = afterConfig.settings.general.withAppearanceFrom(snapshot.general),
            stagedShadow = afterConfig.settings.stagedShadow?.let { shadow ->
                shadow.copy(general = shadow.general.withAppearanceFrom(snapshot.general))
            },
        )
        return afterConfig.copy(settings = updatedSettings) to true
    }

    private fun promoteIfBootCountAdvanced(
        state: PersistedSettingsState,
        currentBootCount: Int?,
        now: LocalDayTime? = null,
        nowEpochMillis: Long = 0L,
    ): PersistedSettingsState {
        val shadow = state.settings.stagedShadow ?: return state
        if (state.settings.hasActiveOrUnhandledAutoLockSettingsLock(now, nowEpochMillis)) return state
        val recordedBoot = state.stagedAtBootCount
        if (recordedBoot != null && currentBootCount != null && currentBootCount > recordedBoot) {
            val normalizedShadow = SettingsNormalizer.normalizeStagedSnapshot(
                snapshot = shadow,
                runtimeGeneralSource = state.settings.general,
            )
            return PersistedSettingsState(
                settings = applyLiveSnapshotToSettings(state.settings, normalizedShadow, now, nowEpochMillis),
                stagedAtBootCount = null,
            )
        }
        return state
    }

    private fun mutateConfiguration(
        state: PersistedSettingsState,
        currentBootCount: Int?,
        now: LocalDayTime? = null,
        nowEpochMillis: Long = 0L,
        transform: (StagedSettingsSnapshot) -> StagedSettingsSnapshot,
    ): PersistedSettingsState {
        if (state.settings.isEffectivelySettingsLocked(nowEpochMillis)) return state
        val promoted = promoteIfBootCountAdvanced(state, currentBootCount, now, nowEpochMillis)
        return mutatePromotedConfiguration(promoted, currentBootCount, now, nowEpochMillis, transform)
    }

    private fun mutatePromotedConfiguration(
        promotedState: PersistedSettingsState,
        currentBootCount: Int?,
        now: LocalDayTime? = null,
        nowEpochMillis: Long = 0L,
        transform: (StagedSettingsSnapshot) -> StagedSettingsSnapshot,
    ): PersistedSettingsState {
        val current = promotedState.settings
        if (!current.general.requireRebootForSettingsChange) {
            val updatedSnapshot = transform(current.toStagedSnapshot())
            return PersistedSettingsState(
                settings = applyLiveSnapshotToSettings(current, updatedSnapshot, now, nowEpochMillis),
                stagedAtBootCount = null,
            )
        }
        val previousEditable = current.editableSnapshot
        val updatedShadow = SettingsNormalizer.normalizeStagedSnapshot(
            snapshot = transform(previousEditable),
            runtimeGeneralSource = current.general,
        )
        return if (current.hasSameConfigurationAs(updatedShadow)) {
            val liveIds = current.savedTriggers.mapTo(HashSet()) { it.id }
            PersistedSettingsState(
                settings = current.copy(
                    stagedShadow = null,
                    nfcAutoLockHandledCycles = current.nfcAutoLockHandledCycles.filterKeys { it in liveIds },
                ),
                stagedAtBootCount = null,
            )
        } else {
            val nextBootCount = if (current.stagedShadow == null) {
                currentBootCount
            } else {
                promotedState.stagedAtBootCount ?: currentBootCount
            }
            val retainedCycles = SettingsAutoLockSupport.retainStagedAutoLockCycles(
                existingHandledCycles = current.nfcAutoLockHandledCycles,
                retainedTriggers = current.savedTriggers + updatedShadow.savedTriggers,
                now = now,
            )
            PersistedSettingsState(
                settings = current.copy(
                    stagedShadow = updatedShadow,
                    nfcAutoLockHandledCycles = retainedCycles,
                ),
                stagedAtBootCount = nextBootCount,
            )
        }
    }

    private fun applyLiveSnapshotToSettings(
        current: DryToastSettings,
        updated: StagedSettingsSnapshot,
        now: LocalDayTime? = null,
        nowEpochMillis: Long = 0L,
    ): DryToastSettings {
        val normalizedGeneral = SettingsNormalizer.normalizeGeneral(updated.general)
            .withRuntimeFlagsFrom(current.general)
        val (migratedTriggers, migratedProfiles) = SettingsNormalizer.migrateAndNormalizeTriggersAndProfiles(
            triggers = updated.savedTriggers,
            profiles = updated.customProfiles,
            reservedBreakGlassTagUid = normalizedGeneral.normalizedBreakGlassTagUid(),
            reservedBreakGlassBarcodeTag = normalizedGeneral.normalizedBreakGlassBarcodeTag(),
        )
        val (rawReconciledLatches, prunedUsage) = SettingsNormalizer.reconcileLatchesAndUsageForTriggers(
            nfcLatches = current.nfcLatches,
            nfcDailyUsage = current.nfcDailyUsage,
            savedTriggers = migratedTriggers,
        )
        val previousSnapshot = current.toStagedSnapshot()
        val nextSnapshot = StagedSettingsSnapshot(
            general = normalizedGeneral,
            baseProfile = SettingsNormalizer.normalizeBaseProfile(updated.baseProfile),
            customProfiles = migratedProfiles,
            savedTriggers = migratedTriggers,
            savedUrlLists = SettingsNormalizer.normalizeUrlLists(updated.savedUrlLists),
        )
        val reconciledLatches = SettingsAutoLockSupport.pruneSupersededAutoLockLatches(
            previousSnapshot = previousSnapshot,
            nextSnapshot = nextSnapshot,
            reconciledLatches = rawReconciledLatches,
        )
        val reconciledCycles = SettingsAutoLockSupport.reconcileEditedAutoLockCycles(
            previousSnapshot = previousSnapshot,
            nextSnapshot = nextSnapshot,
            existingHandledCycles = current.nfcAutoLockHandledCycles,
            currentLatches = reconciledLatches,
            retainedTriggers = migratedTriggers,
            now = now,
        )
        val nextGraceIds = SettingsAutoLockSupport.computeSettingsSessionGraceTriggerIds(
            isSessionGraceActive = current.isSettingsSessionGraceActive,
            isBreakGlassCurrentlyActive = nowEpochMillis > 0L && current.isBreakGlassActive(nowEpochMillis),
            existingGraceIds = current.settingsSessionGraceTriggerIds,
            previousSnapshot = previousSnapshot,
            nextSnapshot = nextSnapshot,
            currentLatches = reconciledLatches,
            retainedTriggers = migratedTriggers,
        )
        return current.copy(
            general = nextSnapshot.general,
            baseProfile = nextSnapshot.baseProfile,
            customProfiles = nextSnapshot.customProfiles,
            savedTriggers = nextSnapshot.savedTriggers,
            savedUrlLists = nextSnapshot.savedUrlLists,
            nfcLatches = reconciledLatches,
            nfcDailyUsage = prunedUsage,
            nfcAutoLockHandledCycles = reconciledCycles,
            settingsSessionGraceTriggerIds = nextGraceIds,
            stagedShadow = null,
        )
    }
}
