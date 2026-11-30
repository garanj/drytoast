package com.garan.drytoast.ui.settings

import com.garan.drytoast.core.model.BaseProfileSettings
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.DryToastSettings
import com.garan.drytoast.core.model.GeneralSettings
import com.garan.drytoast.core.model.NfcDailyUsage
import com.garan.drytoast.core.model.NfcLatchState
import com.garan.drytoast.core.model.ProfileDefaultRule
import com.garan.drytoast.core.model.ProfileTrigger
import com.garan.drytoast.core.model.SavedTrigger
import com.garan.drytoast.core.model.StagedSettingsSnapshot
import com.garan.drytoast.core.port.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

class FakeSettingsRepository(initialSettings: DryToastSettings = DryToastSettings()) : SettingsRepository {

    private val _settings = MutableStateFlow(initialSettings)

    override fun observeSettings(): Flow<DryToastSettings> = _settings.asStateFlow()

    override suspend fun getSettings(): DryToastSettings = _settings.value

    private fun applyLiveSnapshot(current: DryToastSettings, updated: StagedSettingsSnapshot): DryToastSettings {
        val updatedTriggersById = updated.savedTriggers.associateBy { it.id }
        val reconciledLatches = if (current.nfcLatches.isNotEmpty()) {
            val map = LinkedHashMap<String, NfcLatchState>()
            for ((triggerId, existingLatch) in current.nfcLatches) {
                val nfcSpec = (updatedTriggersById[triggerId]?.trigger as? ProfileTrigger.Nfc)?.nfc ?: continue
                val reconciled = existingLatch.reconcileWith(nfcSpec, nowEpochMillis = 0L) ?: continue
                map[triggerId] = reconciled
            }
            map
        } else {
            current.nfcLatches
        }
        val prunedUsage = if (current.nfcDailyUsage.isNotEmpty()) {
            current.nfcDailyUsage.filterKeys { it in updatedTriggersById }
        } else {
            current.nfcDailyUsage
        }
        return current.copy(
            general = updated.general.copy(
                hasSeenFirstRunHint = current.general.hasSeenFirstRunHint,
                hasCompletedOnboarding = current.general.hasCompletedOnboarding,
            ),
            baseProfile = updated.baseProfile,
            customProfiles = updated.customProfiles,
            savedTriggers = updated.savedTriggers,
            nfcLatches = reconciledLatches,
            nfcDailyUsage = prunedUsage,
            stagedShadow = null,
        )
    }

    private fun mutateConfiguration(transform: (StagedSettingsSnapshot) -> StagedSettingsSnapshot) {
        _settings.update { current ->
            if (current.isSettingsLocked) {
                current
            } else if (!current.general.requireRebootForSettingsChange) {
                val updated = transform(current.toStagedSnapshot())
                applyLiveSnapshot(current, updated)
            } else {
                val updatedShadow = transform(current.editableSnapshot)
                if (current.hasSameConfigurationAs(updatedShadow)) {
                    current.copy(stagedShadow = null)
                } else {
                    current.copy(stagedShadow = updatedShadow)
                }
            }
        }
    }

    override suspend fun updateGeneralSettings(general: GeneralSettings) {
        transformGeneralSettings { general }
    }

    override suspend fun transformGeneralSettings(transform: (GeneralSettings) -> GeneralSettings) {
        var nextHint: Boolean? = null
        var nextOnboarding: Boolean? = null
        mutateConfiguration { snapshot ->
            val updated = transform(snapshot.general)
            nextHint = updated.hasSeenFirstRunHint
            nextOnboarding = updated.hasCompletedOnboarding
            snapshot.copy(general = updated)
        }
        _settings.update { current ->
            if (current.isSettingsLocked) {
                current
            } else {
                current.copy(
                    general = current.general.copy(
                        hasSeenFirstRunHint = nextHint ?: current.general.hasSeenFirstRunHint,
                        hasCompletedOnboarding = nextOnboarding ?: current.general.hasCompletedOnboarding,
                    ),
                )
            }
        }
    }

    override suspend fun updateBaseProfile(baseProfile: BaseProfileSettings) {
        transformBaseProfile { baseProfile }
    }

    override suspend fun transformBaseProfile(transform: (BaseProfileSettings) -> BaseProfileSettings) {
        mutateConfiguration { snapshot ->
            snapshot.copy(baseProfile = transform(snapshot.baseProfile))
        }
    }

    override suspend fun setHasSeenFirstRunHint(hasSeen: Boolean) {
        _settings.update { it.copy(general = it.general.copy(hasSeenFirstRunHint = hasSeen)) }
    }

    override suspend fun setHasCompletedOnboarding(completed: Boolean) {
        _settings.update { it.copy(general = it.general.copy(hasCompletedOnboarding = completed)) }
    }

    override suspend fun removeApps(keys: Set<ComponentKey>) {
        if (keys.isEmpty()) return
        _settings.update { current ->
            if (current.isSettingsLocked) return@update current
            val removedPackageUsers = keys.mapTo(hashSetOf()) { it.packageName to it.userSerial }
            fun isRemoved(comp: ComponentKey): Boolean =
                comp in keys || (comp.packageName to comp.userSerial) in removedPackageUsers

            val newQuick = current.baseProfile.quickActions.filterNot { isRemoved(it.component) }
            val newAssignments = current.baseProfile.appAssignments.filterKeys { !isRemoved(it) }
            val newProfiles = current.customProfiles.map { profile ->
                val pruned = profile.appAssignments.filterKeys { !isRemoved(it) }
                val shouldDisable = profile.defaultRule == ProfileDefaultRule.FALLTHROUGH &&
                    pruned.isEmpty() &&
                    profile.appAssignments.isNotEmpty()
                profile.copy(
                    appAssignments = pruned,
                    enabled = if (shouldDisable) false else profile.enabled,
                )
            }
            val prunedLive = current.copy(
                baseProfile = current.baseProfile.copy(
                    quickActions = newQuick,
                    appAssignments = newAssignments,
                ),
                customProfiles = newProfiles,
            )
            val existingShadow = current.stagedShadow
            if (existingShadow == null) {
                prunedLive
            } else {
                val prunedShadow = existingShadow.copy(
                    baseProfile = existingShadow.baseProfile.copy(
                        quickActions = existingShadow.baseProfile.quickActions.filterNot {
                            isRemoved(it.component)
                        },
                        appAssignments = existingShadow.baseProfile.appAssignments.filterKeys {
                            !isRemoved(it)
                        },
                    ),
                    customProfiles = existingShadow.customProfiles.map { profile ->
                        val pruned = profile.appAssignments.filterKeys { !isRemoved(it) }
                        val shouldDisable = profile.defaultRule == ProfileDefaultRule.FALLTHROUGH &&
                            pruned.isEmpty() &&
                            profile.appAssignments.isNotEmpty()
                        profile.copy(
                            appAssignments = pruned,
                            enabled = if (shouldDisable) false else profile.enabled,
                        )
                    },
                )
                if (prunedLive.hasSameConfigurationAs(prunedShadow)) {
                    prunedLive.copy(stagedShadow = null)
                } else {
                    prunedLive.copy(stagedShadow = prunedShadow)
                }
            }
        }
    }

    override suspend fun updateCustomProfiles(profiles: List<com.garan.drytoast.core.model.CustomProfile>) {
        mutateConfiguration { snapshot ->
            snapshot.copy(customProfiles = profiles)
        }
    }

    override suspend fun saveCustomProfile(profile: com.garan.drytoast.core.model.CustomProfile) {
        mutateConfiguration { current ->
            val existingIndex = current.customProfiles.indexOfFirst { it.id == profile.id }
            val updated = if (existingIndex >= 0) {
                current.customProfiles.toMutableList().apply { set(existingIndex, profile) }
            } else {
                current.customProfiles + profile
            }
            current.copy(customProfiles = updated)
        }
    }

    override suspend fun transformCustomProfile(
        profileId: String,
        transform: (com.garan.drytoast.core.model.CustomProfile) -> com.garan.drytoast.core.model.CustomProfile,
    ) {
        mutateConfiguration { current ->
            val existingIndex = current.customProfiles.indexOfFirst { it.id == profileId }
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
    }

    override suspend fun deleteCustomProfile(profileId: String) {
        mutateConfiguration { current ->
            current.copy(customProfiles = current.customProfiles.filter { it.id != profileId })
        }
    }

    override suspend fun saveTrigger(trigger: SavedTrigger) {
        mutateConfiguration { current ->
            val existingIndex = current.savedTriggers.indexOfFirst { it.id == trigger.id }
            val updated = if (existingIndex >= 0) {
                current.savedTriggers.toMutableList().apply { set(existingIndex, trigger) }
            } else {
                current.savedTriggers + trigger
            }
            current.copy(savedTriggers = updated)
        }
    }

    override suspend fun deleteTrigger(triggerId: String) {
        mutateConfiguration { current ->
            val updatedTriggers = current.savedTriggers.filter { it.id != triggerId }
            val updatedProfiles = current.customProfiles.map { profile ->
                if (triggerId in profile.referencedTriggerIds) {
                    profile.withoutTrigger(triggerId)
                } else {
                    profile
                }
            }
            current.copy(
                savedTriggers = updatedTriggers,
                customProfiles = updatedProfiles,
            )
        }
    }

    override suspend fun discardPendingChanges() {
        _settings.update { current ->
            if (current.isSettingsLocked) current else current.copy(stagedShadow = null)
        }
    }

    override suspend fun setSettingsLocked(locked: Boolean) {
        _settings.update { it.copy(isSettingsLocked = locked) }
    }

    override suspend fun updateDpcSuspendedPackages(packages: Set<String>) {
        _settings.update { it.copy(dpcSuspendedPackages = packages) }
    }

    override suspend fun promotePendingSettingsOnBoot(): Boolean {
        var promoted = false
        _settings.update { current ->
            val shadow = current.stagedShadow
            if (shadow != null) {
                promoted = true
                applyLiveSnapshot(current, shadow)
            } else {
                current
            }
        }
        return promoted
    }

    override suspend fun updateNfcLatches(
        latches: Map<String, NfcLatchState>,
        dailyUsage: Map<String, NfcDailyUsage>?,
    ) {
        _settings.update {
            it.copy(
                nfcLatches = latches,
                nfcDailyUsage = dailyUsage ?: it.nfcDailyUsage,
            )
        }
    }

    override suspend fun updateBreakGlassUntil(untilEpochMillis: Long?) {
        _settings.update {
            it.copy(breakGlassUntilEpochMillis = untilEpochMillis?.takeIf { ts -> ts > 0L })
        }
    }

    override suspend fun importConfiguration(snapshot: StagedSettingsSnapshot): Boolean {
        if (_settings.value.isSettingsLocked) return false
        mutateConfiguration { current ->
            snapshot.copy(
                general = snapshot.general.copy(
                    hasSeenFirstRunHint = current.general.hasSeenFirstRunHint,
                    hasCompletedOnboarding = current.general.hasCompletedOnboarding,
                ),
            )
        }
        return true
    }
}
