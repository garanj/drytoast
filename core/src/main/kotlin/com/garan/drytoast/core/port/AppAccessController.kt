package com.garan.drytoast.core.port

import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.DryToastSettings
import com.garan.drytoast.core.model.FrictionPolicy
import com.garan.drytoast.core.model.ResolvedRestrictionValue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Result returned when attempting to launch an application component through Dry Toast's gatekeeper.
 */
sealed interface LaunchResult {
    /** The launch was approved and dispatched to the platform launcher. */
    data object Launched : LaunchResult

    /** The launch requires completing an intentional friction checkpoint. */
    data class FrictionRequired(val policy: FrictionPolicy) : LaunchResult

    /** The launch was rejected because the application is blocked under the active profile. */
    data object Blocked : LaunchResult
}

/**
 * Outbound port for mediating optional Device Policy Controller (DPC) / Hardened Mode
 * kernel-level package suspension (`setPackagesSuspended`) and anti-tamper self-protection.
 */
interface AppAccessController {

    /**
     * Reactive stream of whether Dry Toast currently holds active Device Owner (Hardened Mode) privileges.
     */
    val isDeviceOwnerFlow: StateFlow<Boolean>

    /**
     * Determines whether Dry Toast is currently running with active Device Owner / DPC privileges,
     * refreshing [isDeviceOwnerFlow].
     */
    fun isDeviceOwner(): Boolean

    /**
     * Enforces Hardened Mode self-protection policies (`setUninstallBlocked`,
     * `setUserControlDisabledPackages`, and persistent default Home launcher activity)
     * when running as Device Owner. Returns `true` if applied.
     */
    suspend fun enforceHardenedSelfProtection(): Boolean = false

    /**
     * Reconciles OS-level package suspension (`setPackagesSuspended`) against the current set
     * of [blockedComponents] and resting-state [guardedComponents] resolved by the cascading profile engine.
     *
     * Invariants:
     * 1. No-op when [isDeviceOwner] is `false`.
     * 2. Never suspends [defaultDialerPackage] (Universal Dialer Safety Invariant) or Dry Toast itself.
     * 3. Suspends newly blocked packages and guarded packages at rest (except guarded packages holding
     *    an active, non-expired session lease that are not currently blocked), and unsuspends any
     *    previously suspended packages that are no longer blocked/guarded or have an active lease.
     *
     * @return The set of package names currently suspended by Dry Toast after reconciliation.
     */
    suspend fun reconcileBlockedPackages(
        blockedComponents: Set<ComponentKey>,
        defaultDialerPackage: String,
        guardedComponents: Set<ComponentKey> = emptySet(),
    ): Set<String> = emptySet()

    /**
     * Overload accepting an already-resolved [settingsSnapshot] from [SettingsRepository] so
     * runtime reconciliation pipelines do not re-query [SettingsRepository.getSettings] within
     * the same pass. Defaults to delegating to the 3-argument [reconcileBlockedPackages].
     */
    suspend fun reconcileBlockedPackages(
        blockedComponents: Set<ComponentKey>,
        defaultDialerPackage: String,
        guardedComponents: Set<ComponentKey>,
        settingsSnapshot: DryToastSettings?,
    ): Set<String> = reconcileBlockedPackages(
        blockedComponents = blockedComponents,
        defaultDialerPackage = defaultDialerPackage,
        guardedComponents = guardedComponents,
    )

    /**
     * Temporarily unsuspends a Guarded [component] prior to launch after passing a friction gate,
     * recording a session lease for [graceDurationMillis].
     * Returns `true` if the package was unsuspended (or if not in Device Owner mode, `false`).
     */
    suspend fun grantGuardedSession(
        component: ComponentKey,
        graceDurationMillis: Long,
        defaultDialerPackage: String = "",
    ): Boolean = false

    /**
     * Explicitly revokes a Guarded session lease for [packageName] and re-suspends it if applicable.
     */
    suspend fun revokeGuardedSession(packageName: String): Boolean = false

    /**
     * Expires any launch-handover-only (`0 min` "Immediate") Guarded session buffers upon
     * screen-off or returning to the Home launcher after the target app took foreground,
     * while preserving explicit `> 0 min` grace leases until their deadline.
     *
     * @return `true` if one or more immediate handover leases were expired.
     */
    suspend fun expireImmediateGuardedLeases(): Boolean = false

    /**
     * Returns the earliest epoch-millisecond expiry deadline across active Guarded session
     * leases when running in Hardened (Device Owner) mode, or `null` if none are active.
     */
    fun earliestActiveGuardedLeaseExpiryMillis(): Long? = null

    /**
     * Invalidates any cached reconciliation fast-path state after an OS package install, update,
     * removal, or storage availability transition so freshly installed/reinstalled packages are
     * immediately re-evaluated against OS suspension state. When [removedPackageName] is non-null,
     * any active Guarded session lease for that uninstalled package is also revoked.
     */
    fun invalidatePackageCache(removedPackageName: String? = null) {}

    /**
     * Direct DPC-level package suspension (`setPackagesSuspended`).
     * Returns `true` if successfully applied; `false` if unsupported or not in DPC mode.
     */
    suspend fun setPackagesSuspended(components: Set<ComponentKey>, suspended: Boolean): Boolean = false

    /**
     * Reconciles OS-level Managed App Restrictions (`setApplicationRestrictions`) against
     * [effectiveRestrictions] resolved by the cascading profile engine.
     *
     * Invariants:
     * 1. No-op when [isDeviceOwner] is `false`.
     * 2. Never pushes restrictions to [defaultDialerPackage], Dry Toast itself, or denylisted system packages.
     * 3. Uses OS read-back (`getApplicationRestrictions`) as the diff baseline and tracks managed
     *    packages write-ahead so deactivated/cleared packages always receive an empty `Bundle()`.
     *
     * @return The set of package names currently holding Dry Toast-managed restrictions after reconciliation.
     */
    suspend fun reconcileAppRestrictions(
        effectiveRestrictions: Map<String, Map<String, ResolvedRestrictionValue>>,
        defaultDialerPackage: String,
    ): Set<String> = emptySet()

    /**
     * Overload accepting an already-resolved [settingsSnapshot] from [SettingsRepository] so
     * runtime reconciliation pipelines do not re-query [SettingsRepository.getSettings] within
     * the same pass.
     */
    suspend fun reconcileAppRestrictions(
        effectiveRestrictions: Map<String, Map<String, ResolvedRestrictionValue>>,
        defaultDialerPackage: String,
        settingsSnapshot: DryToastSettings?,
    ): Set<String> = reconcileAppRestrictions(
        effectiveRestrictions = effectiveRestrictions,
        defaultDialerPackage = defaultDialerPackage,
    )

    /**
     * Cleanly deactivates Hardened Mode (triggered via ADB broadcast from a computer):
     * 1. Unsuspends all packages previously suspended by Dry Toast.
     * 2. Clears persistent preferred Home activity, user-control restrictions, and uninstall block.
     * 3. Relinquishes Device Owner privileges (`clearDeviceOwnerApp`).
     */
    suspend fun deactivateHardenedMode(): Boolean = false
}

/**
 * Default no-op implementation of [AppAccessController] when DPC is not configured.
 */
object NoOpAppAccessController : AppAccessController {
    private val _isDeviceOwnerFlow = MutableStateFlow(false)
    override val isDeviceOwnerFlow: StateFlow<Boolean> = _isDeviceOwnerFlow.asStateFlow()
    override fun isDeviceOwner(): Boolean = false
}
