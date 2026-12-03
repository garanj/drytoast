package com.garan.drytoast.ui.settings

import com.garan.drytoast.core.model.BaseProfileSettings
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.CustomProfile
import com.garan.drytoast.core.model.DryToastSettings
import com.garan.drytoast.core.model.GeneralSettings
import com.garan.drytoast.core.model.GeoTrigger
import com.garan.drytoast.core.model.InstalledApp
import com.garan.drytoast.core.model.NfcDailyUsage
import com.garan.drytoast.core.model.NfcLatchState
import com.garan.drytoast.core.model.NfcTagEntry
import com.garan.drytoast.core.model.NfcTrigger
import com.garan.drytoast.core.model.ProfileDefaultRule
import com.garan.drytoast.core.model.ProfileTrigger
import com.garan.drytoast.core.model.SavedTrigger
import com.garan.drytoast.core.model.StagedSettingsSnapshot
import com.garan.drytoast.core.model.ThemeMode
import com.garan.drytoast.core.model.TriggerRule
import com.garan.drytoast.core.port.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

class FakeSettingsRepository(
    initialSettings: DryToastSettings = DryToastSettings(),
    private val bootCountProvider: () -> Int? = { null },
) : SettingsRepository {

    @Volatile
    private var stagedAtBootCount: Int? = if (initialSettings.stagedShadow != null) bootCountProvider() else null

    private val _settings = MutableStateFlow(normalizeLiveAndShadow(initialSettings))

    override fun observeSettings(): Flow<DryToastSettings> = _settings
        .map { raw -> resolveForRead(raw) }
        .distinctUntilChanged()

    override suspend fun getSettings(): DryToastSettings = resolveForRead(_settings.value)

    private fun resolveForRead(raw: DryToastSettings): DryToastSettings {
        val shadow = raw.stagedShadow ?: return raw
        val syncedShadow = shadow.copy(
            general = shadow.general.copy(
                hasSeenFirstRunHint = raw.general.hasSeenFirstRunHint,
                hasCompletedOnboarding = raw.general.hasCompletedOnboarding,
                themeMode = raw.general.themeMode,
            ),
        )
        val recordedBoot = stagedAtBootCount
        val currentBoot = bootCountProvider()
        if (recordedBoot != null && currentBoot != null && currentBoot > recordedBoot) {
            return raw.copy(
                general = syncedShadow.general,
                baseProfile = syncedShadow.baseProfile,
                customProfiles = syncedShadow.customProfiles,
                savedTriggers = syncedShadow.savedTriggers,
                stagedShadow = null,
            )
        }
        return if (raw.hasSameConfigurationAs(syncedShadow)) {
            raw.copy(stagedShadow = null)
        } else {
            raw.copy(stagedShadow = syncedShadow)
        }
    }

    private fun normalizeGeneral(general: GeneralSettings): GeneralSettings = general.copy(
        hardenedOwnerName = general.effectiveHardenedOwnerName(),
        hardenedLockScreenInfo = general.hardenedLockScreenInfo.trim(),
        breakGlassTagUid = general.normalizedBreakGlassTagUid(),
    )

    private fun normalizeBaseProfile(baseProfile: BaseProfileSettings): BaseProfileSettings = baseProfile.copy(
        quickActions = baseProfile.quickActions.mapNotNull { app ->
            if (app.label.isBlank() ||
                app.component.packageName.isBlank() ||
                app.component.activityName.isBlank()
            ) {
                return@mapNotNull null
            }
            val shortcutId = app.shortcutId?.trim()?.ifEmpty { null }
            val parentLabel = if (shortcutId != null) {
                app.parentAppLabel?.trim()?.ifEmpty { null } ?: return@mapNotNull null
            } else {
                null
            }
            InstalledApp(
                component = app.component,
                label = app.label,
                shortcutId = shortcutId,
                parentAppLabel = parentLabel,
            )
        },
    )

    private fun normalizeProfileTrigger(trigger: ProfileTrigger): ProfileTrigger = when (trigger) {
        is ProfileTrigger.Schedule -> trigger
        is ProfileTrigger.Geo -> ProfileTrigger.Geo(
            GeoTrigger(
                latitude = trigger.geo.latitude.coerceIn(-90.0, 90.0),
                longitude = trigger.geo.longitude.coerceIn(-180.0, 180.0),
                radiusMeters = trigger.geo.radiusMeters.coerceAtLeast(1),
                mode = trigger.geo.mode,
            ),
        )
        is ProfileTrigger.Nfc -> {
            val normalizedTags = trigger.nfc.tags.mapNotNull { tag ->
                val normalized = NfcTagEntry.normalizeUid(tag.uid)
                if (normalized.isNotBlank()) NfcTagEntry(uid = normalized, label = tag.label) else null
            }
            ProfileTrigger.Nfc(
                NfcTrigger(
                    tags = normalizedTags,
                    mode = trigger.nfc.mode,
                    durationMinutes = trigger.nfc.durationMinutes.coerceIn(
                        NfcTrigger.MIN_DURATION_MINUTES,
                        NfcTrigger.MAX_DURATION_MINUTES,
                    ),
                    maxDailyUses = trigger.nfc.maxDailyUses
                        ?.takeIf { it >= NfcTrigger.MIN_DAILY_USES }
                        ?.coerceIn(NfcTrigger.MIN_DAILY_USES, NfcTrigger.MAX_DAILY_USES),
                ),
            )
        }
    }

    private fun normalizeTriggersOnly(triggers: List<SavedTrigger>): List<SavedTrigger> = triggers.mapNotNull { saved ->
        val id = saved.id.trim()
        val name = saved.name.trim()
        if (id.isEmpty() || name.isEmpty()) {
            null
        } else {
            SavedTrigger(
                id = id,
                name = name,
                trigger = normalizeProfileTrigger(saved.trigger),
            )
        }
    }

    private fun normalizeProfilesOnly(profiles: List<CustomProfile>): List<CustomProfile> =
        profiles.mapNotNull { profile ->
            val id = profile.id.trim()
            val name = profile.name.trim()
            if (id.isEmpty() || name.isEmpty()) {
                null
            } else {
                val cleanedRules = profile.activationRules.mapNotNull { rule ->
                    val ids = rule.triggerIds.filter { it.isNotBlank() }
                    if (ids.isNotEmpty()) TriggerRule(ids) else null
                }
                profile.copy(
                    id = id,
                    name = name,
                    activationRules = cleanedRules,
                    trigger = profile.trigger?.let(::normalizeProfileTrigger),
                )
            }
        }.sortedBy { it.priority }

    private fun migrateAndNormalizeTriggersAndProfiles(
        triggers: List<SavedTrigger>,
        profiles: List<CustomProfile>,
    ): Pair<List<SavedTrigger>, List<CustomProfile>> {
        val triggersList = normalizeTriggersOnly(triggers).toMutableList()
        val existingTriggerIds = triggersList.map { it.id }.toMutableSet()
        val sortedProfiles = normalizeProfilesOnly(profiles)
        val migratedProfiles = sortedProfiles.map { profile ->
            val inlineTrigger = profile.trigger
            if (profile.activationRules.isEmpty() && inlineTrigger != null) {
                val migratedTriggerId = "trigger-${profile.id}"
                if (existingTriggerIds.add(migratedTriggerId)) {
                    triggersList.add(
                        SavedTrigger(
                            id = migratedTriggerId,
                            name = profile.name,
                            trigger = inlineTrigger,
                        ),
                    )
                }
                profile.copy(
                    activationRules = listOf(TriggerRule(listOf(migratedTriggerId))),
                )
            } else {
                profile
            }
        }
        return triggersList to migratedProfiles
    }

    private fun normalizeShadowSnapshot(
        snapshot: StagedSettingsSnapshot,
        liveHint: Boolean,
        liveOnboarding: Boolean,
        liveThemeMode: ThemeMode = ThemeMode.DARK,
    ): StagedSettingsSnapshot = StagedSettingsSnapshot(
        general = normalizeGeneral(snapshot.general).copy(
            hasSeenFirstRunHint = liveHint,
            hasCompletedOnboarding = liveOnboarding,
            themeMode = liveThemeMode,
        ),
        baseProfile = normalizeBaseProfile(snapshot.baseProfile),
        customProfiles = normalizeProfilesOnly(snapshot.customProfiles),
        savedTriggers = normalizeTriggersOnly(snapshot.savedTriggers),
    )

    private fun normalizeLatches(latches: Map<String, NfcLatchState>): Map<String, NfcLatchState> {
        if (latches.isEmpty()) return emptyMap()
        val map = LinkedHashMap<String, NfcLatchState>()
        for (latch in latches.values) {
            if (latch.triggerId.isBlank()) continue
            val normalizedUid = latch.latchedByTagUid
                ?.let(NfcTagEntry::normalizeUid)
                ?.ifBlank { null }
            map[latch.triggerId] = latch.copy(latchedByTagUid = normalizedUid)
        }
        return map
    }

    private fun normalizeDailyUsage(dailyUsage: Map<String, NfcDailyUsage>): Map<String, NfcDailyUsage> {
        if (dailyUsage.isEmpty()) return emptyMap()
        val map = LinkedHashMap<String, NfcDailyUsage>()
        for ((triggerId, usage) in dailyUsage) {
            if (triggerId.isNotBlank() && usage.localDate.isNotBlank() && usage.tapCount > 0) {
                map[triggerId] = usage
            }
        }
        return map
    }

    private fun normalizeLiveAndShadow(raw: DryToastSettings): DryToastSettings {
        val normalizedGen = normalizeGeneral(raw.general)
        val (migratedTriggers, migratedProfiles) = migrateAndNormalizeTriggersAndProfiles(
            triggers = raw.savedTriggers,
            profiles = raw.customProfiles,
        )
        val normalizedShadow = raw.stagedShadow?.let { shadow ->
            normalizeShadowSnapshot(
                snapshot = shadow,
                liveHint = normalizedGen.hasSeenFirstRunHint,
                liveOnboarding = normalizedGen.hasCompletedOnboarding,
                liveThemeMode = normalizedGen.themeMode,
            )
        }
        val base = raw.copy(
            general = normalizedGen,
            baseProfile = normalizeBaseProfile(raw.baseProfile),
            customProfiles = migratedProfiles,
            savedTriggers = migratedTriggers,
            nfcLatches = normalizeLatches(raw.nfcLatches),
            nfcDailyUsage = normalizeDailyUsage(raw.nfcDailyUsage),
            dpcSuspendedPackages = raw.dpcSuspendedPackages.filter { it.isNotBlank() }.toSet(),
            breakGlassUntilEpochMillis = raw.breakGlassUntilEpochMillis?.takeIf { it > 0L },
            stagedShadow = null,
        )
        return if (normalizedShadow != null && !base.hasSameConfigurationAs(normalizedShadow)) {
            base.copy(stagedShadow = normalizedShadow)
        } else {
            base
        }
    }

    private fun applyLiveSnapshot(current: DryToastSettings, updated: StagedSettingsSnapshot): DryToastSettings {
        val (migratedTriggers, migratedProfiles) = migrateAndNormalizeTriggersAndProfiles(
            triggers = updated.savedTriggers,
            profiles = updated.customProfiles,
        )
        val updatedTriggersById = migratedTriggers.associateBy { it.id }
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
        stagedAtBootCount = null
        return current.copy(
            general = normalizeGeneral(updated.general).copy(
                hasSeenFirstRunHint = current.general.hasSeenFirstRunHint,
                hasCompletedOnboarding = current.general.hasCompletedOnboarding,
                themeMode = current.general.themeMode,
            ),
            baseProfile = normalizeBaseProfile(updated.baseProfile),
            customProfiles = migratedProfiles,
            savedTriggers = migratedTriggers,
            nfcLatches = reconciledLatches,
            nfcDailyUsage = prunedUsage,
            stagedShadow = null,
        )
    }

    private fun promoteIfBootCountAdvanced(current: DryToastSettings): DryToastSettings {
        val shadow = current.stagedShadow ?: return current
        val recordedBoot = stagedAtBootCount
        val currentBoot = bootCountProvider()
        return if (recordedBoot != null && currentBoot != null && currentBoot > recordedBoot) {
            applyLiveSnapshot(current, shadow)
        } else {
            current
        }
    }

    private fun mutateConfigurationInPlace(
        rawCurrent: DryToastSettings,
        transform: (StagedSettingsSnapshot) -> StagedSettingsSnapshot,
    ): DryToastSettings {
        if (rawCurrent.isSettingsLocked) return rawCurrent
        val current = promoteIfBootCountAdvanced(rawCurrent)
        return if (!current.general.requireRebootForSettingsChange) {
            val updated = transform(current.toStagedSnapshot())
            applyLiveSnapshot(current, updated)
        } else {
            val updatedShadow = normalizeShadowSnapshot(
                snapshot = transform(current.editableSnapshot),
                liveHint = current.general.hasSeenFirstRunHint,
                liveOnboarding = current.general.hasCompletedOnboarding,
                liveThemeMode = current.general.themeMode,
            )
            if (current.hasSameConfigurationAs(updatedShadow)) {
                stagedAtBootCount = null
                current.copy(stagedShadow = null)
            } else {
                if (current.stagedShadow == null) {
                    stagedAtBootCount = bootCountProvider()
                }
                current.copy(stagedShadow = updatedShadow)
            }
        }
    }

    private fun mutateConfiguration(transform: (StagedSettingsSnapshot) -> StagedSettingsSnapshot) {
        _settings.update { rawCurrent ->
            mutateConfigurationInPlace(rawCurrent, transform)
        }
    }

    override suspend fun updateGeneralSettings(general: GeneralSettings) {
        transformGeneralSettings { general }
    }

    override suspend fun transformGeneralSettings(transform: (GeneralSettings) -> GeneralSettings) {
        _settings.update { rawCurrent ->
            if (rawCurrent.isSettingsLocked) return@update rawCurrent
            var nextHint = rawCurrent.general.hasSeenFirstRunHint
            var nextOnboarding = rawCurrent.general.hasCompletedOnboarding
            var nextThemeMode = rawCurrent.general.themeMode
            val afterConfig = mutateConfigurationInPlace(rawCurrent) { snapshot ->
                val updated = transform(snapshot.general)
                nextHint = updated.hasSeenFirstRunHint
                nextOnboarding = updated.hasCompletedOnboarding
                nextThemeMode = updated.themeMode
                snapshot.copy(
                    general = updated.copy(
                        hasSeenFirstRunHint = snapshot.general.hasSeenFirstRunHint,
                        hasCompletedOnboarding = snapshot.general.hasCompletedOnboarding,
                        themeMode = snapshot.general.themeMode,
                    ),
                )
            }
            val updatedLiveGen = afterConfig.general.copy(
                hasSeenFirstRunHint = nextHint,
                hasCompletedOnboarding = nextOnboarding,
                themeMode = nextThemeMode,
            )
            val updatedShadow = afterConfig.stagedShadow?.let { shadow ->
                shadow.copy(
                    general = shadow.general.copy(
                        hasSeenFirstRunHint = nextHint,
                        hasCompletedOnboarding = nextOnboarding,
                        themeMode = nextThemeMode,
                    ),
                )
            }
            afterConfig.copy(
                general = updatedLiveGen,
                stagedShadow = updatedShadow,
            )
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
        _settings.update { current ->
            if (current.general.hasSeenFirstRunHint == hasSeen) {
                current
            } else {
                current.copy(general = current.general.copy(hasSeenFirstRunHint = hasSeen))
            }
        }
    }

    override suspend fun setHasCompletedOnboarding(completed: Boolean) {
        _settings.update { current ->
            if (current.general.hasCompletedOnboarding == completed) {
                current
            } else {
                current.copy(general = current.general.copy(hasCompletedOnboarding = completed))
            }
        }
    }

    override suspend fun removeApps(keys: Set<ComponentKey>) {
        if (keys.isEmpty()) return
        _settings.update { rawCurrent ->
            if (rawCurrent.isSettingsLocked) return@update rawCurrent
            val current = resolveForRead(rawCurrent)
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
                    stagedAtBootCount = null
                    prunedLive.copy(stagedShadow = null)
                } else {
                    prunedLive.copy(stagedShadow = prunedShadow)
                }
            }
        }
    }

    override suspend fun updateCustomProfiles(profiles: List<CustomProfile>) {
        mutateConfiguration { snapshot ->
            snapshot.copy(customProfiles = profiles)
        }
    }

    override suspend fun saveCustomProfile(profile: CustomProfile) {
        mutateConfiguration { current ->
            val trimmedId = profile.id.trim()
            val existingIndex = current.customProfiles.indexOfFirst { it.id == trimmedId }
            val updated = if (existingIndex >= 0) {
                current.customProfiles.toMutableList().apply { set(existingIndex, profile) }
            } else {
                current.customProfiles + profile
            }
            current.copy(customProfiles = updated)
        }
    }

    override suspend fun transformCustomProfile(profileId: String, transform: (CustomProfile) -> CustomProfile) {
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
            val trimmedId = trigger.id.trim()
            val existingIndex = current.savedTriggers.indexOfFirst { it.id == trimmedId }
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
            if (current.isSettingsLocked) {
                current
            } else {
                stagedAtBootCount = null
                current.copy(stagedShadow = null)
            }
        }
    }

    override suspend fun setSettingsLocked(locked: Boolean) {
        _settings.update { it.copy(isSettingsLocked = locked) }
    }

    override suspend fun updateDpcSuspendedPackages(packages: Set<String>) {
        _settings.update {
            it.copy(dpcSuspendedPackages = packages.filter { pkg -> pkg.isNotBlank() }.toSet())
        }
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
        _settings.update { current ->
            current.copy(
                nfcLatches = normalizeLatches(latches),
                nfcDailyUsage = if (dailyUsage != null) normalizeDailyUsage(dailyUsage) else current.nfcDailyUsage,
            )
        }
    }

    override suspend fun updateBreakGlassUntil(untilEpochMillis: Long?) {
        _settings.update {
            it.copy(breakGlassUntilEpochMillis = untilEpochMillis?.takeIf { ts -> ts > 0L })
        }
    }

    override suspend fun importConfiguration(snapshot: StagedSettingsSnapshot): Boolean {
        var applied = false
        _settings.update { rawCurrent ->
            if (rawCurrent.isSettingsLocked) return@update rawCurrent
            applied = true
            val afterConfig = mutateConfigurationInPlace(rawCurrent) { current ->
                snapshot.copy(
                    general = snapshot.general.copy(
                        hasSeenFirstRunHint = current.general.hasSeenFirstRunHint,
                        hasCompletedOnboarding = current.general.hasCompletedOnboarding,
                        themeMode = current.general.themeMode,
                    ),
                )
            }
            val nextThemeMode = snapshot.general.themeMode
            afterConfig.copy(
                general = afterConfig.general.copy(themeMode = nextThemeMode),
                stagedShadow = afterConfig.stagedShadow?.let { shadow ->
                    shadow.copy(general = shadow.general.copy(themeMode = nextThemeMode))
                },
            )
        }
        return applied
    }
}
