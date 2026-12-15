package com.garan.drytoast

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import com.garan.drytoast.ui.onboarding.ONBOARDING_PAGE_COUNT

/**
 * Debug-only deep-link parser for re-entering the onboarding flow during manual testing without
 * reinstalling Dry Toast (`drytoast://debug/onboarding?page=3&resetPrompt=true`).
 *
 * Excluded from `release` builds both at the manifest level (`src/debug/AndroidManifest.xml`) and
 * at compile time (`src/release` no-op stub).
 */
internal object DebugOnboardingDeepLink {

    private const val EXTRA_CONSUMED = "com.garan.drytoast.extra.DEBUG_ONBOARDING_CONSUMED"

    fun parseAndConsume(context: Context, intent: Intent?): DebugOnboardingRequest? {
        if (intent == null) return null
        val isDebuggable = (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        if (!isDebuggable) return null
        if (intent.action != Intent.ACTION_VIEW) return null
        if (intent.getBooleanExtra(EXTRA_CONSUMED, false)) return null
        val uri = intent.data ?: return null
        if (uri.scheme != "drytoast" || uri.host != "debug" || uri.path != "/onboarding") {
            return null
        }

        intent.putExtra(EXTRA_CONSUMED, true)
        val rawPage = uri.getQueryParameter("page")?.toIntOrNull() ?: 0
        val clampedPage = rawPage.coerceIn(0, ONBOARDING_PAGE_COUNT - 1)
        val rawReset = uri.getQueryParameter("resetPrompt")?.trim()?.lowercase()
        val resetPrompt = rawReset == "true" || rawReset == "1"
        return DebugOnboardingRequest(
            initialPage = clampedPage,
            resetPrompt = resetPrompt,
        )
    }
}
