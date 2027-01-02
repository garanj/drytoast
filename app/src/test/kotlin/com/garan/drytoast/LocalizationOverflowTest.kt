package com.garan.drytoast

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.then
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.garan.drytoast.core.model.AppAccessState
import com.garan.drytoast.core.model.AppAssignment
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.CustomProfile
import com.garan.drytoast.core.model.FrictionChoice
import com.garan.drytoast.core.model.FrictionPolicy
import com.garan.drytoast.core.model.InstalledApp
import com.garan.drytoast.core.model.ProfileDefaultRule
import com.garan.drytoast.core.search.MatchType
import com.garan.drytoast.core.search.SearchItem
import com.garan.drytoast.core.search.SearchResult
import com.garan.drytoast.ui.friction.CaretTracingSurface
import com.garan.drytoast.ui.friction.DragSortSurface
import com.garan.drytoast.ui.friction.TypedIntentionSurface
import com.garan.drytoast.ui.home.DryToastHomeCanvas
import com.garan.drytoast.ui.onboarding.OnboardingScreen
import com.garan.drytoast.ui.search.DryToastSearchSurface
import com.garan.drytoast.ui.settings.BreakGlassScreen
import com.garan.drytoast.ui.settings.ConfigureAppsScreen
import com.garan.drytoast.ui.settings.DryToastSettingsScreen
import com.garan.drytoast.ui.settings.HardenedModeScreen
import com.garan.drytoast.ui.settings.ProfilesScreen
import com.garan.drytoast.ui.settings.SettingsTestTags
import com.garan.drytoast.ui.settings.SettingsUiState
import com.garan.drytoast.ui.theme.DryToastTheme
import com.google.common.truth.Truth.assertWithMessage
import kotlinx.collections.immutable.persistentListOf
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Automated multi-locale text-fit, overflow, clipping, and bounds verification suite.
 *
 * Runs every primary screen in every supported locale at compact `360dp x 800dp` width
 * and elevated `fontScale = 1.3f` to guarantee zero clipped or overflowing strings
 * without requiring manual screenshot inspection.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class LocalizationOverflowTest(private val localeQualifier: String, private val fontScale: Float) {

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}_font{1}")
        fun locales(): List<Array<Any>> {
            val allLocales = listOf(
                "en",
                "de",
                "es",
                "fr",
                "it",
                "ja",
                "nl",
                "pl",
                "pt-rBR",
                "sv",
                "hi",
            )
            val params = mutableListOf<Array<Any>>()
            for (loc in allLocales) {
                params += arrayOf(loc, 1.0f)
                params += arrayOf(loc, 1.3f)
            }
            return params
        }
    }

    @get:Rule
    val composeTestRule = createComposeRule()

    @Before
    fun applyLocaleQualifier() {
        RuntimeEnvironment.setQualifiers("$localeQualifier-w360dp-h800dp-xhdpi")
    }

    private fun setLocalizedContent(content: @androidx.compose.runtime.Composable () -> Unit) {
        composeTestRule.setContent {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.ForcedSize(DpSize(360.dp, 800.dp)) then
                    DeviceConfigurationOverride.FontScale(fontScale),
            ) {
                DryToastTheme {
                    content()
                }
            }
        }
    }

    private fun ComposeContentTestRule.assertNoTextOverflow(
        screenName: String,
        singleLineTags: Set<String> = emptySet(),
    ) {
        waitForIdle()
        val root = onRoot(useUnmergedTree = true).fetchSemanticsNode()
        val rootBounds = root.boundsInRoot
        val violations = mutableListOf<String>()

        fun inspect(node: SemanticsNode) {
            val bounds = node.boundsInRoot
            val tag = node.config.getOrNull(SemanticsProperties.TestTag)
            val isVisibleVertically = bounds.bottom > rootBounds.top && bounds.top < rootBounds.bottom
            if (isVisibleVertically && bounds.width > 0f && bounds.height > 0f) {
                if (bounds.left < rootBounds.left - 2f || bounds.right > rootBounds.right + 2f) {
                    val label = node.config.getOrNull(SemanticsProperties.Text)
                        ?.joinToString(" ") { it.text }
                        ?: tag
                        ?: "node#${node.id}"
                    violations += "[$screenName][$localeQualifier@${fontScale}x] Horizontal clip on '$label' " +
                        "(bounds=${bounds.left}..${bounds.right}, root=${rootBounds.left}..${rootBounds.right})"
                }

                val getTextLayoutAction = node.config.getOrNull(SemanticsActions.GetTextLayoutResult)
                if (getTextLayoutAction != null) {
                    val results = mutableListOf<TextLayoutResult>()
                    getTextLayoutAction.action?.invoke(results)
                    for (result in results) {
                        val text = result.layoutInput.text.text
                        val lineRange = 0 until result.lineCount
                        val ellipsized = lineRange.any { result.isLineEllipsized(it) }
                        val maxLineWidth = lineRange.maxOfOrNull {
                            result.getLineRight(it) - result.getLineLeft(it)
                        } ?: 0f
                        val actualWidthOverflow = maxLineWidth > result.size.width + 2f
                        val actualHeightOverflow = result.multiParagraph.height > result.size.height + 2f
                        if (ellipsized || actualWidthOverflow || actualHeightOverflow) {
                            violations += "[$screenName][$localeQualifier@${fontScale}x] Text overflow on '$text' " +
                                "(tag=$tag, ellipsized=$ellipsized, size=${result.size}, " +
                                "maxLineWidth=$maxLineWidth, paraHeight=${result.multiParagraph.height}, " +
                                "lines=${result.lineCount})"
                        }
                        if (tag != null && tag in singleLineTags && result.lineCount > 1) {
                            violations += "[$screenName][$localeQualifier@${fontScale}x] Unexpected wrap on " +
                                "single-line control '$text' (tag=$tag, lines=${result.lineCount})"
                        }
                    }
                }
            }

            for (child in node.children) {
                inspect(child)
            }
        }

        inspect(root)
        assertWithMessage(violations.joinToString("\n")).that(violations).isEmpty()
    }

    @Test
    fun homeAndSearch_haveNoTextOverflow() {
        val activeProfiles = persistentListOf(
            CustomProfile(id = "p1", name = "Work", priority = 0, colorIndex = 0),
        )
        setLocalizedContent {
            DryToastHomeCanvas(
                timeText = "14:32",
                dateText = "Wednesday, November 4",
                statusText = "REST 48M  ·  2 UNLOCKS",
                activeProfiles = activeProfiles,
            )
        }
        composeTestRule.assertNoTextOverflow("HomeCanvas")
    }

    @Test
    fun searchSurface_hasNoTextOverflow() {
        val results = persistentListOf(
            SearchResult(
                item = SearchItem.App(
                    component = ComponentKey("com.example.chat", "Main"),
                    label = "Messages",
                    accessState = AppAccessState.Guarded(FrictionPolicy.TypedIntention),
                ),
                score = 100,
                matchType = MatchType.PREFIX,
            ),
            SearchResult(
                item = SearchItem.Action(
                    id = "settings",
                    label = "Settings",
                ),
                score = 90,
                matchType = MatchType.PREFIX,
            ),
        )
        setLocalizedContent {
            DryToastSearchSurface(
                query = "m",
                onQueryChange = {},
                results = results,
                onItemClick = {},
            )
        }
        composeTestRule.assertNoTextOverflow("SearchSurface")
    }

    @Test
    fun onboardingPages_haveNoTextOverflow() {
        val sampleApps = persistentListOf(
            InstalledApp(ComponentKey("com.google.android.apps.messaging", "Main"), "Messages"),
            InstalledApp(ComponentKey("com.android.camera2", "Camera"), "Camera"),
            InstalledApp(ComponentKey("com.instagram.android", "Main"), "Instagram"),
            InstalledApp(ComponentKey("com.google.android.youtube", "Main"), "YouTube"),
            InstalledApp(ComponentKey("org.mozilla.firefox", "App"), "Firefox"),
        )
        var activePage by mutableStateOf(0)
        setLocalizedContent {
            when (activePage) {
                0 -> OnboardingScreen(
                    isDefaultLauncher = false,
                    onRequestDefaultLauncher = {},
                    onCompleteOnboarding = {},
                    initialPage = 0,
                )
                1 -> OnboardingScreen(
                    isDefaultLauncher = false,
                    onRequestDefaultLauncher = {},
                    onCompleteOnboarding = {},
                    initialPage = 1,
                    availableApps = sampleApps,
                    selectedQuickActions = persistentListOf(sampleApps[0], sampleApps[1]),
                )
                else -> OnboardingScreen(
                    isDefaultLauncher = false,
                    onRequestDefaultLauncher = {},
                    onCompleteOnboarding = {},
                    initialPage = 2,
                    availableApps = sampleApps,
                    selectedQuickActions = persistentListOf(sampleApps[0], sampleApps[1]),
                    selectedGuardedComponents = kotlinx.collections.immutable.persistentSetOf(
                        sampleApps[2].component,
                        sampleApps[3].component,
                    ),
                )
            }
        }
        composeTestRule.assertNoTextOverflow("OnboardingPage0Philosophy")
        activePage = 1
        composeTestRule.assertNoTextOverflow("OnboardingPage1PinDailyTools")
        activePage = 2
        composeTestRule.assertNoTextOverflow("OnboardingPage2GuardDistractions")
    }

    @Test
    fun onboardingActivationPage_hasNoTextOverflow() {
        setLocalizedContent {
            OnboardingScreen(
                isDefaultLauncher = false,
                onRequestDefaultLauncher = {},
                onCompleteOnboarding = {},
                showRoleRequiredWarning = true,
                initialPage = 3,
            )
        }
        composeTestRule.assertNoTextOverflow("OnboardingPage3Activation")
    }

    @Test
    fun settingsScreen_hasNoTextOverflow() {
        val sampleApps = persistentListOf(
            InstalledApp(ComponentKey("com.example.cam", "Main"), "Camera"),
            InstalledApp(ComponentKey("com.example.cal", "Main"), "Calendar"),
        )
        setLocalizedContent {
            DryToastSettingsScreen(
                uiState = SettingsUiState(
                    availableApps = sampleApps,
                    isHardenedModeActive = true,
                    hasPendingRebootChanges = true,
                ),
                onBack = {},
                onNavigateToConfigureApps = {},
                onUpdateShowUnlocks = {},
                onUpdateShowRest = {},
                onUpdateRequireFullTyping = {},
                onUpdateDefaultFriction = {},
                onAddQuickAction = {},
                onRemoveQuickAction = {},
                showRateOnPlay = true,
                onRateOnPlay = {},
            )
        }
        composeTestRule.assertNoTextOverflow("SettingsTop")

        // Scroll to bottom actions (Backup, Guide & Console, Feedback, Rate on Play)
        composeTestRule.onNode(hasScrollAction())
            .performScrollToNode(
                SemanticsMatcher.expectValue(SemanticsProperties.TestTag, SettingsTestTags.RATE_ON_PLAY_BUTTON),
            )
        composeTestRule.assertNoTextOverflow("SettingsBottom")
    }

    @Test
    fun configureAppsBaseAndCustomProfile_haveNoTextOverflow() {
        val appKey = ComponentKey("com.example.social", "Main")
        val apps = persistentListOf(
            InstalledApp(appKey, "Social Feed"),
            InstalledApp(ComponentKey("com.example.maps", "Main"), "Maps"),
        )
        setLocalizedContent {
            ConfigureAppsScreen(
                availableApps = apps,
                initialAssignments = mapOf(appKey to AppAssignment.Guarded()),
                defaultFriction = FrictionChoice.TYPED_INTENTION,
                onSave = {},
                onBack = {},
                isCustomProfile = true,
                customProfileName = "Work",
                profileDefaultRule = ProfileDefaultRule.FALLTHROUGH,
            )
        }
        composeTestRule.assertNoTextOverflow("ConfigureAppsCustomProfile")
    }

    @Test
    fun frictionSurfaces_haveNoTextOverflow() {
        var mode by mutableStateOf(0)
        setLocalizedContent {
            when (mode) {
                0 -> TypedIntentionSurface(
                    appLabel = "Social Feed",
                    overridePhrase = "I am opening Social Feed intentionally",
                    onConfirmOpen = {},
                    onDismiss = {},
                )

                1 -> CaretTracingSurface(
                    onConfirmOpen = {},
                    onDismiss = {},
                )

                else -> DragSortSurface(
                    onConfirmOpen = {},
                    onDismiss = {},
                    seed = 42L,
                )
            }
        }
        composeTestRule.assertNoTextOverflow("TypedIntention")
        mode = 1
        composeTestRule.assertNoTextOverflow("ToasterTimer")
        mode = 2
        composeTestRule.assertNoTextOverflow("DragSort")
    }

    @Test
    fun hardenedModeBreakGlassAndProfiles_haveNoTextOverflow() {
        var screen by mutableStateOf(0)
        setLocalizedContent {
            when (screen) {
                0 -> HardenedModeScreen(
                    isHardenedModeActive = true,
                    onBack = {},
                )

                1 -> BreakGlassScreen(
                    breakGlassTagUid = "04:AB:CD:12",
                    breakGlassBarcodeTag = com.garan.drytoast.core.model.BarcodeTagHasher.createRegisteredBarcode(
                        rawPayload = "https://example.org/safe-qr",
                        symbology = com.garan.drytoast.core.model.BarcodeSymbology.QR_CODE,
                        id = "bg-qr",
                        iterations = 1_000,
                    ),
                    breakGlassDurationMinutes = 30,
                    breakGlassUntilEpochMillis = 1_000_000L + 15 * 60_000L,
                    savedTriggers = emptyList(),
                    isSettingsLocked = false,
                    onSaveBreakGlassTagUid = {},
                    onSaveBreakGlassBarcodeTag = {},
                    onOpenBarcodeScanner = {},
                    allowCameraHardware = true,
                    onUpdateDurationMinutes = {},
                    onEndBreakGlassEarly = {},
                    onSetNfcRegistrationListener = {},
                    onBack = {},
                    nowEpochMillisProvider = { 1_000_000L },
                )

                else -> ProfilesScreen(
                    profiles = listOf(
                        CustomProfile(id = "p1", name = "Work", priority = 0, colorIndex = 0),
                    ),
                    onSaveProfile = {},
                    onDeleteProfile = {},
                    onReorderProfiles = {},
                    onConfigureProfileApps = {},
                    onBack = {},
                )
            }
        }
        composeTestRule.assertNoTextOverflow("HardenedMode")
        screen = 1
        composeTestRule.assertNoTextOverflow("BreakGlass")
        screen = 2
        composeTestRule.assertNoTextOverflow("Profiles")
    }

    @Test
    fun nfcAutoLockEditorFields_haveNoTextOverflowAcrossAllLocalesAndFontScales() {
        val sampleBarcode = com.garan.drytoast.core.model.BarcodeTagHasher.createRegisteredBarcode(
            rawPayload = "5000168001231",
            symbology = com.garan.drytoast.core.model.BarcodeSymbology.EAN_13,
            label = "Fridge Cereal",
            id = "bc-1",
            iterations = 1_000,
        )
        setLocalizedContent {
            androidx.compose.foundation.layout.Column(
                modifier = androidx.compose.ui.Modifier
                    .verticalScroll(androidx.compose.foundation.rememberScrollState())
                    .padding(horizontal = 16.dp),
            ) {
                com.garan.drytoast.ui.settings.NfcEditorFields(
                    nfcMode = com.garan.drytoast.core.model.NfcTriggerMode.AUTO_LOCK,
                    onNfcModeChange = {},
                    nfcDurationMinutes = 60,
                    onNfcDurationMinutesChange = {},
                    nfcMaxDailyUses = null,
                    onNfcMaxDailyUsesChange = {},
                    nfcAutoLockDays = com.garan.drytoast.core.model.DayOfWeek.entries.toSet(),
                    onNfcAutoLockDaysChange = {},
                    nfcAutoLockTime = com.garan.drytoast.core.model.TimeOfDay(9, 0),
                    onEditNfcAutoLockTimeClick = {},
                    nfcAutoLockHasEndTime = true,
                    onNfcAutoLockHasEndTimeChange = {},
                    nfcAutoLockEndTime = com.garan.drytoast.core.model.TimeOfDay(17, 0),
                    onEditNfcAutoLockEndTimeClick = {},
                    nfcLockSettingsWhileActive = true,
                    onNfcLockSettingsWhileActiveChange = {},
                    nfcTags = listOf(com.garan.drytoast.core.model.NfcTagEntry("04:A2:3F:8B", "Fridge")),
                    onTagLabelChange = { _, _ -> },
                    onRemoveTag = {},
                    allowNfcHardware = true,
                    allowCameraHardware = true,
                    barcodeTags = listOf(sampleBarcode),
                )
            }
        }
        composeTestRule.assertNoTextOverflow("NfcAutoLockEditor")
    }

    @Test
    fun barcodeScanner_hasNoTextOverflowAcrossAllLocalesAndFontScales() {
        var hasPerm by mutableStateOf(false)
        setLocalizedContent {
            com.garan.drytoast.barcode.BarcodeScannerScreen(
                purpose = BarcodeScanPurpose.KEYHOLE_LOCKED_SETTINGS,
                hasCameraHardware = true,
                keyholeLockSummary = com.garan.drytoast.barcode.KeyholeLockSummary(
                    profileName = "Night Fridge",
                    tagDisplaySummary = "'Fridge Cereal' (••••1231)",
                    hasNfcTags = true,
                    hasBarcodeTags = true,
                    expiresAtEpochMillis = 1_800_028_800_000L,
                ),
                statusMessage = null,
                isStatusError = false,
                onBarcodeDecoded = {},
                onClose = {},
                enableLiveCameraBind = false,
                hasCameraPermissionOverride = hasPerm,
            )
        }
        composeTestRule.assertNoTextOverflow("BarcodeScannerPermissionCard")
        hasPerm = true
        composeTestRule.assertNoTextOverflow("BarcodeScannerActiveReticle")
    }
}
