package com.garan.drytoast.core.restrictions

/**
 * Hard aggregate caps enforced in `:core` (shared by resolver, normalizer, DataStore storage,
 * and backup codec) to keep Preferences DataStore memory well within the < 35 MB Total PSS budget.
 */
object AppRestrictionLimits {
    const val MAX_URL_LISTS = 32
    const val MAX_ENTRIES_PER_URL_LIST = 1_000
    const val MAX_TOTAL_URL_ENTRIES = 5_000
    const val MAX_URL_ENTRY_CHARS = 512
    const val MAX_SERIALIZED_URL_LISTS_BYTES = 256 * 1024

    const val MAX_PACKAGES_PER_SCOPE = 32
    const val MAX_KEYS_PER_PACKAGE = 64
    const val MAX_STRING_VALUE_CHARS = 4_096
    const val MAX_STR_LIST_ITEMS = 256
    const val MAX_SERIALIZED_RESTRICTIONS_BYTES = 256 * 1024

    /** Chromium ignores URLBlocklist/URLAllowlist entries beyond 1,000 in the effective list. */
    const val CHROMIUM_EFFECTIVE_URL_LIMIT = 1_000

    const val MAX_ID_CHARS = 128
    const val MAX_NAME_CHARS = 128
}

/**
 * Curated key constants and D4 hard denylists enforced in `:core` so neither the UI nor imported
 * JSON backups can target system-critical packages or enterprise footgun keys.
 */
object AppRestrictionDenylist {
    const val URL_BLOCKLIST_KEY = "URLBlocklist"
    const val URL_ALLOWLIST_KEY = "URLAllowlist"
    const val BLOCK_ALL_WILDCARD = "*"

    val COUPLED_URL_KEYS: Set<String> = setOf(URL_BLOCKLIST_KEY, URL_ALLOWLIST_KEY)

    /**
     * Curated 11-key `COMMON` filter (shown in the editor only when declared by the target app).
     */
    val COMMON_RESTRICTION_KEYS: List<String> = listOf(
        URL_BLOCKLIST_KEY,
        URL_ALLOWLIST_KEY,
        "IncognitoModeAvailability",
        "DownloadRestrictions",
        "DefaultNotificationsSetting",
        "SafeBrowsingProtectionLevel",
        "ForceGoogleSafeSearch",
        "ForceYouTubeRestrict",
        "AllowDinosaurEasterEgg",
        "EditBookmarksEnabled",
        "DeveloperToolsAvailability",
    )

    val COMMON_RESTRICTION_KEY_SET: Set<String> = COMMON_RESTRICTION_KEYS.toSet()

    /**
     * System/infrastructure packages that Dry Toast must never push Managed App Restrictions to.
     * Mirrors `AndroidAppAccessController.PROTECTED_SYSTEM_PACKAGES` plus GMS/Play/CloudDPC/WebView.
     */
    val DENYLISTED_PACKAGES: Set<String> = setOf(
        "android",
        "com.android.systemui",
        "com.android.settings",
        "com.android.phone",
        "com.android.server.telecom",
        "com.android.emergency",
        "com.android.permissioncontroller",
        "com.google.android.permissioncontroller",
        "com.android.packageinstaller",
        "com.google.android.packageinstaller",
        "com.android.keychain",
        "com.android.providers.settings",
        "com.android.inputmethod.latin",
        "com.google.android.inputmethod.latin",
        "com.samsung.android.honeyboard",
        "com.google.android.gms",
        "com.android.vending",
        "com.google.android.gsf",
        "com.google.android.apps.work.clouddpc",
        "com.google.android.webview",
        "com.android.webview",
    )

    /**
     * Enterprise footgun keys that can lock out networking, Chrome policy diagnostics, or account sign-in.
     */
    val DENYLISTED_KEYS: Set<String> = setOf(
        "ProxyMode",
        "ProxyServer",
        "ProxyPacUrl",
        "ProxyBypassList",
        "ProxySettings",
        "BrowserSignin",
        "ForceBrowserSignin",
        "RestrictSigninToPattern",
        "SyncDisabled",
        "CloudManagementEnrollmentToken",
        "CloudManagementEnrollmentMandatory",
    )

    private val PACKAGE_NAME_REGEX = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+$")

    fun isValidPackageName(packageName: String): Boolean =
        packageName.length <= 255 && PACKAGE_NAME_REGEX.matches(packageName)

    fun isPackageAllowed(
        packageName: String,
        selfPackageName: String = "com.garan.drytoast",
        dialerPackageName: String = "",
        dynamicProtectedPackages: Set<String> = emptySet(),
    ): Boolean {
        if (!isValidPackageName(packageName)) return false
        if (packageName.equals(selfPackageName, ignoreCase = true)) return false
        if (dialerPackageName.isNotBlank() && packageName.equals(dialerPackageName, ignoreCase = true)) return false
        if (packageName in DENYLISTED_PACKAGES) return false
        if (packageName in dynamicProtectedPackages) return false
        return true
    }

    fun isKeyAllowed(key: String): Boolean = key.isNotBlank() && key.length <= 128 && key !in DENYLISTED_KEYS

    /**
     * Blocks `chrome://` and `chrome-extension://` patterns so users cannot lock themselves out
     * of `chrome://policy` diagnostics.
     */
    fun isUrlEntryDenylisted(entry: String): Boolean {
        val lower = entry.trim().lowercase()
        return lower.startsWith("chrome://") ||
            lower.startsWith("chrome-extension://") ||
            lower.startsWith("chrome-untrusted://") ||
            lower == "chrome:*"
    }

    fun isUrlListKey(key: String): Boolean = key in COUPLED_URL_KEYS
}
