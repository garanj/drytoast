package com.garan.drytoast.dpc

import android.content.ComponentName
import android.os.Bundle
import com.garan.drytoast.core.model.DryToastSettings
import com.garan.drytoast.core.model.ResolvedRestrictionValue
import com.garan.drytoast.core.port.SettingsRepository
import com.garan.drytoast.core.restrictions.AppRestrictionDenylist

/**
 * Collaborator owned by [AndroidAppAccessController] that reconciles Android Managed App
 * Restrictions (`DevicePolicyManager.setApplicationRestrictions`) with:
 * 1. **Write-ahead tracking:** persists `dpcRestrictedPackages` before pushing any `Bundle` so
 *    crash/reboot recovery always clears previously managed apps.
 * 2. **OS read-back diffing:** compares `getApplicationRestrictions` against the desired `Bundle`
 *    and skips `setApplicationRestrictions` when unchanged (avoiding redundant app reloads).
 * 3. **D4 denylist & Dialer/Self protection:** never pushes restrictions to Dry Toast itself,
 *    the default dialer, denylisted system packages, or denylisted restriction keys.
 */
internal class DpcAppRestrictionsReconciler(
    private val settingsRepository: SettingsRepository,
    private val bridge: DpcPolicyBridge,
    private val adminComponent: ComponentName,
    private val selfPackageName: String,
) {
    @Volatile
    private var lastManagedPackages: Set<String> = emptySet()

    suspend fun reconcile(
        effectiveRestrictions: Map<String, Map<String, ResolvedRestrictionValue>>,
        effectiveDialerPackage: String,
        dynamicProtectedPackages: Set<String>,
        settingsSnapshot: DryToastSettings?,
        isDeviceOwner: Boolean,
    ): Set<String> {
        if (!isDeviceOwner) {
            lastManagedPackages = emptySet()
            return emptySet()
        }

        val currentSettings = settingsSnapshot ?: settingsRepository.getSettings()
        val persistedManaged = currentSettings.dpcRestrictedPackages

        val filteredDesired = LinkedHashMap<String, Map<String, ResolvedRestrictionValue>>()
        for ((pkg, keys) in effectiveRestrictions) {
            if (!AppRestrictionDenylist.isPackageAllowed(
                    packageName = pkg,
                    selfPackageName = selfPackageName,
                    dialerPackageName = effectiveDialerPackage,
                    dynamicProtectedPackages = dynamicProtectedPackages,
                )
            ) {
                continue
            }
            if (!bridge.isPackageInstalled(pkg)) continue
            val allowedKeys = LinkedHashMap<String, ResolvedRestrictionValue>()
            for ((key, value) in keys) {
                if (AppRestrictionDenylist.isKeyAllowed(key)) {
                    allowedKeys[key] = value
                }
            }
            if (allowedKeys.isNotEmpty()) {
                filteredDesired[pkg] = allowedKeys
            }
        }

        // Write-ahead persistence: record every package we are about to touch before issuing IPC.
        val writeAheadManaged = persistedManaged + lastManagedPackages + filteredDesired.keys
        if (writeAheadManaged != persistedManaged) {
            settingsRepository.updateDpcRestrictedPackages(writeAheadManaged)
        }

        val appliedPackages = linkedSetOf<String>()
        val retainedOnError = linkedSetOf<String>()
        for ((pkg, keyMap) in filteredDesired) {
            val desiredBundle = toBundle(keyMap)
            val currentBundle = bridge.getApplicationRestrictions(adminComponent, pkg)
            if (bundlesEqual(currentBundle, desiredBundle)) {
                appliedPackages.add(pkg)
            } else if (bridge.setApplicationRestrictions(adminComponent, pkg, desiredBundle)) {
                appliedPackages.add(pkg)
            } else if (!currentBundle.isEmpty || pkg in persistedManaged || pkg in lastManagedPackages) {
                retainedOnError.add(pkg)
            }
        }

        val stalePackages = writeAheadManaged - filteredDesired.keys
        val failedToClear = linkedSetOf<String>()
        for (pkg in stalePackages.sorted()) {
            if (!bridge.isPackageInstalled(pkg)) continue
            val currentBundle = bridge.getApplicationRestrictions(adminComponent, pkg)
            if (!currentBundle.isEmpty) {
                if (!bridge.setApplicationRestrictions(adminComponent, pkg, Bundle())) {
                    failedToClear.add(pkg)
                }
            }
        }

        val finalManaged = appliedPackages + retainedOnError + failedToClear
        lastManagedPackages = finalManaged
        if (finalManaged != writeAheadManaged) {
            settingsRepository.updateDpcRestrictedPackages(finalManaged)
        }
        return appliedPackages
    }

    suspend fun clearAll(settings: DryToastSettings, wasDeviceOwner: Boolean) {
        val configuredPackages = buildSet {
            addAll(settings.baseProfile.appRestrictions.keys)
            for (profile in settings.customProfiles) {
                addAll(profile.appRestrictions.keys)
            }
        }
        val packagesToClear = (lastManagedPackages + settings.dpcRestrictedPackages + configuredPackages)
            .filter { pkg ->
                pkg.isNotBlank() &&
                    pkg != selfPackageName &&
                    bridge.isPackageInstalled(pkg)
            }
            .sorted()

        if (wasDeviceOwner) {
            for (pkg in packagesToClear) {
                val current = bridge.getApplicationRestrictions(adminComponent, pkg)
                if (!current.isEmpty) {
                    bridge.setApplicationRestrictions(adminComponent, pkg, Bundle())
                }
            }
        }

        lastManagedPackages = emptySet()
        if (settings.dpcRestrictedPackages.isNotEmpty()) {
            settingsRepository.updateDpcRestrictedPackages(emptySet())
        }
    }

    companion object {
        internal fun toBundle(values: Map<String, ResolvedRestrictionValue>): Bundle = Bundle().apply {
            for ((key, value) in values) {
                when (value) {
                    is ResolvedRestrictionValue.Bool -> putBoolean(key, value.value)
                    is ResolvedRestrictionValue.IntVal -> putInt(key, value.value)
                    is ResolvedRestrictionValue.Str -> putString(key, value.value)
                    is ResolvedRestrictionValue.StrArray -> putStringArray(key, value.values.toTypedArray())
                }
            }
        }

        @Suppress("DEPRECATION")
        internal fun bundlesEqual(a: Bundle, b: Bundle): Boolean {
            if (a.size() != b.size()) return false
            for (key in a.keySet()) {
                if (!b.containsKey(key)) return false
                val valA = a.get(key)
                val valB = b.get(key)
                val equal = when {
                    valA is Array<*> && valB is Array<*> -> valA.contentEquals(valB)
                    else -> valA == valB
                }
                if (!equal) return false
            }
            return true
        }
    }
}
