package com.garan.drytoast.ui

import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.garan.drytoast.core.model.AntiMetrics
import com.garan.drytoast.core.model.AppAccessState
import com.garan.drytoast.core.model.BarcodeScanButtonVisibility
import com.garan.drytoast.core.model.BarcodeSymbology
import com.garan.drytoast.core.model.BarcodeTagHasher
import com.garan.drytoast.core.model.BaseProfileSettings
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.CustomProfile
import com.garan.drytoast.core.model.DayOfWeek
import com.garan.drytoast.core.model.DryToastSettings
import com.garan.drytoast.core.model.FrictionPolicy
import com.garan.drytoast.core.model.GeneralSettings
import com.garan.drytoast.core.model.HomeSetupPromptResolver
import com.garan.drytoast.core.model.HomeTextAlignment
import com.garan.drytoast.core.model.InstalledApp
import com.garan.drytoast.core.model.NfcLatchState
import com.garan.drytoast.core.model.NfcTagEntry
import com.garan.drytoast.core.model.NfcTrigger
import com.garan.drytoast.core.model.NfcTriggerMode
import com.garan.drytoast.core.model.ProfileTrigger
import com.garan.drytoast.core.model.SavedTrigger
import com.garan.drytoast.core.model.TimeOfDay
import com.garan.drytoast.core.model.TimeWindow
import com.garan.drytoast.core.model.TriggerRule
import com.garan.drytoast.core.port.NoOpHapticEngine
import com.garan.drytoast.core.search.FuzzyMatcher
import com.garan.drytoast.ui.home.HomeAppearanceSpec
import com.garan.drytoast.ui.home.LocalHomeAppearance
import com.garan.drytoast.ui.home.LocalizedAntiMetricsFormatter
import com.garan.drytoast.ui.onboarding.OnboardingScreen
import com.garan.drytoast.ui.onboarding.OnboardingTestTags
import com.garan.drytoast.ui.search.QuickActionRow
import com.garan.drytoast.ui.search.QuickActionUiItem
import com.garan.drytoast.ui.search.SearchUiState
import com.garan.drytoast.ui.settings.DryToastIcons
import com.garan.drytoast.ui.settings.DryToastSettingsScreen
import com.garan.drytoast.ui.settings.HardenedModeTestTags
import com.garan.drytoast.ui.settings.NfcAutoLockEditorFields
import com.garan.drytoast.ui.settings.ProfilesTestTags
import com.garan.drytoast.ui.settings.ScheduleEditorFields
import com.garan.drytoast.ui.settings.SettingsLockScreen
import com.garan.drytoast.ui.settings.SettingsUiState
import com.garan.drytoast.ui.settings.TriggerEditorSheet
import com.garan.drytoast.ui.settings.formatNfcSummary
import com.garan.drytoast.ui.settings.leadingIcon
import com.garan.drytoast.ui.theme.DryToastTheme
import com.google.common.truth.Truth.assertThat
import kotlinx.collections.immutable.persistentListOf
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Phase3UxLocalizationAndPolishTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun localizedAntiMetricsAndPolishHelpCommand_formatAndMatchCleanly() {
        val baseRes = composeRule.activity.resources
        val metrics = AntiMetrics(restDurationMs = 2L * 3_600_000L + 15L * 60_000L, unlockCount = 3)
        assertThat(LocalizedAntiMetricsFormatter.formatStatus(baseRes, metrics))
            .isEqualTo("REST 2H 15M  ·  3 UNLOCKS")

        val deConfig = Configuration(baseRes.configuration).apply { setLocale(Locale.GERMAN) }
        val deRes = composeRule.activity.createConfigurationContext(deConfig).resources
        assertThat(LocalizedAntiMetricsFormatter.formatStatus(deRes, metrics))
            .isEqualTo("RUHE 2STD 15M  ·  3 ENTSPERRUNGEN")

        val plConfig = Configuration(baseRes.configuration).apply { setLocale(Locale.forLanguageTag("pl")) }
        val plRes = composeRule.activity.createConfigurationContext(plConfig).resources
        val plFeedbackLabel = plRes.getString(com.garan.drytoast.R.string.action_send_feedback)
        val plHelpCommands = plRes.getString(com.garan.drytoast.R.string.home_help_item_commands_body)
        assertThat(plHelpCommands).contains("opinię")
        assertThat(
            FuzzyMatcher().matchNormalized(
                FuzzyMatcher.normalize("opinię"),
                FuzzyMatcher.normalize(plFeedbackLabel),
            ),
        ).isGreaterThan(0)
    }

    @Test
    fun settingsScreen_reportsEnabledProfileCountsAccurately() {
        val p1 = CustomProfile(id = "p1", name = "Work", priority = 0, enabled = true, colorIndex = 0)
        val p2 = CustomProfile(id = "p2", name = "Night", priority = 1, enabled = false, colorIndex = 1)
        val uiState = SettingsUiState(
            customProfiles = persistentListOf(p1, p2),
            isLoading = false,
        )

        composeRule.setContent {
            DryToastTheme {
                DryToastSettingsScreen(
                    uiState = uiState,
                    onBack = {},
                    onNavigateToConfigureApps = {},
                    onUpdateShowUnlocks = {},
                    onUpdateShowRest = {},
                    onUpdateRequireFullTyping = {},
                    onUpdateDefaultFriction = {},
                    onAddQuickAction = {},
                    onRemoveQuickAction = {},
                )
            }
        }

        composeRule.onNodeWithText("2 profiles (1 enabled)")
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun homeScanButtonAutoMode_showsForBreakGlassBarcodeWhenProfilesOrBreakGlassActive() {
        val baseAuto = SearchUiState(
            generalSettings = GeneralSettings(barcodeScanButtonVisibility = BarcodeScanButtonVisibility.AUTO),
            hasEnabledBarcodeProfile = false,
            hasBreakGlassBarcodeTag = true,
        )
        assertThat(baseAuto.shouldShowHomeScanButton(hasCameraHardware = true)).isFalse()

        val withActiveProfile = baseAuto.copy(
            activeProfiles = persistentListOf(CustomProfile(id = "work", name = "Work", priority = 0, colorIndex = 0)),
        )
        assertThat(withActiveProfile.shouldShowHomeScanButton(hasCameraHardware = true)).isTrue()

        val withActiveBreakGlass = baseAuto.copy(breakGlassRemainingMinutes = 10)
        assertThat(withActiveBreakGlass.shouldShowHomeScanButton(hasCameraHardware = true)).isTrue()
        assertThat(withActiveBreakGlass.shouldShowHomeScanButton(hasCameraHardware = false)).isFalse()
    }

    @Test
    fun homeSetupPromptResolver_hidesPromptWhenLatchLocksSettings() {
        val nowMillis = 1_800_000_000_000L
        val tagTrigger = SavedTrigger(
            id = "t-lock",
            name = "Desk Lock",
            trigger = ProfileTrigger.Nfc(
                NfcTrigger(
                    tags = listOf(NfcTagEntry(uid = "04:AA:BB:CC")),
                    mode = NfcTriggerMode.TOGGLE_ON_TAP,
                    lockSettingsWhileActive = true,
                ),
            ),
        )
        val profile = CustomProfile(
            id = "p-lock",
            name = "Desk",
            priority = 0,
            enabled = true,
            colorIndex = 0,
            activationRules = listOf(TriggerRule(listOf("t-lock"))),
        )
        val settings = DryToastSettings(
            general = GeneralSettings(
                hasCompletedOnboarding = true,
                onboardingCompletedAtEpochMillis = nowMillis - 60_000L,
            ),
            baseProfile = BaseProfileSettings(quickActions = emptyList()),
            customProfiles = listOf(profile),
            savedTriggers = listOf(tagTrigger),
            nfcLatches = mapOf(
                "t-lock" to NfcLatchState(triggerId = "t-lock", latchedAtEpochMillis = nowMillis - 1_000L),
            ),
        )

        assertThat(settings.isEffectivelySettingsLocked(nowMillis)).isTrue()
        assertThat(
            HomeSetupPromptResolver.resolve(
                settings = settings,
                isHardenedModeActive = false,
                nowEpochMillis = nowMillis,
            ),
        ).isNull()
    }

    @Test
    fun tagFormattingIconsAndEditorLockPreservation_workCohesively() {
        val barcode = BarcodeTagHasher.createRegisteredBarcode(
            rawPayload = "9780140449136",
            symbology = BarcodeSymbology.EAN_13,
            label = "Book",
            id = "bc-1",
            iterations = 1_000,
        )
        val weekdayNfc = NfcTrigger(
            barcodeTags = listOf(barcode),
            mode = NfcTriggerMode.AUTO_LOCK,
            autoLockDays = setOf(
                DayOfWeek.MONDAY,
                DayOfWeek.TUESDAY,
                DayOfWeek.WEDNESDAY,
                DayOfWeek.THURSDAY,
                DayOfWeek.FRIDAY,
            ),
            autoLockTime = TimeOfDay(9, 0),
            autoLockEndTime = TimeOfDay(17, 0),
        )
        assertThat(ProfileTrigger.Nfc(weekdayNfc).leadingIcon())
            .isEqualTo(com.garan.drytoast.barcode.BarcodeScannerIcons.BarcodeScan)
        assertThat(formatNfcSummary(weekdayNfc, composeRule.activity.resources))
            .contains("Scheduled 09:00 – 17:00 (Weekdays)")

        val nfcWithCard = weekdayNfc.copy(tags = listOf(NfcTagEntry(uid = "04:11:22:33")))
        assertThat(ProfileTrigger.Nfc(nfcWithCard).leadingIcon()).isEqualTo(DryToastIcons.Nfc)

        var savedTrigger: ProfileTrigger? = null
        composeRule.setContent {
            DryToastTheme {
                TriggerEditorSheet(
                    initialName = "Flexible Tag",
                    initialTrigger = ProfileTrigger.Nfc(
                        NfcTrigger(
                            tags = listOf(NfcTagEntry(uid = "04:11:22:33")),
                            mode = NfcTriggerMode.TOGGLE_ON_TAP,
                            lockSettingsWhileActive = true,
                        ),
                    ),
                    isNewTrigger = false,
                    onSaveTrigger = { _, t -> savedTrigger = t },
                    onDismiss = {},
                )
            }
        }

        // Switching from TOGGLE_ON_TAP (with explicit lockSettingsWhileActive = true) to TIMED_SESSION preserves true
        composeRule.onNodeWithTag(ProfilesTestTags.TRIGGER_EDITOR_NFC_MODE_TIMED)
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        composeRule.onNodeWithTag(ProfilesTestTags.TRIGGER_EDITOR_SAVE_BUTTON)
            .performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()

        val savedNfc = (checkNotNull(savedTrigger) as ProfileTrigger.Nfc).nfc
        assertThat(savedNfc.mode).isEqualTo(NfcTriggerMode.TIMED_SESSION)
        assertThat(savedNfc.lockSettingsWhileActive).isTrue()
    }

    @Test
    fun nfcAutoLockSafetyWarning_onlyAppearsWhenLockSettingsWhileActiveIsOn() {
        val lockSwitchState = androidx.compose.runtime.mutableStateOf(false)
        composeRule.setContent {
            DryToastTheme {
                NfcAutoLockEditorFields(
                    autoLockDays = NfcTrigger.DEFAULT_AUTO_LOCK_DAYS,
                    onAutoLockDaysChange = {},
                    autoLockTime = TimeOfDay(9, 0),
                    onEditAutoLockTimeClick = {},
                    autoLockHasEndTime = false,
                    onAutoLockHasEndTimeChange = {},
                    autoLockEndTime = TimeOfDay(17, 0),
                    onEditAutoLockEndTimeClick = {},
                    lockSettingsWhileActive = lockSwitchState.value,
                )
            }
        }

        val warningText = composeRule.activity.getString(
            com.garan.drytoast.R.string.trigger_nfc_safety_tag_only_warning,
        )
        composeRule.onNodeWithText(warningText).assertDoesNotExist()

        lockSwitchState.value = true
        composeRule.waitForIdle()
        composeRule.onNodeWithText(warningText).assertIsDisplayed()
    }

    @Test
    fun compact320dpLargeFontScale_stacksChallengeOnboardingScheduleAndPreservesCenteredGuardedBadge() {
        // 1. Centered QuickActionRow on 320dp at 1.4x keeps GUARDED badge inside 320dp viewport
        composeRule.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(DpSize(320.dp, 640.dp))) {
                DeviceConfigurationOverride(DeviceConfigurationOverride.FontScale(1.4f)) {
                    DryToastTheme {
                        CompositionLocalProvider(
                            LocalHomeAppearance provides HomeAppearanceSpec(alignment = HomeTextAlignment.CENTER),
                        ) {
                            QuickActionRow(
                                item = QuickActionUiItem(
                                    slotNumber = 1,
                                    component = ComponentKey("com.example.long", "Main", 0L),
                                    label = "Extraordinarily Long Application Title",
                                    accessState = AppAccessState.Guarded(FrictionPolicy.TypedIntention),
                                ),
                                onClick = {},
                                onLongClick = {},
                            )
                        }
                    }
                }
            }
        }
        val guardedBounds = composeRule.onNodeWithText("GUARDED").fetchSemanticsNode().boundsInRoot
        val maxWidthPx = with(composeRule.density) { 320.dp.toPx() } + 1f
        assertThat(guardedBounds.right).isAtMost(maxWidthPx)
        assertThat(guardedBounds.width).isGreaterThan(10f)
    }

    @Test
    fun compact320dpLargeFontScale_stacksChallengeButtonsAndPerDayScheduleCleanly() {
        val screenPhase = androidx.compose.runtime.mutableIntStateOf(0)
        composeRule.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(DpSize(320.dp, 720.dp))) {
                DeviceConfigurationOverride(DeviceConfigurationOverride.FontScale(1.4f)) {
                    DryToastTheme {
                        when (screenPhase.intValue) {
                            0 -> SettingsLockScreen(
                                isSettingsLocked = true,
                                onConfirmSetSettingsLocked = {},
                                onCancel = {},
                                isMultiWindowOverride = false,
                            )
                            1 -> androidx.compose.foundation.layout.Column {
                                ScheduleEditorFields(
                                    selectedDays = setOf(DayOfWeek.WEDNESDAY),
                                    onSelectedDaysChange = {},
                                    sameScheduleEveryDay = false,
                                    onSameScheduleEveryDayChange = {},
                                    uniformAllDay = false,
                                    onUniformAllDayChange = {},
                                    uniformWindow = TimeWindow(TimeOfDay(9, 0), TimeOfDay(17, 0)),
                                    perDayAllDayDays = emptySet(),
                                    onPerDayAllDayDaysChange = {},
                                    perDayWindows = mapOf(
                                        DayOfWeek.WEDNESDAY to TimeWindow(TimeOfDay(9, 0), TimeOfDay(17, 0)),
                                    ),
                                    onSelectTimeEdit = {},
                                    hapticEngine = NoOpHapticEngine,
                                )
                            }
                            else -> OnboardingScreen(
                                initialPage = 3,
                                isDefaultLauncher = false,
                                availableApps = persistentListOf(
                                    InstalledApp(ComponentKey("com.example.a", "Main", 0L), "Notes"),
                                ),
                                selectedQuickActions = persistentListOf(),
                                onQuickActionsChanged = {},
                                onRequestDefaultLauncher = {},
                                onCompleteOnboarding = {},
                            )
                        }
                    }
                }
            }
        }

        // Phase 0: Confirm and Cancel buttons stack vertically at 1.4x (non-overlapping Y ranges in same scroll state)
        composeRule.onNodeWithTag(HardenedModeTestTags.CANCEL_SETTINGS_LOCK_BUTTON).performScrollTo()
        composeRule.waitForIdle()
        val confirmBounds = composeRule.onNodeWithTag(HardenedModeTestTags.CONFIRM_SETTINGS_LOCK_BUTTON)
            .fetchSemanticsNode().boundsInRoot
        val cancelBounds = composeRule.onNodeWithTag(HardenedModeTestTags.CANCEL_SETTINGS_LOCK_BUTTON)
            .fetchSemanticsNode().boundsInRoot
        assertThat(cancelBounds.top).isAtLeast(confirmBounds.bottom - 1f)

        // Phase 1: Custom per-day Wednesday label renders on 1 line (never crushed into multi-line vertical stack)
        screenPhase.intValue = 1
        composeRule.waitForIdle()
        val layoutResults = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        composeRule.onNodeWithText("Wednesday")
            .assertIsDisplayed()
            .fetchSemanticsNode()
            .config[SemanticsActions.GetTextLayoutResult]
            .action
            ?.invoke(layoutResults)
        assertThat(layoutResults).hasSize(1)
        assertThat(layoutResults.first().lineCount).isEqualTo(1)

        // Phase 2: Onboarding final page stacks Set Default Launcher above Back at 1.4x
        screenPhase.intValue = 2
        composeRule.waitForIdle()
        val primaryCtaBounds = composeRule.onNodeWithTag(OnboardingTestTags.SET_DEFAULT_LAUNCHER_BUTTON)
            .fetchSemanticsNode().boundsInRoot
        val backBounds = composeRule.onNodeWithTag(OnboardingTestTags.BACK_BUTTON)
            .fetchSemanticsNode().boundsInRoot
        assertThat(backBounds.top).isAtLeast(primaryCtaBounds.bottom - 1f)
    }
}
