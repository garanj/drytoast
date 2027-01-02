package com.garan.drytoast.ui.launcher

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build

/**
 * Standard-mode Intent Gatekeeper for implicit external intents (`ACTION_VIEW`, `ACTION_SENDTO`)
 * launched from Dry Toast surfaces (Help sheet docs, Feedback email, Geo map preview).
 *
 * Ensures an active profile blocking a browser, email client, or map app cannot be bypassed via
 * side-door external intents when Hardened Mode OS package suspension is not active.
 */
object ExternalIntentGatekeeper {

    fun isExternalIntentAllowed(
        context: Context,
        intent: Intent,
        packageManager: PackageManager = context.packageManager,
        isPackageBlocked: (String) -> Boolean,
    ): Boolean {
        val defaultPkg = resolveDefaultHandlerPackage(packageManager, intent) ?: return true
        if (defaultPkg != SYSTEM_RESOLVER_PACKAGE) {
            return !isPackageBlocked(defaultPkg)
        }
        val candidates = resolveAllHandlerPackages(packageManager, intent)
        if (candidates.isEmpty()) return true
        return candidates.any { pkg -> !isPackageBlocked(pkg) }
    }

    fun launchIfAllowed(
        context: Context,
        intent: Intent,
        isPackageBlocked: (String) -> Boolean,
        onBlocked: () -> Unit = {},
        starter: (Intent) -> Boolean = { runCatching { context.startActivity(it) }.isSuccess },
    ): ExternalLaunchOutcome {
        if (!isExternalIntentAllowed(context, intent, isPackageBlocked = isPackageBlocked)) {
            onBlocked()
            return ExternalLaunchOutcome.BLOCKED_BY_PROFILE
        }
        return if (starter(intent)) {
            ExternalLaunchOutcome.LAUNCHED
        } else {
            ExternalLaunchOutcome.NO_HANDLER
        }
    }

    private fun resolveDefaultHandlerPackage(pm: PackageManager, intent: Intent): String? = runCatching {
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.resolveActivity(
                intent,
                PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong()),
            )
        } else {
            @Suppress("DEPRECATION")
            pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
        }
        info?.activityInfo?.packageName?.takeIf { it.isNotBlank() }
    }.getOrNull()

    private fun resolveAllHandlerPackages(pm: PackageManager, intent: Intent): Set<String> = runCatching {
        val infos = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(intent, 0)
        }
        infos.mapNotNullTo(LinkedHashSet()) { info ->
            info.activityInfo?.packageName?.takeIf { it.isNotBlank() && it != SYSTEM_RESOLVER_PACKAGE }
        }
    }.getOrDefault(emptySet())

    private const val SYSTEM_RESOLVER_PACKAGE = "android"
}

enum class ExternalLaunchOutcome {
    LAUNCHED,
    BLOCKED_BY_PROFILE,
    NO_HANDLER,
}
