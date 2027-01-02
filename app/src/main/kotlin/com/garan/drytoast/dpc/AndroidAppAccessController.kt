package com.garan.drytoast.dpc

import android.Manifest
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.UserManager
import com.garan.drytoast.MainActivity
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.DryToastSettings
import com.garan.drytoast.core.model.GeneralSettings
import com.garan.drytoast.core.model.ProfileTrigger
import com.garan.drytoast.core.model.ResolvedRestrictionValue
import com.garan.drytoast.core.port.AppAccessController
import com.garan.drytoast.core.port.SettingsRepository
import com.garan.drytoast.ui.launcher.DialerPackageResolver
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * Android Device Policy Controller (DPC) implementation of [AppAccessController].
 *
 * When Dry Toast holds Device Owner privileges ("Hardened Mode"):
 * 1. Enforces anti-tamper self-protection (`setUninstallBlocked`, `setUserControlDisabledPackages`,
 *    and persistent default `CATEGORY_HOME` launcher activity).
 * 2. Diff-reconciles `Blocked` packages and resting-state `Guarded` packages via `setPackagesSuspended`,
 *    while strictly preserving Prime Invariant #2 (Universal Dialer Safety Invariant) and temporarily
 *    exempting `Guarded` packages holding an active post-friction session lease.
 * 3. Persists the set of suspended packages in [SettingsRepository] so unblocked apps or ended
 *    profiles are reliably unsuspended even across process restarts or device reboots.
 */
class AndroidAppAccessController(
    private val context: Context,
    private val settingsRepository: SettingsRepository,
    private val bridge: DpcPolicyBridge = AndroidDpcPolicyBridge(context.applicationContext ?: context),
    private val adminComponent: ComponentName = DryToastDeviceAdminReceiver.getComponentName(context),
    private val homeActivityComponent: ComponentName = ComponentName(
        context.applicationContext ?: context,
        MainActivity::class.java,
    ),
    private val selfPackageName: String = (context.applicationContext ?: context).packageName,
    private val deviceOwnerOverrideProvider: () -> Boolean? = { null },
    private val nowEpochMillisProvider: () -> Long = System::currentTimeMillis,
    private val defaultDialerPackageProvider: () -> String = {
        DialerPackageResolver.resolveDefaultDialerPackage(context.applicationContext ?: context)
    },
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : AppAccessController {

    private val mutex = Mutex()
    private val restrictionsReconciler = DpcAppRestrictionsReconciler(
        settingsRepository = settingsRepository,
        bridge = bridge,
        adminComponent = adminComponent,
        selfPackageName = selfPackageName,
    )

    @Volatile
    private var lastSuspendedPackages: Set<String> = emptySet()

    @Volatile
    private var isSelfProtectionApplied: Boolean = false

    private data class GuardedLease(val expiresAtEpochMillis: Long, val immediateHandoverOnly: Boolean)

    private val activeGuardedLeases = mutableMapOf<String, GuardedLease>()
    private val pendingRevokedLeasePackages: MutableSet<String> = ConcurrentHashMap.newKeySet()

    @Volatile
    private var forceFullReconcile: Boolean = false

    @Volatile
    private var nextLeaseExpiryEpochMillis: Long = Long.MAX_VALUE

    private var lastReconciledBlocked: Set<ComponentKey>? = null
    private var lastReconciledGuarded: Set<ComponentKey>? = null
    private var lastReconciledDialer: String? = null
    private var lastReconciledDynamicProtected: Set<String>? = null
    private var lastBlockNewAppInstalls: Boolean? = null
    private var lastCameraPermissionAutoGranted: Boolean? = null
    private var lastOwnerName: String? = null
    private var lastLockScreenInfo: String? = null
    private var hasPendingRetry: Boolean = false
    private var hasCompletedColdSuspensionSweep: Boolean = false
    private val consecutiveSuspendFailures = mutableMapOf<String, Int>()
    private val osRefusedSuspendPackages = mutableSetOf<String>()

    private val _isDeviceOwnerFlow = MutableStateFlow(computeIsDeviceOwner())
    override val isDeviceOwnerFlow: StateFlow<Boolean> = _isDeviceOwnerFlow.asStateFlow()

    private fun computeIsDeviceOwner(): Boolean =
        deviceOwnerOverrideProvider() ?: bridge.isDeviceOwnerApp(selfPackageName)

    override fun isDeviceOwner(): Boolean {
        val active = computeIsDeviceOwner()
        if (!active) {
            isSelfProtectionApplied = false
        }
        _isDeviceOwnerFlow.value = active
        return active
    }

    override suspend fun enforceHardenedSelfProtection(): Boolean = withContext(ioDispatcher) {
        mutex.withLock {
            val currentSettings = settingsRepository.getSettings()
            val general = currentSettings.general
            val applied = applySelfProtectionImmediate(ownerName = general.effectiveHardenedOwnerName())
            if (applied) {
                syncInstallAppsRestrictionLocked(general.blockNewAppInstalls)
                syncCameraPermissionGrantLocked(currentSettings)
                syncLockScreenBrandingLocked(general)
            }
            applied
        }
    }

    private fun hasConfiguredBarcodeTags(settings: DryToastSettings): Boolean {
        if (settings.general.normalizedBreakGlassBarcodeTag() != null) return true
        if (settings.savedTriggers.any { (it.trigger as? ProfileTrigger.Nfc)?.nfc?.hasBarcodeTags == true }) {
            return true
        }
        val shadow = settings.stagedShadow ?: return false
        return shadow.general.normalizedBreakGlassBarcodeTag() != null ||
            shadow.savedTriggers.any { (it.trigger as? ProfileTrigger.Nfc)?.nfc?.hasBarcodeTags == true }
    }

    private fun syncCameraPermissionGrantLocked(settings: DryToastSettings) {
        val shouldGrant = hasConfiguredBarcodeTags(settings)
        val cached = lastCameraPermissionAutoGranted
        if (cached == shouldGrant) return
        if (shouldGrant) {
            val alreadyGranted = cached == null &&
                bridge.getPermissionGrantState(
                    admin = adminComponent,
                    packageName = selfPackageName,
                    permission = Manifest.permission.CAMERA,
                ) == DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED
            if (alreadyGranted ||
                bridge.setPermissionGrantState(
                    admin = adminComponent,
                    packageName = selfPackageName,
                    permission = Manifest.permission.CAMERA,
                    grantState = DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED,
                )
            ) {
                lastCameraPermissionAutoGranted = true
            }
        } else {
            val needsReset = cached == true ||
                (
                    cached == null &&
                        bridge.getPermissionGrantState(
                            admin = adminComponent,
                            packageName = selfPackageName,
                            permission = Manifest.permission.CAMERA,
                        ) == DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED
                    )
            if (!needsReset ||
                bridge.setPermissionGrantState(
                    admin = adminComponent,
                    packageName = selfPackageName,
                    permission = Manifest.permission.CAMERA,
                    grantState = DevicePolicyManager.PERMISSION_GRANT_STATE_DEFAULT,
                )
            ) {
                lastCameraPermissionAutoGranted = false
            }
        }
    }

    private fun syncInstallAppsRestrictionLocked(blockNewAppInstalls: Boolean) {
        if (lastBlockNewAppInstalls == blockNewAppInstalls) return
        if (blockNewAppInstalls) {
            bridge.addUserRestriction(adminComponent, UserManager.DISALLOW_INSTALL_APPS)
        } else if (lastBlockNewAppInstalls == true) {
            bridge.clearUserRestriction(adminComponent, UserManager.DISALLOW_INSTALL_APPS)
        }
        lastBlockNewAppInstalls = blockNewAppInstalls
    }

    private fun syncLockScreenBrandingLocked(general: GeneralSettings) {
        val ownerName = general.effectiveHardenedOwnerName()
        if (lastOwnerName != ownerName) {
            bridge.setOrganizationName(adminComponent, ownerName)
            lastOwnerName = ownerName
        }
        val lockScreenInfo = general.hardenedLockScreenInfo.trim().takeIf { it.isNotEmpty() }
        if (lockScreenInfo != null && lastLockScreenInfo != lockScreenInfo) {
            bridge.setDeviceOwnerLockScreenInfo(adminComponent, lockScreenInfo)
            lastLockScreenInfo = lockScreenInfo
        } else if (lockScreenInfo == null && lastLockScreenInfo != null) {
            bridge.setDeviceOwnerLockScreenInfo(adminComponent, null)
            lastLockScreenInfo = null
        }
    }

    internal fun applySelfProtectionImmediate(ownerName: String = HARDENED_ORGANIZATION_NAME): Boolean {
        if (!isDeviceOwner()) {
            isSelfProtectionApplied = false
            return false
        }
        applySelfProtectionLocked(ownerName = ownerName)
        return true
    }

    private fun applySelfProtectionLocked(ownerName: String = HARDENED_ORGANIZATION_NAME) {
        bridge.setUninstallBlocked(adminComponent, selfPackageName, true)
        bridge.setUserControlDisabledPackages(adminComponent, listOf(selfPackageName))
        bridge.setAutoTimeEnabled(adminComponent, true)
        for (restriction in HARDENED_USER_RESTRICTIONS) {
            bridge.addUserRestriction(adminComponent, restriction)
        }
        val homeFilter = IntentFilter(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            addCategory(Intent.CATEGORY_DEFAULT)
        }
        bridge.addPersistentPreferredActivity(adminComponent, homeFilter, homeActivityComponent)
        // Android disables the system Backup Service by default on Device Owner devices; explicitly
        // re-enable it so ongoing Google Backup continues working normally in Hardened Mode.
        bridge.setBackupServiceEnabled(adminComponent, true)
        bridge.setOrganizationName(adminComponent, ownerName)
        lastOwnerName = ownerName
        val supportMessage = try {
            context.getString(com.garan.drytoast.R.string.hardened_short_support_message)
        } catch (_: Throwable) {
            HARDENED_SHORT_SUPPORT_MESSAGE
        }
        bridge.setShortSupportMessage(adminComponent, supportMessage)
        isSelfProtectionApplied = true
    }

    override suspend fun reconcileBlockedPackages(
        blockedComponents: Set<ComponentKey>,
        defaultDialerPackage: String,
        guardedComponents: Set<ComponentKey>,
    ): Set<String> = reconcileBlockedPackages(
        blockedComponents = blockedComponents,
        defaultDialerPackage = defaultDialerPackage,
        guardedComponents = guardedComponents,
        settingsSnapshot = null,
    )

    override suspend fun reconcileBlockedPackages(
        blockedComponents: Set<ComponentKey>,
        defaultDialerPackage: String,
        guardedComponents: Set<ComponentKey>,
        settingsSnapshot: DryToastSettings?,
    ): Set<String> = withContext(ioDispatcher) {
        mutex.withLock {
            reconcileBlockedPackagesLocked(
                blockedComponents = blockedComponents,
                defaultDialerPackage = defaultDialerPackage,
                guardedComponents = guardedComponents,
                settingsSnapshot = settingsSnapshot,
            )
        }
    }

    private suspend fun reconcileBlockedPackagesLocked(
        blockedComponents: Set<ComponentKey>,
        defaultDialerPackage: String,
        guardedComponents: Set<ComponentKey>,
        settingsSnapshot: DryToastSettings?,
    ): Set<String> {
        if (!isDeviceOwner()) {
            isSelfProtectionApplied = false
            hasCompletedColdSuspensionSweep = false
            clearOsRefusedCacheLocked()
            invalidateFastPathLocked()
            return emptySet()
        }

        val currentSettings = settingsSnapshot ?: settingsRepository.getSettings()
        if (!isSelfProtectionApplied) {
            applySelfProtectionLocked(ownerName = currentSettings.general.effectiveHardenedOwnerName())
        }

        val now = nowEpochMillisProvider()

        val effectiveBlockNewAppInstalls =
            currentSettings.general.blockNewAppInstalls && !currentSettings.isBreakGlassActive(now)
        syncInstallAppsRestrictionLocked(effectiveBlockNewAppInstalls)
        syncCameraPermissionGrantLocked(currentSettings)
        syncLockScreenBrandingLocked(currentSettings.general)

        val effectiveDialerPackage = defaultDialerPackage.ifBlank { defaultDialerPackageProvider() }
        val dynamicProtectedPackages = bridge.resolveProtectedSystemPackages()
        if ((lastReconciledDialer != null && lastReconciledDialer != effectiveDialerPackage) ||
            (lastReconciledDynamicProtected != null && lastReconciledDynamicProtected != dynamicProtectedPackages)
        ) {
            clearOsRefusedCacheLocked()
        }

        if (pendingRevokedLeasePackages.isNotEmpty()) {
            val snapshot = pendingRevokedLeasePackages.toList()
            pendingRevokedLeasePackages.removeAll(snapshot.toSet())
            var removedAny = false
            for (pkg in snapshot) {
                if (activeGuardedLeases.remove(pkg) != null) {
                    removedAny = true
                }
            }
            if (removedAny) {
                recomputeNextLeaseExpiryLocked()
                invalidateFastPathLocked()
            }
        }
        if (forceFullReconcile) {
            forceFullReconcile = false
            clearOsRefusedCacheLocked()
            invalidateFastPathLocked()
        }

        // O(1) fast-path short-circuit when no guarded session lease has expired, no prior partial
        // OS failure needs retrying, no package install/remove event invalidated the cache, and the
        // resolved blocked/guarded/protected sets are unchanged.
        if (!hasPendingRetry &&
            now < nextLeaseExpiryEpochMillis &&
            lastReconciledBlocked == blockedComponents &&
            lastReconciledGuarded == guardedComponents &&
            lastReconciledDialer == effectiveDialerPackage &&
            lastReconciledDynamicProtected == dynamicProtectedPackages
        ) {
            return lastSuspendedPackages
        }

        // DevicePolicyManager.setPackagesSuspended operates on the Device Owner user (userSerial == 0L);
        // strictly exclude managed Work Profile components (userSerial != 0L) so rules never bleed across users.
        val blockedPackageNames = blockedComponents.mapNotNullTo(hashSetOf()) { comp ->
            if (comp.userSerial == OWNER_USER_SERIAL) comp.packageName else null
        }

        // Prune expired guarded leases and any lease for a package that is now explicitly Blocked
        if (activeGuardedLeases.isNotEmpty()) {
            val iterator = activeGuardedLeases.entries.iterator()
            while (iterator.hasNext()) {
                val (pkg, lease) = iterator.next()
                if (now >= lease.expiresAtEpochMillis || pkg in blockedPackageNames) {
                    iterator.remove()
                }
            }
            recomputeNextLeaseExpiryLocked()
        }

        val recoveredOsSuspended = if (!hasCompletedColdSuspensionSweep &&
            lastSuspendedPackages.isEmpty() &&
            currentSettings.dpcSuspendedPackages.isEmpty()
        ) {
            hasCompletedColdSuspensionSweep = true
            bridge.resolveOsSuspendedPackages(adminComponent)
        } else {
            hasCompletedColdSuspensionSweep = true
            emptySet()
        }
        val previouslySuspended = (
            lastSuspendedPackages +
                currentSettings.dpcSuspendedPackages +
                recoveredOsSuspended
            ).filterTo(linkedSetOf()) { pkg -> bridge.isPackageInstalled(pkg) }

        // Prime Invariant #2 (Universal Dialer Safety Invariant) + Active System Service Safety:
        // Never suspend the default dialer, Dry Toast itself, core system packages, active/enabled IMEs,
        // enabled Accessibility Services, active Device Admins, or uninstalled packages.
        // Guarded packages are suspended at rest except while holding an active, non-expired session lease.
        val rawDesiredSuspendPackages = buildSet {
            for (pkg in blockedPackageNames) {
                if (isSuspendablePackage(pkg, effectiveDialerPackage, dynamicProtectedPackages) &&
                    bridge.isPackageInstalled(pkg)
                ) {
                    add(pkg)
                }
            }
            for (comp in guardedComponents) {
                if (comp.userSerial != OWNER_USER_SERIAL) continue
                val pkg = comp.packageName
                if (pkg !in blockedPackageNames &&
                    pkg !in activeGuardedLeases &&
                    isSuspendablePackage(pkg, effectiveDialerPackage, dynamicProtectedPackages) &&
                    bridge.isPackageInstalled(pkg)
                ) {
                    add(pkg)
                }
            }
        }

        osRefusedSuspendPackages.retainAll(rawDesiredSuspendPackages)
        consecutiveSuspendFailures.keys.retainAll(rawDesiredSuspendPackages)
        val targetPackages = rawDesiredSuspendPackages - osRefusedSuspendPackages

        // Verify live OS suspension state for tracked targets so a package uninstalled and freshly
        // reinstalled (even while Dry Toast's process was dead) is always re-suspended immediately.
        val confirmedSuspendedTargets = previouslySuspended.filterTo(hashSetOf()) { pkg ->
            pkg in targetPackages && bridge.isPackageSuspended(adminComponent, pkg)
        }

        val toSuspend = targetPackages - confirmedSuspendedTargets
        val toUnsuspend = previouslySuspended - targetPackages

        var failedToSuspend: Set<String> = emptySet()
        val newlySuspended = if (toSuspend.isNotEmpty()) {
            failedToSuspend = bridge.setPackagesSuspended(
                adminComponent,
                toSuspend.sorted().toTypedArray(),
                true,
            ).toSet()
            toSuspend - failedToSuspend
        } else {
            emptySet()
        }

        for (pkg in newlySuspended) {
            consecutiveSuspendFailures.remove(pkg)
        }
        var hasRetryableSuspendFailure = false
        if (failedToSuspend.isNotEmpty()) {
            val stillDeviceOwner = isDeviceOwner()
            for (pkg in failedToSuspend) {
                if (!stillDeviceOwner) {
                    hasRetryableSuspendFailure = true
                } else if (bridge.isPackageInstalled(pkg)) {
                    val strikes = (consecutiveSuspendFailures[pkg] ?: 0) + 1
                    consecutiveSuspendFailures[pkg] = strikes
                    if (strikes >= MAX_SUSPEND_RETRY_ATTEMPTS) {
                        osRefusedSuspendPackages.add(pkg)
                    } else {
                        hasRetryableSuspendFailure = true
                    }
                }
            }
        }

        val failedToUnsuspend = if (toUnsuspend.isNotEmpty()) {
            bridge.setPackagesSuspended(
                adminComponent,
                toUnsuspend.sorted().toTypedArray(),
                false,
            ).toSet()
        } else {
            emptySet()
        }

        val updatedSuspended = (previouslySuspended - toUnsuspend) +
            newlySuspended +
            toUnsuspend.intersect(failedToUnsuspend)

        lastSuspendedPackages = updatedSuspended
        lastReconciledBlocked = blockedComponents
        lastReconciledGuarded = guardedComponents
        lastReconciledDialer = effectiveDialerPackage
        lastReconciledDynamicProtected = dynamicProtectedPackages
        hasPendingRetry = hasRetryableSuspendFailure || failedToUnsuspend.isNotEmpty()

        if (updatedSuspended != currentSettings.dpcSuspendedPackages) {
            settingsRepository.updateDpcSuspendedPackages(updatedSuspended)
        }
        return updatedSuspended
    }

    override suspend fun grantGuardedSession(
        component: ComponentKey,
        graceDurationMillis: Long,
        defaultDialerPackage: String,
    ): Boolean = withContext(ioDispatcher) {
        mutex.withLock {
            grantGuardedSessionLocked(
                component = component,
                graceDurationMillis = graceDurationMillis,
                defaultDialerPackage = defaultDialerPackage,
            )
        }
    }

    private suspend fun grantGuardedSessionLocked(
        component: ComponentKey,
        graceDurationMillis: Long,
        defaultDialerPackage: String,
    ): Boolean {
        if (!isDeviceOwner()) return false
        if (component.userSerial != OWNER_USER_SERIAL) return false
        val effectiveDialerPackage = defaultDialerPackage.ifBlank { defaultDialerPackageProvider() }
        val dynamicProtectedPackages = bridge.resolveProtectedSystemPackages()
        val pkg = component.packageName
        if (!isSuspendablePackage(pkg, effectiveDialerPackage, dynamicProtectedPackages)) return false

        val now = nowEpochMillisProvider()
        val immediateHandoverOnly = graceDurationMillis <= 0L
        val effectiveGraceMs = maxOf(graceDurationMillis, MIN_LAUNCH_HANDOVER_GRACE_MS)
        activeGuardedLeases[pkg] = GuardedLease(
            expiresAtEpochMillis = now + effectiveGraceMs,
            immediateHandoverOnly = immediateHandoverOnly,
        )
        recomputeNextLeaseExpiryLocked()
        invalidateFastPathLocked()

        val failed = bridge.setPackagesSuspended(adminComponent, arrayOf(pkg), false)
        if (failed.isNotEmpty()) {
            hasPendingRetry = true
            return false
        }

        val currentPersisted = settingsRepository.getSettings().dpcSuspendedPackages
        val updated = (lastSuspendedPackages + currentPersisted) - pkg
        lastSuspendedPackages = updated
        if (updated != currentPersisted) {
            settingsRepository.updateDpcSuspendedPackages(updated)
        }
        return true
    }

    override suspend fun revokeGuardedSession(packageName: String): Boolean = mutex.withLock {
        pendingRevokedLeasePackages.remove(packageName)
        val removed = activeGuardedLeases.remove(packageName) != null
        recomputeNextLeaseExpiryLocked()
        if (removed) {
            invalidateFastPathLocked()
        }
        removed
    }

    override suspend fun expireImmediateGuardedLeases(): Boolean = mutex.withLock {
        var removedAny = false
        val iterator = activeGuardedLeases.entries.iterator()
        while (iterator.hasNext()) {
            if (iterator.next().value.immediateHandoverOnly) {
                iterator.remove()
                removedAny = true
            }
        }
        if (removedAny) {
            recomputeNextLeaseExpiryLocked()
            invalidateFastPathLocked()
        }
        removedAny
    }

    override fun earliestActiveGuardedLeaseExpiryMillis(): Long? {
        if (!isDeviceOwnerFlow.value) return null
        val next = nextLeaseExpiryEpochMillis
        return next.takeIf { it != Long.MAX_VALUE }
    }

    override fun invalidatePackageCache(removedPackageName: String?) {
        if (!removedPackageName.isNullOrBlank()) {
            pendingRevokedLeasePackages.add(removedPackageName)
        }
        forceFullReconcile = true
    }

    override suspend fun setPackagesSuspended(components: Set<ComponentKey>, suspended: Boolean): Boolean =
        withContext(ioDispatcher) {
            mutex.withLock {
                setPackagesSuspendedLocked(components = components, suspended = suspended)
            }
        }

    private suspend fun setPackagesSuspendedLocked(components: Set<ComponentKey>, suspended: Boolean): Boolean {
        if (!isDeviceOwner()) return false
        val effectiveDialerPackage = if (suspended) defaultDialerPackageProvider() else ""
        val dynamicProtectedPackages = if (suspended) bridge.resolveProtectedSystemPackages() else emptySet()
        val packages = components
            .asSequence()
            .filter { it.userSerial == OWNER_USER_SERIAL }
            .map { it.packageName }
            .filter { pkg ->
                isSuspendablePackage(
                    packageName = pkg,
                    defaultDialerPackage = effectiveDialerPackage,
                    dynamicProtectedPackages = dynamicProtectedPackages,
                )
            }
            .distinct()
            .sorted()
            .toList()
            .toTypedArray()
        if (packages.isEmpty()) return true
        val failed = bridge.setPackagesSuspended(adminComponent, packages, suspended)
        val succeeded = packages.toSet() - failed.toSet()
        val currentPersisted = settingsRepository.getSettings().dpcSuspendedPackages
        val updated = if (suspended) {
            (lastSuspendedPackages + currentPersisted) + succeeded
        } else {
            (lastSuspendedPackages + currentPersisted) - succeeded
        }
        lastSuspendedPackages = updated
        invalidateFastPathLocked()
        if (updated != currentPersisted) {
            settingsRepository.updateDpcSuspendedPackages(updated)
        }
        return failed.isEmpty()
    }

    override suspend fun reconcileAppRestrictions(
        effectiveRestrictions: Map<String, Map<String, ResolvedRestrictionValue>>,
        defaultDialerPackage: String,
    ): Set<String> = reconcileAppRestrictions(
        effectiveRestrictions = effectiveRestrictions,
        defaultDialerPackage = defaultDialerPackage,
        settingsSnapshot = null,
    )

    override suspend fun reconcileAppRestrictions(
        effectiveRestrictions: Map<String, Map<String, ResolvedRestrictionValue>>,
        defaultDialerPackage: String,
        settingsSnapshot: DryToastSettings?,
    ): Set<String> = withContext(ioDispatcher) {
        mutex.withLock {
            val activeDeviceOwner = isDeviceOwner()
            val effectiveDialerPackage = defaultDialerPackage.ifBlank { defaultDialerPackageProvider() }
            val dynamicProtectedPackages = if (activeDeviceOwner) {
                bridge.resolveProtectedSystemPackages()
            } else {
                emptySet()
            }
            restrictionsReconciler.reconcile(
                effectiveRestrictions = effectiveRestrictions,
                effectiveDialerPackage = effectiveDialerPackage,
                dynamicProtectedPackages = dynamicProtectedPackages,
                settingsSnapshot = settingsSnapshot,
                isDeviceOwner = activeDeviceOwner,
            )
        }
    }

    override suspend fun deactivateHardenedMode(): Boolean = withContext(ioDispatcher) {
        mutex.withLock {
            deactivateHardenedModeLocked()
        }
    }

    private suspend fun deactivateHardenedModeLocked(): Boolean {
        val settings = settingsRepository.getSettings()
        val configuredPackages = buildSet {
            addAll(settings.baseProfile.appAssignments.keys.map { it.packageName })
            addAll(settings.baseProfile.quickActions.map { it.component.packageName })
            for (profile in settings.customProfiles) {
                addAll(profile.appAssignments.keys.map { it.packageName })
            }
        }
        val recoveredOsSuspended = if (lastSuspendedPackages.isEmpty() && settings.dpcSuspendedPackages.isEmpty()) {
            bridge.resolveOsSuspendedPackages(adminComponent)
        } else {
            emptySet()
        }
        val packagesToUnsuspend = (
            lastSuspendedPackages +
                settings.dpcSuspendedPackages +
                configuredPackages +
                recoveredOsSuspended
            )
            .filter { pkg -> isSuspendablePackage(pkg, defaultDialerPackage = "") && bridge.isPackageInstalled(pkg) }
            .sorted()
            .toTypedArray()

        val wasDeviceOwner = isDeviceOwner()
        restrictionsReconciler.clearAll(settings = settings, wasDeviceOwner = wasDeviceOwner)
        if (wasDeviceOwner) {
            if (packagesToUnsuspend.isNotEmpty()) {
                bridge.setPackagesSuspended(adminComponent, packagesToUnsuspend, false)
            }
            for (restriction in HARDENED_USER_RESTRICTIONS) {
                bridge.clearUserRestriction(adminComponent, restriction)
            }
            bridge.clearUserRestriction(adminComponent, UserManager.DISALLOW_INSTALL_APPS)
            bridge.clearPackagePersistentPreferredActivities(adminComponent, selfPackageName)
            bridge.setUserControlDisabledPackages(adminComponent, emptyList())
            bridge.setUninstallBlocked(adminComponent, selfPackageName, false)
            bridge.setPermissionGrantState(
                admin = adminComponent,
                packageName = selfPackageName,
                permission = Manifest.permission.CAMERA,
                grantState = DevicePolicyManager.PERMISSION_GRANT_STATE_DEFAULT,
            )
            bridge.setShortSupportMessage(adminComponent, null)
            bridge.setOrganizationName(adminComponent, null)
            bridge.setDeviceOwnerLockScreenInfo(adminComponent, null)
            bridge.clearDeviceOwnerApp(selfPackageName)
        }
        bridge.removeActiveAdmin(adminComponent)

        activeGuardedLeases.clear()
        pendingRevokedLeasePackages.clear()
        clearOsRefusedCacheLocked()
        forceFullReconcile = false
        nextLeaseExpiryEpochMillis = Long.MAX_VALUE
        invalidateFastPathLocked()
        lastSuspendedPackages = emptySet()
        lastBlockNewAppInstalls = null
        lastCameraPermissionAutoGranted = null
        lastOwnerName = null
        lastLockScreenInfo = null
        isSelfProtectionApplied = false
        hasCompletedColdSuspensionSweep = false
        if (settings.dpcSuspendedPackages.isNotEmpty()) {
            settingsRepository.updateDpcSuspendedPackages(emptySet())
        }
        isDeviceOwner()
        return wasDeviceOwner
    }

    private fun recomputeNextLeaseExpiryLocked() {
        nextLeaseExpiryEpochMillis =
            activeGuardedLeases.values.minOfOrNull { it.expiresAtEpochMillis } ?: Long.MAX_VALUE
    }

    private fun clearOsRefusedCacheLocked() {
        consecutiveSuspendFailures.clear()
        osRefusedSuspendPackages.clear()
    }

    private fun invalidateFastPathLocked() {
        lastReconciledBlocked = null
        lastReconciledGuarded = null
        lastReconciledDialer = null
        lastReconciledDynamicProtected = null
    }

    private fun isSuspendablePackage(
        packageName: String,
        defaultDialerPackage: String,
        dynamicProtectedPackages: Set<String> = emptySet(),
    ): Boolean = packageName.isNotBlank() &&
        packageName != selfPackageName &&
        !packageName.equals(defaultDialerPackage, ignoreCase = true) &&
        packageName !in PROTECTED_SYSTEM_PACKAGES &&
        packageName !in dynamicProtectedPackages

    companion object {
        const val OWNER_USER_SERIAL = 0L

        /**
         * Maximum consecutive `setPackagesSuspended(..., true)` OS rejections for an installed package
         * before treating it as permanently OS-protected until package/role state changes (preserving
         * one transient retry pass while keeping the O(1) fast-path intact under `BLOCK_ALL`/`GUARD_ALL`).
         */
        const val MAX_SUSPEND_RETRY_ATTEMPTS = 2

        /**
         * Minimum handover window (5 seconds) when a guarded app is launched with a 0-minute grace period
         * so activity transition lifecycle callbacks cannot re-suspend the target package before it starts.
         */
        const val MIN_LAUNCH_HANDOVER_GRACE_MS = 5_000L

        const val HARDENED_ORGANIZATION_NAME = "Dry Toast"
        const val HARDENED_SHORT_SUPPORT_MESSAGE =
            "Hardened Mode is active in Dry Toast (drytoast.app)"

        val HARDENED_USER_RESTRICTIONS = listOf(
            UserManager.DISALLOW_SAFE_BOOT,
            UserManager.DISALLOW_ADD_USER,
            UserManager.DISALLOW_CONFIG_DATE_TIME,
        )

        val PROTECTED_SYSTEM_PACKAGES = setOf(
            "android",
            "com.android.systemui",
            "com.android.settings",
            "com.android.phone",
            "com.android.server.telecom",
            "com.android.emergency",
            "com.google.android.emergency",
            "com.android.permissioncontroller",
            "com.google.android.permissioncontroller",
        )
    }
}
