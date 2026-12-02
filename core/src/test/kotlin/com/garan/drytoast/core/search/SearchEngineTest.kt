package com.garan.drytoast.core.search

import com.garan.drytoast.core.gatekeeper.IntentGatekeeper
import com.garan.drytoast.core.model.AppAccessState
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.FrictionPolicy
import com.garan.drytoast.core.model.Profile
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class SearchEngineTest {

    private val gatekeeper = IntentGatekeeper()
    private val matcher = FuzzyMatcher()
    private val engine = SearchEngine(gatekeeper, matcher)

    private val dialerKey = ComponentKey("com.google.android.dialer", "DialtactsActivity")
    private val clockKey = ComponentKey("com.google.android.deskclock", "DeskClock")
    private val slackKey = ComponentKey("com.Slack", "MainActivity")
    private val youtubeKey = ComponentKey("com.google.android.youtube", "HomeActivity")

    private val installedApps = listOf(
        AppSearchCandidate(dialerKey, "Phone"),
        AppSearchCandidate(clockKey, "Clock"),
        AppSearchCandidate(slackKey, "Slack"),
        AppSearchCandidate(youtubeKey, "YouTube"),
    )

    private val launcherActions = listOf(
        ActionCandidate("settings", "Dry Toast Settings", shortcutKeyword = "settings"),
        ActionCandidate("wallpaper", "Set Pure Black Wallpaper", shortcutKeyword = "wallpaper"),
        ActionCandidate("feedback", "Send Feedback", shortcutKeyword = "feedback"),
    )

    private val defaultDialerPackage = "com.google.android.dialer"

    @Test
    fun `blocked apps never appear in search results`() {
        val workProfile = Profile(
            id = "work",
            name = "Work",
            appRules = mapOf(
                youtubeKey to AppAccessState.Blocked,
            ),
        )

        val results = engine.search(
            query = "you",
            candidates = installedApps,
            actions = launcherActions,
            profile = workProfile,
            defaultDialerPackage = defaultDialerPackage,
        )

        assertThat(results).isEmpty()
    }

    @Test
    fun `dialer appears in search results even during strict bedtime lockout`() {
        val bedtimeProfile = Profile(
            id = "bedtime",
            name = "Bedtime",
            defaultAccess = AppAccessState.Blocked,
        )

        val results = engine.search(
            query = "pho",
            candidates = installedApps,
            actions = launcherActions,
            profile = bedtimeProfile,
            defaultDialerPackage = defaultDialerPackage,
        )

        assertThat(results).hasSize(1)
        val match = results.first()
        assertThat((match.item as SearchItem.App).component).isEqualTo(dialerKey)
        assertThat(match.item.accessState).isEqualTo(AppAccessState.Direct)
    }

    @Test
    fun `unified search matches launcher actions directly without prefix`() {
        val ambientProfile = Profile(id = "ambient", name = "Ambient")

        val settingsResults = engine.search(
            query = "set",
            candidates = installedApps,
            actions = launcherActions,
            profile = ambientProfile,
            defaultDialerPackage = defaultDialerPackage,
        )

        val actionIds = settingsResults.mapNotNull { (it.item as? SearchItem.Action)?.id }
        assertThat(actionIds).contains("settings")
        assertThat(actionIds).contains("wallpaper")

        val feedbackResults = engine.search(
            query = "feed",
            candidates = installedApps,
            actions = launcherActions,
            profile = ambientProfile,
            defaultDialerPackage = defaultDialerPackage,
        )
        assertThat(feedbackResults).hasSize(1)
        assertThat((feedbackResults.single().item as SearchItem.Action).id).isEqualTo("feedback")
    }

    @Test
    fun `colon and comma prefixes are not treated as special action filter syntax`() {
        val ambientProfile = Profile(id = "ambient", name = "Ambient")

        assertThat(
            engine.search(
                query = ":",
                candidates = installedApps,
                actions = launcherActions,
                profile = ambientProfile,
                defaultDialerPackage = defaultDialerPackage,
            ),
        ).isEmpty()

        assertThat(
            engine.search(
                query = ",",
                candidates = installedApps,
                actions = launcherActions,
                profile = ambientProfile,
                defaultDialerPackage = defaultDialerPackage,
            ),
        ).isEmpty()

        assertThat(
            engine.search(
                query = ":settings",
                candidates = installedApps,
                actions = launcherActions,
                profile = ambientProfile,
                defaultDialerPackage = defaultDialerPackage,
            ),
        ).isEmpty()

        assertThat(
            engine.search(
                query = ",wallpaper",
                candidates = installedApps,
                actions = launcherActions,
                profile = ambientProfile,
                defaultDialerPackage = defaultDialerPackage,
            ),
        ).isEmpty()
    }

    @Test
    fun `apps rank ahead of actions at equal match tiers while exact action keywords beat partial app matches`() {
        val ambientProfile = Profile(id = "ambient", name = "Ambient")
        val systemSettingsKey = ComponentKey("com.android.settings", "Settings")
        val settingsHelperKey = ComponentKey("com.example.settingshelper", "MainActivity")
        val wallpapersAppKey = ComponentKey("com.google.android.apps.wallpaper", "PickerActivity")
        val candidates = installedApps + listOf(
            AppSearchCandidate(systemSettingsKey, "Settings"),
            AppSearchCandidate(settingsHelperKey, "Settings Suggestions"),
            AppSearchCandidate(wallpapersAppKey, "Wallpapers"),
        )

        // 1. Partial prefix "set": both System Settings and Settings Suggestions (PREFIX apps)
        // rank ahead of Dry Toast Settings & Set Pure Black Wallpaper (PREFIX actions).
        val prefixResults = engine.search(
            query = "set",
            candidates = candidates,
            actions = launcherActions,
            profile = ambientProfile,
            defaultDialerPackage = defaultDialerPackage,
        )
        assertThat(prefixResults.map { it.item.label }).containsExactly(
            "Settings",
            "Settings Suggestions",
            "Dry Toast Settings",
            "Set Pure Black Wallpaper",
        ).inOrder()

        // 2. Full keyword "settings": System Settings (EXACT app) is #1, Dry Toast Settings
        // (EXACT action keyword) beats Settings Suggestions (PREFIX app) for #2!
        val exactSettingsResults = engine.search(
            query = "settings",
            candidates = candidates,
            actions = launcherActions,
            profile = ambientProfile,
            defaultDialerPackage = defaultDialerPackage,
        )
        assertThat(exactSettingsResults.map { it.item.label }).containsExactly(
            "Settings",
            "Dry Toast Settings",
            "Settings Suggestions",
        ).inOrder()

        // 3. Full keyword "wallpaper": Set Pure Black Wallpaper (EXACT action keyword)
        // ranks #1 above Wallpapers (PREFIX app)!
        val wallpaperResults = engine.search(
            query = "wallpaper",
            candidates = candidates,
            actions = launcherActions,
            profile = ambientProfile,
            defaultDialerPackage = defaultDialerPackage,
        )
        assertThat(wallpaperResults.map { it.item.label }).containsExactly(
            "Set Pure Black Wallpaper",
            "Wallpapers",
        ).inOrder()
    }

    @Test
    fun `cross-word subsequence noise on action labels does not pollute app search or block direct auto-launch`() {
        val ambientProfile = Profile(id = "ambient", name = "Ambient")
        val calendarKey = ComponentKey("com.google.android.calendar", "AllInOneActivity")
        val candidates = installedApps + AppSearchCandidate(calendarKey, "Calendar")

        // "sla" would match s-et pure b-la-ck wallpaper as a subsequence if unfiltered;
        // Slack must be the sole result and auto-launch cleanly.
        val slackResponse = engine.searchWithAutoLaunch(
            query = "sla",
            candidates = candidates,
            actions = launcherActions,
            profile = ambientProfile,
            defaultDialerPackage = defaultDialerPackage,
        )
        assertThat(slackResponse.results).hasSize(1)
        assertThat((slackResponse.autoLaunchCandidate as? SearchItem.App)?.component).isEqualTo(slackKey)

        // "cale" would match set pure bl-ac-k w-al-lpap-e-r as a subsequence if unfiltered;
        // Calendar must be the sole result and auto-launch cleanly.
        val calendarResponse = engine.searchWithAutoLaunch(
            query = "cale",
            candidates = candidates,
            actions = launcherActions,
            profile = ambientProfile,
            defaultDialerPackage = defaultDialerPackage,
        )
        assertThat(calendarResponse.results).hasSize(1)
        assertThat((calendarResponse.autoLaunchCandidate as? SearchItem.App)?.component).isEqualTo(calendarKey)
    }

    @Test
    fun `action auto-launches only on unique exact match and never on partial prefix`() {
        val ambientProfile = Profile(id = "ambient", name = "Ambient")

        val partialResponse = engine.searchWithAutoLaunch(
            query = "wall",
            candidates = installedApps,
            actions = launcherActions,
            profile = ambientProfile,
            defaultDialerPackage = defaultDialerPackage,
        )
        assertThat(partialResponse.results).hasSize(1)
        assertThat(partialResponse.autoLaunchCandidate).isNull()

        val exactResponse = engine.searchWithAutoLaunch(
            query = "wallpaper",
            candidates = installedApps,
            actions = launcherActions,
            profile = ambientProfile,
            defaultDialerPackage = defaultDialerPackage,
        )
        assertThat(exactResponse.results).hasSize(1)
        assertThat((exactResponse.autoLaunchCandidate as? SearchItem.Action)?.id).isEqualTo("wallpaper")
    }

    @Test
    fun `reverse search drag prevents auto-launch on unique match for guarded apps`() {
        val focusProfile = Profile(
            id = "focus",
            name = "Focus",
            appRules = mapOf(
                slackKey to AppAccessState.Guarded(FrictionPolicy.TypedIntention),
            ),
        )

        // Query "sla" uniquely matches Slack, but Slack is Guarded.
        val searchResponse = engine.searchWithAutoLaunch(
            query = "sla",
            candidates = installedApps,
            actions = launcherActions,
            profile = focusProfile,
            defaultDialerPackage = defaultDialerPackage,
        )

        assertThat(searchResponse.results).hasSize(1)
        // Reverse search drag prevents auto-launch on partial prefix
        assertThat(searchResponse.autoLaunchCandidate).isNull()
    }

    @Test
    fun `direct app auto-launches on unique match when prefix matches`() {
        val ambientProfile = Profile(id = "ambient", name = "Ambient")

        // Query "clo" uniquely matches Clock, which is Direct.
        val searchResponse = engine.searchWithAutoLaunch(
            query = "clo",
            candidates = installedApps,
            actions = launcherActions,
            profile = ambientProfile,
            defaultDialerPackage = defaultDialerPackage,
        )

        assertThat(searchResponse.results).hasSize(1)
        assertThat(searchResponse.autoLaunchCandidate).isNotNull()
        assertThat((searchResponse.autoLaunchCandidate as SearchItem.App).component).isEqualTo(clockKey)
    }

    @Test
    fun `equal score candidates are sorted deterministically by label then component key`() {
        val ambientProfile = Profile(id = "ambient", name = "Ambient")
        val tiedCandidates = listOf(
            AppSearchCandidate(ComponentKey("com.example.z", "MainActivity"), "Canvas"),
            AppSearchCandidate(ComponentKey("com.example.b", "MainActivity"), "Camera"),
            AppSearchCandidate(ComponentKey("com.example.a", "MainActivity"), "Camera"),
        )

        val results = engine.search(
            query = "ca",
            candidates = tiedCandidates,
            actions = emptyList(),
            profile = ambientProfile,
            defaultDialerPackage = defaultDialerPackage,
        )

        assertThat(results).hasSize(3)
        assertThat(results[0].item.label).isEqualTo("Camera")
        assertThat((results[0].item as SearchItem.App).component.packageName).isEqualTo("com.example.a")
        assertThat(results[1].item.label).isEqualTo("Camera")
        assertThat((results[1].item as SearchItem.App).component.packageName).isEqualTo("com.example.b")
        assertThat(results[2].item.label).isEqualTo("Canvas")
    }

    @Test
    fun `action candidate uses maxOf keywordScore and labelScore`() {
        val ambientProfile = Profile(id = "ambient", name = "Ambient")
        val actions = listOf(
            ActionCandidate(id = "clock_action", label = "Clock", shortcutKeyword = "alarm clock"),
        )

        val results = engine.search(
            query = "clock",
            candidates = emptyList(),
            actions = actions,
            profile = ambientProfile,
            defaultDialerPackage = defaultDialerPackage,
        )

        assertThat(results).hasSize(1)
        assertThat(results.first().score).isEqualTo(FuzzyMatcher.SCORE_EXACT)
        assertThat(results.first().matchType).isEqualTo(MatchType.EXACT)
    }

    @Test
    fun `direct app search reuses cached directItem instance without allocating new wrapper`() {
        val ambientProfile = Profile(id = "ambient", name = "Ambient")
        val candidate = AppSearchCandidate(clockKey, "Clock")

        val results = engine.search(
            query = "clo",
            candidates = listOf(candidate),
            actions = emptyList(),
            profile = ambientProfile,
            defaultDialerPackage = defaultDialerPackage,
        )

        assertThat(results).hasSize(1)
        assertThat(results.first().item).isSameInstanceAs(candidate.directItem)
    }
}
