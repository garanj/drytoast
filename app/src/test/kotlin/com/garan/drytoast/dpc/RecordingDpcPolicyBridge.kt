package com.garan.drytoast.dpc

import android.content.ComponentName
import android.content.IntentFilter

internal data class SuspendCall(val packages: List<String>, val suspended: Boolean)

internal class RecordingDpcPolicyBridge(var isDeviceOwner: Boolean) : DpcPolicyBridge {
    var packagesRefusedToSuspend: Set<String> = emptySet()
    val uninstalledPackages = mutableSetOf<String>()
    val currentlySuspendedInOs = mutableSetOf<String>()
    val suspendCalls = mutableListOf<SuspendCall>()
    val uninstallBlockedCalls = mutableListOf<Pair<String, Boolean>>()
    val userControlDisabledCalls = mutableListOf<List<String>>()
    val addedUserRestrictions = mutableListOf<String>()
    val clearedUserRestrictions = mutableListOf<String>()
    var persistentHomeAddedCalls = 0
    val persistentHomeClearedPackages = mutableListOf<String>()
    val backupServiceEnabledCalls = mutableListOf<Boolean>()
    val organizationNameCalls = mutableListOf<CharSequence?>()
    val shortSupportMessageCalls = mutableListOf<CharSequence?>()
    val lockScreenInfoCalls = mutableListOf<CharSequence?>()
    val clearedDeviceOwnerPackages = mutableListOf<String>()

    fun simulateUninstall(packageName: String) {
        uninstalledPackages.add(packageName)
        currentlySuspendedInOs.remove(packageName)
    }

    fun simulateReinstall(packageName: String) {
        uninstalledPackages.remove(packageName)
        currentlySuspendedInOs.remove(packageName)
    }

    override fun isDeviceOwnerApp(packageName: String): Boolean = isDeviceOwner

    override fun isPackageInstalled(packageName: String): Boolean = packageName !in uninstalledPackages

    override fun isPackageSuspended(admin: ComponentName, packageName: String): Boolean =
        packageName !in uninstalledPackages && packageName in currentlySuspendedInOs

    override fun setPackagesSuspended(
        admin: ComponentName,
        packageNames: Array<String>,
        suspended: Boolean,
    ): Array<String> {
        suspendCalls.add(SuspendCall(packageNames.toList(), suspended))
        val failed = packageNames.filter { pkg ->
            pkg in uninstalledPackages || (suspended && pkg in packagesRefusedToSuspend)
        }.toSet()
        for (pkg in packageNames) {
            if (pkg !in failed) {
                if (suspended) currentlySuspendedInOs.add(pkg) else currentlySuspendedInOs.remove(pkg)
            }
        }
        return failed.toTypedArray()
    }

    override fun setUninstallBlocked(admin: ComponentName, packageName: String, uninstallBlocked: Boolean) {
        uninstallBlockedCalls.add(packageName to uninstallBlocked)
    }

    override fun setUserControlDisabledPackages(admin: ComponentName, packages: List<String>) {
        userControlDisabledCalls.add(packages)
    }

    override fun addUserRestriction(admin: ComponentName, key: String) {
        addedUserRestrictions.add(key)
    }

    override fun clearUserRestriction(admin: ComponentName, key: String) {
        clearedUserRestrictions.add(key)
    }

    override fun addPersistentPreferredActivity(admin: ComponentName, filter: IntentFilter, activity: ComponentName) {
        persistentHomeAddedCalls++
    }

    override fun clearPackagePersistentPreferredActivities(admin: ComponentName, packageName: String) {
        persistentHomeClearedPackages.add(packageName)
    }

    override fun setBackupServiceEnabled(admin: ComponentName, enabled: Boolean) {
        backupServiceEnabledCalls.add(enabled)
    }

    override fun setOrganizationName(admin: ComponentName, title: CharSequence?) {
        organizationNameCalls.add(title)
    }

    override fun setShortSupportMessage(admin: ComponentName, message: CharSequence?) {
        shortSupportMessageCalls.add(message)
    }

    override fun setDeviceOwnerLockScreenInfo(admin: ComponentName, info: CharSequence?) {
        lockScreenInfoCalls.add(info)
    }

    override fun clearDeviceOwnerApp(packageName: String) {
        clearedDeviceOwnerPackages.add(packageName)
        isDeviceOwner = false
    }
}
