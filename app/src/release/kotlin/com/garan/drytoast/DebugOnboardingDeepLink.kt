package com.garan.drytoast

import android.content.Context
import android.content.Intent

/**
 * Release no-op stub ensuring `drytoast://debug/onboarding` has zero runtime surface in production.
 */
internal object DebugOnboardingDeepLink {
    @Suppress("UNUSED_PARAMETER")
    fun parseAndConsume(context: Context, intent: Intent?): DebugOnboardingRequest? = null
}
