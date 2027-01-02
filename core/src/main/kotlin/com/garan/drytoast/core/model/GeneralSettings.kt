package com.garan.drytoast.core.model

/**
 * Global configuration settings for Dry Toast.
 *
 * @property showUnlocks Whether to display unlock count anti-metric on the home surface.
 * @property showRest Whether to display rest duration anti-metric on the home surface.
 * @property showDialerIcon Whether to display the default dialer keypad icon on the launcher screen.
 * @property showHelpIcon Whether to display the discreet help quick-reference icon on the launcher screen.
 * @property showSettingsIcon Whether to display the discreet settings icon on the launcher screen.
 * @property requireFullTypingOfGuardedApps When true, guarded apps in search results require typing their full name.
 * @property hasSeenFirstRunHint Whether the user has seen or dismissed the first-run onboarding hint.
 * @property requireRebootForSettingsChange When true, all configuration changes are staged in shadow settings
 *   and only take effect after the device is rebooted.
 * @property hasCompletedOnboarding Whether the user has completed the first-run onboarding wizard with Dry Toast
 *   set as the default home launcher.
 * @property guardedSessionGraceMinutes Duration in minutes (`0`, `1`, `5`, `15`, or `30`) that a Guarded app
 *   remains unsuspended in Hardened (Device Owner) mode after passing a friction gate before being re-suspended
 *   upon returning home or locking the screen.
 * @property blockNewAppInstalls When true in Hardened (Device Owner) mode, enforces
 *   `UserManager.DISALLOW_INSTALL_APPS` to block installing new apps from Google Play or other sources.
 * @property hardenedOwnerName Custom owner/organization name displayed on the lock screen disclosure
 *   (`"This device belongs to <name>"`) in Hardened Mode. Defaults to `"Dry Toast"`.
 * @property hardenedLockScreenInfo Optional additional line displayed on the Android lock screen
 *   via `DevicePolicyManager.setDeviceOwnerLockScreenInfo` in Hardened Mode. Blank clears the line.
 * @property breakGlassTagUid Canonical uppercase colon-separated NFC hardware UID for the single
 *   physical Break-Glass override card, or `null` if not configured.
 * @property breakGlassDurationMinutes Auto-relock duration in minutes (`15`, `30`, or `60`) for a
 *   Break-Glass NFC override session. Defaults to `30`.
 * @property themeMode Visual polarity mode ([ThemeMode.DARK] default, [ThemeMode.LIGHT], or [ThemeMode.SYSTEM]).
 *   Applies immediately on live settings without staging for reboot.
 */
data class GeneralSettings(
    val showUnlocks: Boolean = false,
    val showRest: Boolean = false,
    val showDialerIcon: Boolean = true,
    val showHelpIcon: Boolean = true,
    val showSettingsIcon: Boolean = true,
    val showAppShortcutsInSearch: Boolean = true,
    val requireFullTypingOfGuardedApps: Boolean = false,
    val hasSeenFirstRunHint: Boolean = false,
    val requireRebootForSettingsChange: Boolean = false,
    val hasCompletedOnboarding: Boolean = false,
    val onboardingCompletedAtEpochMillis: Long? = null,
    val hasDismissedHomeSetupPrompt: Boolean = false,
    val guardedSessionGraceMinutes: Int = DEFAULT_GUARDED_SESSION_GRACE_MINUTES,
    val blockNewAppInstalls: Boolean = false,
    val hardenedOwnerName: String = DEFAULT_HARDENED_OWNER_NAME,
    val hardenedLockScreenInfo: String = "",
    val breakGlassTagUid: String? = null,
    val breakGlassBarcodeTag: RegisteredTag.Barcode? = null,
    val breakGlassDurationMinutes: Int = DEFAULT_BREAK_GLASS_DURATION_MINUTES,
    val barcodeScanButtonVisibility: BarcodeScanButtonVisibility = BarcodeScanButtonVisibility.AUTO,
    val themeMode: ThemeMode = ThemeMode.DARK,
    val themeTint: ThemeTint = ThemeTint.NEUTRAL,
    val homeTextAlignment: HomeTextAlignment = HomeTextAlignment.START,
    val homeVerticalAnchor: HomeVerticalAnchor = HomeVerticalAnchor.TOP,
    val homeTextScale: HomeTextScale = HomeTextScale.MEDIUM,
    val homeTypeface: HomeTypeface = HomeTypeface.SANS,
    val homeTextWeight: HomeTextWeight = HomeTextWeight.REGULAR,
    val homeTextItalic: Boolean = false,
    val showQuickActionNumbers: Boolean = true,
    val showHomeDividers: Boolean = false,
) {
    /**
     * Returns the normalized Break-Glass NFC UID, or `null` if unset/blank.
     */
    fun normalizedBreakGlassTagUid(): String? =
        breakGlassTagUid?.let(NfcTagEntry::normalizeUid)?.takeIf { it.isNotBlank() }

    /**
     * Returns the normalized Break-Glass barcode tag, or `null` if unset or malformed.
     */
    fun normalizedBreakGlassBarcodeTag(): RegisteredTag.Barcode? = breakGlassBarcodeTag
        ?.takeIf(BarcodeTagHasher::isValidBase64Verifier)
        ?.let { it.copy(id = it.id.trim(), label = it.label.trim()) }

    val hasAnyBreakGlassTag: Boolean
        get() = normalizedBreakGlassTagUid() != null || normalizedBreakGlassBarcodeTag() != null

    /**
     * Returns the trimmed owner name for Android's Device Owner lock screen disclosure,
     * falling back to [DEFAULT_HARDENED_OWNER_NAME] if blank.
     */
    fun effectiveHardenedOwnerName(): String = hardenedOwnerName.trim().ifEmpty { DEFAULT_HARDENED_OWNER_NAME }

    /**
     * Returns a copy with canonicalized string fields ([hardenedOwnerName], [hardenedLockScreenInfo],
     * [breakGlassTagUid], and [breakGlassBarcodeTag]).
     */
    fun normalizedConfig(): GeneralSettings = copy(
        onboardingCompletedAtEpochMillis = onboardingCompletedAtEpochMillis?.takeIf { it > 0L },
        guardedSessionGraceMinutes = guardedSessionGraceMinutes.coerceIn(0, MAX_GUARDED_SESSION_GRACE_MINUTES),
        hardenedOwnerName = effectiveHardenedOwnerName(),
        hardenedLockScreenInfo = hardenedLockScreenInfo.trim(),
        breakGlassTagUid = normalizedBreakGlassTagUid(),
        breakGlassBarcodeTag = normalizedBreakGlassBarcodeTag(),
        breakGlassDurationMinutes = breakGlassDurationMinutes.coerceIn(1, MAX_BREAK_GLASS_DURATION_MINUTES),
    )

    /**
     * Copies immediate runtime/visual flags ([hasSeenFirstRunHint], [hasCompletedOnboarding],
     * [onboardingCompletedAtEpochMillis], [hasDismissedHomeSetupPrompt], [themeMode], and
     * home appearance preferences) from [source] onto this [GeneralSettings] instance.
     */
    fun withRuntimeFlagsFrom(source: GeneralSettings): GeneralSettings = copy(
        hasSeenFirstRunHint = source.hasSeenFirstRunHint,
        hasCompletedOnboarding = source.hasCompletedOnboarding,
        onboardingCompletedAtEpochMillis = source.onboardingCompletedAtEpochMillis?.takeIf { it > 0L },
        hasDismissedHomeSetupPrompt = source.hasDismissedHomeSetupPrompt,
        themeMode = source.themeMode,
        themeTint = source.themeTint,
        homeTextAlignment = source.homeTextAlignment,
        homeVerticalAnchor = source.homeVerticalAnchor,
        homeTextScale = source.homeTextScale,
        homeTypeface = source.homeTypeface,
        homeTextWeight = source.homeTextWeight,
        homeTextItalic = source.homeTextItalic,
        showQuickActionNumbers = source.showQuickActionNumbers,
        showHomeDividers = source.showHomeDividers,
    )

    /**
     * Copies all immediate visual appearance preferences ([themeMode], [themeTint], and Home
     * typography/layout settings) from [source] onto this [GeneralSettings] instance.
     */
    fun withAppearanceFrom(source: GeneralSettings): GeneralSettings = copy(
        themeMode = source.themeMode,
        themeTint = source.themeTint,
        homeTextAlignment = source.homeTextAlignment,
        homeVerticalAnchor = source.homeVerticalAnchor,
        homeTextScale = source.homeTextScale,
        homeTypeface = source.homeTypeface,
        homeTextWeight = source.homeTextWeight,
        homeTextItalic = source.homeTextItalic,
        showQuickActionNumbers = source.showQuickActionNumbers,
        showHomeDividers = source.showHomeDividers,
    )

    /**
     * Resets all visual appearance preferences back to Dry Toast's default monochrome instrument
     * configuration without touching non-visual settings.
     */
    fun withDefaultAppearance(): GeneralSettings = copy(
        themeMode = ThemeMode.DARK,
        themeTint = ThemeTint.NEUTRAL,
        homeTextAlignment = HomeTextAlignment.START,
        homeVerticalAnchor = HomeVerticalAnchor.TOP,
        homeTextScale = HomeTextScale.MEDIUM,
        homeTypeface = HomeTypeface.SANS,
        homeTextWeight = HomeTextWeight.REGULAR,
        homeTextItalic = false,
        showQuickActionNumbers = true,
        showHomeDividers = false,
    )

    /**
     * Returns `true` if the reboot-governed general settings match [other], ignoring
     * runtime-only and immediate visual flags ([hasSeenFirstRunHint], [hasCompletedOnboarding],
     * and [themeMode]).
     */
    fun hasSameConfigurationAs(other: GeneralSettings): Boolean =
        normalizedConfig().withRuntimeFlagsFrom(other) == other.normalizedConfig()

    companion object {
        const val DEFAULT_GUARDED_SESSION_GRACE_MINUTES = 5
        const val MAX_GUARDED_SESSION_GRACE_MINUTES = 60
        const val DEFAULT_HARDENED_OWNER_NAME = "Dry Toast"
        const val DEFAULT_BREAK_GLASS_DURATION_MINUTES = 30
        const val MAX_BREAK_GLASS_DURATION_MINUTES = 240
        val GUARDED_SESSION_GRACE_OPTIONS_MINUTES = listOf(0, 1, 5, 15, 30)
        val BREAK_GLASS_DURATION_OPTIONS_MINUTES = listOf(15, 30, 60)
    }
}
