package com.garan.drytoast.ui.launcher

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.os.Build
import android.telecom.TelecomManager

/**
 * Resolves the active default dialer package on the device to uphold Prime Invariant #2
 * (Universal Dialer AllowList Safety Invariant).
 */
object DialerPackageResolver {
    const val FALLBACK_DIALER_PACKAGE = "com.android.dialer"

    fun resolveDefaultDialerPackage(
        context: Context,
        telecomManager: TelecomManager? = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager,
        packageManager: PackageManager = context.packageManager,
    ): String {
        val telecomDialer = runCatching { telecomManager?.defaultDialerPackage }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
        if (telecomDialer != null) return telecomDialer

        val systemDialer = runCatching { telecomManager?.systemDialerPackage }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
        if (systemDialer != null) return systemDialer

        val dialIntent = Intent(Intent.ACTION_DIAL)

        val resolvedDialer = runCatching {
            val resolveInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.resolveActivity(
                    dialIntent,
                    PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong()),
                )
            } else {
                resolveActivityLegacy(packageManager, dialIntent)
            }
            resolveInfo?.activityInfo?.packageName
        }.getOrNull()?.takeIf { it.isNotBlank() && it != "android" }
        if (resolvedDialer != null) return resolvedDialer

        return FALLBACK_DIALER_PACKAGE
    }

    @Suppress("DEPRECATION")
    private fun resolveActivityLegacy(packageManager: PackageManager, intent: Intent): ResolveInfo? =
        packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
}
