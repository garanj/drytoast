package com.garan.drytoast.core.onboarding

import com.garan.drytoast.core.model.AppShortcut
import com.garan.drytoast.core.model.BaseProfileSettings
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.CustomProfile
import com.garan.drytoast.core.model.DryToastSettings
import com.garan.drytoast.core.model.GeneralSettings
import com.garan.drytoast.core.model.HomeSetupPromptKind
import com.garan.drytoast.core.model.HomeSetupPromptResolver
import com.garan.drytoast.core.model.InstalledApp
import com.garan.drytoast.core.model.StagedSettingsSnapshot
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class HomeSetupPromptAndSuggesterTest {

    private val baseNow = 1_700_000_000_000L
    private val cameraApp = InstalledApp(ComponentKey("com.android.camera2", "CameraActivity"), "Camera")
    private val messagesApp = InstalledApp(ComponentKey("com.google.android.apps.messaging", "Main"), "Messages")
    private val mapsApp = InstalledApp(ComponentKey("com.google.android.apps.maps", "MapsActivity"), "Maps")
    private val calendarApp = InstalledApp(ComponentKey("com.google.android.calendar", "AllInOne"), "Calendar")
    private val clockApp = InstalledApp(ComponentKey("com.google.android.deskclock", "DeskClock"), "Clock")
    private val notesApp = InstalledApp(ComponentKey("com.google.android.keep", "BrowseActivity"), "Keep Notes")
    private val musicApp = InstalledApp(ComponentKey("com.spotify.music", "MainActivity"), "Spotify")
    private val secondBrowser = InstalledApp(ComponentKey("org.mozilla.firefox", "App"), "Firefox")
    private val workProfile = CustomProfile(id = "work", name = "Work", priority = 0)

    @Test
    fun `resolver never prompts before onboarding completes or for upgrading users without timestamp`() {
        val preOnboarding = DryToastSettings(
            general = GeneralSettings(hasCompletedOnboarding = false),
        )
        assertThat(
            HomeSetupPromptResolver.resolve(preOnboarding, isHardenedModeActive = false, nowEpochMillis = baseNow),
        ).isNull()

        // Upgrading v0.5.4 user: hasCompletedOnboarding == true, onboardingCompletedAtEpochMillis == null
        val upgradingExistingUser = DryToastSettings(
            general = GeneralSettings(
                hasCompletedOnboarding = true,
                onboardingCompletedAtEpochMillis = null,
            ),
        )
        assertThat(
            HomeSetupPromptResolver.resolve(
                upgradingExistingUser,
                isHardenedModeActive = false,
                nowEpochMillis = baseNow,
            ),
        ).isNull()
    }

    @Test
    fun `resolver steps from PIN_DAILY_TOOLS to SET_UP_FOCUS_PROFILE and retires on completion`() {
        val skippedQuickActions = DryToastSettings(
            general = GeneralSettings(
                hasCompletedOnboarding = true,
                onboardingCompletedAtEpochMillis = baseNow,
            ),
        )
        assertThat(
            HomeSetupPromptResolver.resolve(
                skippedQuickActions,
                isHardenedModeActive = false,
                nowEpochMillis = baseNow + 60_000L,
            ),
        ).isEqualTo(HomeSetupPromptKind.PIN_DAILY_TOOLS)

        val withQuickActionsNoProfiles = skippedQuickActions.copy(
            baseProfile = BaseProfileSettings(quickActions = listOf(messagesApp, cameraApp)),
        )
        assertThat(
            HomeSetupPromptResolver.resolve(
                withQuickActionsNoProfiles,
                isHardenedModeActive = false,
                nowEpochMillis = baseNow + 60_000L,
            ),
        ).isEqualTo(HomeSetupPromptKind.SET_UP_FOCUS_PROFILE)

        val withDisabledStarterProfiles = withQuickActionsNoProfiles.copy(
            customProfiles = StarterProfilesFactory.create().profiles,
        )
        assertThat(
            HomeSetupPromptResolver.resolve(
                withDisabledStarterProfiles,
                isHardenedModeActive = false,
                nowEpochMillis = baseNow + 60_000L,
            ),
        ).isEqualTo(HomeSetupPromptKind.SET_UP_FOCUS_PROFILE)

        val completedBoth = withQuickActionsNoProfiles.copy(
            customProfiles = listOf(workProfile),
        )
        assertThat(
            HomeSetupPromptResolver.resolve(
                completedBoth,
                isHardenedModeActive = false,
                nowEpochMillis = baseNow + 60_000L,
            ),
        ).isNull()
    }

    @Test
    fun `resolver permanently silences all prompts on single dismiss, 72h expiry, lock, or hardened mode`() {
        val freshEmpty = DryToastSettings(
            general = GeneralSettings(
                hasCompletedOnboarding = true,
                onboardingCompletedAtEpochMillis = baseNow,
            ),
        )

        // Single dismiss silences even when BOTH quickActions and customProfiles are empty
        val dismissed = freshEmpty.copy(
            general = freshEmpty.general.copy(hasDismissedHomeSetupPrompt = true),
        )
        assertThat(
            HomeSetupPromptResolver.resolve(dismissed, isHardenedModeActive = false, nowEpochMillis = baseNow),
        ).isNull()

        // Just before 72h -> still active; at 72h -> permanently retired
        val windowMs = HomeSetupPromptResolver.HOME_SETUP_PROMPT_WINDOW_MILLIS
        assertThat(
            HomeSetupPromptResolver.resolve(
                freshEmpty,
                isHardenedModeActive = false,
                nowEpochMillis = baseNow + windowMs - 1L,
            ),
        ).isEqualTo(HomeSetupPromptKind.PIN_DAILY_TOOLS)
        assertThat(
            HomeSetupPromptResolver.resolve(
                freshEmpty,
                isHardenedModeActive = false,
                nowEpochMillis = baseNow + windowMs,
            ),
        ).isNull()

        // Settings Lock or Hardened Mode hides prompt
        assertThat(
            HomeSetupPromptResolver.resolve(
                freshEmpty.copy(isSettingsLocked = true),
                isHardenedModeActive = false,
                nowEpochMillis = baseNow,
            ),
        ).isNull()
        assertThat(
            HomeSetupPromptResolver.resolve(
                freshEmpty,
                isHardenedModeActive = true,
                nowEpochMillis = baseNow,
            ),
        ).isNull()
    }

    @Test
    fun `resolver reads editableSnapshot so staged profile creation retires prompt immediately`() {
        val liveWithRequireReboot = DryToastSettings(
            general = GeneralSettings(
                requireRebootForSettingsChange = true,
                hasCompletedOnboarding = true,
                onboardingCompletedAtEpochMillis = baseNow,
            ),
            baseProfile = BaseProfileSettings(quickActions = listOf(cameraApp)),
        )
        val stagedWithProfile = liveWithRequireReboot.copy(
            stagedShadow = StagedSettingsSnapshot(
                general = liveWithRequireReboot.general,
                baseProfile = liveWithRequireReboot.baseProfile,
                customProfiles = listOf(workProfile),
            ),
        )
        assertThat(
            HomeSetupPromptResolver.resolve(
                stagedWithProfile,
                isHardenedModeActive = false,
                nowEpochMillis = baseNow + 1_000L,
            ),
        ).isNull()
    }

    @Test
    fun `suggester strictly excludes active and OEM dialers while picking diverse essential utilities`() {
        val customOemDialer = InstalledApp(ComponentKey("com.oem.customvoice", "DialActivity"), "Phone")
        val googleDialer = InstalledApp(ComponentKey("com.google.android.dialer", "DialtactsActivity"), "Phone")
        val smsAlternative = InstalledApp(ComponentKey("org.thoughtcrime.securesms", "Main"), "Signal")
        val shortcutItem = AppShortcut(cameraApp.component, "selfie", "Take selfie", "Camera").toQuickActionApp()

        val allInstalled = listOf(
            customOemDialer,
            googleDialer,
            messagesApp,
            smsAlternative,
            cameraApp,
            mapsApp,
            calendarApp,
            clockApp,
            notesApp,
            musicApp,
            secondBrowser,
            shortcutItem,
        )

        val result = OnboardingEssentialSuggester.suggest(
            installedApps = allInstalled,
            dialerPackageName = "com.oem.customvoice",
        )

        // Phone / Dialer packages and app shortcuts MUST NEVER appear in automatic suggestions
        assertThat(result.suggested).doesNotContain(customOemDialer)
        assertThat(result.suggested).doesNotContain(googleDialer)
        assertThat(result.suggested).doesNotContain(shortcutItem)

        // Picks at most one app per essential category (e.g. Messages picked, second messaging app placed in remaining)
        assertThat(result.suggested)
            .containsExactly(messagesApp, cameraApp, mapsApp, calendarApp, clockApp, notesApp, musicApp)
            .inOrder()
        assertThat(result.remaining).contains(smsAlternative)
        assertThat(result.remaining).contains(secondBrowser)
        assertThat(result.remaining).doesNotContain(customOemDialer)
    }
}
