package com.garan.drytoast.dpc

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import android.view.inputmethod.InputMethodManager

/**
 * Low-level bridge abstracting Android [DevicePolicyManager] and system-protection queries for Hardened Mode.
 * Allows deterministic unit testing of partial-failure arrays, dynamic system exemptions, and security
 * exceptions while delegating directly to platform services in production and Robolectric tests.
 */
interface DpcPolicyBridge {
    fun isDeviceOwnerApp(packageName: String): Boolean
    fun isPackageInstalled(packageName: String): Boolean = true
    fun isPackageSuspended(admin: ComponentName, packageName: String): Boolean = false
    fun resolveOsSuspendedPackages(admin: ComponentName): Set<String> = emptySet()
    fun resolveProtectedSystemPackages(): Set<String> = emptySet()
    fun setPackagesSuspended(admin: ComponentName, packageNames: Array<String>, suspended: Boolean): Array<String>
    fun getApplicationRestrictions(admin: ComponentName, packageName: String): Bundle = Bundle()
    fun setApplicationRestrictions(admin: ComponentName, packageName: String, settings: Bundle): Boolean = true
    fun setUninstallBlocked(admin: ComponentName, packageName: String, uninstallBlocked: Boolean)
    fun setUserControlDisabledPackages(admin: ComponentName, packages: List<String>)
    fun addUserRestriction(admin: ComponentName, key: String)
    fun clearUserRestriction(admin: ComponentName, key: String)
    fun setAutoTimeEnabled(admin: ComponentName, enabled: Boolean) {}
    fun addPersistentPreferredActivity(admin: ComponentName, filter: IntentFilter, activity: ComponentName)
    fun clearPackagePersistentPreferredActivities(admin: ComponentName, packageName: String)
    fun setBackupServiceEnabled(admin: ComponentName, enabled: Boolean)
    fun setOrganizationName(admin: ComponentName, title: CharSequence?)
    fun setShortSupportMessage(admin: ComponentName, message: CharSequence?)
    fun setDeviceOwnerLockScreenInfo(admin: ComponentName, info: CharSequence?)
    fun getPermissionGrantState(admin: ComponentName, packageName: String, permission: String): Int =
        DevicePolicyManager.PERMISSION_GRANT_STATE_DEFAULT
    fun setPermissionGrantState(
        admin: ComponentName,
        packageName: String,
        permission: String,
        grantState: Int,
    ): Boolean = true
    fun clearDeviceOwnerApp(packageName: String)
    fun removeActiveAdmin(admin: ComponentName) {}
}

internal class AndroidDpcPolicyBridge(context: Context) : DpcPolicyBridge {
    private val appContext: Context = context.applicationContext ?: context

    private val dpm: DevicePolicyManager?
        get() = appContext.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager

    override fun isDeviceOwnerApp(packageName: String): Boolean =
        runCatching { dpm?.isDeviceOwnerApp(packageName) == true }.getOrDefault(false)

    override fun isPackageInstalled(packageName: String): Boolean = runCatching {
        val pm = appContext.packageManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(packageName, 0)
        }
        true
    }.getOrDefault(false)

    override fun isPackageSuspended(admin: ComponentName, packageName: String): Boolean =
        runCatching { dpm?.isPackageSuspended(admin, packageName) == true }.getOrDefault(false)

    override fun resolveOsSuspendedPackages(admin: ComponentName): Set<String> = runCatching {
        val pm = appContext.packageManager
        val installed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.getInstalledApplications(0)
        }
        buildSet {
            for (appInfo in installed) {
                val pkg = appInfo.packageName?.takeIf { it.isNotBlank() } ?: continue
                if (pkg != appContext.packageName && isPackageSuspended(admin, pkg)) {
                    add(pkg)
                }
            }
        }
    }.getOrDefault(emptySet())

    override fun resolveProtectedSystemPackages(): Set<String> = buildSet {
        // 1. Active & enabled Input Methods (IMEs) so soft keyboards are never killed by BLOCK_ALL / GUARD_ALL
        runCatching {
            val imm = appContext.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.enabledInputMethodList?.forEach { info ->
                info.packageName?.takeIf { it.isNotBlank() }?.let(::add)
            }
        }
        runCatching {
            val resolver = appContext.contentResolver
            addAll(
                parseComponentPackageNames(
                    Settings.Secure.getString(resolver, Settings.Secure.DEFAULT_INPUT_METHOD),
                ),
            )
            // Android 14+ (targetSdk >= 34) rejects reading ENABLED_INPUT_METHODS with SecurityException;
            // InputMethodManager.enabledInputMethodList above already covers all API levels cleanly.
            if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.TIRAMISU) {
                addAll(
                    parseComponentPackageNames(
                        Settings.Secure.getString(resolver, Settings.Secure.ENABLED_INPUT_METHODS),
                    ),
                )
            }
        }

        // 2. Enabled Accessibility Services (e.g. TalkBack, Switch Access, Voice Access)
        runCatching {
            val am = appContext.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
            am?.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)?.forEach { info ->
                info.resolveInfo?.serviceInfo?.packageName?.takeIf { it.isNotBlank() }?.let(::add)
            }
        }
        runCatching {
            val resolver = appContext.contentResolver
            addAll(
                parseComponentPackageNames(
                    Settings.Secure.getString(resolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES),
                ),
            )
        }

        // 3. Active Device Administrators (protected by Android PackageManagerService)
        runCatching {
            dpm?.activeAdmins?.forEach { admin ->
                admin.packageName.takeIf { it.isNotBlank() }?.let(::add)
            }
        }

        // 4. Privileged /system Settings, Emergency Assistance, and Permission Controller handlers
        val privilegedSystemIntents = listOf(
            Intent(Settings.ACTION_SETTINGS),
            Intent("android.telephony.action.EMERGENCY_ASSISTANCE"),
            Intent("android.intent.action.MANAGE_APP_PERMISSIONS"),
        )
        for (sysIntent in privilegedSystemIntents) {
            runCatching {
                val pm = appContext.packageManager
                val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.queryIntentActivities(
                        sysIntent,
                        PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_SYSTEM_ONLY.toLong()),
                    )
                } else {
                    @Suppress("DEPRECATION")
                    pm.queryIntentActivities(sysIntent, PackageManager.MATCH_SYSTEM_ONLY)
                }
                val systemMask = ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP
                for (info in resolved) {
                    val appInfo = info.activityInfo?.applicationInfo ?: continue
                    if ((appInfo.flags and systemMask) != 0 && appInfo.packageName.isNotBlank()) {
                        add(appInfo.packageName)
                    }
                }
            }
        }
    }

    override fun setPackagesSuspended(
        admin: ComponentName,
        packageNames: Array<String>,
        suspended: Boolean,
    ): Array<String> = runCatching {
        dpm?.setPackagesSuspended(admin, packageNames, suspended) ?: packageNames
    }.getOrDefault(packageNames)

    override fun getApplicationRestrictions(admin: ComponentName, packageName: String): Bundle = runCatching {
        dpm?.getApplicationRestrictions(admin, packageName) ?: Bundle()
    }.getOrElse { Bundle() }

    override fun setApplicationRestrictions(admin: ComponentName, packageName: String, settings: Bundle): Boolean =
        runCatching {
            val manager = dpm ?: return false
            manager.setApplicationRestrictions(admin, packageName, settings)
            true
        }.getOrDefault(false)

    override fun setUninstallBlocked(admin: ComponentName, packageName: String, uninstallBlocked: Boolean) {
        runCatching { dpm?.setUninstallBlocked(admin, packageName, uninstallBlocked) }
    }

    override fun setUserControlDisabledPackages(admin: ComponentName, packages: List<String>) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching { dpm?.setUserControlDisabledPackages(admin, packages) }
        }
    }

    override fun addUserRestriction(admin: ComponentName, key: String) {
        runCatching { dpm?.addUserRestriction(admin, key) }
    }

    override fun clearUserRestriction(admin: ComponentName, key: String) {
        runCatching { dpm?.clearUserRestriction(admin, key) }
    }

    override fun setAutoTimeEnabled(admin: ComponentName, enabled: Boolean) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                dpm?.setAutoTimeEnabled(admin, enabled)
            } else {
                @Suppress("DEPRECATION")
                dpm?.setAutoTimeRequired(admin, enabled)
            }
        }
    }

    override fun addPersistentPreferredActivity(admin: ComponentName, filter: IntentFilter, activity: ComponentName) {
        runCatching { dpm?.addPersistentPreferredActivity(admin, filter, activity) }
    }

    override fun clearPackagePersistentPreferredActivities(admin: ComponentName, packageName: String) {
        runCatching { dpm?.clearPackagePersistentPreferredActivities(admin, packageName) }
    }

    override fun setBackupServiceEnabled(admin: ComponentName, enabled: Boolean) {
        runCatching { dpm?.setBackupServiceEnabled(admin, enabled) }
    }

    override fun setOrganizationName(admin: ComponentName, title: CharSequence?) {
        runCatching { dpm?.setOrganizationName(admin, title) }
    }

    override fun setShortSupportMessage(admin: ComponentName, message: CharSequence?) {
        runCatching { dpm?.setShortSupportMessage(admin, message) }
    }

    override fun setDeviceOwnerLockScreenInfo(admin: ComponentName, info: CharSequence?) {
        runCatching { dpm?.setDeviceOwnerLockScreenInfo(admin, info) }
    }

    override fun getPermissionGrantState(admin: ComponentName, packageName: String, permission: String): Int =
        runCatching {
            dpm?.getPermissionGrantState(admin, packageName, permission)
                ?: DevicePolicyManager.PERMISSION_GRANT_STATE_DEFAULT
        }.getOrDefault(DevicePolicyManager.PERMISSION_GRANT_STATE_DEFAULT)

    override fun setPermissionGrantState(
        admin: ComponentName,
        packageName: String,
        permission: String,
        grantState: Int,
    ): Boolean = runCatching {
        dpm?.setPermissionGrantState(admin, packageName, permission, grantState) == true
    }.getOrDefault(false)

    @Suppress("DEPRECATION")
    override fun clearDeviceOwnerApp(packageName: String) {
        runCatching { dpm?.clearDeviceOwnerApp(packageName) }
    }

    override fun removeActiveAdmin(admin: ComponentName) {
        runCatching { dpm?.removeActiveAdmin(admin) }
    }

    companion object {
        /**
         * Parses package names out of colon-separated `ComponentName` `Settings.Secure` strings
         * (including `ENABLED_INPUT_METHODS` entries carrying `;subtypeHashCode` suffixes).
         */
        internal fun parseComponentPackageNames(rawSetting: String?): Set<String> {
            if (rawSetting.isNullOrBlank()) return emptySet()
            return buildSet {
                for (entry in rawSetting.split(':')) {
                    val componentToken = entry.substringBefore(';').trim()
                    if (componentToken.isEmpty()) continue
                    val pkg = ComponentName.unflattenFromString(componentToken)?.packageName?.trim()
                    if (!pkg.isNullOrEmpty()) {
                        add(pkg)
                    }
                }
            }
        }
    }
}
