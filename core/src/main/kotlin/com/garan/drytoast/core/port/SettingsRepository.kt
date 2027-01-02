package com.garan.drytoast.core.port

import com.garan.drytoast.core.model.AppAssignment
import com.garan.drytoast.core.model.BaseProfileSettings
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.CustomProfile
import com.garan.drytoast.core.model.DryToastSettings
import com.garan.drytoast.core.model.GeneralSettings
import com.garan.drytoast.core.model.InstalledApp
import com.garan.drytoast.core.model.NfcDailyUsage
import com.garan.drytoast.core.model.NfcLatchState
import com.garan.drytoast.core.model.RatingPromptState
import com.garan.drytoast.core.model.SavedTrigger
import com.garan.drytoast.core.model.SavedUrlList
import com.garan.drytoast.core.model.StagedSettingsSnapshot
import com.garan.drytoast.core.model.ThemeMode
import com.garan.drytoast.core.onboarding.StarterProfileLabels
import com.garan.drytoast.core.settings.SettingsNormalizer
import kotlinx.coroutines.flow.Flow

/**
 * Port for observing and persisting user settings, base app assignments, quick actions,
 * reusable triggers, and custom profiles.
 */
interface SettingsRepository {

    /**
     * In-memory runtime flag indicating that the user is currently inside an already-open unlocked
     * Settings UI session, deferring derived active-latch Settings Lock enforcement until they leave
     * Settings, background the host activity, or turn the screen off. Never persisted to disk.
     */
    val isSettingsSessionGraceActive: Boolean
        get() = false

    /**
     * Updates [isSettingsSessionGraceActive] in memory.
     */
    fun setSettingsSessionGraceActive(active: Boolean) {}

    /**
     * Emits the latest [DryToastSettings] whenever any preference or assignment updates.
     */
    fun observeSettings(): Flow<DryToastSettings>

    /**
     * Reads the current snapshot of [DryToastSettings].
     */
    suspend fun getSettings(): DryToastSettings

    /**
     * Updates the [GeneralSettings].
     */
    suspend fun updateGeneralSettings(general: GeneralSettings)

    /**
     * Atomically reads and updates the editable [GeneralSettings] inside the backing store's
     * serialization lock so concurrent toggles never overwrite one another.
     */
    suspend fun transformGeneralSettings(transform: (GeneralSettings) -> GeneralSettings) {
        val current = getSettings().editableSnapshot.general
        val updated = transform(current)
        if (updated != current) {
            updateGeneralSettings(updated)
        }
    }

    /**
     * Updates the [BaseProfileSettings] (friction preferences, quick actions, and app assignments).
     */
    suspend fun updateBaseProfile(baseProfile: BaseProfileSettings)

    /**
     * Atomically reads and updates the editable [BaseProfileSettings] inside the backing store's
     * serialization lock so rapid toggles, quick-action edits, and app assignments never clobber.
     */
    suspend fun transformBaseProfile(transform: (BaseProfileSettings) -> BaseProfileSettings) {
        val current = getSettings().editableSnapshot.baseProfile
        val updated = transform(current)
        if (updated != current) {
            updateBaseProfile(updated)
        }
    }

    /**
     * Atomically shifts the Quick Action matching [quickActionKey] by [offset] slots inside the
     * backing store's serialization lock (no-op if missing, out-of-bounds, or Settings is locked).
     */
    suspend fun moveQuickAction(quickActionKey: String, offset: Int) {
        transformBaseProfile { current ->
            current.withQuickActionMoved(quickActionKey, offset)
        }
    }

    /**
     * Atomically replaces the ordered Quick Actions list with [quickActions] after deduplicating
     * and clamping to [BaseProfileSettings.MAX_QUICK_ACTIONS].
     */
    suspend fun setQuickActions(quickActions: List<InstalledApp>) {
        transformBaseProfile { current ->
            val normalized = SettingsNormalizer.normalizeQuickActions(quickActions)
            if (normalized == current.quickActions) {
                current
            } else {
                current.copy(quickActions = normalized)
            }
        }
    }

    /**
     * Atomically updates or clears a single [component]'s [AppAssignment] on the Base Profile,
     * optionally pruning [supersededComponents] (such as an orphaned launcher activity key from an
     * older version of the same installed package) in the same transaction.
     */
    suspend fun updateBaseAppAssignment(
        component: ComponentKey,
        assignment: AppAssignment?,
        supersededComponents: Set<ComponentKey> = emptySet(),
    ) {
        transformBaseProfile { current ->
            val cleaned = if (supersededComponents.isEmpty()) {
                current.appAssignments
            } else {
                current.appAssignments - supersededComponents
            }
            val updatedAssignments = if (assignment == null) {
                cleaned - component
            } else {
                cleaned + (component to assignment)
            }
            if (updatedAssignments == current.appAssignments) {
                current
            } else {
                current.copy(appAssignments = updatedAssignments)
            }
        }
    }

    /**
     * Sets whether the first-run onboarding hint has been displayed.
     */
    suspend fun setHasSeenFirstRunHint(hasSeen: Boolean)

    /**
     * Sets whether the first-run onboarding wizard has been completed, optionally stamping
     * [completedAtEpochMillis] on initial completion so Day-0 setup callouts expire after 72h
     * without retroactively prompting upgrading existing users.
     */
    suspend fun setHasCompletedOnboarding(completed: Boolean, completedAtEpochMillis: Long? = null) {
        setHasCompletedOnboarding(completed)
    }

    /**
     * Legacy single-arg overload delegating to [setHasCompletedOnboarding] with `null` timestamp.
     */
    suspend fun setHasCompletedOnboarding(completed: Boolean) {}

    /**
     * Permanently records dismissal of the Home Day-0 setup callout slot.
     */
    suspend fun setHasDismissedHomeSetupPrompt(dismissed: Boolean) {}

    /**
     * Resets the Day-0 Home setup callout dismissal and 72-hour window starting at [nowEpochMillis]
     * (used for debug re-entry testing).
     */
    suspend fun resetHomeSetupPromptWindow(nowEpochMillis: Long) {}

    /**
     * Updates the visual [ThemeMode]. Takes effect immediately on live settings even when
     * [GeneralSettings.requireRebootForSettingsChange] is active, while still respecting
     * [DryToastSettings.isSettingsLocked].
     */
    suspend fun setThemeMode(themeMode: ThemeMode) {
        transformGeneralSettings { it.copy(themeMode = themeMode) }
    }

    /**
     * Prunes uninstalled app packages from Home Quick Action slots (both live and staged shadow)
     * without deleting access rules (`appAssignments`) or disabling `CustomProfile`s, ensuring
     * uninstalling and reinstalling an app can never bypass Block or Guard policies.
     */
    suspend fun removeApps(keys: Set<ComponentKey>)

    /**
     * Updates the full ordered list of [CustomProfile]s.
     */
    suspend fun updateCustomProfiles(profiles: List<CustomProfile>)

    /**
     * Atomically seeds the three disabled-by-default Day-0 starter profiles and their reusable
     * triggers if both `customProfiles` and `savedTriggers` are currently empty (no-op otherwise).
     */
    suspend fun seedStarterProfilesIfEmpty(labels: StarterProfileLabels = StarterProfileLabels()) {}

    /**
     * Adds or updates a single [CustomProfile].
     */
    suspend fun saveCustomProfile(profile: CustomProfile)

    /**
     * Atomically transforms an existing [CustomProfile] matching [profileId] inside the backing
     * store's serialization lock (no-op if no profile with [profileId] exists).
     */
    suspend fun transformCustomProfile(profileId: String, transform: (CustomProfile) -> CustomProfile) {
        val existing = getSettings().editableSnapshot.customProfiles.firstOrNull { it.id == profileId } ?: return
        val updated = transform(existing)
        if (updated != existing) {
            saveCustomProfile(updated)
        }
    }

    /**
     * Atomically updates or clears a single [component]'s [AppAssignment] override on [profileId],
     * optionally pruning [supersededComponents] in the same transaction.
     */
    suspend fun updateCustomProfileAppAssignment(
        profileId: String,
        component: ComponentKey,
        assignment: AppAssignment?,
        supersededComponents: Set<ComponentKey> = emptySet(),
    ) {
        transformCustomProfile(profileId) { profile ->
            val cleaned = if (supersededComponents.isEmpty()) {
                profile.appAssignments
            } else {
                profile.appAssignments - supersededComponents
            }
            val updatedAssignments = if (assignment == null) {
                cleaned - component
            } else {
                cleaned + (component to assignment)
            }
            if (updatedAssignments == profile.appAssignments) {
                profile
            } else {
                profile.copy(appAssignments = updatedAssignments)
            }
        }
    }

    /**
     * Deletes a [CustomProfile] by its ID.
     */
    suspend fun deleteCustomProfile(profileId: String)

    /**
     * Adds or updates a reusable [SavedTrigger].
     */
    suspend fun saveTrigger(trigger: SavedTrigger) {}

    /**
     * Deletes a reusable [SavedTrigger] by its ID, stripping it from all profile activation rules
     * and disabling any profile left with zero triggers.
     */
    suspend fun deleteTrigger(triggerId: String) {}

    /**
     * Inserts or updates a reusable named [SavedUrlList] for Managed App Restrictions.
     */
    suspend fun saveUrlList(list: SavedUrlList) {}

    /**
     * Atomically deletes [urlListId] and strips every reference to it from Base defaults and all
     * CustomProfiles (D5: empty non-blockAll refs revert to Inherit / Not set).
     */
    suspend fun deleteUrlList(urlListId: String) {}

    /**
     * Persists the active NFC trigger latch states ([NfcLatchState] keyed by [SavedTrigger.id])
     * and optional daily usage counters ([NfcDailyUsage] keyed by [SavedTrigger.id]).
     */
    suspend fun updateNfcLatches(latches: Map<String, NfcLatchState>, dailyUsage: Map<String, NfcDailyUsage>? = null) {}

    /**
     * Persists active NFC trigger latch states, optional daily usage counters, and optional
     * handled `Auto-lock` cycle slot keys (`"YYYY-MM-DDTHH:mm"` keyed by [SavedTrigger.id]).
     */
    suspend fun updateNfcLatches(
        latches: Map<String, NfcLatchState>,
        dailyUsage: Map<String, NfcDailyUsage>?,
        autoLockHandledCycles: Map<String, String>?,
    ) {
        updateNfcLatches(latches, dailyUsage)
    }

    /**
     * Discards any staged shadow settings awaiting a reboot, reverting the editable configuration
     * back to the currently active live settings.
     */
    suspend fun discardPendingChanges() {}

    /**
     * Promotes any staged shadow settings to the active live settings upon device reboot.
     * Returns `true` if pending shadow settings were promoted.
     */
    suspend fun promotePendingSettingsOnBoot(): Boolean = false

    /**
     * Locks or unlocks all user configuration changes (controlled via ADB broadcast).
     * While locked, all user configuration mutations to both live and shadow settings are rejected.
     */
    suspend fun setSettingsLocked(locked: Boolean) {}

    /**
     * Persists the set of package names currently suspended at the OS level by Dry Toast's
     * Hardened Mode (Device Owner) controller so they can be unsuspended across process restarts.
     */
    suspend fun updateDpcSuspendedPackages(packages: Set<String>) {}

    /**
     * Persists the set of package names currently holding Dry Toast-managed App Restrictions
     * (runtime-only; intentionally bypasses Settings Lock and Reboot-to-Apply).
     */
    suspend fun updateDpcRestrictedPackages(packages: Set<String>) {}

    /**
     * Atomically updates runtime-only [RatingPromptState] (active launcher days, shown days, and
     * permanent dismissal), bypassing Settings Lock and Reboot-to-Apply.
     */
    suspend fun transformRatingPromptState(transform: (RatingPromptState) -> RatingPromptState) {}

    /**
     * Persists or clears the active NFC Break-Glass expiry timestamp ([untilEpochMillis]).
     * This is runtime session state and intentionally bypasses Settings Lock and Reboot-to-Apply
     * so tapping the registered physical Break-Glass card always works immediately.
     */
    suspend fun updateBreakGlassUntil(untilEpochMillis: Long?) {}

    /**
     * Atomically replaces the user-configurable settings (`general`, `baseProfile`,
     * `customProfiles`, `savedTriggers`) with [snapshot], preserving runtime-only flags
     * (`hasSeenFirstRunHint`, `hasCompletedOnboarding`, `isSettingsLocked`,
     * `breakGlassUntilEpochMillis`, `dpcSuspendedPackages`).
     *
     * Respects Settings Lock (returns `false` without mutating when locked) and
     * Reboot-to-Apply (stages into `stagedShadow` when active on live settings).
     *
     * @return `true` if the configuration was applied or staged, `false` if rejected (e.g. Settings Lock active).
     */
    suspend fun importConfiguration(snapshot: StagedSettingsSnapshot): Boolean = false
}
