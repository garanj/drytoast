package com.garan.drytoast.ui.settings

import com.garan.drytoast.core.model.BaseProfileSettings
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.CustomProfile
import com.garan.drytoast.core.model.DryToastSettings
import com.garan.drytoast.core.model.GeneralSettings
import com.garan.drytoast.core.model.NfcDailyUsage
import com.garan.drytoast.core.model.NfcLatchState
import com.garan.drytoast.core.model.RatingPromptState
import com.garan.drytoast.core.model.SavedTrigger
import com.garan.drytoast.core.model.SavedUrlList
import com.garan.drytoast.core.model.StagedSettingsSnapshot
import com.garan.drytoast.core.onboarding.StarterProfileLabels
import com.garan.drytoast.core.port.ClockSource
import com.garan.drytoast.core.port.SettingsRepository
import com.garan.drytoast.core.port.SystemClockSource
import com.garan.drytoast.core.settings.PersistedSettingsState
import com.garan.drytoast.core.settings.SettingsStateReducer
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * In-memory [SettingsRepository] test fake delegating all normalization, migration, and
 * reboot-staging transitions directly to [SettingsStateReducer] so fake behavior never drifts
 * from [com.garan.drytoast.data.settings.AndroidSettingsRepository].
 */
class FakeSettingsRepository(
    initialSettings: DryToastSettings = DryToastSettings(),
    private val bootCountProvider: () -> Int? = { null },
    private val clockSource: ClockSource = SystemClockSource,
    private val nowEpochMillisProvider: () -> Long = System::currentTimeMillis,
) : SettingsRepository {

    private data class SessionGraceState(val active: Boolean = false, val triggerIds: Set<String> = emptySet())

    private val persistedState = MutableStateFlow(
        SettingsStateReducer.createInitialState(
            initialSettings = initialSettings,
            currentBootCount = bootCountProvider(),
        ),
    )
    private val settingsSessionGraceFlow = MutableStateFlow(
        SessionGraceState(
            active = initialSettings.isSettingsSessionGraceActive && !initialSettings.isSettingsLocked,
            triggerIds = if (initialSettings.isSettingsSessionGraceActive && !initialSettings.isSettingsLocked) {
                initialSettings.settingsSessionGraceTriggerIds
            } else {
                emptySet()
            },
        ),
    )

    override val isSettingsSessionGraceActive: Boolean
        get() = settingsSessionGraceFlow.value.active

    override fun setSettingsSessionGraceActive(active: Boolean) {
        if (!active) {
            settingsSessionGraceFlow.value = SessionGraceState()
        } else if (!settingsSessionGraceFlow.value.active) {
            settingsSessionGraceFlow.value = SessionGraceState(active = true)
        }
    }

    private inline fun editState(crossinline reduce: (PersistedSettingsState) -> PersistedSettingsState) {
        synchronized(this) {
            val rawPrevious = persistedState.value
            val graceSnapshot = settingsSessionGraceFlow.value
            val previous = if (graceSnapshot.active && !rawPrevious.settings.isSettingsLocked) {
                rawPrevious.copy(
                    settings = rawPrevious.settings.copy(
                        isSettingsSessionGraceActive = true,
                        settingsSessionGraceTriggerIds = graceSnapshot.triggerIds,
                    ),
                )
            } else {
                rawPrevious.copy(
                    settings = rawPrevious.settings.copy(
                        isSettingsSessionGraceActive = false,
                        settingsSessionGraceTriggerIds = emptySet(),
                    ),
                )
            }
            val next = reduce(previous)
            if (next.settings.isSettingsLocked) {
                settingsSessionGraceFlow.value = SessionGraceState()
            } else if (settingsSessionGraceFlow.value.active &&
                next.settings.settingsSessionGraceTriggerIds != graceSnapshot.triggerIds
            ) {
                settingsSessionGraceFlow.value = SessionGraceState(
                    active = true,
                    triggerIds = next.settings.settingsSessionGraceTriggerIds,
                )
            }
            persistedState.value = next.copy(
                settings = next.settings.copy(
                    isSettingsSessionGraceActive = false,
                    settingsSessionGraceTriggerIds = emptySet(),
                ),
            )
        }
    }

    override fun observeSettings(): Flow<DryToastSettings> = combine(
        persistedState,
        settingsSessionGraceFlow,
    ) { state, graceState ->
        val resolved = SettingsStateReducer.resolveForRead(
            state = state,
            currentBootCount = bootCountProvider(),
            now = clockSource.now(),
            nowEpochMillis = nowEpochMillisProvider(),
        )
        if (graceState.active && !resolved.isSettingsLocked) {
            resolved.copy(
                isSettingsSessionGraceActive = true,
                settingsSessionGraceTriggerIds = graceState.triggerIds,
            )
        } else {
            resolved
        }
    }
        .distinctUntilChanged()

    override suspend fun getSettings(): DryToastSettings {
        val resolved = SettingsStateReducer.resolveForRead(
            state = persistedState.value,
            currentBootCount = bootCountProvider(),
            now = clockSource.now(),
            nowEpochMillis = nowEpochMillisProvider(),
        )
        val graceState = settingsSessionGraceFlow.value
        return if (graceState.active && !resolved.isSettingsLocked) {
            resolved.copy(
                isSettingsSessionGraceActive = true,
                settingsSessionGraceTriggerIds = graceState.triggerIds,
            )
        } else {
            resolved
        }
    }

    override suspend fun updateGeneralSettings(general: GeneralSettings) {
        transformGeneralSettings { general }
    }

    override suspend fun transformGeneralSettings(transform: (GeneralSettings) -> GeneralSettings) {
        editState { state ->
            SettingsStateReducer.transformGeneralSettings(
                state,
                bootCountProvider(),
                nowEpochMillisProvider(),
                transform,
            )
        }
    }

    override suspend fun updateBaseProfile(baseProfile: BaseProfileSettings) {
        transformBaseProfile { baseProfile }
    }

    override suspend fun transformBaseProfile(transform: (BaseProfileSettings) -> BaseProfileSettings) {
        editState { state ->
            SettingsStateReducer.transformBaseProfile(state, bootCountProvider(), nowEpochMillisProvider(), transform)
        }
    }

    override suspend fun setHasSeenFirstRunHint(hasSeen: Boolean) {
        editState { state -> SettingsStateReducer.setHasSeenFirstRunHint(state, hasSeen) }
    }

    override suspend fun setHasCompletedOnboarding(completed: Boolean) {
        setHasCompletedOnboarding(completed = completed, completedAtEpochMillis = null)
    }

    override suspend fun setHasCompletedOnboarding(completed: Boolean, completedAtEpochMillis: Long?) {
        editState { state ->
            SettingsStateReducer.setHasCompletedOnboarding(
                state = state,
                completed = completed,
                completedAtEpochMillis = completedAtEpochMillis,
            )
        }
    }

    override suspend fun setHasDismissedHomeSetupPrompt(dismissed: Boolean) {
        editState { state -> SettingsStateReducer.setHasDismissedHomeSetupPrompt(state, dismissed) }
    }

    override suspend fun resetHomeSetupPromptWindow(nowEpochMillis: Long) {
        editState { state -> SettingsStateReducer.resetHomeSetupPromptWindow(state, nowEpochMillis) }
    }

    override suspend fun removeApps(keys: Set<ComponentKey>) {
        if (keys.isEmpty()) return
        editState { state ->
            SettingsStateReducer.removeApps(state, bootCountProvider(), keys, nowEpochMillisProvider())
        }
    }

    override suspend fun updateCustomProfiles(profiles: List<CustomProfile>) {
        editState { state ->
            SettingsStateReducer.updateCustomProfiles(
                state,
                bootCountProvider(),
                profiles,
                clockSource.now(),
                nowEpochMillisProvider(),
            )
        }
    }

    override suspend fun seedStarterProfilesIfEmpty(labels: StarterProfileLabels) {
        editState { state ->
            SettingsStateReducer.seedStarterProfilesIfEmpty(
                state,
                bootCountProvider(),
                labels,
                clockSource.now(),
                nowEpochMillisProvider(),
            )
        }
    }

    override suspend fun saveCustomProfile(profile: CustomProfile) {
        editState { state ->
            SettingsStateReducer.saveCustomProfile(
                state,
                bootCountProvider(),
                profile,
                clockSource.now(),
                nowEpochMillisProvider(),
            )
        }
    }

    override suspend fun transformCustomProfile(profileId: String, transform: (CustomProfile) -> CustomProfile) {
        editState { state ->
            SettingsStateReducer.transformCustomProfile(
                state,
                bootCountProvider(),
                profileId,
                clockSource.now(),
                nowEpochMillisProvider(),
                transform,
            )
        }
    }

    override suspend fun deleteCustomProfile(profileId: String) {
        editState { state ->
            SettingsStateReducer.deleteCustomProfile(
                state,
                bootCountProvider(),
                profileId,
                clockSource.now(),
                nowEpochMillisProvider(),
            )
        }
    }

    override suspend fun saveTrigger(trigger: SavedTrigger) {
        editState { state ->
            SettingsStateReducer.saveTrigger(
                state,
                bootCountProvider(),
                trigger,
                clockSource.now(),
                nowEpochMillisProvider(),
            )
        }
    }

    override suspend fun deleteTrigger(triggerId: String) {
        editState { state ->
            SettingsStateReducer.deleteTrigger(
                state,
                bootCountProvider(),
                triggerId,
                clockSource.now(),
                nowEpochMillisProvider(),
            )
        }
    }

    override suspend fun saveUrlList(list: SavedUrlList) {
        editState { state ->
            SettingsStateReducer.saveUrlList(state, bootCountProvider(), list, nowEpochMillisProvider())
        }
    }

    override suspend fun deleteUrlList(urlListId: String) {
        editState { state ->
            SettingsStateReducer.deleteUrlList(state, bootCountProvider(), urlListId, nowEpochMillisProvider())
        }
    }

    override suspend fun discardPendingChanges() {
        editState { state ->
            SettingsStateReducer.discardPendingChanges(state, nowEpochMillisProvider())
        }
    }

    override suspend fun promotePendingSettingsOnBoot(): Boolean {
        var promoted = false
        editState { state ->
            val (next, didPromote) = SettingsStateReducer.promotePendingSettingsOnBoot(
                state,
                clockSource.now(),
                nowEpochMillisProvider(),
            )
            promoted = didPromote
            next
        }
        return promoted
    }

    override suspend fun setSettingsLocked(locked: Boolean) {
        if (locked) {
            settingsSessionGraceFlow.value = SessionGraceState()
        }
        editState { state ->
            SettingsStateReducer.setSettingsLocked(
                state = state,
                locked = locked,
                currentBootCount = bootCountProvider(),
                now = clockSource.now(),
                nowEpochMillis = nowEpochMillisProvider(),
            )
        }
    }

    override suspend fun updateDpcSuspendedPackages(packages: Set<String>) {
        editState { state -> SettingsStateReducer.updateDpcSuspendedPackages(state, packages) }
    }

    override suspend fun updateDpcRestrictedPackages(packages: Set<String>) {
        editState { state -> SettingsStateReducer.updateDpcRestrictedPackages(state, packages) }
    }

    override suspend fun transformRatingPromptState(transform: (RatingPromptState) -> RatingPromptState) {
        editState { state -> SettingsStateReducer.transformRatingPromptState(state, transform) }
    }

    override suspend fun updateNfcLatches(
        latches: Map<String, NfcLatchState>,
        dailyUsage: Map<String, NfcDailyUsage>?,
    ) {
        updateNfcLatches(latches = latches, dailyUsage = dailyUsage, autoLockHandledCycles = null)
    }

    override suspend fun updateNfcLatches(
        latches: Map<String, NfcLatchState>,
        dailyUsage: Map<String, NfcDailyUsage>?,
        autoLockHandledCycles: Map<String, String>?,
    ) {
        editState { state ->
            SettingsStateReducer.updateNfcLatches(
                state = state,
                latches = latches,
                dailyUsage = dailyUsage,
                autoLockHandledCycles = autoLockHandledCycles,
                now = clockSource.now(),
                nowEpochMillis = nowEpochMillisProvider(),
                currentBootCount = bootCountProvider(),
            )
        }
    }

    override suspend fun updateBreakGlassUntil(untilEpochMillis: Long?) {
        editState { state ->
            SettingsStateReducer.updateBreakGlassUntil(
                state = state,
                untilEpochMillis = untilEpochMillis,
                currentBootCount = bootCountProvider(),
                now = clockSource.now(),
                nowEpochMillis = nowEpochMillisProvider(),
            )
        }
    }

    override suspend fun importConfiguration(snapshot: StagedSettingsSnapshot): Boolean {
        var applied = false
        editState { state ->
            val (next, didApply) = SettingsStateReducer.importConfiguration(
                state,
                bootCountProvider(),
                snapshot,
                clockSource.now(),
                nowEpochMillisProvider(),
            )
            applied = didApply
            next
        }
        return applied
    }
}
