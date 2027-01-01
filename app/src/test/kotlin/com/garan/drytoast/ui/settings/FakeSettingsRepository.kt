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
import com.garan.drytoast.core.settings.SettingsStateReducer
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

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

    private val persistedState = MutableStateFlow(
        SettingsStateReducer.createInitialState(
            initialSettings = initialSettings,
            currentBootCount = bootCountProvider(),
        ),
    )

    override fun observeSettings(): Flow<DryToastSettings> = persistedState
        .map { state ->
            SettingsStateReducer.resolveForRead(
                state = state,
                currentBootCount = bootCountProvider(),
                now = clockSource.now(),
                nowEpochMillis = nowEpochMillisProvider(),
            )
        }
        .distinctUntilChanged()

    override suspend fun getSettings(): DryToastSettings = SettingsStateReducer.resolveForRead(
        state = persistedState.value,
        currentBootCount = bootCountProvider(),
        now = clockSource.now(),
        nowEpochMillis = nowEpochMillisProvider(),
    )

    override suspend fun updateGeneralSettings(general: GeneralSettings) {
        transformGeneralSettings { general }
    }

    override suspend fun transformGeneralSettings(transform: (GeneralSettings) -> GeneralSettings) {
        persistedState.update { state ->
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
        persistedState.update { state ->
            SettingsStateReducer.transformBaseProfile(state, bootCountProvider(), nowEpochMillisProvider(), transform)
        }
    }

    override suspend fun setHasSeenFirstRunHint(hasSeen: Boolean) {
        persistedState.update { state -> SettingsStateReducer.setHasSeenFirstRunHint(state, hasSeen) }
    }

    override suspend fun setHasCompletedOnboarding(completed: Boolean) {
        setHasCompletedOnboarding(completed = completed, completedAtEpochMillis = null)
    }

    override suspend fun setHasCompletedOnboarding(completed: Boolean, completedAtEpochMillis: Long?) {
        persistedState.update { state ->
            SettingsStateReducer.setHasCompletedOnboarding(
                state = state,
                completed = completed,
                completedAtEpochMillis = completedAtEpochMillis,
            )
        }
    }

    override suspend fun setHasDismissedHomeSetupPrompt(dismissed: Boolean) {
        persistedState.update { state -> SettingsStateReducer.setHasDismissedHomeSetupPrompt(state, dismissed) }
    }

    override suspend fun resetHomeSetupPromptWindow(nowEpochMillis: Long) {
        persistedState.update { state -> SettingsStateReducer.resetHomeSetupPromptWindow(state, nowEpochMillis) }
    }

    override suspend fun removeApps(keys: Set<ComponentKey>) {
        if (keys.isEmpty()) return
        persistedState.update { state ->
            SettingsStateReducer.removeApps(state, bootCountProvider(), keys, nowEpochMillisProvider())
        }
    }

    override suspend fun updateCustomProfiles(profiles: List<CustomProfile>) {
        persistedState.update { state ->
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
        persistedState.update { state ->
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
        persistedState.update { state ->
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
        persistedState.update { state ->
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
        persistedState.update { state ->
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
        persistedState.update { state ->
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
        persistedState.update { state ->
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
        persistedState.update { state ->
            SettingsStateReducer.saveUrlList(state, bootCountProvider(), list, nowEpochMillisProvider())
        }
    }

    override suspend fun deleteUrlList(urlListId: String) {
        persistedState.update { state ->
            SettingsStateReducer.deleteUrlList(state, bootCountProvider(), urlListId, nowEpochMillisProvider())
        }
    }

    override suspend fun discardPendingChanges() {
        persistedState.update { state ->
            SettingsStateReducer.discardPendingChanges(state, nowEpochMillisProvider())
        }
    }

    override suspend fun promotePendingSettingsOnBoot(): Boolean {
        var promoted = false
        persistedState.update { state ->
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
        persistedState.update { state ->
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
        persistedState.update { state -> SettingsStateReducer.updateDpcSuspendedPackages(state, packages) }
    }

    override suspend fun updateDpcRestrictedPackages(packages: Set<String>) {
        persistedState.update { state -> SettingsStateReducer.updateDpcRestrictedPackages(state, packages) }
    }

    override suspend fun transformRatingPromptState(transform: (RatingPromptState) -> RatingPromptState) {
        persistedState.update { state -> SettingsStateReducer.transformRatingPromptState(state, transform) }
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
        persistedState.update { state ->
            SettingsStateReducer.updateNfcLatches(
                state = state,
                latches = latches,
                dailyUsage = dailyUsage,
                autoLockHandledCycles = autoLockHandledCycles,
                now = clockSource.now(),
                nowEpochMillis = nowEpochMillisProvider(),
            )
        }
    }

    override suspend fun updateBreakGlassUntil(untilEpochMillis: Long?) {
        persistedState.update { state -> SettingsStateReducer.updateBreakGlassUntil(state, untilEpochMillis) }
    }

    override suspend fun importConfiguration(snapshot: StagedSettingsSnapshot): Boolean {
        var applied = false
        persistedState.update { state ->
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
