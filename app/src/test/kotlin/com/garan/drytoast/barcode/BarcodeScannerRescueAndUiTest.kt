package com.garan.drytoast.barcode

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import com.garan.drytoast.BarcodeScanPurpose
import com.garan.drytoast.DryToastAppContainer
import com.garan.drytoast.MainActivity
import com.garan.drytoast.core.model.BarcodeScanButtonVisibility
import com.garan.drytoast.core.model.BarcodeSymbology
import com.garan.drytoast.core.model.BarcodeTagHasher
import com.garan.drytoast.core.model.BarcodeTagValidator
import com.garan.drytoast.core.model.CustomProfile
import com.garan.drytoast.core.model.DayOfWeek
import com.garan.drytoast.core.model.DryToastSettings
import com.garan.drytoast.core.model.GeneralSettings
import com.garan.drytoast.core.model.InstalledApp
import com.garan.drytoast.core.model.LocationFix
import com.garan.drytoast.core.model.NfcLatchState
import com.garan.drytoast.core.model.NfcTrigger
import com.garan.drytoast.core.model.NfcTriggerMode
import com.garan.drytoast.core.model.ProfileCapability
import com.garan.drytoast.core.model.ProfileDefaultRule
import com.garan.drytoast.core.model.ProfileTrigger
import com.garan.drytoast.core.model.SavedTrigger
import com.garan.drytoast.core.model.ScannedTag
import com.garan.drytoast.core.model.TimeOfDay
import com.garan.drytoast.core.model.TriggerRule
import com.garan.drytoast.core.port.LocalDayTime
import com.garan.drytoast.core.port.LocationSource
import com.garan.drytoast.core.port.LocationTelemetry
import com.garan.drytoast.core.port.PackageChangeEvent
import com.garan.drytoast.core.port.PackageIndexSource
import com.garan.drytoast.core.port.ProfileCapabilityChecker
import com.garan.drytoast.core.runtime.ProfileRuntimeCoordinator
import com.garan.drytoast.ui.home.DryToastHomeCanvas
import com.garan.drytoast.ui.home.HOME_ACTIVE_PROFILES_CLUSTER_TEST_TAG
import com.garan.drytoast.ui.home.HOME_CANVAS_TEST_TAG
import com.garan.drytoast.ui.home.HOME_CAPABILITY_FAULT_BADGE_TEST_TAG
import com.garan.drytoast.ui.home.HOME_DIALER_BUTTON_TEST_TAG
import com.garan.drytoast.ui.home.HOME_HELP_BUTTON_TEST_TAG
import com.garan.drytoast.ui.home.HOME_SCAN_BUTTON_TEST_TAG
import com.garan.drytoast.ui.home.HOME_SETTINGS_BUTTON_TEST_TAG
import com.garan.drytoast.ui.launcher.AppLauncher
import com.garan.drytoast.ui.navigation.DryToastNavHost
import com.garan.drytoast.ui.navigation.MainActivityHostActions
import com.garan.drytoast.ui.search.SearchViewModel
import com.garan.drytoast.ui.settings.BreakGlassScreen
import com.garan.drytoast.ui.settings.BreakGlassTestTags
import com.garan.drytoast.ui.settings.FakeSettingsRepository
import com.garan.drytoast.ui.settings.HardenedModeTestTags
import com.garan.drytoast.ui.settings.ProfilesTestTags
import com.garan.drytoast.ui.settings.SettingsTestTags
import com.garan.drytoast.ui.settings.SettingsViewModel
import com.garan.drytoast.ui.theme.DryToastTheme
import com.google.common.truth.Truth.assertThat
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class BarcodeScannerRescueAndUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val managedStores = mutableListOf<ViewModelStore>()

    private val emptyPackageSource = object : PackageIndexSource {
        override suspend fun getInstalledApps(): List<InstalledApp> = emptyList()
        override fun observePackageChanges(): Flow<PackageChangeEvent> = emptyFlow()
    }

    private val stubLocationSource = object : LocationSource {
        override val currentLocation: StateFlow<LocationFix?> = MutableStateFlow(null)
        override val telemetry: StateFlow<LocationTelemetry> = MutableStateFlow(LocationTelemetry())
        override suspend fun refreshLocation(): LocationFix? = null
    }

    private val stubAppLauncher = object : AppLauncher {
        override fun launchApp(component: com.garan.drytoast.core.model.ComponentKey): Boolean = true
        override fun launchShortcut(
            parentComponent: com.garan.drytoast.core.model.ComponentKey,
            shortcutId: String,
        ): Boolean = true
        override fun launchDialer(): Boolean = true
        override fun openAppInfo(component: com.garan.drytoast.core.model.ComponentKey): Boolean = true
    }

    @After
    fun tearDown() = runTest {
        managedStores.forEach { it.clear() }
        managedStores.clear()
        val context = ApplicationProvider.getApplicationContext<Context>()
        val container = DryToastAppContainer.from(context)
        container.hasCameraHardwareOverrideForTesting = null
        container.hasNfcHardwareOverrideForTesting = null
        container.cameraCapabilityOverrideForTesting = null
        container.defaultLauncherOverrideForTesting = null
    }

    @Test
    fun runtimeScanner_underBlockAll_routesSettingsLockAndDisableHardenedRescueQrsToChallengeScreens() = runTest {
        val testDispatcher = UnconfinedTestDispatcher(testScheduler)
        val cereal = BarcodeTagHasher.createRegisteredBarcode(
            rawPayload = "5000168001231",
            symbology = BarcodeSymbology.EAN_13,
            label = "Fridge Weetabix",
            id = "cereal-rescue",
            iterations = 1_000,
        )
        val trigger = SavedTrigger(
            id = "t-fridge",
            name = "Fridge",
            trigger = ProfileTrigger.Nfc(
                NfcTrigger(
                    barcodeTags = listOf(cereal),
                    mode = NfcTriggerMode.TOGGLE_ON_TAP,
                    lockSettingsWhileActive = false,
                ),
            ),
        )
        val blockAllProfile = CustomProfile(
            id = "p-block",
            name = "Night Block",
            enabled = true,
            trigger = null,
            activationRules = listOf(TriggerRule(listOf("t-fridge"))),
            defaultRule = ProfileDefaultRule.BLOCK_ALL,
        )
        val nowMillis = 1_800_000_000_000L
        val fakeRepo = FakeSettingsRepository(
            initialSettings = DryToastSettings(
                general = GeneralSettings(hasCompletedOnboarding = true),
                savedTriggers = listOf(trigger),
                customProfiles = listOf(blockAllProfile),
                nfcLatches = mapOf(
                    "t-fridge" to NfcLatchState(
                        triggerId = "t-fridge",
                        latchedAtEpochMillis = nowMillis - 60_000L,
                        latchedByTagUid = cereal.tagId,
                    ),
                ),
            ),
            nowEpochMillisProvider = { nowMillis },
        )
        val (searchVm, settingsVm) = buildViewModels(fakeRepo, testDispatcher, nowMillis)
        var activeScanHandler: ((ScannedTag.Barcode) -> Unit)? = null

        composeRule.setContent {
            DryToastTheme {
                DryToastNavHost(
                    searchViewModel = searchVm,
                    settingsViewModel = settingsVm,
                    appLauncher = stubAppLauncher,
                    locationSource = stubLocationSource,
                    isDefaultLauncherInitial = true,
                    hasCompletedOnboardingInitial = true,
                    isDefaultLauncherFlow = MutableStateFlow(true),
                    isPendingOnboardingRoleRequest = { false },
                    nowEpochMillisProvider = { nowMillis },
                    onProvideScannerTestHandler = { activeScanHandler = it },
                    hostActions = MainActivityHostActions(
                        hasCameraHardware = { true },
                        hasNfcHardware = { true },
                        cameraPermissionOverrideForTesting = { true },
                        enableLiveCameraBind = { false },
                    ),
                )
            }
        }

        // Home footer Scan button is visible because an enabled profile uses a barcode tag
        composeRule.onNodeWithTag(HOME_SCAN_BUTTON_TEST_TAG).assertIsDisplayed().performClick()
        composeRule.onNodeWithTag(BarcodeScannerTestTags.SCREEN).assertIsDisplayed()

        // Scan authenticated Settings Lock rescue QR while BLOCK_ALL is active -> routes to SettingsLockScreen!
        composeRule.runOnIdle {
            activeScanHandler?.invoke(
                ScannedTag.Barcode(
                    rawPayload = BarcodeTagValidator.RESCUE_SETTINGS_LOCK_URI,
                    symbology = BarcodeSymbology.QR_CODE,
                ),
            )
        }
        composeRule.onNodeWithTag(HardenedModeTestTags.SETTINGS_LOCK_SCREEN_ROOT).assertIsDisplayed()

        // Cancel back to Home, open Scanner again via active profile badge cluster, scan Disable Hardened rescue QR!
        composeRule.onNodeWithTag(HardenedModeTestTags.CANCEL_SETTINGS_LOCK_BUTTON)
            .performScrollTo()
            .performClick()
        composeRule.onNodeWithTag(HOME_ACTIVE_PROFILES_CLUSTER_TEST_TAG).assertIsDisplayed().performClick()
        composeRule.onNodeWithTag(BarcodeScannerTestTags.SCREEN).assertIsDisplayed()

        composeRule.runOnIdle {
            activeScanHandler?.invoke(
                ScannedTag.Barcode(
                    rawPayload = BarcodeTagValidator.RESCUE_DISABLE_URI,
                    symbology = BarcodeSymbology.QR_CODE,
                ),
            )
        }
        composeRule.onNodeWithTag(HardenedModeTestTags.DISABLE_SCREEN_ROOT).assertIsDisplayed()
    }

    @Test
    fun keyholeScanner_opensOnLongPressWhenTagLocked_showsProfileAndTagDetails_andUnlocksIntoSettingsOnMatch() =
        runTest {
            val testDispatcher = UnconfinedTestDispatcher(testScheduler)
            val cerealPayload = "5000168001231"
            val cereal = BarcodeTagHasher.createRegisteredBarcode(
                rawPayload = cerealPayload,
                symbology = BarcodeSymbology.EAN_13,
                label = "Fridge Cereal",
                id = "cereal-keyhole",
            )
            val nowMillis = 1_800_000_000_000L
            val autoTrigger = SavedTrigger(
                id = "t-auto",
                name = "Kitchen",
                trigger = ProfileTrigger.Nfc(
                    NfcTrigger(
                        barcodeTags = listOf(cereal),
                        mode = NfcTriggerMode.AUTO_LOCK,
                        autoLockEndTime = TimeOfDay(17, 0),
                        lockSettingsWhileActive = true,
                    ),
                ),
            )
            val nightProfile = CustomProfile(
                id = "p-night",
                name = "Night Fridge",
                enabled = true,
                trigger = null,
                activationRules = listOf(TriggerRule(listOf("t-auto"))),
                defaultRule = ProfileDefaultRule.BLOCK_ALL,
            )
            val fakeRepo = FakeSettingsRepository(
                initialSettings = DryToastSettings(
                    general = GeneralSettings(hasCompletedOnboarding = true),
                    savedTriggers = listOf(autoTrigger),
                    customProfiles = listOf(nightProfile),
                    nfcLatches = mapOf(
                        "t-auto" to NfcLatchState(
                            triggerId = "t-auto",
                            latchedAtEpochMillis = nowMillis - 60_000L,
                            expiresAtEpochMillis = nowMillis + 480 * 60_000L,
                        ),
                    ),
                ),
                nowEpochMillisProvider = { nowMillis },
            )
            val (searchVm, settingsVm) = buildViewModels(fakeRepo, testDispatcher, nowMillis)
            var activeScanHandler: ((ScannedTag.Barcode) -> Unit)? = null

            composeRule.setContent {
                DryToastTheme {
                    DryToastNavHost(
                        searchViewModel = searchVm,
                        settingsViewModel = settingsVm,
                        appLauncher = stubAppLauncher,
                        locationSource = stubLocationSource,
                        isDefaultLauncherInitial = true,
                        hasCompletedOnboardingInitial = true,
                        isDefaultLauncherFlow = MutableStateFlow(true),
                        isPendingOnboardingRoleRequest = { false },
                        nowEpochMillisProvider = { nowMillis },
                        onProvideScannerTestHandler = { activeScanHandler = it },
                        hostActions = MainActivityHostActions(
                            hasCameraHardware = { true },
                            hasNfcHardware = { false },
                            cameraPermissionOverrideForTesting = { true },
                            enableLiveCameraBind = { false },
                        ),
                    )
                }
            }

            // Long-press Home while locked by tag latch -> opens Keyhole Scanner directly!
            composeRule.onNodeWithTag(HOME_CANVAS_TEST_TAG)
                .performSemanticsAction(SemanticsActions.OnLongClick)

            composeRule.onNodeWithTag(BarcodeScannerTestTags.KEYHOLE_BANNER).assertIsDisplayed()
            composeRule.onNodeWithText("LOCKED BY NIGHT FRIDGE", substring = true).assertIsDisplayed()
            composeRule.onNodeWithText("'Fridge Cereal' (••••1231)", substring = true).assertIsDisplayed()

            // Scan the Fridge Cereal barcode -> unlatches profile, releases Settings Lock, and opens Settings!
            composeRule.runOnIdle {
                activeScanHandler?.invoke(
                    ScannedTag.Barcode(rawPayload = cerealPayload, symbology = BarcodeSymbology.EAN_13),
                )
            }
            composeRule.waitForIdle()
            assertThat(fakeRepo.getSettings().isEffectivelySettingsLocked(nowMillis)).isFalse()
            assertThat(fakeRepo.getSettings().nfcLatches).isEmpty()
        }

    @Test
    fun triggerEditor_openingFullScreenBarcodeScannerAndReturning_preservesAllUnsavedDraftFieldsAndRejectsReservedQr() =
        runTest {
            val testDispatcher = UnconfinedTestDispatcher(testScheduler)
            val nowMillis = 1_800_000_000_000L
            val fakeRepo = FakeSettingsRepository(
                initialSettings = DryToastSettings(
                    general = GeneralSettings(hasCompletedOnboarding = true),
                ),
                nowEpochMillisProvider = { nowMillis },
            )
            val (searchVm, settingsVm) = buildViewModels(fakeRepo, testDispatcher, nowMillis)
            var activeScanHandler: ((ScannedTag.Barcode) -> Unit)? = null

            composeRule.setContent {
                DryToastTheme {
                    DryToastNavHost(
                        searchViewModel = searchVm,
                        settingsViewModel = settingsVm,
                        appLauncher = stubAppLauncher,
                        locationSource = stubLocationSource,
                        isDefaultLauncherInitial = true,
                        hasCompletedOnboardingInitial = true,
                        isDefaultLauncherFlow = MutableStateFlow(true),
                        isPendingOnboardingRoleRequest = { false },
                        nowEpochMillisProvider = { nowMillis },
                        onProvideScannerTestHandler = { activeScanHandler = it },
                        hostActions = MainActivityHostActions(
                            hasCameraHardware = { true },
                            hasNfcHardware = { false },
                            cameraPermissionOverrideForTesting = { true },
                            enableLiveCameraBind = { false },
                        ),
                    )
                }
            }

            // Navigate Home -> Settings -> Profiles -> Triggers tab -> Add Trigger
            composeRule.onNodeWithTag(HOME_SETTINGS_BUTTON_TEST_TAG).performClick()
            composeRule.onNodeWithTag(SettingsTestTags.SETTINGS_LIST)
                .performScrollToNode(hasTestTag(SettingsTestTags.NAV_PROFILES))
            composeRule.onNodeWithTag(SettingsTestTags.NAV_PROFILES)
                .performSemanticsAction(SemanticsActions.OnClick)
            composeRule.waitForIdle()
            composeRule.onNodeWithTag(ProfilesTestTags.TAB_TRIGGERS)
                .performSemanticsAction(SemanticsActions.OnClick)
            composeRule.waitForIdle()
            composeRule.onNodeWithTag(ProfilesTestTags.ADD_TRIGGER_BUTTON)
                .performSemanticsAction(SemanticsActions.OnClick)
            composeRule.waitForIdle()

            // Fill draft fields BEFORE opening camera: Name = "Pantry Cereal", Type = Tag, Mode = Auto-lock
            composeRule.onNodeWithTag(ProfilesTestTags.TRIGGER_EDITOR_NAME_INPUT)
                .performTextReplacement("Pantry Cereal")
            composeRule.onNodeWithTag(ProfilesTestTags.TRIGGER_EDITOR_TYPE_NFC)
                .performScrollTo()
                .performSemanticsAction(SemanticsActions.OnClick)
            composeRule.onNodeWithTag(ProfilesTestTags.TRIGGER_EDITOR_NFC_MODE_AUTO_LOCK)
                .performScrollTo()
                .performSemanticsAction(SemanticsActions.OnClick)

            // Open full-screen BarcodeScanner from TriggerEditorSheet
            composeRule.onNodeWithTag(ProfilesTestTags.TRIGGER_EDITOR_SCAN_BARCODE_BUTTON)
                .performScrollTo()
                .performSemanticsAction(SemanticsActions.OnClick)
            composeRule.onNodeWithTag(BarcodeScannerTestTags.SCREEN).assertIsDisplayed()

            // 1. Scanning reserved drytoast:// QR is rejected inline with error banner!
            composeRule.runOnIdle {
                activeScanHandler?.invoke(
                    ScannedTag.Barcode(rawPayload = "drytoast://tag", symbology = BarcodeSymbology.QR_CODE),
                )
            }
            composeRule.onNodeWithTag(BarcodeScannerTestTags.STATUS_BANNER).assertIsDisplayed()

            // 2. Scanning valid household EAN-13 registers tag and pops back to TriggerEditorSheet
            composeRule.runOnIdle {
                activeScanHandler?.invoke(
                    ScannedTag.Barcode(rawPayload = "5000168001234", symbology = BarcodeSymbology.EAN_13),
                )
            }
            composeRule.waitForIdle()

            // Verify unsaved draft name ("Pantry Cereal") & AUTO_LOCK mode survived full-screen route round-trip!
            composeRule.onNodeWithText("Pantry Cereal").assertIsDisplayed()
            composeRule.onNodeWithTag(ProfilesTestTags.TRIGGER_EDITOR_SAVE_BUTTON)
                .performScrollTo()
                .assertIsEnabled()
                .performSemanticsAction(SemanticsActions.OnClick)

            composeRule.waitForIdle()
            val saved = fakeRepo.getSettings().savedTriggers.single()
            assertThat(saved.name).isEqualTo("Pantry Cereal")
            val savedNfc = (saved.trigger as ProfileTrigger.Nfc).nfc
            assertThat(savedNfc.mode).isEqualTo(NfcTriggerMode.AUTO_LOCK)
            assertThat(savedNfc.barcodeTags).hasSize(1)
            assertThat(savedNfc.barcodeTags.single().maskedTail).isEqualTo("••••1234")
        }

    @Test
    fun homeFooterAndBadgeCluster_have48dpDisjointNonOverlappingTouchTargetsInPortraitAndNarrowLandscapeSplit() {
        val activeProfile = CustomProfile(id = "p1", name = "Focus", colorIndex = 0)
        var viewportSize by mutableStateOf(520.dp to 360.dp)

        composeRule.setContent {
            DryToastTheme {
                Box(
                    modifier = Modifier.size(width = viewportSize.first, height = viewportSize.second),
                ) {
                    DryToastHomeCanvas(
                        timeText = "22:15",
                        dateText = "Fri, Jan 1",
                        statusText = "LOCKED",
                        activeProfiles = persistentListOf(activeProfile),
                        hasCapabilityIssues = true,
                        showSettingsIcon = true,
                        showDialerIcon = true,
                        showScanIcon = true,
                        showHelpIcon = true,
                        onActiveProfilesBadgeClick = {},
                    )
                }
            }
        }

        val footerTags = listOf(
            HOME_SETTINGS_BUTTON_TEST_TAG,
            HOME_DIALER_BUTTON_TEST_TAG,
            HOME_SCAN_BUTTON_TEST_TAG,
            HOME_HELP_BUTTON_TEST_TAG,
        )

        for (dims in listOf(520.dp to 360.dp, 411.dp to 891.dp)) {
            composeRule.runOnIdle { viewportSize = dims }
            composeRule.waitForIdle()

            val footerBounds = footerTags.map { tag ->
                composeRule.onNodeWithTag(tag).fetchSemanticsNode().touchBoundsInRoot
            }
            val min48Px = with(composeRule.density) { 47.5.dp.toPx() }
            for (b in footerBounds) {
                assertThat(b.width).isAtLeast(min48Px)
                assertThat(b.height).isAtLeast(min48Px)
            }
            for (i in 0 until footerBounds.size - 1) {
                assertThat(footerBounds[i].right).isAtMost(footerBounds[i + 1].left + 0.5f)
            }

            // Verify capability fault badge and active profile cluster badge both >= 48dp and DO NOT overlap
            val faultBounds = composeRule.onNodeWithTag(HOME_CAPABILITY_FAULT_BADGE_TEST_TAG)
                .fetchSemanticsNode().touchBoundsInRoot
            val clusterBounds = composeRule.onNodeWithTag(HOME_ACTIVE_PROFILES_CLUSTER_TEST_TAG)
                .fetchSemanticsNode().touchBoundsInRoot
            assertThat(faultBounds.width).isAtLeast(min48Px)
            assertThat(faultBounds.height).isAtLeast(min48Px)
            assertThat(clusterBounds.width).isAtLeast(min48Px)
            assertThat(clusterBounds.height).isAtLeast(min48Px)
            assertThat(faultBounds.overlaps(clusterBounds)).isFalse()
        }
    }

    @Test
    fun breakGlassScreen_displaysAndRemovesRegisteredBarcodeTag() {
        val bgBarcode = BarcodeTagHasher.createRegisteredBarcode(
            rawPayload = "https://example.org/safe-qr",
            symbology = BarcodeSymbology.QR_CODE,
            id = "bg-qr",
            iterations = 1_000,
        )
        var savedBarcode: com.garan.drytoast.core.model.RegisteredTag.Barcode? = bgBarcode
        var openedScanner = false

        composeRule.setContent {
            DryToastTheme {
                BreakGlassScreen(
                    breakGlassTagUid = null,
                    breakGlassBarcodeTag = savedBarcode,
                    breakGlassDurationMinutes = 30,
                    breakGlassUntilEpochMillis = null,
                    savedTriggers = emptyList(),
                    isSettingsLocked = false,
                    onSaveBreakGlassTagUid = {},
                    onSaveBreakGlassBarcodeTag = { savedBarcode = it },
                    onOpenBarcodeScanner = { openedScanner = true },
                    allowNfcHardware = false,
                    allowCameraHardware = true,
                    onUpdateDurationMinutes = {},
                    onEndBreakGlassEarly = {},
                    onSetNfcRegistrationListener = {},
                    onBack = {},
                )
            }
        }

        composeRule.onNodeWithText("QR-CODE (••••e-qr)").assertIsDisplayed()
        composeRule.onNodeWithTag(BreakGlassTestTags.REGISTER_BARCODE_BUTTON).performClick()
        assertThat(openedScanner).isTrue()
        composeRule.onNodeWithTag(BreakGlassTestTags.REMOVE_BARCODE_BUTTON).performClick()
        assertThat(savedBarcode).isNull()
    }

    @Test
    fun dynamicScanTagShortcut_marksIntentConsumedIdempotentlyInMainActivityOnNewIntent() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val container = DryToastAppContainer.from(context)
        container.hasCameraHardwareOverrideForTesting = { true }
        container.defaultLauncherOverrideForTesting = true

        val scanIntent = Intent(context, MainActivity::class.java).apply {
            action = BarcodeScanShortcutManager.ACTION_SCAN_TAG
        }
        assertThat(BarcodeScanShortcutManager.isValidScanIntent(scanIntent)).isTrue()

        Robolectric.buildActivity(MainActivity::class.java).setup().use { controller ->
            controller.get().onNewIntent(scanIntent)
            // Intent is marked consumed so configuration recreation never re-triggers the shortcut!
            assertThat(BarcodeScanShortcutManager.isValidScanIntent(scanIntent)).isFalse()
        }
    }

    @Test
    fun multiFrameBurstScan_onBreakGlassAndToggleTrigger_togglesExactlyOnceWithoutUndoingItself() = runTest {
        val standardDispatcher = kotlinx.coroutines.test.StandardTestDispatcher(testScheduler)
        val breakGlassPayload = "https://example.org/bg-burst-card"
        val breakGlassQr = BarcodeTagHasher.createRegisteredBarcode(
            rawPayload = breakGlassPayload,
            symbology = BarcodeSymbology.QR_CODE,
            id = "bg-burst",
            iterations = 1_000,
        )
        val cerealPayload = "5000168001234"
        val cereal = BarcodeTagHasher.createRegisteredBarcode(
            rawPayload = cerealPayload,
            symbology = BarcodeSymbology.EAN_13,
            label = "Cereal",
            id = "cereal-burst",
            iterations = 1_000,
        )
        val toggleTrigger = SavedTrigger(
            id = "t-toggle",
            name = "Toggle",
            trigger = ProfileTrigger.Nfc(
                NfcTrigger(
                    barcodeTags = listOf(cereal),
                    mode = NfcTriggerMode.TOGGLE_ON_TAP,
                ),
            ),
        )
        val profile = CustomProfile(
            id = "p-focus",
            name = "Focus",
            enabled = true,
            trigger = null,
            activationRules = listOf(TriggerRule(listOf("t-toggle"))),
            defaultRule = ProfileDefaultRule.GUARD_ALL,
        )
        val nowMillis = 1_800_000_000_000L
        val fakeRepo = FakeSettingsRepository(
            initialSettings = DryToastSettings(
                general = GeneralSettings(
                    hasCompletedOnboarding = true,
                    breakGlassBarcodeTag = breakGlassQr,
                    barcodeScanButtonVisibility = BarcodeScanButtonVisibility.ALWAYS,
                ),
                savedTriggers = listOf(toggleTrigger),
                customProfiles = listOf(profile),
            ),
            nowEpochMillisProvider = { nowMillis },
        )
        val (searchVm, settingsVm) = buildViewModels(fakeRepo, standardDispatcher, nowMillis)
        testScheduler.advanceUntilIdle()
        var activeScanHandler: ((ScannedTag.Barcode) -> Unit)? = null

        composeRule.setContent {
            DryToastTheme {
                DryToastNavHost(
                    searchViewModel = searchVm,
                    settingsViewModel = settingsVm,
                    appLauncher = stubAppLauncher,
                    locationSource = stubLocationSource,
                    isDefaultLauncherInitial = true,
                    hasCompletedOnboardingInitial = true,
                    isDefaultLauncherFlow = MutableStateFlow(true),
                    isPendingOnboardingRoleRequest = { false },
                    nowEpochMillisProvider = { nowMillis },
                    onProvideScannerTestHandler = { activeScanHandler = it },
                    hostActions = MainActivityHostActions(
                        hasCameraHardware = { true },
                        hasNfcHardware = { true },
                        cameraPermissionOverrideForTesting = { true },
                        enableLiveCameraBind = { false },
                    ),
                )
            }
        }
        testScheduler.advanceUntilIdle()
        composeRule.waitForIdle()

        // 1. Open Runtime Scanner and fire 6 consecutive Break-Glass QR frames BEFORE IO coroutine resumes!
        composeRule.onNodeWithTag(HOME_SCAN_BUTTON_TEST_TAG).assertIsDisplayed().performClick()
        composeRule.onNodeWithTag(BarcodeScannerTestTags.SCREEN).assertIsDisplayed()
        composeRule.runOnIdle {
            repeat(6) {
                activeScanHandler?.invoke(ScannedTag.Barcode(breakGlassPayload, BarcodeSymbology.QR_CODE))
            }
        }
        composeRule.waitForIdle()
        testScheduler.advanceUntilIdle()
        composeRule.waitForIdle()

        // Break-Glass MUST remain ACTIVE (even frame count 6 would have turned it ON then OFF without single-flight!)
        assertThat(fakeRepo.getSettings().isBreakGlassActive(nowMillis)).isTrue()

        // 2. Clear Break-Glass, open Runtime Scanner again, and fire 6 consecutive TOGGLE_ON_TAP barcode frames!
        fakeRepo.updateBreakGlassUntil(null)
        testScheduler.advanceUntilIdle()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(HOME_SCAN_BUTTON_TEST_TAG).assertIsDisplayed().performClick()
        composeRule.onNodeWithTag(BarcodeScannerTestTags.SCREEN).assertIsDisplayed()
        composeRule.runOnIdle {
            repeat(6) {
                activeScanHandler?.invoke(ScannedTag.Barcode(cerealPayload, BarcodeSymbology.EAN_13))
            }
        }
        composeRule.waitForIdle()
        testScheduler.advanceUntilIdle()
        composeRule.waitForIdle()

        // Toggle trigger MUST remain LATCHED ON (not toggled 6 times back to OFF!)
        assertThat(fakeRepo.getSettings().nfcLatches).containsKey("t-toggle")
    }

    @Test
    fun profileTagRegistration_rejectsDuplicatesAcrossTriggersAndDraft_andEvictsRegistrationScannerWhenSettingsLocks() =
        runTest {
            val testDispatcher = UnconfinedTestDispatcher(testScheduler)
            val nowMillis = 1_800_000_000_000L
            val existingPayload = "5000168001234"
            val existingBarcode = BarcodeTagHasher.createRegisteredBarcode(
                rawPayload = existingPayload,
                symbology = BarcodeSymbology.EAN_13,
                label = "Existing Fridge",
                id = "bc-existing",
                iterations = 1_000,
            )
            val savedTriggerA = SavedTrigger(
                id = "t-existing",
                name = "Fridge A",
                trigger = ProfileTrigger.Nfc(NfcTrigger(barcodeTags = listOf(existingBarcode))),
            )
            val fakeRepo = FakeSettingsRepository(
                initialSettings = DryToastSettings(
                    general = GeneralSettings(hasCompletedOnboarding = true),
                    savedTriggers = listOf(savedTriggerA),
                ),
                nowEpochMillisProvider = { nowMillis },
            )
            val (searchVm, settingsVm) = buildViewModels(fakeRepo, testDispatcher, nowMillis)
            var activeScanHandler: ((ScannedTag.Barcode) -> Unit)? = null

            composeRule.setContent {
                DryToastTheme {
                    DryToastNavHost(
                        searchViewModel = searchVm,
                        settingsViewModel = settingsVm,
                        appLauncher = stubAppLauncher,
                        locationSource = stubLocationSource,
                        isDefaultLauncherInitial = true,
                        hasCompletedOnboardingInitial = true,
                        isDefaultLauncherFlow = MutableStateFlow(true),
                        isPendingOnboardingRoleRequest = { false },
                        nowEpochMillisProvider = { nowMillis },
                        onProvideScannerTestHandler = { activeScanHandler = it },
                        hostActions = MainActivityHostActions(
                            hasCameraHardware = { true },
                            hasNfcHardware = { false },
                            cameraPermissionOverrideForTesting = { true },
                            enableLiveCameraBind = { false },
                        ),
                    )
                }
            }

            // Navigate to Add Trigger -> Tag type -> Open Barcode Scanner
            composeRule.onNodeWithTag(HOME_SETTINGS_BUTTON_TEST_TAG).performClick()
            composeRule.onNodeWithTag(SettingsTestTags.SETTINGS_LIST)
                .performScrollToNode(hasTestTag(SettingsTestTags.NAV_PROFILES))
            composeRule.onNodeWithTag(SettingsTestTags.NAV_PROFILES)
                .performSemanticsAction(SemanticsActions.OnClick)
            composeRule.waitForIdle()
            composeRule.onNodeWithTag(ProfilesTestTags.TAB_TRIGGERS)
                .performSemanticsAction(SemanticsActions.OnClick)
            composeRule.waitForIdle()
            composeRule.onNodeWithTag(ProfilesTestTags.ADD_TRIGGER_BUTTON)
                .performSemanticsAction(SemanticsActions.OnClick)
            composeRule.waitForIdle()
            composeRule.onNodeWithTag(ProfilesTestTags.TRIGGER_EDITOR_TYPE_NFC)
                .performScrollTo()
                .performSemanticsAction(SemanticsActions.OnClick)
            composeRule.onNodeWithTag(ProfilesTestTags.TRIGGER_EDITOR_SCAN_BARCODE_BUTTON)
                .performScrollTo()
                .performSemanticsAction(SemanticsActions.OnClick)
            composeRule.onNodeWithTag(BarcodeScannerTestTags.SCREEN).assertIsDisplayed()

            // 1. Scanning barcode already registered on savedTriggerA -> REJECTED with collision banner!
            composeRule.runOnIdle {
                activeScanHandler?.invoke(ScannedTag.Barcode(existingPayload, BarcodeSymbology.EAN_13))
            }
            composeRule.onNodeWithTag(BarcodeScannerTestTags.STATUS_BANNER).assertIsDisplayed()

            // 2. Scanning distinct barcode B -> accepted into Trigger B's unsaved draft
            val newPayload = "https://example.org/pantry-tag-b"
            composeRule.runOnIdle {
                activeScanHandler?.invoke(ScannedTag.Barcode(newPayload, BarcodeSymbology.QR_CODE))
            }
            composeRule.waitForIdle()

            // 3. Re-opening scanner from the SAME unsaved draft and scanning barcode B again -> REJECTED!
            composeRule.onNodeWithTag(ProfilesTestTags.TRIGGER_EDITOR_SCAN_BARCODE_BUTTON)
                .performScrollTo()
                .performSemanticsAction(SemanticsActions.OnClick)
            composeRule.onNodeWithTag(BarcodeScannerTestTags.SCREEN).assertIsDisplayed()
            composeRule.runOnIdle {
                activeScanHandler?.invoke(ScannedTag.Barcode(newPayload, BarcodeSymbology.QR_CODE))
            }
            composeRule.onNodeWithTag(BarcodeScannerTestTags.STATUS_BANNER).assertIsDisplayed()

            // 4. Locking Settings while REGISTER_PROFILE_TAG scanner is open immediately evicts back to Home!
            fakeRepo.setSettingsLocked(true)
            composeRule.waitForIdle()
            composeRule.onNodeWithTag(HOME_CANVAS_TEST_TAG).assertIsDisplayed()
        }

    @Test
    fun barcodeScannerScreen_rechecksCameraPermissionOnLifecycleResume() {
        val context = ApplicationProvider.getApplicationContext<android.app.Application>()
        val shadowApp = org.robolectric.Shadows.shadowOf(context)
        shadowApp.denyPermissions(android.Manifest.permission.CAMERA)

        val customLifecycleOwner = object : androidx.lifecycle.LifecycleOwner {
            val registry = androidx.lifecycle.LifecycleRegistry(this).apply {
                currentState = androidx.lifecycle.Lifecycle.State.RESUMED
            }
            override val lifecycle: androidx.lifecycle.Lifecycle get() = registry
        }

        composeRule.setContent {
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.lifecycle.compose.LocalLifecycleOwner provides customLifecycleOwner,
            ) {
                DryToastTheme {
                    BarcodeScannerScreen(
                        purpose = BarcodeScanPurpose.RUNTIME,
                        hasCameraHardware = true,
                        onBarcodeDecoded = {},
                        onClose = {},
                        enableLiveCameraBind = false,
                    )
                }
            }
        }

        composeRule.onNodeWithTag(BarcodeScannerTestTags.PERMISSION_CARD).assertIsDisplayed()

        // Simulate user granting CAMERA in Android App Info Settings and returning (ON_PAUSE -> ON_RESUME)
        composeRule.runOnIdle {
            customLifecycleOwner.registry.handleLifecycleEvent(androidx.lifecycle.Lifecycle.Event.ON_PAUSE)
            shadowApp.grantPermissions(android.Manifest.permission.CAMERA)
            customLifecycleOwner.registry.handleLifecycleEvent(androidx.lifecycle.Lifecycle.Event.ON_RESUME)
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(BarcodeScannerTestTags.RETICLE).assertIsDisplayed()
    }

    @Test
    fun homeFooter_keepsDialerCenteredInPortraitWhenScanIconIsVisibleAndSettingsAndHelpAreHidden() {
        composeRule.setContent {
            DryToastTheme {
                Box(modifier = Modifier.size(width = 411.dp, height = 891.dp)) {
                    DryToastHomeCanvas(
                        timeText = "23:25",
                        dateText = "Friday 1 January",
                        statusText = "",
                        showSettingsIcon = false,
                        showDialerIcon = true,
                        showScanIcon = true,
                        showHelpIcon = false,
                    )
                }
            }
        }
        composeRule.waitForIdle()

        val rootCenter = with(composeRule.density) { (411.dp / 2f).toPx() }
        val dialerBounds = composeRule.onNodeWithTag(HOME_DIALER_BUTTON_TEST_TAG)
            .fetchSemanticsNode().touchBoundsInRoot
        val scanBounds = composeRule.onNodeWithTag(HOME_SCAN_BUTTON_TEST_TAG)
            .fetchSemanticsNode().touchBoundsInRoot

        assertThat(kotlin.math.abs(dialerBounds.center.x - rootCenter)).isAtMost(2f)
        assertThat(dialerBounds.right).isAtMost(scanBounds.left)
    }

    @Test
    fun tagTriggerEditor_rendersEditTagTitle_singleRowDays_liveComputedEndClock_andEqualHeightSideBySidePeerCards() {
        val cereal = BarcodeTagHasher.createRegisteredBarcode(
            rawPayload = "5000168001801",
            symbology = BarcodeSymbology.EAN_13,
            label = "Cereal",
            id = "bc-cereal",
            iterations = 1_000,
        )
        composeRule.setContent {
            androidx.compose.runtime.CompositionLocalProvider(
                com.garan.drytoast.ui.settings.LocalBarcodeTriggerEditorBridge provides
                    com.garan.drytoast.ui.settings.BarcodeTriggerEditorBridge(
                        allowNfcHardware = true,
                        allowCameraHardware = true,
                    ),
            ) {
                DryToastTheme {
                    Box(modifier = Modifier.size(width = 411.dp, height = 891.dp)) {
                        com.garan.drytoast.ui.settings.TriggerEditorSheet(
                            initialName = "Tap In At Office",
                            initialTrigger = ProfileTrigger.Nfc(
                                NfcTrigger(
                                    barcodeTags = listOf(cereal),
                                    mode = NfcTriggerMode.AUTO_LOCK,
                                    autoLockTime = TimeOfDay(22, 0),
                                    autoLockEndTime = TimeOfDay(10, 0),
                                ),
                            ),
                            isNewTrigger = false,
                            onSaveTrigger = { _, _ -> },
                            onDismiss = {},
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()

        // 1. Unified "Edit Tag Trigger" heading + uniform 1-line mode bar (Toggle | Timed | Scheduled) + live summary
        composeRule.onNodeWithText("Edit Tag Trigger").assertIsDisplayed()
        val toggleModeBounds = composeRule.onNodeWithTag(ProfilesTestTags.TRIGGER_EDITOR_NFC_MODE_TOGGLE)
            .fetchSemanticsNode().boundsInRoot
        val scheduledModeBounds = composeRule.onNodeWithTag(ProfilesTestTags.TRIGGER_EDITOR_NFC_MODE_AUTO_LOCK)
            .fetchSemanticsNode().boundsInRoot
        assertThat(kotlin.math.abs(toggleModeBounds.height - scheduledModeBounds.height)).isAtMost(1f)
        composeRule.onNodeWithText(
            "Turns ON at 22:00 (Every day). Scan a registered tag anytime to turn OFF early, or turns OFF automatically at 10:00 the next day.",
        ).assertIsDisplayed()

        // 2. Active Days Monday..Sunday sit on ONE single row (no wrapped Sunday!)
        val monBounds = composeRule.onNodeWithTag(ProfilesTestTags.triggerEditorNfcAutoLockDay(DayOfWeek.MONDAY))
            .fetchSemanticsNode().boundsInRoot
        val sunBounds = composeRule.onNodeWithTag(ProfilesTestTags.triggerEditorNfcAutoLockDay(DayOfWeek.SUNDAY))
            .fetchSemanticsNode().boundsInRoot
        assertThat(kotlin.math.abs(monBounds.top - sunBounds.top)).isAtMost(1f)

        // 3. NFC and QR/Barcode "ADD A TAG" cards sit side-by-side on the exact same horizontal level & height
        composeRule.onNodeWithTag(ProfilesTestTags.TRIGGER_EDITOR_NFC_REGISTRATION_STATUS).performScrollTo()
        composeRule.waitForIdle()
        val nfcCardBounds = composeRule.onNodeWithTag(ProfilesTestTags.TRIGGER_EDITOR_NFC_REGISTRATION_STATUS)
            .fetchSemanticsNode().boundsInRoot
        val barcodeCardBounds = composeRule.onNodeWithTag(ProfilesTestTags.TRIGGER_EDITOR_SCAN_BARCODE_BUTTON)
            .fetchSemanticsNode().boundsInRoot
        assertThat(kotlin.math.abs(nfcCardBounds.top - barcodeCardBounds.top)).isAtMost(1f)
        assertThat(kotlin.math.abs(nfcCardBounds.height - barcodeCardBounds.height)).isAtMost(1f)
        assertThat(nfcCardBounds.right).isAtMost(barcodeCardBounds.left)
    }

    @Test
    fun barcodeOnlyProfile_enablesImmediatelyWhenSwitchTapped_andBreakGlassRendersSideBySidePeerCards() {
        val bookBarcode = BarcodeTagHasher.createRegisteredBarcode(
            rawPayload = "9780140449136",
            symbology = BarcodeSymbology.EAN_13,
            label = "Book",
            id = "bc-book",
            iterations = 1_000,
        )
        val officeTrigger = SavedTrigger(
            id = "t-office",
            name = "Tap In At Office",
            trigger = ProfileTrigger.Nfc(
                NfcTrigger(
                    tags = emptyList(),
                    barcodeTags = listOf(bookBarcode),
                    mode = NfcTriggerMode.TOGGLE_ON_TAP,
                ),
            ),
        )
        var plopProfile = CustomProfile(
            id = "p-plop",
            name = "Plop",
            enabled = false,
            trigger = null,
            activationRules = listOf(TriggerRule(listOf("t-office"))),
        )
        var showBreakGlass by mutableStateOf(false)

        composeRule.setContent {
            DryToastTheme {
                Box(modifier = Modifier.size(width = 411.dp, height = 891.dp)) {
                    if (!showBreakGlass) {
                        com.garan.drytoast.ui.settings.ProfilesScreen(
                            profiles = listOf(plopProfile),
                            savedTriggers = listOf(officeTrigger),
                            onSaveProfile = { updated -> plopProfile = updated },
                            onDeleteProfile = {},
                            onReorderProfiles = {},
                            onConfigureProfileApps = {},
                            onBack = {},
                        )
                    } else {
                        BreakGlassScreen(
                            breakGlassTagUid = null,
                            breakGlassBarcodeTag = null,
                            breakGlassDurationMinutes = 30,
                            breakGlassUntilEpochMillis = null,
                            savedTriggers = listOf(officeTrigger),
                            isSettingsLocked = false,
                            onSaveBreakGlassTagUid = {},
                            onSaveBreakGlassBarcodeTag = {},
                            onOpenBarcodeScanner = {},
                            allowNfcHardware = true,
                            allowCameraHardware = true,
                            onUpdateDurationMinutes = {},
                            onEndBreakGlassEarly = {},
                            onSetNfcRegistrationListener = {},
                            onBack = {},
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()

        // 1. Tapping toggle on barcode-only "Plop" profile MUST enable it directly (NOT open Edit Tag Trigger!)
        composeRule.onNodeWithTag(ProfilesTestTags.profileToggle("p-plop")).performClick()
        composeRule.waitForIdle()
        assertThat(plopProfile.enabled).isTrue()
        composeRule.onAllNodes(androidx.compose.ui.test.hasText("Edit Tag Trigger")).fetchSemanticsNodes().let {
            assertThat(it).isEmpty()
        }

        // 2. Break-Glass Tag screen renders "Break-Glass Tag" and side-by-side peer cards with no duplicate orphan text
        composeRule.runOnIdle { showBreakGlass = true }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Break-Glass Tag").assertIsDisplayed()
        composeRule.onNodeWithText("Scan QR or barcode").assertIsDisplayed()
        val bgNfcBounds = composeRule.onNodeWithTag(BreakGlassTestTags.REGISTER_BUTTON)
            .fetchSemanticsNode().boundsInRoot
        val bgBarcodeBounds = composeRule.onNodeWithTag(BreakGlassTestTags.REGISTER_BARCODE_BUTTON)
            .fetchSemanticsNode().boundsInRoot
        assertThat(kotlin.math.abs(bgNfcBounds.top - bgBarcodeBounds.top)).isAtMost(1f)
        assertThat(kotlin.math.abs(bgNfcBounds.height - bgBarcodeBounds.height)).isAtMost(1f)
        assertThat(bgNfcBounds.right).isAtMost(bgBarcodeBounds.left)
    }

    private fun buildViewModels(
        fakeRepo: FakeSettingsRepository,
        testDispatcher: kotlinx.coroutines.CoroutineDispatcher,
        nowMillis: Long,
    ): Pair<SearchViewModel, SettingsViewModel> {
        val coordinator = ProfileRuntimeCoordinator(
            settingsRepository = fakeRepo,
            packageIndexSourceProvider = { emptyPackageSource },
            dialerPackageResolver = { "com.android.dialer" },
            clockSource = { LocalDayTime(DayOfWeek.FRIDAY, TimeOfDay(22, 30), "2027-01-01") },
            nowEpochMillisProvider = { nowMillis },
            hasNfcHardwareProvider = { true },
            hasCameraHardwareProvider = { true },
        )
        val store = ViewModelStore().also { managedStores += it }
        val searchVm = ViewModelProvider(
            store,
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T = SearchViewModel(
                    packageIndexSource = emptyPackageSource,
                    settingsRepository = fakeRepo,
                    capabilityChecker = ProfileCapabilityChecker { cap ->
                        cap != ProfileCapability.NFC_HARDWARE_ENABLED || true
                    },
                    nowEpochMillisProvider = { nowMillis },
                    ioDispatcher = testDispatcher,
                    runtimeCoordinator = coordinator,
                ) as T
            },
        )[SearchViewModel::class.java]

        val settingsVm = ViewModelProvider(
            store,
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T = SettingsViewModel(
                    packageIndexSource = emptyPackageSource,
                    settingsRepository = fakeRepo,
                    dialerPackageResolver = { "com.android.dialer" },
                    ioDispatcher = testDispatcher,
                ) as T
            },
        )[SettingsViewModel::class.java]

        return searchVm to settingsVm
    }
}
