package com.garan.drytoast.core.onboarding

import com.garan.drytoast.core.model.BaseProfileSettings
import com.garan.drytoast.core.model.InstalledApp

/**
 * Partitioned candidate lists for the Onboarding "Pin Daily Tools" step:
 * - [suggested]: Up to [BaseProfileSettings.MAX_QUICK_ACTIONS] diverse everyday utility apps
 *   (at most one per category), strictly excluding any Phone / Dialer package.
 * - [remaining]: All other non-dialer, non-shortcut installed apps sorted alphabetically.
 */
data class SuggestedQuickActions(val suggested: List<InstalledApp>, val remaining: List<InstalledApp>)

/**
 * Pure Kotlin suggester selecting non-redundant everyday utility candidates for Quick Actions
 * during onboarding.
 *
 * Invariant: The active `android.app.role.DIALER` package (and stock OEM dialer packages) are
 * never suggested because the Home canvas already provides a dedicated keypad action.
 */
object OnboardingEssentialSuggester {

    private val KNOWN_DIALER_PACKAGES = setOf(
        "com.android.dialer",
        "com.google.android.dialer",
        "com.samsung.android.dialer",
        "com.android.phone",
        "com.android.server.telecom",
        "com.oneplus.dialer",
        "com.asus.asusincallui",
    )

    private data class EssentialCategory(val packageTokens: List<String>, val exactLabels: Set<String> = emptySet())

    private val ESSENTIAL_CATEGORIES = listOf(
        // 1. Messaging
        EssentialCategory(
            packageTokens = listOf(
                "apps.messaging",
                ".mms",
                "android.messaging",
                "securesms",
                "whatsapp",
                "telegram",
            ),
            exactLabels = setOf("messages", "messaging"),
        ),
        // 2. Camera
        EssentialCategory(
            packageTokens = listOf("camera", "opencamera"),
            exactLabels = setOf("camera"),
        ),
        // 3. Maps & Navigation
        EssentialCategory(
            packageTokens = listOf("apps.maps", "osmand", "organicmaps", "citymapper", "waze"),
            exactLabels = setOf("maps"),
        ),
        // 4. Calendar
        EssentialCategory(
            packageTokens = listOf("calendar", "etar"),
            exactLabels = setOf("calendar"),
        ),
        // 5. Clock & Alarms
        EssentialCategory(
            packageTokens = listOf("deskclock", "clock", "alarmclock"),
            exactLabels = setOf("clock"),
        ),
        // 6. Notes & Tasks
        EssentialCategory(
            packageTokens = listOf("keep", "notes", "obsidian", "notion", "tasks", "joplin"),
            exactLabels = setOf("notes", "keep notes", "tasks"),
        ),
        // 7. Music, Audio & Mail
        EssentialCategory(
            packageTokens = listOf(
                "spotify",
                "music",
                "podcasts",
                "antennapod",
                "android.gm",
                "protonmail",
                "k9",
                "thunderbird",
            ),
            exactLabels = setOf("music", "gmail", "mail"),
        ),
    )

    fun suggest(installedApps: List<InstalledApp>, dialerPackageName: String? = null): SuggestedQuickActions {
        val normalizedDialer = dialerPackageName?.trim()?.takeIf { it.isNotEmpty() }
        val eligible = installedApps
            .filter { app ->
                !app.isShortcut &&
                    app.component.packageName != normalizedDialer &&
                    !isLikelyDialer(app)
            }
            .sortedBy { it.label.lowercase() }

        val pickedKeys = HashSet<String>(BaseProfileSettings.MAX_QUICK_ACTIONS)
        val suggested = ArrayList<InstalledApp>(BaseProfileSettings.MAX_QUICK_ACTIONS)

        for (category in ESSENTIAL_CATEGORIES) {
            if (suggested.size >= BaseProfileSettings.MAX_QUICK_ACTIONS) break
            val match = findBestCategoryMatch(eligible, pickedKeys, category)
            if (match != null) {
                pickedKeys.add(match.quickActionKey)
                suggested.add(match)
            }
        }

        val remaining = eligible.filterNot { it.quickActionKey in pickedKeys }
        return SuggestedQuickActions(
            suggested = suggested,
            remaining = remaining,
        )
    }

    private fun isLikelyDialer(app: InstalledApp): Boolean {
        val pkg = app.component.packageName.lowercase()
        if (pkg in KNOWN_DIALER_PACKAGES) return true
        return pkg.endsWith(".dialer") || pkg.contains(".dialer.")
    }

    private fun findBestCategoryMatch(
        eligible: List<InstalledApp>,
        alreadyPickedKeys: Set<String>,
        category: EssentialCategory,
    ): InstalledApp? {
        // Prefer exact token order priority so first-party / primary messaging/camera wins deterministically
        for (token in category.packageTokens) {
            val byToken = eligible.firstOrNull { app ->
                app.quickActionKey !in alreadyPickedKeys &&
                    app.component.packageName.lowercase().contains(token)
            }
            if (byToken != null) return byToken
        }
        return eligible.firstOrNull { app ->
            app.quickActionKey !in alreadyPickedKeys &&
                app.label.trim().lowercase() in category.exactLabels
        }
    }
}
