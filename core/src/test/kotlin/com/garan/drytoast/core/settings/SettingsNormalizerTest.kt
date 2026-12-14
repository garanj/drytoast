package com.garan.drytoast.core.settings

import com.garan.drytoast.core.model.BaseProfileSettings
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.CustomProfile
import com.garan.drytoast.core.model.DayOfWeek
import com.garan.drytoast.core.model.DryToastSettings
import com.garan.drytoast.core.model.GeneralSettings
import com.garan.drytoast.core.model.GeoTrigger
import com.garan.drytoast.core.model.InstalledApp
import com.garan.drytoast.core.model.NfcDailyUsage
import com.garan.drytoast.core.model.NfcLatchState
import com.garan.drytoast.core.model.NfcTagEntry
import com.garan.drytoast.core.model.NfcTrigger
import com.garan.drytoast.core.model.NfcTriggerMode
import com.garan.drytoast.core.model.ProfileTrigger
import com.garan.drytoast.core.model.SavedTrigger
import com.garan.drytoast.core.model.ScheduleTrigger
import com.garan.drytoast.core.model.StagedSettingsSnapshot
import com.garan.drytoast.core.model.ThemeMode
import com.garan.drytoast.core.model.TimeOfDay
import com.garan.drytoast.core.model.TriggerRule
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class SettingsNormalizerTest {

    @Test
    fun `normalizeGeneral canonicalizes owner name, lock screen info, break glass uid, and config equality`() {
        val raw = GeneralSettings(
            hardenedOwnerName = "   ",
            hardenedLockScreenInfo = "  If lost call desk  ",
            breakGlassTagUid = "04a1-b2:c3",
            hasSeenFirstRunHint = false,
            hasCompletedOnboarding = false,
            themeMode = ThemeMode.DARK,
        )
        val normalized = SettingsNormalizer.normalizeGeneral(raw)
        assertThat(normalized.hardenedOwnerName).isEqualTo(GeneralSettings.DEFAULT_HARDENED_OWNER_NAME)
        assertThat(normalized.hardenedLockScreenInfo).isEqualTo("If lost call desk")
        assertThat(normalized.breakGlassTagUid).isEqualTo("04:A1:B2:C3")

        // Changing runtime-only flags (hint, onboarding, themeMode) keeps hasSameConfigurationAs == true
        val differedRuntimeOnly = normalized.copy(
            hasSeenFirstRunHint = true,
            hasCompletedOnboarding = true,
            themeMode = ThemeMode.LIGHT,
        )
        assertThat(raw.hasSameConfigurationAs(differedRuntimeOnly)).isTrue()

        // Changing any reboot-governed field flips hasSameConfigurationAs == false
        assertThat(raw.hasSameConfigurationAs(differedRuntimeOnly.copy(blockNewAppInstalls = true))).isFalse()
        assertThat(raw.hasSameConfigurationAs(differedRuntimeOnly.copy(showAppShortcutsInSearch = false))).isFalse()
    }

    @Test
    fun `normalizeQuickActions filters malformed shortcuts, deduplicates by quickActionKey, and clamps to 7`() {
        val raw = (1..9).flatMap { i ->
            val comp = ComponentKey("com.app$i", "Main", 0L)
            if (i == 1) {
                listOf(
                    InstalledApp(comp, "App 1"),
                    InstalledApp(comp, "App 1 Duplicate"),
                    InstalledApp(comp, "Valid Shortcut", shortcutId = "  s2  ", parentAppLabel = "  App 1  "),
                    InstalledApp(comp, "Duplicate Shortcut", shortcutId = "s2", parentAppLabel = "App 1"),
                )
            } else {
                listOf(InstalledApp(comp, "App $i"))
            }
        }

        val normalized = SettingsNormalizer.normalizeQuickActions(raw)
        assertThat(normalized).hasSize(BaseProfileSettings.MAX_QUICK_ACTIONS)
        assertThat(normalized[0].label).isEqualTo("App 1")
        assertThat(normalized[1].shortcutId).isEqualTo("s2")
        assertThat(normalized[1].parentAppLabel).isEqualTo("App 1")
        assertThat(normalized.map { it.label })
            .containsExactly("App 1", "Valid Shortcut", "App 2", "App 3", "App 4", "App 5", "App 6")
            .inOrder()
    }

    @Test
    fun `normalizeTriggersOnly and normalizeProfilesOnly trim IDs, deduplicate in-place, and sort priority`() {
        val schedule = ProfileTrigger.Schedule(
            ScheduleTrigger(
                days = setOf(DayOfWeek.MONDAY),
                startTime = TimeOfDay(9, 0),
                endTime = TimeOfDay(17, 0),
            ),
        )
        val triggers = SettingsNormalizer.normalizeTriggersOnly(
            listOf(
                SavedTrigger("t1", "First T1", schedule),
                SavedTrigger("t2", "T2", schedule),
                SavedTrigger("  t1  ", "  Updated T1  ", schedule),
            ),
        )
        assertThat(triggers.map { it.id to it.name })
            .containsExactly("t1" to "Updated T1", "t2" to "T2")
            .inOrder()

        val profiles = SettingsNormalizer.normalizeProfilesOnly(
            listOf(
                CustomProfile(id = "p2", name = "Second", priority = 5),
                CustomProfile(
                    id = "p1",
                    name = "First Old",
                    priority = 1,
                    activationRules = listOf(TriggerRule(listOf("  t1  ")), TriggerRule(emptyList())),
                ),
                CustomProfile(
                    id = "  p1 ",
                    name = " First New ",
                    priority = 0,
                    activationRules = listOf(TriggerRule(listOf("  t2 ")), TriggerRule(emptyList())),
                ),
            ),
        )
        assertThat(profiles.map { it.id to it.name })
            .containsExactly("p1" to "First New", "p2" to "Second")
            .inOrder()
        assertThat(profiles.first().activationRules)
            .containsExactly(TriggerRule(listOf("t2")))
    }

    @Test
    fun `normalizeStagedSnapshot migrates legacy inline triggers and syncs live runtime flags`() {
        val inlineGeo = ProfileTrigger.Geo(
            GeoTrigger(latitude = 51.5, longitude = -0.12, radiusMeters = 150),
        )
        val staged = StagedSettingsSnapshot(
            general = GeneralSettings(
                showUnlocks = false,
                hasSeenFirstRunHint = false,
                hasCompletedOnboarding = false,
                themeMode = ThemeMode.DARK,
            ),
            customProfiles = listOf(
                CustomProfile(
                    id = "  commute ",
                    name = " Commute ",
                    priority = 0,
                    trigger = inlineGeo,
                    activationRules = emptyList(),
                ),
            ),
        )
        val liveRuntime = GeneralSettings(
            hasSeenFirstRunHint = true,
            hasCompletedOnboarding = true,
            themeMode = ThemeMode.SYSTEM,
        )

        val normalized = SettingsNormalizer.normalizeStagedSnapshot(staged, liveRuntime)
        assertThat(normalized.general.showUnlocks).isFalse()
        assertThat(normalized.general.hasSeenFirstRunHint).isTrue()
        assertThat(normalized.general.hasCompletedOnboarding).isTrue()
        assertThat(normalized.general.themeMode).isEqualTo(ThemeMode.SYSTEM)
        assertThat(normalized.savedTriggers).hasSize(1)
        assertThat(normalized.savedTriggers.single().id).isEqualTo("trigger-commute")
        assertThat(normalized.customProfiles.single().activationRules)
            .containsExactly(TriggerRule(listOf("trigger-commute")))
    }

    @Test
    fun `normalizeSettings auto-collapses stagedShadow when identical to live and normalizes latches and usage`() {
        val baseSettings = DryToastSettings(
            general = GeneralSettings(hardenedOwnerName = "  Dry Toast  "),
            nfcLatches = mapOf(
                "t-nfc" to NfcLatchState(
                    triggerId = "  t-nfc  ",
                    latchedAtEpochMillis = 100L,
                    latchedByTagUid = "04aabbcc",
                ),
                "blank" to NfcLatchState(triggerId = "   ", latchedAtEpochMillis = 100L),
            ),
            nfcDailyUsage = mapOf(
                "  t-nfc " to NfcDailyUsage(localDate = "2026-12-13", tapCount = 2),
                "zero" to NfcDailyUsage(localDate = "2026-12-13", tapCount = 0),
            ),
            dpcSuspendedPackages = setOf(" com.a ", "   "),
            breakGlassUntilEpochMillis = 0L,
            stagedShadow = StagedSettingsSnapshot(
                general = GeneralSettings(
                    hardenedOwnerName = "Dry Toast",
                    themeMode = ThemeMode.LIGHT,
                ),
            ),
        )

        val normalized = SettingsNormalizer.normalizeSettings(baseSettings)
        assertThat(normalized.stagedShadow).isNull()
        assertThat(normalized.nfcLatches.keys).containsExactly("t-nfc")
        assertThat(normalized.nfcLatches.getValue("t-nfc").latchedByTagUid).isEqualTo("04:AA:BB:CC")
        assertThat(normalized.nfcDailyUsage.keys).containsExactly("t-nfc")
        assertThat(normalized.dpcSuspendedPackages).containsExactly("com.a")
        assertThat(normalized.breakGlassUntilEpochMillis).isNull()
    }

    @Test
    fun `reconcileLatchesAndUsageForTriggers drops deleted triggers and clamps timed session deadlines`() {
        val latches = mapOf(
            "kept-nfc" to NfcLatchState(
                triggerId = "kept-nfc",
                latchedAtEpochMillis = 1_000L,
                expiresAtEpochMillis = 1_000L + 60 * 60_000L,
            ),
            "deleted-nfc" to NfcLatchState(
                triggerId = "deleted-nfc",
                latchedAtEpochMillis = 1_000L,
            ),
        )
        val usage = mapOf(
            "kept-nfc" to NfcDailyUsage("2026-12-13", 1),
            "deleted-nfc" to NfcDailyUsage("2026-12-13", 3),
        )
        val triggers = listOf(
            SavedTrigger(
                id = "kept-nfc",
                name = "Focus",
                trigger = ProfileTrigger.Nfc(
                    NfcTrigger(
                        tags = listOf(NfcTagEntry("04:AA:BB:CC", "Card")),
                        mode = NfcTriggerMode.TIMED_SESSION,
                        durationMinutes = 15,
                    ),
                ),
            ),
        )

        val (reconciledLatches, prunedUsage) = SettingsNormalizer.reconcileLatchesAndUsageForTriggers(
            nfcLatches = latches,
            nfcDailyUsage = usage,
            savedTriggers = triggers,
        )
        assertThat(reconciledLatches.keys).containsExactly("kept-nfc")
        assertThat(reconciledLatches.getValue("kept-nfc").expiresAtEpochMillis)
            .isEqualTo(1_000L + 15 * 60_000L)
        assertThat(prunedUsage.keys).containsExactly("kept-nfc")
    }

    @Test
    fun `normalizeSettings and normalizeStagedSnapshot strip reserved Break-Glass UID from profile NFC tags`() {
        val raw = DryToastSettings(
            general = GeneralSettings(breakGlassTagUid = "04aabbcc"),
            savedTriggers = listOf(
                SavedTrigger(
                    id = "t-nfc",
                    name = "Desk",
                    trigger = ProfileTrigger.Nfc(
                        NfcTrigger(
                            tags = listOf(
                                NfcTagEntry("04:AA:BB:CC", "Colliding"),
                                NfcTagEntry("04:11:22:33", "Distinct"),
                            ),
                        ),
                    ),
                ),
            ),
        )
        val normalized = SettingsNormalizer.normalizeSettings(raw)
        val normalizedNfc = (normalized.savedTriggers.single().trigger as ProfileTrigger.Nfc).nfc
        assertThat(normalizedNfc.tags.map { it.normalizedUid }).containsExactly("04:11:22:33")
    }
}
