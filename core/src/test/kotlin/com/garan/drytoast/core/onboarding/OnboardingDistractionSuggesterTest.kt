package com.garan.drytoast.core.onboarding

import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.InstalledApp
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class OnboardingDistractionSuggesterTest {

    private fun app(pkg: String, label: String): InstalledApp = InstalledApp(
        component = ComponentKey(packageName = pkg, activityName = "$pkg.Main"),
        label = label,
    )

    @Test
    fun suggest_matchesTier1Social_Tier2Video_andCategoryGames() {
        val instagram = app("com.instagram.android", "Instagram")
        val tiktok = app("com.zhiliaoapp.musically", "TikTok")
        val reddit = app("com.reddit.frontpage", "Reddit")
        val youtube = app("com.google.android.youtube", "YouTube")
        val chessGame = app("com.example.chess", "Chess")
        val calendar = app("com.google.android.calendar", "Calendar")

        val result = OnboardingDistractionSuggester.suggest(
            installedApps = listOf(calendar, chessGame, youtube, reddit, tiktok, instagram),
            gamePackageNames = setOf("com.example.chess"),
            dialerPackageName = "com.google.android.dialer",
        )

        assertThat(result.suggested).containsExactly(chessGame, instagram, reddit, tiktok, youtube).inOrder()
        assertThat(result.remaining).containsExactly(calendar)
    }

    @Test
    fun suggest_strictlyExcludesMessengersBrowsersDialerAndPinnedQuickActions() {
        val dialer = app("com.google.android.dialer", "Phone")
        val customDialer = app("com.oem.customphone", "Dialer")
        val whatsapp = app("com.whatsapp", "WhatsApp")
        val signal = app("org.thoughtcrime.securesms", "Signal")
        val discord = app("com.discord", "Discord")
        val chrome = app("com.android.chrome", "Chrome")
        val firefox = app("org.mozilla.firefox", "Firefox")
        val pinnedYoutube = app("com.google.android.youtube", "YouTube")
        val instagram = app("com.instagram.android", "Instagram")

        val result = OnboardingDistractionSuggester.suggest(
            installedApps = listOf(
                dialer,
                customDialer,
                whatsapp,
                signal,
                discord,
                chrome,
                firefox,
                pinnedYoutube,
                instagram,
            ),
            gamePackageNames = setOf("com.whatsapp", "com.android.chrome"),
            pinnedQuickActions = listOf(pinnedYoutube),
            dialerPackageName = "com.oem.customphone",
        )

        assertThat(result.suggested).containsExactly(instagram)
        // Dialer & stock dialer never appear even in remaining; messengers/browsers/pinned remain opt-in
        assertThat(result.remaining.map { it.component.packageName })
            .containsExactly(
                "com.android.chrome",
                "com.discord",
                "org.mozilla.firefox",
                "org.thoughtcrime.securesms",
                "com.whatsapp",
                "com.google.android.youtube",
            )
    }

    @Test
    fun suggest_whenNoDistractionsInstalled_returnsEmptySuggestionsAndSortedRemaining() {
        val maps = app("com.google.android.apps.maps", "Maps")
        val calendar = app("com.google.android.calendar", "Calendar")

        val result = OnboardingDistractionSuggester.suggest(
            installedApps = listOf(maps, calendar),
        )

        assertThat(result.suggested).isEmpty()
        assertThat(result.remaining).containsExactly(calendar, maps).inOrder()
    }
}
