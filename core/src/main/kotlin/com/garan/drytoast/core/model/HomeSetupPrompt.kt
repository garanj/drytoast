package com.garan.drytoast.core.model

/**
 * Quiet, single-slot Day-0 calibration prompt surfaced on the ambient Home canvas for fresh installs.
 */
enum class HomeSetupPromptKind {
    PIN_DAILY_TOOLS,
    SET_UP_FOCUS_PROFILE,
}

/**
 * Pure domain resolver deciding whether a Day-0 setup callout should be shown on the Home canvas.
 *
 * Anti-annoyance invariants:
 * - Never shown before onboarding completes.
 * - Never shown to upgrading existing users (`onboardingCompletedAtEpochMillis == null`).
 * - Permanently silenced across all prompt states when the user taps `×` once
 *   (`hasDismissedHomeSetupPrompt == true`).
 * - Auto-retires permanently 72 hours after onboarding completion.
 * - Hidden whenever Settings Lock or Hardened (Device Owner) mode is active.
 */
object HomeSetupPromptResolver {

    const val HOME_SETUP_PROMPT_WINDOW_MILLIS: Long = 72L * 60L * 60L * 1_000L

    fun resolve(
        settings: DryToastSettings,
        isHardenedModeActive: Boolean,
        nowEpochMillis: Long,
    ): HomeSetupPromptKind? {
        val general = settings.general
        if (!general.hasCompletedOnboarding || general.hasDismissedHomeSetupPrompt) {
            return null
        }
        val completedAt = general.onboardingCompletedAtEpochMillis ?: return null
        if (completedAt <= 0L || nowEpochMillis - completedAt >= HOME_SETUP_PROMPT_WINDOW_MILLIS) {
            return null
        }
        if (settings.isEffectivelySettingsLocked(nowEpochMillis) || isHardenedModeActive) {
            return null
        }

        val editable = settings.editableSnapshot
        return when {
            editable.baseProfile.quickActions.isEmpty() -> HomeSetupPromptKind.PIN_DAILY_TOOLS
            editable.customProfiles.none { it.enabled } -> HomeSetupPromptKind.SET_UP_FOCUS_PROFILE
            else -> null
        }
    }
}
