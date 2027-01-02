package com.garan.drytoast.core.runtime

import com.garan.drytoast.core.cascading.AutoLockCycleEvaluator
import com.garan.drytoast.core.cascading.CascadingResolutionEngine
import com.garan.drytoast.core.cascading.NfcTapOutcome
import com.garan.drytoast.core.cascading.ResolvedWorkingSet
import com.garan.drytoast.core.model.AppAccessState
import com.garan.drytoast.core.model.BarcodeTagHasher
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.DryToastSettings
import com.garan.drytoast.core.model.LocationFix
import com.garan.drytoast.core.model.NfcDailyUsage
import com.garan.drytoast.core.model.NfcLatchState
import com.garan.drytoast.core.model.NfcTagEntry
import com.garan.drytoast.core.model.ProfileTrigger
import com.garan.drytoast.core.model.ScannedTag
import com.garan.drytoast.core.port.AppAccessController
import com.garan.drytoast.core.port.ClockSource
import com.garan.drytoast.core.port.HapticEngine
import com.garan.drytoast.core.port.LocationSource
import com.garan.drytoast.core.port.NoOpAppAccessController
import com.garan.drytoast.core.port.NoOpHapticEngine
import com.garan.drytoast.core.port.NoOpScheduleAlarmScheduler
import com.garan.drytoast.core.port.PackageIndexSource
import com.garan.drytoast.core.port.ScheduleAlarmScheduler
import com.garan.drytoast.core.port.SettingsRepository
import com.garan.drytoast.core.port.SystemClockSource
import com.garan.drytoast.core.restrictions.ActiveProfileRestrictions
import com.garan.drytoast.core.restrictions.AppRestrictionResolver
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.security.MessageDigest
import java.time.ZoneId
import kotlin.math.abs
import kotlin.random.Random

/**
 * Immutable snapshot produced by [ProfileRuntimeCoordinator] after evaluating active profiles,
 * hysteresis state, NFC latches, Break-Glass expiry, and DPC package suspension.
 */
data class ProfileRuntimeSnapshot(
    val settings: DryToastSettings,
    val workingSet: ResolvedWorkingSet,
    val defaultDialerPackage: String,
    val currentLocation: LocationFix?,
    val previouslyActiveProfileIds: Set<String>,
    val previouslyActiveTriggerIds: Set<String>,
    val activeNfcLatches: Map<String, NfcLatchState>,
    val breakGlassActive: Boolean,
    val breakGlassRemainingMinutes: Int,
    val generation: Long = 0L,
)

data class TagScanRuntimeResult(
    val snapshot: ProfileRuntimeSnapshot,
    val outcome: NfcTapOutcome,
    val wasBreakGlass: Boolean = false,
    val breakGlassActivated: Boolean = false,
)

/**
 * Single mutex-guarded runtime coordinator owning active profile/trigger hysteresis state
 * (`previouslyActiveProfileIds` and `previouslyActiveTriggerIds`), NFC tap latching, Break-Glass
 * expiry pruning, schedule alarm syncing, and DPC package suspension reconciliation.
 *
 * Shared across foreground UI (`SearchViewModel`) and background entry points (`ACTION_SCREEN_OFF`,
 * `ScheduleAlarmReceiver`, `DryToastDeviceAdminReceiver`, `SettingsLockReceiver`, and
 * `NfcTagDispatchActivity`) so background reconciliations never race with UI state or drop
 * 25m Geo exit hysteresis / active companion Geo+NFC latches.
 */
class ProfileRuntimeCoordinator(
    private val settingsRepository: SettingsRepository?,
    private val packageIndexSourceProvider: () -> PackageIndexSource,
    private val dialerPackageResolver: () -> String,
    private val locationSource: LocationSource? = null,
    private val hapticEngine: HapticEngine = NoOpHapticEngine,
    private val scheduleAlarmScheduler: ScheduleAlarmScheduler = NoOpScheduleAlarmScheduler,
    private val appAccessController: AppAccessController = NoOpAppAccessController,
    private val clockSource: ClockSource = SystemClockSource,
    private val nowEpochMillisProvider: () -> Long = { System.currentTimeMillis() },
    private val cascadingEngine: CascadingResolutionEngine = CascadingResolutionEngine(),
    private val random: Random = Random.Default,
    private val isScreenInteractiveProvider: () -> Boolean = { true },
    private val hasNfcHardwareProvider: () -> Boolean = { true },
    private val hasCameraHardwareProvider: () -> Boolean = { true },
    private val zoneIdProvider: () -> ZoneId = ZoneId::systemDefault,
    private val sameTagCooldownMillis: Long = 0L,
    private val sameBarcodeCooldownMillis: Long = 0L,
    private val monotonicMillisProvider: () -> Long = nowEpochMillisProvider,
) {
    private val mutex = Mutex()
    private var hadScheduledScreenOffGuardedLeaseAlarm: Boolean = false
    private var nextSnapshotGeneration: Long = 1L

    @Volatile
    private var lastAcceptedScanDigest: String? = null

    @Volatile
    private var lastAcceptedScanMonoMillis: Long = 0L

    @Volatile
    private var lockEpoch: Long = 0L

    @Volatile
    private var lastSettings: DryToastSettings? = null

    @Volatile
    private var previouslyActiveProfileIds: Set<String> = emptySet()

    @Volatile
    private var previouslyActiveTriggerIds: Set<String> = emptySet()

    @Volatile
    private var currentNfcLatches: Map<String, NfcLatchState> = emptyMap()

    @Volatile
    private var currentNfcDailyUsage: Map<String, NfcDailyUsage> = emptyMap()

    @Volatile
    private var currentAutoLockHandledCycles: Map<String, String> = emptyMap()

    private val _latestSnapshot = MutableStateFlow<ProfileRuntimeSnapshot?>(null)
    val latestSnapshot: StateFlow<ProfileRuntimeSnapshot?> = _latestSnapshot.asStateFlow()

    val currentSettings: DryToastSettings?
        get() = lastSettings

    suspend fun onSettingsObserved(
        settings: DryToastSettings,
        loadedCandidateComponents: Collection<ComponentKey> = emptyList(),
    ): ProfileRuntimeSnapshot {
        val preEpoch = lockEpoch
        if (hasEnabledGeoProfiles(settings) && locationSource?.currentLocation?.value == null) {
            locationSource?.refreshLocation()
        }
        return mutex.withLock {
            try {
                val effective = if (lockEpoch != preEpoch && settingsRepository != null) {
                    settingsRepository.getSettings()
                } else {
                    settings
                }
                currentNfcLatches = effective.nfcLatches
                currentNfcDailyUsage = effective.nfcDailyUsage
                currentAutoLockHandledCycles = effective.nfcAutoLockHandledCycles
                lastSettings = effective
                val snapshot = reconcileLocked(
                    settings = effective,
                    loadedCandidateComponents = loadedCandidateComponents,
                    fromRepositorySnapshot = settingsRepository != null,
                )
                val extraExpiryMillis = resolveExtraAlarmExpiryMillis(
                    settings = snapshot.settings,
                    breakGlassActive = snapshot.breakGlassActive,
                )
                hadScheduledScreenOffGuardedLeaseAlarm = hasActiveScreenOffGuardedLease()
                scheduleAlarmScheduler.syncNextScheduleAlarm(
                    profiles = snapshot.settings.customProfiles,
                    savedTriggers = snapshot.settings.savedTriggers,
                    nfcLatches = snapshot.activeNfcLatches,
                    extraExpiryEpochMillis = extraExpiryMillis,
                )
                snapshot
            } finally {
                lockEpoch++
            }
        }
    }

    suspend fun reconcile(
        settingsOverride: DryToastSettings? = null,
        loadedCandidateComponents: Collection<ComponentKey> = emptyList(),
        refreshLocationOnGeo: Boolean = false,
        syncAlarms: Boolean = false,
        preserveInMemoryLatchesWhenOverrideEmpty: Boolean = false,
    ): ProfileRuntimeSnapshot? {
        val preEpoch = lockEpoch
        val shouldCheckGeoRefresh =
            locationSource != null && (refreshLocationOnGeo || locationSource.currentLocation.value == null)
        var preReadSettings: DryToastSettings? = null
        var didRefreshLocation = false
        if (shouldCheckGeoRefresh) {
            val preSettings = settingsOverride ?: settingsRepository?.getSettings() ?: lastSettings ?: return null
            preReadSettings = preSettings
            if (hasEnabledGeoProfiles(preSettings)) {
                locationSource.refreshLocation()
                didRefreshLocation = true
            }
        }
        return mutex.withLock {
            try {
                val reusablePreSettings = if (!didRefreshLocation && lockEpoch == preEpoch) {
                    preReadSettings
                } else {
                    null
                }
                val effectiveInput = settingsOverride
                    ?: reusablePreSettings
                    ?: settingsRepository?.getSettings()
                    ?: lastSettings
                    ?: return@withLock null
                if (settingsOverride == null) {
                    currentNfcLatches = effectiveInput.nfcLatches
                    currentNfcDailyUsage = effectiveInput.nfcDailyUsage
                    currentAutoLockHandledCycles = effectiveInput.nfcAutoLockHandledCycles
                } else if (!preserveInMemoryLatchesWhenOverrideEmpty || settingsOverride.nfcLatches.isNotEmpty()) {
                    currentNfcLatches = settingsOverride.nfcLatches
                    currentNfcDailyUsage = settingsOverride.nfcDailyUsage
                    currentAutoLockHandledCycles = settingsOverride.nfcAutoLockHandledCycles
                }
                lastSettings = effectiveInput
                val hadBreakGlassTimestamp = effectiveInput.breakGlassUntilEpochMillis != null
                val snapshot = reconcileLocked(
                    settings = effectiveInput,
                    loadedCandidateComponents = loadedCandidateComponents,
                    fromRepositorySnapshot = settingsOverride == null && settingsRepository != null,
                )
                val hasScreenOffLeaseAlarm = hasActiveScreenOffGuardedLease()
                if (syncAlarms ||
                    snapshot.breakGlassActive ||
                    hadBreakGlassTimestamp ||
                    hasScreenOffLeaseAlarm ||
                    hadScheduledScreenOffGuardedLeaseAlarm
                ) {
                    hadScheduledScreenOffGuardedLeaseAlarm = hasScreenOffLeaseAlarm
                    scheduleAlarmScheduler.syncNextScheduleAlarm(
                        profiles = snapshot.settings.customProfiles,
                        savedTriggers = snapshot.settings.savedTriggers,
                        nfcLatches = snapshot.activeNfcLatches,
                        extraExpiryEpochMillis = resolveExtraAlarmExpiryMillis(
                            settings = snapshot.settings,
                            breakGlassActive = snapshot.breakGlassActive,
                        ),
                    )
                }
                snapshot
            } finally {
                lockEpoch++
            }
        }
    }

    suspend fun processNfcTagScan(
        rawUid: String,
        loadedCandidateComponents: Collection<ComponentKey> = emptyList(),
    ): ProfileRuntimeSnapshot? = processTagScan(
        scannedTag = ScannedTag.Nfc(rawUid),
        loadedCandidateComponents = loadedCandidateComponents,
    )?.snapshot

    suspend fun processTagScan(
        scannedTag: ScannedTag,
        loadedCandidateComponents: Collection<ComponentKey> = emptyList(),
    ): TagScanRuntimeResult? {
        val cooldownMillis = effectiveCooldownMillis(scannedTag)
        val scanDigest = computeScanCooldownDigest(scannedTag)
        if (isWithinAcceptedCooldown(scanDigest, cooldownMillis)) {
            return null
        }
        val preEpoch = lockEpoch
        val preSettings = settingsRepository?.getSettings() ?: lastSettings ?: return null
        var didRefreshLocation = false
        if (hasEnabledGeoProfiles(preSettings) && locationSource != null) {
            locationSource.refreshLocation()
            didRefreshLocation = true
        }
        return mutex.withLock {
            try {
                if (isWithinAcceptedCooldown(scanDigest, cooldownMillis)) {
                    return@withLock null
                }
                val reusablePreSettings = if (!didRefreshLocation && lockEpoch == preEpoch) {
                    preSettings
                } else {
                    null
                }
                val effective = reusablePreSettings ?: settingsRepository?.getSettings() ?: lastSettings
                    ?: return@withLock null
                if (settingsRepository != null) {
                    currentNfcLatches = effective.nfcLatches
                    currentNfcDailyUsage = effective.nfcDailyUsage
                    currentAutoLockHandledCycles = effective.nfcAutoLockHandledCycles
                }
                lastSettings = effective
                val nowMillis = nowEpochMillisProvider()

                if (cascadingEngine.matchesBreakGlassTag(
                        scannedTag = scannedTag,
                        registeredBreakGlassUid = effective.general.breakGlassTagUid,
                        registeredBreakGlassBarcode = effective.general.breakGlassBarcodeTag,
                    )
                ) {
                    recordAcceptedScanCooldown(scanDigest, cooldownMillis)
                    val activating = !effective.isBreakGlassActive(nowMillis)
                    val nextUntil = if (!activating) {
                        null
                    } else {
                        nowMillis + effective.general.breakGlassDurationMinutes.coerceAtLeast(1) * 60_000L
                    }
                    val updatedSettings = effective.copy(breakGlassUntilEpochMillis = nextUntil)
                    lastSettings = updatedSettings
                    settingsRepository?.updateBreakGlassUntil(nextUntil)
                    hapticEngine.relaySnap()
                    val snapshot = reconcileLocked(
                        settings = updatedSettings,
                        loadedCandidateComponents = loadedCandidateComponents,
                        fromRepositorySnapshot = settingsRepository != null,
                    )
                    hadScheduledScreenOffGuardedLeaseAlarm = hasActiveScreenOffGuardedLease()
                    scheduleAlarmScheduler.syncNextScheduleAlarm(
                        profiles = snapshot.settings.customProfiles,
                        savedTriggers = snapshot.settings.savedTriggers,
                        nfcLatches = snapshot.activeNfcLatches,
                        extraExpiryEpochMillis = resolveExtraAlarmExpiryMillis(
                            settings = snapshot.settings,
                            breakGlassActive = snapshot.breakGlassActive,
                        ),
                    )
                    return@withLock TagScanRuntimeResult(
                        snapshot = snapshot,
                        outcome = if (activating) NfcTapOutcome.LATCHED_ON else NfcTapOutcome.UNLATCHED_OFF,
                        wasBreakGlass = true,
                        breakGlassActivated = activating,
                    )
                }

                val now = clockSource.now()
                val currentLocation = locationSource?.currentLocation?.value
                val tapResult = cascadingEngine.processTagScan(
                    scannedTag = scannedTag,
                    customProfiles = effective.customProfiles,
                    savedTriggers = effective.savedTriggers,
                    currentDay = now.dayOfWeek,
                    currentTime = now.timeOfDay,
                    currentLocation = currentLocation,
                    previouslyActiveTriggerIds = previouslyActiveTriggerIds,
                    previouslyActiveProfileIds = previouslyActiveProfileIds,
                    currentNfcLatches = currentNfcLatches,
                    nowEpochMillis = nowMillis,
                    currentDailyUsage = currentNfcDailyUsage,
                    currentLocalDate = now.localDate,
                    zoneId = zoneIdProvider(),
                )
                val latchesChanged = tapResult.updatedLatches != currentNfcLatches
                val usageChanged = tapResult.updatedDailyUsage != currentNfcDailyUsage
                currentNfcLatches = tapResult.updatedLatches
                currentNfcDailyUsage = tapResult.updatedDailyUsage
                var updatedSettings = effective.copy(
                    nfcLatches = currentNfcLatches,
                    nfcDailyUsage = currentNfcDailyUsage,
                    nfcAutoLockHandledCycles = currentAutoLockHandledCycles,
                )
                if (latchesChanged || usageChanged) {
                    settingsRepository?.updateNfcLatches(
                        latches = currentNfcLatches,
                        dailyUsage = currentNfcDailyUsage,
                        autoLockHandledCycles = currentAutoLockHandledCycles,
                    )
                    val mergedRepoSettings = settingsRepository?.getSettings()
                    if (mergedRepoSettings != null) {
                        currentNfcLatches = mergedRepoSettings.nfcLatches
                        currentNfcDailyUsage = mergedRepoSettings.nfcDailyUsage
                        currentAutoLockHandledCycles = mergedRepoSettings.nfcAutoLockHandledCycles
                        updatedSettings = mergedRepoSettings
                    }
                }
                lastSettings = updatedSettings
                when (tapResult.outcome) {
                    NfcTapOutcome.LATCHED_ON,
                    NfcTapOutcome.UNLATCHED_OFF,
                    -> {
                        recordAcceptedScanCooldown(scanDigest, cooldownMillis)
                        hapticEngine.relaySnap()
                    }
                    NfcTapOutcome.COMPANION_CONDITIONS_NOT_MET,
                    NfcTapOutcome.DAILY_LIMIT_REACHED,
                    -> hapticEngine.resistanceDetent()
                    NfcTapOutcome.UNRECOGNIZED_TAG -> Unit
                }
                val snapshot = reconcileLocked(
                    settings = updatedSettings,
                    loadedCandidateComponents = loadedCandidateComponents,
                    fromRepositorySnapshot = settingsRepository != null,
                )
                hadScheduledScreenOffGuardedLeaseAlarm = hasActiveScreenOffGuardedLease()
                scheduleAlarmScheduler.syncNextScheduleAlarm(
                    profiles = snapshot.settings.customProfiles,
                    savedTriggers = snapshot.settings.savedTriggers,
                    nfcLatches = snapshot.activeNfcLatches,
                    extraExpiryEpochMillis = resolveExtraAlarmExpiryMillis(
                        settings = snapshot.settings,
                        breakGlassActive = snapshot.breakGlassActive,
                    ),
                )
                TagScanRuntimeResult(
                    snapshot = snapshot,
                    outcome = tapResult.outcome,
                )
            } finally {
                lockEpoch++
            }
        }
    }

    fun resolveAppAccess(component: ComponentKey, isDefaultDialer: Boolean): AppAccessState? {
        if (isDefaultDialer) return AppAccessState.Direct
        val settings = lastSettings ?: return null
        val now = clockSource.now()
        val nowMillis = nowEpochMillisProvider()
        return cascadingEngine.resolveAppAccess(
            component = component,
            baseProfile = settings.baseProfile,
            customProfiles = settings.customProfiles,
            currentDay = now.dayOfWeek,
            currentTime = now.timeOfDay,
            isDefaultDialer = false,
            currentLocation = locationSource?.currentLocation?.value,
            previouslyActiveProfileIds = previouslyActiveProfileIds,
            savedTriggers = settings.savedTriggers,
            previouslyActiveTriggerIds = previouslyActiveTriggerIds,
            nfcLatchStates = currentNfcLatches,
            nowEpochMillis = nowMillis,
            random = random,
            isBreakGlassActive = settings.isBreakGlassActive(nowMillis),
        )
    }

    private suspend fun reconcileLocked(
        settings: DryToastSettings,
        loadedCandidateComponents: Collection<ComponentKey>,
        fromRepositorySnapshot: Boolean = false,
    ): ProfileRuntimeSnapshot {
        val now = clockSource.now()
        val nowMillis = nowEpochMillisProvider()
        val breakGlassActive = settings.isBreakGlassActive(nowMillis)
        val breakGlassRemainingMinutes = settings.breakGlassRemainingMinutes(nowMillis)
        val effectiveSettings = if (!breakGlassActive && settings.breakGlassUntilEpochMillis != null) {
            settingsRepository?.updateBreakGlassUntil(null)
            settings.copy(breakGlassUntilEpochMillis = null).also { lastSettings = it }
        } else {
            settings
        }

        val currentLocation = locationSource?.currentLocation?.value
        val previousLatches = currentNfcLatches
        val previousHandledCycles = currentAutoLockHandledCycles
        val autoLockResult = AutoLockCycleEvaluator.reconcileAutoLockLatches(
            savedTriggers = effectiveSettings.savedTriggers,
            customProfiles = effectiveSettings.customProfiles,
            currentLatches = previousLatches,
            handledCycles = previousHandledCycles,
            now = now,
            nowEpochMillis = nowMillis,
            currentLocation = currentLocation,
            previouslyActiveTriggerIds = previouslyActiveTriggerIds,
            hasTagHardware = hasNfcHardwareProvider(),
            hasCameraHardware = hasCameraHardwareProvider(),
            zoneId = zoneIdProvider(),
        )
        val preWorkingLatches = autoLockResult.updatedLatches
        val quickActionComponents = effectiveSettings.baseProfile.quickActions.map { it.component }
        val isDeviceOwner = appAccessController.isDeviceOwner()
        val initialAdditionalComponents = if (isDeviceOwner && loadedCandidateComponents.isNotEmpty()) {
            buildSet {
                addAll(quickActionComponents)
                addAll(loadedCandidateComponents)
            }
        } else {
            quickActionComponents
        }
        val dialerPkg = dialerPackageResolver()

        var workingSet = cascadingEngine.resolveWorkingSet(
            baseProfile = effectiveSettings.baseProfile,
            customProfiles = effectiveSettings.customProfiles,
            currentDay = now.dayOfWeek,
            currentTime = now.timeOfDay,
            defaultDialerPackage = dialerPkg,
            additionalComponents = initialAdditionalComponents,
            currentLocation = currentLocation,
            previouslyActiveProfileIds = previouslyActiveProfileIds,
            savedTriggers = effectiveSettings.savedTriggers,
            previouslyActiveTriggerIds = previouslyActiveTriggerIds,
            nfcLatchStates = preWorkingLatches,
            nowEpochMillis = nowMillis,
            random = random,
            isBreakGlassActive = breakGlassActive,
        )
        if (isDeviceOwner &&
            loadedCandidateComponents.isEmpty() &&
            workingSet.effectiveProfile.defaultAccess !is AppAccessState.Direct
        ) {
            val installedComponents = packageIndexSourceProvider().getInstalledComponents()
            workingSet = cascadingEngine.resolveWorkingSet(
                baseProfile = effectiveSettings.baseProfile,
                customProfiles = effectiveSettings.customProfiles,
                currentDay = now.dayOfWeek,
                currentTime = now.timeOfDay,
                defaultDialerPackage = dialerPkg,
                additionalComponents = buildSet {
                    addAll(quickActionComponents)
                    addAll(installedComponents)
                },
                currentLocation = currentLocation,
                previouslyActiveProfileIds = previouslyActiveProfileIds,
                savedTriggers = effectiveSettings.savedTriggers,
                previouslyActiveTriggerIds = previouslyActiveTriggerIds,
                nfcLatchStates = preWorkingLatches,
                nowEpochMillis = nowMillis,
                random = random,
                isBreakGlassActive = breakGlassActive,
            )
        }

        previouslyActiveProfileIds = workingSet.activeProfiles.map { it.id }.toSet()
        previouslyActiveTriggerIds = workingSet.activeTriggerIds
        currentNfcLatches = workingSet.activeNfcLatches
        currentAutoLockHandledCycles = autoLockResult.updatedHandledCycles
        val resolvedSettings = if (currentNfcLatches != previousLatches ||
            currentAutoLockHandledCycles != previousHandledCycles
        ) {
            settingsRepository?.updateNfcLatches(
                latches = currentNfcLatches,
                dailyUsage = null,
                autoLockHandledCycles = currentAutoLockHandledCycles,
            )
            val mergedRepoSettings = settingsRepository?.getSettings()
            if (mergedRepoSettings != null) {
                currentNfcLatches = mergedRepoSettings.nfcLatches
                currentAutoLockHandledCycles = mergedRepoSettings.nfcAutoLockHandledCycles
            }
            hadScheduledScreenOffGuardedLeaseAlarm = hasActiveScreenOffGuardedLease()
            scheduleAlarmScheduler.syncNextScheduleAlarm(
                profiles = effectiveSettings.customProfiles,
                savedTriggers = effectiveSettings.savedTriggers,
                nfcLatches = currentNfcLatches,
                extraExpiryEpochMillis = resolveExtraAlarmExpiryMillis(
                    settings = effectiveSettings,
                    breakGlassActive = breakGlassActive,
                ),
            )
            (
                mergedRepoSettings ?: effectiveSettings.copy(
                    nfcLatches = currentNfcLatches,
                    nfcAutoLockHandledCycles = currentAutoLockHandledCycles,
                )
                ).also { lastSettings = it }
        } else {
            effectiveSettings
        }

        appAccessController.reconcileBlockedPackages(
            blockedComponents = workingSet.blockedComponents,
            defaultDialerPackage = dialerPkg,
            guardedComponents = workingSet.guardedComponents,
            settingsSnapshot = if (fromRepositorySnapshot) resolvedSettings else null,
        )

        if (isDeviceOwner) {
            val resolvedRestrictions = AppRestrictionResolver.resolve(
                baseRestrictions = resolvedSettings.baseProfile.appRestrictions,
                activeProfiles = workingSet.activeProfiles.map { profile ->
                    ActiveProfileRestrictions(
                        profileId = profile.id,
                        defaultRule = profile.defaultRule,
                        appRestrictions = profile.appRestrictions,
                    )
                },
                savedUrlLists = resolvedSettings.savedUrlLists,
                breakGlassActive = breakGlassActive,
                dialerPackageName = dialerPkg,
            )
            appAccessController.reconcileAppRestrictions(
                effectiveRestrictions = resolvedRestrictions.byPackage,
                defaultDialerPackage = dialerPkg,
                settingsSnapshot = if (fromRepositorySnapshot) resolvedSettings else null,
            )
        }

        return ProfileRuntimeSnapshot(
            settings = resolvedSettings,
            workingSet = workingSet,
            defaultDialerPackage = dialerPkg,
            currentLocation = currentLocation,
            previouslyActiveProfileIds = previouslyActiveProfileIds,
            previouslyActiveTriggerIds = previouslyActiveTriggerIds,
            activeNfcLatches = currentNfcLatches,
            breakGlassActive = breakGlassActive,
            breakGlassRemainingMinutes = breakGlassRemainingMinutes,
            generation = nextSnapshotGeneration++,
        ).also { _latestSnapshot.value = it }
    }

    private fun hasActiveScreenOffGuardedLease(): Boolean =
        !isScreenInteractiveProvider() && appAccessController.earliestActiveGuardedLeaseExpiryMillis() != null

    private fun resolveExtraAlarmExpiryMillis(settings: DryToastSettings, breakGlassActive: Boolean): Long? {
        val breakGlassExpiry = if (breakGlassActive) settings.breakGlassUntilEpochMillis else null
        val guardedLeaseExpiry = if (!isScreenInteractiveProvider()) {
            appAccessController.earliestActiveGuardedLeaseExpiryMillis()
        } else {
            null
        }
        return listOfNotNull(breakGlassExpiry, guardedLeaseExpiry).minOrNull()
    }

    private fun hasEnabledGeoProfiles(settings: DryToastSettings): Boolean {
        val triggersById = settings.savedTriggersById
        return settings.customProfiles.any { profile ->
            profile.enabled && profile.resolvedTriggers(triggersById).any { it is ProfileTrigger.Geo }
        }
    }

    private fun effectiveCooldownMillis(scannedTag: ScannedTag): Long = when (scannedTag) {
        is ScannedTag.Barcode -> maxOf(sameTagCooldownMillis, sameBarcodeCooldownMillis)
        is ScannedTag.Nfc -> sameTagCooldownMillis
    }

    private fun isWithinAcceptedCooldown(scanDigest: String, cooldownMillis: Long): Boolean {
        if (cooldownMillis <= 0L) return false
        val previousDigest = lastAcceptedScanDigest ?: return false
        if (previousDigest != scanDigest) return false
        val elapsed = abs(monotonicMillisProvider() - lastAcceptedScanMonoMillis)
        return elapsed < cooldownMillis
    }

    private fun recordAcceptedScanCooldown(scanDigest: String, cooldownMillis: Long) {
        if (cooldownMillis <= 0L) return
        lastAcceptedScanDigest = scanDigest
        lastAcceptedScanMonoMillis = monotonicMillisProvider()
    }

    private fun computeScanCooldownDigest(scannedTag: ScannedTag): String {
        val rawKey = when (scannedTag) {
            is ScannedTag.Nfc -> "nfc:${NfcTagEntry.normalizeUid(scannedTag.rawUid)}"
            is ScannedTag.Barcode ->
                "bc:${BarcodeTagHasher.canonicalize(scannedTag.rawPayload, scannedTag.symbology).toHashInput()}"
        }
        val digestBytes = MessageDigest.getInstance("SHA-256").digest(rawKey.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(digestBytes.size * 2)
        for (b in digestBytes) {
            sb.append(((b.toInt() ushr 4) and 0xF).toString(16))
            sb.append((b.toInt() and 0xF).toString(16))
        }
        return sb.toString()
    }
}
