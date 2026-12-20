package com.garan.drytoast.core.model

/**
 * Runtime-only persistence state for the discreet, one-shot Day-7 Home footer rating callout.
 *
 * Excluded from [StagedSettingsSnapshot] and configuration backups, and bypasses Settings Lock
 * and Reboot-to-Apply so tracking active launcher days never triggers pending-reboot banners.
 */
data class RatingPromptState(
    val lastActiveEpochDay: Long = NO_EPOCH_DAY,
    val activeLauncherDays: Int = 0,
    val shownDays: Int = 0,
    val lastShownEpochDay: Long = NO_EPOCH_DAY,
    val permanentlyDone: Boolean = false,
) {
    companion object {
        const val NO_EPOCH_DAY: Long = -1L
    }
}

/**
 * Pure-Kotlin state machine governing the Day-7 Home footer rating callout.
 *
 * Rules:
 * - Only active for Google Play installs while Dry Toast holds `ROLE_HOME`.
 * - Tracks `activeLauncherDays` monotonically (`todayEpochDay > lastActiveEpochDay`) so timezone
 *   crossings or backward clock adjustments never double-count.
 * - Hybrid Day-7 eligibility captures both fresh installs (`activeLauncherDays >= 7`) and
 *   existing pre-update users (`activeLauncherDays >= 2 && installedDaysAgo >= 7`).
 * - Defers cleanly behind the Day-0 `HomeNextStepCallout` without burning its 3-day budget.
 * - Permanently retires on the 4th distinct shown day, on tapping Rate, or on dismissing (`×`).
 * - Rotates deadpan footer copy once per calendar day (`floorMod(todayEpochDay, 4)`).
 */
object RatingPromptReducer {

    const val MIN_FRESH_ACTIVE_DAYS: Int = 7
    const val MIN_EXISTING_ACTIVE_DAYS: Int = 2
    const val MIN_EXISTING_INSTALL_AGE_DAYS: Long = 7L
    const val MAX_SHOWN_DAYS: Int = 3
    const val COPY_VARIANT_COUNT: Int = 4

    fun isEligible(
        state: RatingPromptState,
        installedDaysAgo: Long,
        isPlayStoreInstall: Boolean,
        isDefaultHome: Boolean,
    ): Boolean {
        if (state.permanentlyDone || !isPlayStoreInstall || !isDefaultHome) return false
        return state.activeLauncherDays >= MIN_FRESH_ACTIVE_DAYS ||
            (state.activeLauncherDays >= MIN_EXISTING_ACTIVE_DAYS && installedDaysAgo >= MIN_EXISTING_INSTALL_AGE_DAYS)
    }

    /**
     * Advances [state] on Home screen resume for [todayEpochDay].
     *
     * Returns the exact same [state] reference when no mutation is needed so callers can skip
     * DataStore writes cleanly.
     */
    fun onHomeResume(
        state: RatingPromptState,
        todayEpochDay: Long,
        installedDaysAgo: Long,
        isPlayStoreInstall: Boolean,
        isDefaultHome: Boolean,
        isSetupPromptActive: Boolean,
    ): RatingPromptState {
        if (state.permanentlyDone || !isPlayStoreInstall || !isDefaultHome) return state

        var next = state
        if (todayEpochDay > next.lastActiveEpochDay) {
            next = next.copy(
                lastActiveEpochDay = todayEpochDay,
                activeLauncherDays = next.activeLauncherDays + 1,
            )
        }

        if (!isSetupPromptActive &&
            isEligible(
                state = next,
                installedDaysAgo = installedDaysAgo,
                isPlayStoreInstall = true,
                isDefaultHome = true,
            ) &&
            todayEpochDay > next.lastShownEpochDay
        ) {
            val nextShownDays = next.shownDays + 1
            next = if (nextShownDays > MAX_SHOWN_DAYS) {
                next.copy(
                    shownDays = nextShownDays,
                    lastShownEpochDay = todayEpochDay,
                    permanentlyDone = true,
                )
            } else {
                next.copy(
                    shownDays = nextShownDays,
                    lastShownEpochDay = todayEpochDay,
                )
            }
        }
        return next
    }

    /**
     * Pure UI display predicate evaluated when rendering the ambient Home footer.
     */
    fun shouldShow(
        state: RatingPromptState,
        installedDaysAgo: Long,
        isPlayStoreInstall: Boolean,
        isDefaultHome: Boolean,
        isSetupPromptActive: Boolean,
    ): Boolean {
        if (isSetupPromptActive) return false
        if (!isEligible(state, installedDaysAgo, isPlayStoreInstall, isDefaultHome)) return false
        return state.shownDays in 1..MAX_SHOWN_DAYS
    }

    /**
     * Permanently retires the prompt (invoked on Rate tap or `×` dismiss).
     */
    fun markDone(state: RatingPromptState): RatingPromptState =
        if (state.permanentlyDone) state else state.copy(permanentlyDone = true)

    /**
     * Deterministic daily copy index in `0 until COPY_VARIANT_COUNT`, unbroken across all users so
     * zero-telemetry Play Console rating timestamps double as a free copy-performance signal.
     */
    fun copyVariantIndex(todayEpochDay: Long): Int = Math.floorMod(todayEpochDay, COPY_VARIANT_COUNT.toLong()).toInt()
}
