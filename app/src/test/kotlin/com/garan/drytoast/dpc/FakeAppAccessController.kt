package com.garan.drytoast.dpc

import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.DryToastSettings
import com.garan.drytoast.core.model.ResolvedRestrictionValue
import com.garan.drytoast.core.port.AppAccessController
import com.garan.drytoast.core.restrictions.AppRestrictionDenylist
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Shared stateful in-memory fake for [AppAccessController], verified against
 * [AndroidAppAccessController] via [AppAccessControllerContractTest].
 */
class FakeAppAccessController(
    initialDeviceOwner: Boolean = false,
    private val selfPackageName: String = "com.garan.drytoast",
    private val nowEpochMillisProvider: () -> Long = System::currentTimeMillis,
) : AppAccessController {

    private data class GuardedLease(val expiresAtEpochMillis: Long, val immediateHandoverOnly: Boolean)

    private val _isDeviceOwnerFlow = MutableStateFlow(initialDeviceOwner)
    override val isDeviceOwnerFlow: StateFlow<Boolean> = _isDeviceOwnerFlow.asStateFlow()

    private var deviceOwner: Boolean = initialDeviceOwner
    private val suspendedPackages = mutableSetOf<String>()
    private val activeGuardedLeases = mutableMapOf<String, GuardedLease>()
    private val appliedRestrictions = mutableMapOf<String, Map<String, ResolvedRestrictionValue>>()

    var enforceSelfProtectionCount: Int = 0
        private set
    var reconcileCallCount: Int = 0
        private set
    var invalidateCacheCalls: MutableList<String?> = mutableListOf()
        private set
    var deactivateCount: Int = 0
        private set

    fun setDeviceOwner(active: Boolean) {
        deviceOwner = active
        _isDeviceOwnerFlow.value = active
    }

    fun currentSuspendedPackages(): Set<String> = suspendedPackages.toSet()

    fun currentAppRestrictions(): Map<String, Map<String, ResolvedRestrictionValue>> = appliedRestrictions.toMap()

    override fun isDeviceOwner(): Boolean {
        _isDeviceOwnerFlow.value = deviceOwner
        return deviceOwner
    }

    override suspend fun enforceHardenedSelfProtection(): Boolean {
        if (!isDeviceOwner()) return false
        enforceSelfProtectionCount++
        return true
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
    ): Set<String> {
        reconcileCallCount++
        if (!isDeviceOwner()) return emptySet()

        val now = nowEpochMillisProvider()
        val protected = buildSet {
            add(selfPackageName)
            if (defaultDialerPackage.isNotBlank()) add(defaultDialerPackage)
            addAll(AndroidAppAccessController.PROTECTED_SYSTEM_PACKAGES)
        }
        val blockedPkgs = blockedComponents.map { it.packageName }.filterNot { it in protected }.toSet()
        // Any blocked package immediately loses any guarded lease
        for (pkg in blockedPkgs) {
            activeGuardedLeases.remove(pkg)
        }
        // Prune expired leases
        val expired = activeGuardedLeases.entries.filter { (_, lease) -> lease.expiresAtEpochMillis <= now }
        for ((pkg, _) in expired) {
            activeGuardedLeases.remove(pkg)
        }
        val restingGuardedPkgs = guardedComponents
            .map { it.packageName }
            .filterNot { it in protected || it in blockedPkgs || it in activeGuardedLeases }
            .toSet()

        suspendedPackages.clear()
        suspendedPackages.addAll(blockedPkgs)
        suspendedPackages.addAll(restingGuardedPkgs)
        return suspendedPackages.toSet()
    }

    override suspend fun grantGuardedSession(
        component: ComponentKey,
        graceDurationMillis: Long,
        defaultDialerPackage: String,
    ): Boolean {
        if (!isDeviceOwner()) return false
        val pkg = component.packageName
        if (pkg == selfPackageName || (defaultDialerPackage.isNotBlank() && pkg == defaultDialerPackage)) {
            return false
        }
        val now = nowEpochMillisProvider()
        val immediateOnly = graceDurationMillis <= 0L
        val effectiveDuration = maxOf(graceDurationMillis, AndroidAppAccessController.MIN_LAUNCH_HANDOVER_GRACE_MS)
        activeGuardedLeases[pkg] = GuardedLease(
            expiresAtEpochMillis = now + effectiveDuration,
            immediateHandoverOnly = immediateOnly,
        )
        suspendedPackages.remove(pkg)
        return true
    }

    override suspend fun revokeGuardedSession(packageName: String): Boolean {
        if (!isDeviceOwner()) return false
        return activeGuardedLeases.remove(packageName) != null
    }

    override suspend fun expireImmediateGuardedLeases(): Boolean {
        if (!isDeviceOwner()) return false
        val toRemove = activeGuardedLeases.entries
            .filter { (_, lease) -> lease.immediateHandoverOnly }
            .map { it.key }
        for (pkg in toRemove) {
            activeGuardedLeases.remove(pkg)
        }
        return toRemove.isNotEmpty()
    }

    override fun earliestActiveGuardedLeaseExpiryMillis(): Long? {
        if (!deviceOwner) return null
        val now = nowEpochMillisProvider()
        return activeGuardedLeases.values
            .map { it.expiresAtEpochMillis }
            .filter { it > now }
            .minOrNull()
    }

    override fun invalidatePackageCache(removedPackageName: String?) {
        invalidateCacheCalls.add(removedPackageName)
        if (!removedPackageName.isNullOrBlank()) {
            activeGuardedLeases.remove(removedPackageName)
        }
    }

    override suspend fun setPackagesSuspended(components: Set<ComponentKey>, suspended: Boolean): Boolean {
        if (!isDeviceOwner()) return false
        val pkgs = components.map { it.packageName }.filterNot { it == selfPackageName }
        if (suspended) {
            suspendedPackages.addAll(pkgs)
        } else {
            suspendedPackages.removeAll(pkgs.toSet())
        }
        return true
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
    ): Set<String> {
        if (!isDeviceOwner()) {
            appliedRestrictions.clear()
            return emptySet()
        }
        val filtered = LinkedHashMap<String, Map<String, ResolvedRestrictionValue>>()
        for ((pkg, keys) in effectiveRestrictions) {
            if (!AppRestrictionDenylist.isPackageAllowed(
                    packageName = pkg,
                    selfPackageName = selfPackageName,
                    dialerPackageName = defaultDialerPackage,
                )
            ) {
                continue
            }
            val allowedKeys = keys.filterKeys(AppRestrictionDenylist::isKeyAllowed)
            if (allowedKeys.isNotEmpty()) {
                filtered[pkg] = allowedKeys
            }
        }
        appliedRestrictions.clear()
        appliedRestrictions.putAll(filtered)
        return appliedRestrictions.keys.toSet()
    }

    override suspend fun deactivateHardenedMode(): Boolean {
        deactivateCount++
        if (!isDeviceOwner()) return false
        suspendedPackages.clear()
        activeGuardedLeases.clear()
        appliedRestrictions.clear()
        setDeviceOwner(false)
        return true
    }
}
