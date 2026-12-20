package com.garan.drytoast.core.onboarding

import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.InstalledApp

/**
 * Partitioned candidate lists for Onboarding Step 3 ("Guard Distractions"):
 * - [suggested]: Installed Tier 1 social/short-form apps, Tier 2 video/streaming apps, and
 *   `CATEGORY_GAME` games — strictly excluding Dialer, primary messengers, web browsers,
 *   shortcuts, and any app pinned as a Quick Action in Step 2.
 * - [remaining]: All other non-dialer, non-shortcut installed apps sorted alphabetically so users
 *   can still opt in to guarding any additional app via search/scroll.
 */
data class SuggestedDistractions(val suggested: List<InstalledApp>, val remaining: List<InstalledApp>)

/**
 * Pure-Kotlin offline heuristic matching high-intent distraction apps for Day-0 Toaster Timer
 * guarding without risking accidental Day-0 lockouts on messengers, browsers, or the phone dialer.
 */
object OnboardingDistractionSuggester {

    /** Tier 1: Core social media & short-form video feeds. */
    val TIER_1_SOCIAL_PACKAGES: Set<String> = setOf(
        // Meta
        "com.instagram.android",
        "com.instagram.lite",
        "com.instagram.barcelona",
        "com.facebook.katana",
        "com.facebook.lite",
        // Short-form video & feeds
        "com.zhiliaoapp.musically",
        "com.ss.android.ugc.trill",
        "com.zhiliaoapp.musically.go",
        "com.snapchat.android",
        // Microblogging & forums
        "com.twitter.android",
        "com.reddit.frontpage",
        "xyz.blueskyweb.app",
        "org.joinmastodon.android",
        "com.tumblr",
        "com.substack.app",
        // Visual & professional feeds
        "com.pinterest",
        "com.pinterest.twa",
        "com.linkedin.android",
        "com.ninegag.android.app",
        "com.imgur.mobile",
    )

    /** Tier 2: Video & streaming apps. */
    val TIER_2_VIDEO_PACKAGES: Set<String> = setOf(
        "com.google.android.youtube",
        "tv.twitch.android.app",
        "com.netflix.mediaclient",
        "com.disney.disneyplus",
        "com.amazon.avod.thirdpartyclient",
        "com.wbd.stream",
        "bbc.iplayer.android",
    )

    /**
     * Explicit Day-0 safety exclusions: primary messengers (which Android lumps into
     * `CATEGORY_SOCIAL`) and web browsers (which break OAuth/banking redirects if guarded on Day 0).
     */
    val NEVER_SUGGEST_PACKAGES: Set<String> = setOf(
        // Primary messengers
        "com.whatsapp",
        "com.whatsapp.w4b",
        "org.thoughtcrime.securesms",
        "org.telegram.messenger",
        "org.telegram.messenger.web",
        "com.facebook.orca",
        "com.discord",
        // Web browsers
        "com.android.chrome",
        "com.chrome.beta",
        "com.chrome.dev",
        "org.mozilla.firefox",
        "com.brave.browser",
        "com.opera.browser",
        "com.microsoft.emmx",
        "com.sec.android.app.sbrowser",
        "com.duckduckgo.mobile.android",
        "com.vivaldi.browser",
    )

    private val KNOWN_DIALER_PACKAGES: Set<String> = setOf(
        "com.android.dialer",
        "com.google.android.dialer",
        "com.samsung.android.dialer",
        "com.android.phone",
        "com.android.server.telecom",
        "com.oneplus.dialer",
        "com.asus.asusincallui",
    )

    fun suggest(
        installedApps: List<InstalledApp>,
        gamePackageNames: Set<String> = emptySet(),
        pinnedQuickActions: List<InstalledApp> = emptyList(),
        dialerPackageName: String? = null,
    ): SuggestedDistractions {
        val normalizedDialer = dialerPackageName?.trim()?.takeIf { it.isNotEmpty() }
        val pinnedComponents: Set<ComponentKey> = pinnedQuickActions
            .mapTo(HashSet(pinnedQuickActions.size)) { it.component }

        val eligible = installedApps
            .filter { app ->
                !app.isShortcut &&
                    app.component.packageName != normalizedDialer &&
                    !isKnownDialer(app.component.packageName)
            }
            .sortedBy { it.label.lowercase() }

        val suggested = ArrayList<InstalledApp>()
        val remaining = ArrayList<InstalledApp>()

        for (app in eligible) {
            val pkg = app.component.packageName
            val isDistractionMatch =
                pkg !in NEVER_SUGGEST_PACKAGES &&
                    app.component !in pinnedComponents &&
                    (pkg in TIER_1_SOCIAL_PACKAGES || pkg in TIER_2_VIDEO_PACKAGES || pkg in gamePackageNames)
            if (isDistractionMatch) {
                suggested.add(app)
            } else {
                remaining.add(app)
            }
        }

        return SuggestedDistractions(
            suggested = suggested,
            remaining = remaining,
        )
    }

    private fun isKnownDialer(packageName: String): Boolean {
        val lower = packageName.lowercase()
        return lower in KNOWN_DIALER_PACKAGES || lower.endsWith(".dialer")
    }
}
