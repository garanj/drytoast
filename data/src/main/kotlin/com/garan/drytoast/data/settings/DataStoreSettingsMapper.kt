package com.garan.drytoast.data.settings

import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.garan.drytoast.core.model.AppAssignment
import com.garan.drytoast.core.model.BarcodeScanButtonVisibility
import com.garan.drytoast.core.model.BaseProfileSettings
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.CustomProfile
import com.garan.drytoast.core.model.DryToastSettings
import com.garan.drytoast.core.model.FrictionChoice
import com.garan.drytoast.core.model.GeneralSettings
import com.garan.drytoast.core.model.HomeTextAlignment
import com.garan.drytoast.core.model.HomeTextScale
import com.garan.drytoast.core.model.HomeTextWeight
import com.garan.drytoast.core.model.HomeTypeface
import com.garan.drytoast.core.model.HomeVerticalAnchor
import com.garan.drytoast.core.model.InstalledApp
import com.garan.drytoast.core.model.NfcDailyUsage
import com.garan.drytoast.core.model.NfcLatchState
import com.garan.drytoast.core.model.RatingPromptState
import com.garan.drytoast.core.model.RestrictionValue
import com.garan.drytoast.core.model.SavedTrigger
import com.garan.drytoast.core.model.SavedUrlList
import com.garan.drytoast.core.model.StagedSettingsSnapshot
import com.garan.drytoast.core.model.ThemeMode
import com.garan.drytoast.core.model.ThemeTint
import com.garan.drytoast.core.restrictions.RestrictionsJson
import com.garan.drytoast.core.settings.PersistedSettingsState
import com.garan.drytoast.core.settings.SettingsNormalizer

/**
 * Preferences DataStore key schema and wire-format mapper for [PersistedSettingsState].
 *
 * Preserves 100% backward-compatible v0.1–v0.3 preference key names and JSON payload schemas
 * (via [DataStoreSettingsJsonCodec]) while delegating all normalization, clamping, and
 * inline-trigger migration to [SettingsNormalizer].
 */
internal object SettingsPreferenceKeys {
    val SHOW_UNLOCKS = booleanPreferencesKey("show_unlocks")
    val SHOW_REST = booleanPreferencesKey("show_rest")
    val SHOW_DIALER_ICON = booleanPreferencesKey("show_dialer_icon")
    val SHOW_HELP_ICON = booleanPreferencesKey("show_help_icon")
    val SHOW_SETTINGS_ICON = booleanPreferencesKey("show_settings_icon")
    val SHOW_APP_SHORTCUTS_IN_SEARCH = booleanPreferencesKey("show_app_shortcuts_in_search")
    val REQUIRE_FULL_TYPING = booleanPreferencesKey("require_full_typing")
    val REQUIRE_REBOOT = booleanPreferencesKey("require_reboot_for_settings_change")
    val HAS_SEEN_FIRST_RUN_HINT = booleanPreferencesKey("has_seen_first_run_hint")
    val HAS_COMPLETED_ONBOARDING = booleanPreferencesKey("has_completed_onboarding")
    val ONBOARDING_COMPLETED_AT_EPOCH_MILLIS = longPreferencesKey("onboarding_completed_at_epoch_millis")
    val HAS_DISMISSED_HOME_SETUP_PROMPT = booleanPreferencesKey("has_dismissed_home_setup_prompt")
    val GUARDED_SESSION_GRACE_MINUTES = intPreferencesKey("guarded_session_grace_minutes")
    val BLOCK_NEW_APP_INSTALLS = booleanPreferencesKey("block_new_app_installs")
    val HARDENED_OWNER_NAME = stringPreferencesKey("hardened_owner_name")
    val HARDENED_LOCK_SCREEN_INFO = stringPreferencesKey("hardened_lock_screen_info")
    val BREAK_GLASS_TAG_UID = stringPreferencesKey("break_glass_tag_uid")
    val BREAK_GLASS_BARCODE_TAG = stringPreferencesKey("break_glass_barcode_tag")
    val BREAK_GLASS_DURATION_MINUTES = intPreferencesKey("break_glass_duration_minutes")
    val BARCODE_SCAN_BUTTON_VISIBILITY = stringPreferencesKey("barcode_scan_button_visibility")
    val THEME_MODE = stringPreferencesKey("theme_mode")
    val THEME_TINT = stringPreferencesKey("theme_tint")
    val HOME_TEXT_ALIGNMENT = stringPreferencesKey("home_text_alignment")
    val HOME_VERTICAL_ANCHOR = stringPreferencesKey("home_vertical_anchor")
    val HOME_TEXT_SCALE = stringPreferencesKey("home_text_scale")
    val HOME_TYPEFACE = stringPreferencesKey("home_typeface")
    val HOME_TEXT_WEIGHT = stringPreferencesKey("home_text_weight")
    val HOME_TEXT_ITALIC = booleanPreferencesKey("home_text_italic")
    val SHOW_QUICK_ACTION_NUMBERS = booleanPreferencesKey("show_quick_action_numbers")
    val SHOW_HOME_DIVIDERS = booleanPreferencesKey("show_home_dividers")
    val BREAK_GLASS_UNTIL_EPOCH_MILLIS = longPreferencesKey("break_glass_until_epoch_millis")
    val DEFAULT_FRICTION = stringPreferencesKey("default_friction")
    val QUICK_ACTIONS = stringPreferencesKey("quick_actions")
    val APP_ASSIGNMENTS = stringPreferencesKey("app_assignments")
    val CUSTOM_PROFILES = stringPreferencesKey("custom_profiles")
    val SAVED_TRIGGERS = stringPreferencesKey("saved_triggers")
    val SAVED_URL_LISTS = stringPreferencesKey("saved_url_lists")
    val BASE_APP_RESTRICTIONS = stringPreferencesKey("base_app_restrictions")
    val NFC_LATCHES = stringPreferencesKey("nfc_latches")
    val NFC_DAILY_USAGE = stringPreferencesKey("nfc_daily_usage")
    val NFC_AUTO_LOCK_HANDLED_CYCLES = stringPreferencesKey("nfc_auto_lock_handled_cycles")
    val STAGED_SHADOW = stringPreferencesKey("staged_shadow_settings")
    val STAGED_AT_BOOT_COUNT = intPreferencesKey("staged_at_boot_count")
    val SETTINGS_LOCKED = booleanPreferencesKey("settings_locked")
    val DPC_SUSPENDED_PACKAGES = stringPreferencesKey("dpc_suspended_packages")
    val DPC_RESTRICTED_PACKAGES = stringPreferencesKey("dpc_restricted_packages")
    val RATING_LAST_ACTIVE_EPOCH_DAY = longPreferencesKey("rating_last_active_epoch_day")
    val RATING_ACTIVE_LAUNCHER_DAYS = intPreferencesKey("rating_active_launcher_days")
    val RATING_SHOWN_DAYS = intPreferencesKey("rating_shown_days")
    val RATING_LAST_SHOWN_EPOCH_DAY = longPreferencesKey("rating_last_shown_epoch_day")
    val RATING_PERMANENTLY_DONE = booleanPreferencesKey("rating_permanently_done")
}

internal class DataStoreSettingsMapper {

    private val cacheLock = Any()
    private var cachedQuickActionsRaw: String? = null
    private var cachedQuickActions: List<InstalledApp> = emptyList()
    private var cachedAppAssignmentsRaw: String? = null
    private var cachedAppAssignments: Map<ComponentKey, AppAssignment> = emptyMap()
    private var cachedSavedUrlListsRaw: String? = null
    private var cachedSavedUrlLists: List<SavedUrlList> = emptyList()
    private var cachedKnownUrlListIds: Set<String> = emptySet()
    private var cachedBaseAppRestrictionsRaw: String? = null
    private var cachedBaseAppRestrictionsKnownIds: Set<String> = emptySet()
    private var cachedBaseAppRestrictions: Map<String, Map<String, RestrictionValue>> = emptyMap()
    private var cachedSavedTriggersRaw: String? = null
    private var cachedCustomProfilesRaw: String? = null
    private var cachedBreakGlassUid: String? = null
    private var cachedProfilesKnownUrlListIds: Set<String> = emptySet()
    private var cachedMigratedTriggers: List<SavedTrigger> = emptyList()
    private var cachedMigratedProfiles: List<CustomProfile> = emptyList()
    private var cachedNfcLatchesRaw: String? = null
    private var cachedNfcLatches: Map<String, NfcLatchState> = emptyMap()
    private var cachedNfcDailyUsageRaw: String? = null
    private var cachedNfcDailyUsage: Map<String, NfcDailyUsage> = emptyMap()
    private var cachedAutoLockCyclesRaw: String? = null
    private var cachedAutoLockCycles: Map<String, String> = emptyMap()
    private var cachedStagedShadowRaw: String? = null
    private var cachedStagedShadow: StagedSettingsSnapshot? = null

    fun readPersistedState(prefs: Preferences): PersistedSettingsState {
        val live = readLiveSettingsOnly(prefs)
        val stagedShadowRaw = prefs[SettingsPreferenceKeys.STAGED_SHADOW].orEmpty()
        val stagedAtBootCount = prefs[SettingsPreferenceKeys.STAGED_AT_BOOT_COUNT]
        if (stagedShadowRaw.isBlank()) {
            return PersistedSettingsState(settings = live, stagedAtBootCount = null)
        }

        val rawSnapshot = synchronized(cacheLock) {
            if (stagedShadowRaw == cachedStagedShadowRaw) {
                cachedStagedShadow
            } else {
                val parsed = runCatching {
                    DataStoreSettingsJsonCodec.deserializeStagedSnapshot(
                        raw = stagedShadowRaw,
                        runtimeGeneralSource = live.general,
                    )
                }.getOrNull()
                cachedStagedShadowRaw = stagedShadowRaw
                cachedStagedShadow = parsed
                parsed
            }
        } ?: return PersistedSettingsState(settings = live, stagedAtBootCount = null)

        val syncedShadow = runCatching {
            rawSnapshot.copy(
                general = rawSnapshot.general.withRuntimeFlagsFrom(live.general),
            )
        }.getOrNull() ?: return PersistedSettingsState(settings = live, stagedAtBootCount = null)
        return PersistedSettingsState(
            settings = live.copy(stagedShadow = syncedShadow),
            stagedAtBootCount = stagedAtBootCount,
        )
    }

    fun writePersistedStateDiff(
        prefs: MutablePreferences,
        previous: PersistedSettingsState,
        next: PersistedSettingsState,
        forceCleanOrphanShadowKeys: Boolean = false,
    ) {
        if (next == previous) {
            if (forceCleanOrphanShadowKeys && next.settings.stagedShadow == null) {
                prefs.remove(SettingsPreferenceKeys.STAGED_SHADOW)
                prefs.remove(SettingsPreferenceKeys.STAGED_AT_BOOT_COUNT)
            }
            return
        }

        val prevSettings = previous.settings
        val nextSettings = next.settings
        val prevGen = prevSettings.general
        val nextGen = nextSettings.general

        if (prevGen.showUnlocks != nextGen.showUnlocks) {
            prefs[SettingsPreferenceKeys.SHOW_UNLOCKS] = nextGen.showUnlocks
        }
        if (prevGen.showRest != nextGen.showRest) {
            prefs[SettingsPreferenceKeys.SHOW_REST] = nextGen.showRest
        }
        if (prevGen.showDialerIcon != nextGen.showDialerIcon) {
            prefs[SettingsPreferenceKeys.SHOW_DIALER_ICON] = nextGen.showDialerIcon
        }
        if (prevGen.showHelpIcon != nextGen.showHelpIcon) {
            prefs[SettingsPreferenceKeys.SHOW_HELP_ICON] = nextGen.showHelpIcon
        }
        if (prevGen.showSettingsIcon != nextGen.showSettingsIcon) {
            prefs[SettingsPreferenceKeys.SHOW_SETTINGS_ICON] = nextGen.showSettingsIcon
        }
        if (prevGen.showAppShortcutsInSearch != nextGen.showAppShortcutsInSearch) {
            prefs[SettingsPreferenceKeys.SHOW_APP_SHORTCUTS_IN_SEARCH] = nextGen.showAppShortcutsInSearch
        }
        if (prevGen.requireFullTypingOfGuardedApps != nextGen.requireFullTypingOfGuardedApps) {
            prefs[SettingsPreferenceKeys.REQUIRE_FULL_TYPING] = nextGen.requireFullTypingOfGuardedApps
        }
        if (prevGen.requireRebootForSettingsChange != nextGen.requireRebootForSettingsChange) {
            prefs[SettingsPreferenceKeys.REQUIRE_REBOOT] = nextGen.requireRebootForSettingsChange
        }
        if (prevGen.hasSeenFirstRunHint != nextGen.hasSeenFirstRunHint) {
            prefs[SettingsPreferenceKeys.HAS_SEEN_FIRST_RUN_HINT] = nextGen.hasSeenFirstRunHint
        }
        if (prevGen.hasCompletedOnboarding != nextGen.hasCompletedOnboarding) {
            prefs[SettingsPreferenceKeys.HAS_COMPLETED_ONBOARDING] = nextGen.hasCompletedOnboarding
        }
        if (prevGen.onboardingCompletedAtEpochMillis != nextGen.onboardingCompletedAtEpochMillis) {
            val completedAt = nextGen.onboardingCompletedAtEpochMillis
            if (completedAt == null || completedAt <= 0L) {
                prefs.remove(SettingsPreferenceKeys.ONBOARDING_COMPLETED_AT_EPOCH_MILLIS)
            } else {
                prefs[SettingsPreferenceKeys.ONBOARDING_COMPLETED_AT_EPOCH_MILLIS] = completedAt
            }
        }
        if (prevGen.hasDismissedHomeSetupPrompt != nextGen.hasDismissedHomeSetupPrompt) {
            prefs[SettingsPreferenceKeys.HAS_DISMISSED_HOME_SETUP_PROMPT] = nextGen.hasDismissedHomeSetupPrompt
        }
        if (prevGen.guardedSessionGraceMinutes != nextGen.guardedSessionGraceMinutes) {
            prefs[SettingsPreferenceKeys.GUARDED_SESSION_GRACE_MINUTES] = nextGen.guardedSessionGraceMinutes
        }
        if (prevGen.blockNewAppInstalls != nextGen.blockNewAppInstalls) {
            prefs[SettingsPreferenceKeys.BLOCK_NEW_APP_INSTALLS] = nextGen.blockNewAppInstalls
        }
        val nextOwnerName = nextGen.effectiveHardenedOwnerName()
        if (prevGen.effectiveHardenedOwnerName() != nextOwnerName) {
            prefs[SettingsPreferenceKeys.HARDENED_OWNER_NAME] = nextOwnerName
        }
        val nextLockInfo = nextGen.hardenedLockScreenInfo.trim()
        if (prevGen.hardenedLockScreenInfo.trim() != nextLockInfo) {
            prefs[SettingsPreferenceKeys.HARDENED_LOCK_SCREEN_INFO] = nextLockInfo
        }
        val prevBreakGlassUid = prevGen.normalizedBreakGlassTagUid()
        val nextBreakGlassUid = nextGen.normalizedBreakGlassTagUid()
        if (prevBreakGlassUid != nextBreakGlassUid) {
            if (nextBreakGlassUid == null) {
                prefs.remove(SettingsPreferenceKeys.BREAK_GLASS_TAG_UID)
            } else {
                prefs[SettingsPreferenceKeys.BREAK_GLASS_TAG_UID] = nextBreakGlassUid
            }
        }
        val prevBreakGlassBarcode = prevGen.normalizedBreakGlassBarcodeTag()
        val nextBreakGlassBarcode = nextGen.normalizedBreakGlassBarcodeTag()
        if (prevBreakGlassBarcode != nextBreakGlassBarcode) {
            if (nextBreakGlassBarcode == null) {
                prefs.remove(SettingsPreferenceKeys.BREAK_GLASS_BARCODE_TAG)
            } else {
                prefs[SettingsPreferenceKeys.BREAK_GLASS_BARCODE_TAG] =
                    TagCodec.serializeBarcodeTagString(nextBreakGlassBarcode)
            }
        }
        if (prevGen.breakGlassDurationMinutes != nextGen.breakGlassDurationMinutes) {
            prefs[SettingsPreferenceKeys.BREAK_GLASS_DURATION_MINUTES] = nextGen.breakGlassDurationMinutes
        }
        if (prevGen.barcodeScanButtonVisibility != nextGen.barcodeScanButtonVisibility) {
            prefs[SettingsPreferenceKeys.BARCODE_SCAN_BUTTON_VISIBILITY] = nextGen.barcodeScanButtonVisibility.name
        }
        if (prevGen.themeMode != nextGen.themeMode) {
            prefs[SettingsPreferenceKeys.THEME_MODE] = nextGen.themeMode.name
        }
        if (prevGen.themeTint != nextGen.themeTint) {
            prefs[SettingsPreferenceKeys.THEME_TINT] = nextGen.themeTint.name
        }
        if (prevGen.homeTextAlignment != nextGen.homeTextAlignment) {
            prefs[SettingsPreferenceKeys.HOME_TEXT_ALIGNMENT] = nextGen.homeTextAlignment.name
        }
        if (prevGen.homeVerticalAnchor != nextGen.homeVerticalAnchor) {
            prefs[SettingsPreferenceKeys.HOME_VERTICAL_ANCHOR] = nextGen.homeVerticalAnchor.name
        }
        if (prevGen.homeTextScale != nextGen.homeTextScale) {
            prefs[SettingsPreferenceKeys.HOME_TEXT_SCALE] = nextGen.homeTextScale.name
        }
        if (prevGen.homeTypeface != nextGen.homeTypeface) {
            prefs[SettingsPreferenceKeys.HOME_TYPEFACE] = nextGen.homeTypeface.name
        }
        if (prevGen.homeTextWeight != nextGen.homeTextWeight) {
            prefs[SettingsPreferenceKeys.HOME_TEXT_WEIGHT] = nextGen.homeTextWeight.name
        }
        if (prevGen.homeTextItalic != nextGen.homeTextItalic) {
            prefs[SettingsPreferenceKeys.HOME_TEXT_ITALIC] = nextGen.homeTextItalic
        }
        if (prevGen.showQuickActionNumbers != nextGen.showQuickActionNumbers) {
            prefs[SettingsPreferenceKeys.SHOW_QUICK_ACTION_NUMBERS] = nextGen.showQuickActionNumbers
        }
        if (prevGen.showHomeDividers != nextGen.showHomeDividers) {
            prefs[SettingsPreferenceKeys.SHOW_HOME_DIVIDERS] = nextGen.showHomeDividers
        }

        if (prefs[SettingsPreferenceKeys.DEFAULT_FRICTION] == null ||
            prevSettings.baseProfile.defaultFriction != nextSettings.baseProfile.defaultFriction
        ) {
            prefs[SettingsPreferenceKeys.DEFAULT_FRICTION] = nextSettings.baseProfile.defaultFriction.name
        }
        if (prevSettings.baseProfile.quickActions != nextSettings.baseProfile.quickActions) {
            prefs[SettingsPreferenceKeys.QUICK_ACTIONS] =
                DataStoreSettingsJsonCodec.serializeQuickActions(nextSettings.baseProfile.quickActions)
        }
        if (prevSettings.baseProfile.appAssignments != nextSettings.baseProfile.appAssignments) {
            prefs[SettingsPreferenceKeys.APP_ASSIGNMENTS] =
                DataStoreSettingsJsonCodec.serializeAppAssignments(nextSettings.baseProfile.appAssignments)
        }
        if (prevSettings.baseProfile.appRestrictions != nextSettings.baseProfile.appRestrictions) {
            val serialized = RestrictionsJson.encodeBaseRestrictions(nextSettings.baseProfile.appRestrictions)
            if (serialized.isEmpty()) {
                prefs.remove(SettingsPreferenceKeys.BASE_APP_RESTRICTIONS)
            } else {
                prefs[SettingsPreferenceKeys.BASE_APP_RESTRICTIONS] = serialized
            }
        }
        if (prevSettings.savedUrlLists != nextSettings.savedUrlLists) {
            val serialized = RestrictionsJson.encodeUrlLists(nextSettings.savedUrlLists)
            if (serialized.isEmpty()) {
                prefs.remove(SettingsPreferenceKeys.SAVED_URL_LISTS)
            } else {
                prefs[SettingsPreferenceKeys.SAVED_URL_LISTS] = serialized
            }
        }
        if (prevSettings.customProfiles != nextSettings.customProfiles ||
            prevSettings.savedTriggers != nextSettings.savedTriggers ||
            prevBreakGlassUid != nextBreakGlassUid
        ) {
            val serializedProfiles = DataStoreSettingsJsonCodec.serializeCustomProfiles(nextSettings.customProfiles)
            if (prefs[SettingsPreferenceKeys.CUSTOM_PROFILES] != serializedProfiles) {
                prefs[SettingsPreferenceKeys.CUSTOM_PROFILES] = serializedProfiles
            }
            val serializedTriggers = DataStoreSettingsJsonCodec.serializeSavedTriggers(nextSettings.savedTriggers)
            if (prefs[SettingsPreferenceKeys.SAVED_TRIGGERS] != serializedTriggers) {
                prefs[SettingsPreferenceKeys.SAVED_TRIGGERS] = serializedTriggers
            }
        }
        if (prevSettings.nfcLatches != nextSettings.nfcLatches) {
            prefs[SettingsPreferenceKeys.NFC_LATCHES] =
                DataStoreSettingsJsonCodec.serializeNfcLatches(nextSettings.nfcLatches)
        }
        if (prevSettings.nfcDailyUsage != nextSettings.nfcDailyUsage) {
            prefs[SettingsPreferenceKeys.NFC_DAILY_USAGE] =
                DataStoreSettingsJsonCodec.serializeNfcDailyUsage(nextSettings.nfcDailyUsage)
        }
        if (prevSettings.nfcAutoLockHandledCycles != nextSettings.nfcAutoLockHandledCycles) {
            val serialized =
                DataStoreSettingsJsonCodec.serializeNfcAutoLockHandledCycles(nextSettings.nfcAutoLockHandledCycles)
            if (serialized.isEmpty()) {
                prefs.remove(SettingsPreferenceKeys.NFC_AUTO_LOCK_HANDLED_CYCLES)
            } else {
                prefs[SettingsPreferenceKeys.NFC_AUTO_LOCK_HANDLED_CYCLES] = serialized
            }
        }
        if (prevSettings.isSettingsLocked != nextSettings.isSettingsLocked) {
            prefs[SettingsPreferenceKeys.SETTINGS_LOCKED] = nextSettings.isSettingsLocked
        }
        if (prevSettings.dpcSuspendedPackages != nextSettings.dpcSuspendedPackages) {
            val serialized = nextSettings.dpcSuspendedPackages.sorted().joinToString(";")
            if (serialized.isEmpty()) {
                prefs.remove(SettingsPreferenceKeys.DPC_SUSPENDED_PACKAGES)
            } else {
                prefs[SettingsPreferenceKeys.DPC_SUSPENDED_PACKAGES] = serialized
            }
        }
        if (prevSettings.dpcRestrictedPackages != nextSettings.dpcRestrictedPackages) {
            val serialized = nextSettings.dpcRestrictedPackages.sorted().joinToString(";")
            if (serialized.isEmpty()) {
                prefs.remove(SettingsPreferenceKeys.DPC_RESTRICTED_PACKAGES)
            } else {
                prefs[SettingsPreferenceKeys.DPC_RESTRICTED_PACKAGES] = serialized
            }
        }
        if (prevSettings.breakGlassUntilEpochMillis != nextSettings.breakGlassUntilEpochMillis) {
            val until = nextSettings.breakGlassUntilEpochMillis
            if (until == null || until <= 0L) {
                prefs.remove(SettingsPreferenceKeys.BREAK_GLASS_UNTIL_EPOCH_MILLIS)
            } else {
                prefs[SettingsPreferenceKeys.BREAK_GLASS_UNTIL_EPOCH_MILLIS] = until
            }
        }
        if (prevSettings.ratingPromptState != nextSettings.ratingPromptState) {
            val rating = nextSettings.ratingPromptState
            if (rating.lastActiveEpochDay == RatingPromptState.NO_EPOCH_DAY) {
                prefs.remove(SettingsPreferenceKeys.RATING_LAST_ACTIVE_EPOCH_DAY)
            } else {
                prefs[SettingsPreferenceKeys.RATING_LAST_ACTIVE_EPOCH_DAY] = rating.lastActiveEpochDay
            }
            if (rating.activeLauncherDays <= 0) {
                prefs.remove(SettingsPreferenceKeys.RATING_ACTIVE_LAUNCHER_DAYS)
            } else {
                prefs[SettingsPreferenceKeys.RATING_ACTIVE_LAUNCHER_DAYS] = rating.activeLauncherDays
            }
            if (rating.shownDays <= 0) {
                prefs.remove(SettingsPreferenceKeys.RATING_SHOWN_DAYS)
            } else {
                prefs[SettingsPreferenceKeys.RATING_SHOWN_DAYS] = rating.shownDays
            }
            if (rating.lastShownEpochDay == RatingPromptState.NO_EPOCH_DAY) {
                prefs.remove(SettingsPreferenceKeys.RATING_LAST_SHOWN_EPOCH_DAY)
            } else {
                prefs[SettingsPreferenceKeys.RATING_LAST_SHOWN_EPOCH_DAY] = rating.lastShownEpochDay
            }
            if (!rating.permanentlyDone) {
                prefs.remove(SettingsPreferenceKeys.RATING_PERMANENTLY_DONE)
            } else {
                prefs[SettingsPreferenceKeys.RATING_PERMANENTLY_DONE] = true
            }
        }

        val nextShadow = nextSettings.stagedShadow
        if (nextShadow == null) {
            prefs.remove(SettingsPreferenceKeys.STAGED_SHADOW)
            prefs.remove(SettingsPreferenceKeys.STAGED_AT_BOOT_COUNT)
        } else {
            if (prevSettings.stagedShadow != nextShadow) {
                prefs[SettingsPreferenceKeys.STAGED_SHADOW] =
                    DataStoreSettingsJsonCodec.serializeStagedSnapshot(nextShadow)
            }
            val bootCount = next.stagedAtBootCount
            if (bootCount == null) {
                prefs.remove(SettingsPreferenceKeys.STAGED_AT_BOOT_COUNT)
            } else if (previous.stagedAtBootCount != bootCount ||
                !prefs.contains(SettingsPreferenceKeys.STAGED_AT_BOOT_COUNT)
            ) {
                prefs[SettingsPreferenceKeys.STAGED_AT_BOOT_COUNT] = bootCount
            }
        }
    }

    private fun readLiveSettingsOnly(prefs: Preferences): DryToastSettings {
        val general = runCatching {
            GeneralSettings(
                showUnlocks = prefs[SettingsPreferenceKeys.SHOW_UNLOCKS] ?: false,
                showRest = prefs[SettingsPreferenceKeys.SHOW_REST] ?: false,
                showDialerIcon = prefs[SettingsPreferenceKeys.SHOW_DIALER_ICON] ?: true,
                showHelpIcon = prefs[SettingsPreferenceKeys.SHOW_HELP_ICON] ?: true,
                showSettingsIcon = prefs[SettingsPreferenceKeys.SHOW_SETTINGS_ICON] ?: true,
                showAppShortcutsInSearch = prefs[SettingsPreferenceKeys.SHOW_APP_SHORTCUTS_IN_SEARCH] ?: true,
                requireFullTypingOfGuardedApps = prefs[SettingsPreferenceKeys.REQUIRE_FULL_TYPING] ?: false,
                requireRebootForSettingsChange = prefs[SettingsPreferenceKeys.REQUIRE_REBOOT] ?: false,
                hasSeenFirstRunHint = prefs[SettingsPreferenceKeys.HAS_SEEN_FIRST_RUN_HINT] ?: false,
                hasCompletedOnboarding = prefs[SettingsPreferenceKeys.HAS_COMPLETED_ONBOARDING] ?: false,
                onboardingCompletedAtEpochMillis =
                prefs[SettingsPreferenceKeys.ONBOARDING_COMPLETED_AT_EPOCH_MILLIS]?.takeIf { it > 0L },
                hasDismissedHomeSetupPrompt =
                prefs[SettingsPreferenceKeys.HAS_DISMISSED_HOME_SETUP_PROMPT] ?: false,
                guardedSessionGraceMinutes = prefs[SettingsPreferenceKeys.GUARDED_SESSION_GRACE_MINUTES]
                    ?: GeneralSettings.DEFAULT_GUARDED_SESSION_GRACE_MINUTES,
                blockNewAppInstalls = prefs[SettingsPreferenceKeys.BLOCK_NEW_APP_INSTALLS] ?: false,
                hardenedOwnerName = prefs[SettingsPreferenceKeys.HARDENED_OWNER_NAME].orEmpty(),
                hardenedLockScreenInfo = prefs[SettingsPreferenceKeys.HARDENED_LOCK_SCREEN_INFO].orEmpty(),
                breakGlassTagUid = prefs[SettingsPreferenceKeys.BREAK_GLASS_TAG_UID],
                breakGlassBarcodeTag = TagCodec.deserializeBarcodeTagString(
                    prefs[SettingsPreferenceKeys.BREAK_GLASS_BARCODE_TAG],
                ),
                breakGlassDurationMinutes = prefs[SettingsPreferenceKeys.BREAK_GLASS_DURATION_MINUTES]
                    ?: GeneralSettings.DEFAULT_BREAK_GLASS_DURATION_MINUTES,
                barcodeScanButtonVisibility = prefs[SettingsPreferenceKeys.BARCODE_SCAN_BUTTON_VISIBILITY]
                    ?.let { raw -> runCatching { BarcodeScanButtonVisibility.valueOf(raw) }.getOrNull() }
                    ?: BarcodeScanButtonVisibility.AUTO,
                themeMode = prefs[SettingsPreferenceKeys.THEME_MODE]?.let { raw ->
                    runCatching { ThemeMode.valueOf(raw) }.getOrNull()
                } ?: ThemeMode.DARK,
                themeTint = prefs[SettingsPreferenceKeys.THEME_TINT]?.let { raw ->
                    runCatching { ThemeTint.valueOf(raw) }.getOrNull()
                } ?: ThemeTint.NEUTRAL,
                homeTextAlignment = prefs[SettingsPreferenceKeys.HOME_TEXT_ALIGNMENT]?.let { raw ->
                    runCatching { HomeTextAlignment.valueOf(raw) }.getOrNull()
                } ?: HomeTextAlignment.START,
                homeVerticalAnchor = prefs[SettingsPreferenceKeys.HOME_VERTICAL_ANCHOR]?.let { raw ->
                    runCatching { HomeVerticalAnchor.valueOf(raw) }.getOrNull()
                } ?: HomeVerticalAnchor.TOP,
                homeTextScale = prefs[SettingsPreferenceKeys.HOME_TEXT_SCALE]?.let { raw ->
                    runCatching { HomeTextScale.valueOf(raw) }.getOrNull()
                } ?: HomeTextScale.MEDIUM,
                homeTypeface = prefs[SettingsPreferenceKeys.HOME_TYPEFACE]?.let { raw ->
                    runCatching { HomeTypeface.valueOf(raw) }.getOrNull()
                } ?: HomeTypeface.SANS,
                homeTextWeight = prefs[SettingsPreferenceKeys.HOME_TEXT_WEIGHT]?.let { raw ->
                    runCatching { HomeTextWeight.valueOf(raw) }.getOrNull()
                } ?: HomeTextWeight.REGULAR,
                homeTextItalic = prefs[SettingsPreferenceKeys.HOME_TEXT_ITALIC] ?: false,
                showQuickActionNumbers = prefs[SettingsPreferenceKeys.SHOW_QUICK_ACTION_NUMBERS] ?: true,
                showHomeDividers = prefs[SettingsPreferenceKeys.SHOW_HOME_DIVIDERS] ?: false,
            ).let(SettingsNormalizer::normalizeGeneral)
        }.getOrElse { GeneralSettings() }

        val breakGlassUntilEpochMillis =
            prefs[SettingsPreferenceKeys.BREAK_GLASS_UNTIL_EPOCH_MILLIS]?.takeIf { it > 0L }
        val isSettingsLocked = prefs[SettingsPreferenceKeys.SETTINGS_LOCKED] ?: false
        val dpcSuspendedPackagesRaw = prefs[SettingsPreferenceKeys.DPC_SUSPENDED_PACKAGES].orEmpty()
        val dpcSuspendedPackages = if (dpcSuspendedPackagesRaw.isBlank()) {
            emptySet()
        } else {
            runCatching {
                SettingsNormalizer.normalizeDpcSuspendedPackages(dpcSuspendedPackagesRaw.split(";").toSet())
            }.getOrDefault(emptySet())
        }
        val dpcRestrictedPackagesRaw = prefs[SettingsPreferenceKeys.DPC_RESTRICTED_PACKAGES].orEmpty()
        val dpcRestrictedPackages = if (dpcRestrictedPackagesRaw.isBlank()) {
            emptySet()
        } else {
            runCatching {
                SettingsNormalizer.normalizeDpcSuspendedPackages(dpcRestrictedPackagesRaw.split(";").toSet())
            }.getOrDefault(emptySet())
        }

        val fallbackDefaultFriction = if (prefs[SettingsPreferenceKeys.HAS_COMPLETED_ONBOARDING] == true) {
            FrictionChoice.TYPED_INTENTION
        } else {
            FrictionChoice.CARET_TRACING
        }
        val defaultFriction = prefs[SettingsPreferenceKeys.DEFAULT_FRICTION]?.let { raw ->
            runCatching { FrictionChoice.valueOf(raw) }.getOrNull()
        } ?: fallbackDefaultFriction

        val quickActionsRaw = prefs[SettingsPreferenceKeys.QUICK_ACTIONS].orEmpty()
        val appAssignmentsRaw = prefs[SettingsPreferenceKeys.APP_ASSIGNMENTS].orEmpty()
        val savedUrlListsRaw = prefs[SettingsPreferenceKeys.SAVED_URL_LISTS].orEmpty()
        val baseAppRestrictionsRaw = prefs[SettingsPreferenceKeys.BASE_APP_RESTRICTIONS].orEmpty()
        val savedTriggersRaw = prefs[SettingsPreferenceKeys.SAVED_TRIGGERS].orEmpty()
        val customProfilesRaw = prefs[SettingsPreferenceKeys.CUSTOM_PROFILES].orEmpty()
        val nfcLatchesRaw = prefs[SettingsPreferenceKeys.NFC_LATCHES].orEmpty()
        val nfcDailyUsageRaw = prefs[SettingsPreferenceKeys.NFC_DAILY_USAGE].orEmpty()
        val autoLockCyclesRaw = prefs[SettingsPreferenceKeys.NFC_AUTO_LOCK_HANDLED_CYCLES].orEmpty()

        val quickActions: List<InstalledApp>
        val appAssignments: Map<ComponentKey, AppAssignment>
        val savedUrlLists: List<SavedUrlList>
        val baseAppRestrictions: Map<String, Map<String, RestrictionValue>>
        val migratedTriggers: List<SavedTrigger>
        val migratedProfiles: List<CustomProfile>
        val nfcLatches: Map<String, NfcLatchState>
        val nfcDailyUsage: Map<String, NfcDailyUsage>
        val nfcAutoLockHandledCycles: Map<String, String>

        synchronized(cacheLock) {
            quickActions = if (quickActionsRaw == cachedQuickActionsRaw) {
                cachedQuickActions
            } else {
                val parsed = runCatching {
                    SettingsNormalizer.normalizeQuickActions(
                        DataStoreSettingsJsonCodec.deserializeQuickActions(quickActionsRaw),
                    )
                }.getOrDefault(emptyList())
                cachedQuickActionsRaw = quickActionsRaw
                cachedQuickActions = parsed
                parsed
            }

            appAssignments = if (appAssignmentsRaw == cachedAppAssignmentsRaw) {
                cachedAppAssignments
            } else {
                val parsed = runCatching {
                    DataStoreSettingsJsonCodec.deserializeAppAssignments(appAssignmentsRaw)
                }.getOrDefault(emptyMap())
                cachedAppAssignmentsRaw = appAssignmentsRaw
                cachedAppAssignments = parsed
                parsed
            }

            val knownUrlListIds: Set<String>
            if (savedUrlListsRaw == cachedSavedUrlListsRaw) {
                savedUrlLists = cachedSavedUrlLists
                knownUrlListIds = cachedKnownUrlListIds
            } else {
                val parsed = runCatching {
                    SettingsNormalizer.normalizeUrlLists(
                        RestrictionsJson.decodeUrlLists(savedUrlListsRaw, strict = false),
                    )
                }.getOrDefault(emptyList())
                val ids = parsed.mapTo(HashSet()) { it.id }
                cachedSavedUrlListsRaw = savedUrlListsRaw
                cachedSavedUrlLists = parsed
                cachedKnownUrlListIds = ids
                savedUrlLists = parsed
                knownUrlListIds = ids
            }

            baseAppRestrictions = if (baseAppRestrictionsRaw == cachedBaseAppRestrictionsRaw &&
                knownUrlListIds == cachedBaseAppRestrictionsKnownIds
            ) {
                cachedBaseAppRestrictions
            } else {
                val parsed = runCatching {
                    RestrictionsJson.decodeBaseRestrictions(
                        raw = baseAppRestrictionsRaw,
                        knownUrlListIds = knownUrlListIds,
                        strict = false,
                    )
                }.getOrDefault(emptyMap())
                cachedBaseAppRestrictionsRaw = baseAppRestrictionsRaw
                cachedBaseAppRestrictionsKnownIds = knownUrlListIds
                cachedBaseAppRestrictions = parsed
                parsed
            }

            val reservedBreakGlassUid = general.normalizedBreakGlassTagUid()
            if (savedTriggersRaw == cachedSavedTriggersRaw &&
                customProfilesRaw == cachedCustomProfilesRaw &&
                reservedBreakGlassUid == cachedBreakGlassUid &&
                knownUrlListIds == cachedProfilesKnownUrlListIds
            ) {
                migratedTriggers = cachedMigratedTriggers
                migratedProfiles = cachedMigratedProfiles
            } else {
                val (triggersList, profilesList) = runCatching {
                    SettingsNormalizer.migrateAndNormalizeTriggersAndProfiles(
                        triggers = DataStoreSettingsJsonCodec.deserializeSavedTriggers(savedTriggersRaw),
                        profiles = DataStoreSettingsJsonCodec.deserializeCustomProfiles(
                            raw = customProfilesRaw,
                            knownUrlListIds = knownUrlListIds,
                        ),
                        reservedBreakGlassTagUid = reservedBreakGlassUid,
                    )
                }.getOrElse { emptyList<SavedTrigger>() to emptyList<CustomProfile>() }
                cachedSavedTriggersRaw = savedTriggersRaw
                cachedCustomProfilesRaw = customProfilesRaw
                cachedBreakGlassUid = reservedBreakGlassUid
                cachedProfilesKnownUrlListIds = knownUrlListIds
                cachedMigratedTriggers = triggersList
                cachedMigratedProfiles = profilesList
                migratedTriggers = triggersList
                migratedProfiles = profilesList
            }

            nfcLatches = if (nfcLatchesRaw == cachedNfcLatchesRaw) {
                cachedNfcLatches
            } else {
                val parsed = runCatching {
                    DataStoreSettingsJsonCodec.deserializeNfcLatches(nfcLatchesRaw)
                }.getOrDefault(emptyMap())
                cachedNfcLatchesRaw = nfcLatchesRaw
                cachedNfcLatches = parsed
                parsed
            }

            nfcDailyUsage = if (nfcDailyUsageRaw == cachedNfcDailyUsageRaw) {
                cachedNfcDailyUsage
            } else {
                val parsed = runCatching {
                    DataStoreSettingsJsonCodec.deserializeNfcDailyUsage(nfcDailyUsageRaw)
                }.getOrDefault(emptyMap())
                cachedNfcDailyUsageRaw = nfcDailyUsageRaw
                cachedNfcDailyUsage = parsed
                parsed
            }

            nfcAutoLockHandledCycles = if (autoLockCyclesRaw == cachedAutoLockCyclesRaw) {
                cachedAutoLockCycles
            } else {
                val parsed = runCatching {
                    DataStoreSettingsJsonCodec.deserializeNfcAutoLockHandledCycles(autoLockCyclesRaw)
                }.getOrDefault(emptyMap())
                cachedAutoLockCyclesRaw = autoLockCyclesRaw
                cachedAutoLockCycles = parsed
                parsed
            }
        }

        val baseProfile = runCatching {
            BaseProfileSettings(
                defaultFriction = defaultFriction,
                appAssignments = appAssignments,
                quickActions = quickActions,
                appRestrictions = baseAppRestrictions,
            )
        }.getOrElse { BaseProfileSettings(defaultFriction = defaultFriction, appAssignments = appAssignments) }

        val ratingPromptState = runCatching {
            RatingPromptState(
                lastActiveEpochDay = prefs[SettingsPreferenceKeys.RATING_LAST_ACTIVE_EPOCH_DAY]
                    ?: RatingPromptState.NO_EPOCH_DAY,
                activeLauncherDays = (prefs[SettingsPreferenceKeys.RATING_ACTIVE_LAUNCHER_DAYS] ?: 0)
                    .coerceAtLeast(0),
                shownDays = (prefs[SettingsPreferenceKeys.RATING_SHOWN_DAYS] ?: 0).coerceAtLeast(0),
                lastShownEpochDay = prefs[SettingsPreferenceKeys.RATING_LAST_SHOWN_EPOCH_DAY]
                    ?: RatingPromptState.NO_EPOCH_DAY,
                permanentlyDone = prefs[SettingsPreferenceKeys.RATING_PERMANENTLY_DONE] ?: false,
            )
        }.getOrDefault(RatingPromptState())

        return runCatching {
            DryToastSettings(
                general = general,
                baseProfile = baseProfile,
                customProfiles = migratedProfiles,
                savedTriggers = migratedTriggers,
                savedUrlLists = savedUrlLists,
                nfcLatches = nfcLatches,
                nfcDailyUsage = nfcDailyUsage,
                nfcAutoLockHandledCycles = nfcAutoLockHandledCycles,
                isSettingsLocked = isSettingsLocked,
                dpcSuspendedPackages = dpcSuspendedPackages,
                dpcRestrictedPackages = dpcRestrictedPackages,
                breakGlassUntilEpochMillis = breakGlassUntilEpochMillis,
                ratingPromptState = ratingPromptState,
            )
        }.getOrElse {
            DryToastSettings(
                general = general,
                baseProfile = baseProfile,
                isSettingsLocked = isSettingsLocked,
                ratingPromptState = ratingPromptState,
            )
        }
    }
}
