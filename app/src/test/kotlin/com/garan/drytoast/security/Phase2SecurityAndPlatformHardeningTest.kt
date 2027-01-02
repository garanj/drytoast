package com.garan.drytoast.security

import android.app.Activity
import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.RestrictionEntry
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Point
import android.net.Uri
import android.os.UserManager
import android.telecom.TelecomManager
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import com.garan.drytoast.BarcodeScanPurpose
import com.garan.drytoast.barcode.BarcodeScannerScreen
import com.garan.drytoast.barcode.BarcodeScannerTestTags
import com.garan.drytoast.barcode.DecodedBarcodeFrame
import com.garan.drytoast.barcode.KeyholeLockSummary
import com.garan.drytoast.barcode.ZxingLumaAnalyzer
import com.garan.drytoast.core.model.AppAssignment
import com.garan.drytoast.core.model.BarcodeSymbology
import com.garan.drytoast.core.model.BaseProfileSettings
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.DryToastSettings
import com.garan.drytoast.core.model.InstalledApp
import com.garan.drytoast.core.port.PackageChangeEvent
import com.garan.drytoast.core.port.PackageIndexSource
import com.garan.drytoast.dpc.AndroidAppAccessController
import com.garan.drytoast.dpc.AndroidAppRestrictionSchemaSource
import com.garan.drytoast.dpc.DpcPolicyBridge
import com.garan.drytoast.nfc.NfcTagDispatchActivity
import com.garan.drytoast.ui.launcher.DialerPackageResolver
import com.garan.drytoast.ui.launcher.ExternalIntentGatekeeper
import com.garan.drytoast.ui.launcher.ExternalLaunchOutcome
import com.garan.drytoast.ui.search.SearchViewModel
import com.garan.drytoast.ui.settings.DisableHardenedModeScreen
import com.garan.drytoast.ui.settings.FakeSettingsRepository
import com.garan.drytoast.ui.settings.HardenedModeTestTags
import com.garan.drytoast.ui.settings.SettingsLockScreen
import com.garan.drytoast.ui.theme.DryToastTheme
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import zxingcpp.BarcodeReader

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Phase2SecurityAndPlatformHardeningTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val directComp = ComponentKey("com.example.notes", "com.example.notes.MainActivity")
    private val guardedComp = ComponentKey("com.example.social", "com.example.social.MainActivity")
    private val blockedBrowserComp = ComponentKey("com.android.chrome", "com.google.android.apps.chrome.Main")
    private val systemSettingsComp = ComponentKey("com.android.settings", "com.android.settings.Settings")

    @Test
    fun canOpenAppInfo_andExternalIntentGatekeeper_rejectBlockedAndGuardedTargetsInStandardMode() = runTest {
        val testDispatcher = UnconfinedTestDispatcher(testScheduler)
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = FakeSettingsRepository(
            initialSettings = DryToastSettings(
                baseProfile = BaseProfileSettings(
                    appAssignments = mapOf(
                        guardedComp to AppAssignment.Guarded(),
                        blockedBrowserComp to AppAssignment.Blocked,
                    ),
                ),
            ),
        )
        val packageIndex = object : PackageIndexSource {
            override suspend fun getInstalledApps(): List<InstalledApp> = listOf(
                InstalledApp(directComp, "Notes"),
                InstalledApp(guardedComp, "Social"),
                InstalledApp(blockedBrowserComp, "Chrome"),
                InstalledApp(systemSettingsComp, "Settings"),
            )
            override fun observePackageChanges(): Flow<PackageChangeEvent> = emptyFlow()
        }

        val vmStore = ViewModelStore()
        try {
            val vm = ViewModelProvider(
                vmStore,
                object : ViewModelProvider.Factory {
                    @Suppress("UNCHECKED_CAST")
                    override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T = SearchViewModel(
                        packageIndexSource = packageIndex,
                        settingsRepository = repo,
                        dialerPackageResolver = { "com.android.dialer" },
                        ioDispatcher = testDispatcher,
                    ) as T
                },
            )[SearchViewModel::class.java]

            // 1. Direct app allows App Info; Guarded and Blocked apps reject App Info!
            assertThat(vm.canOpenAppInfo(directComp)).isTrue()
            assertThat(vm.canOpenAppInfo(guardedComp)).isFalse()
            assertThat(vm.canOpenAppInfo(blockedBrowserComp)).isFalse()

            // 2. External ACTION_VIEW resolving to Blocked Chrome is blocked by ExternalIntentGatekeeper!
            val docsIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://drytoast.app/guides/"))
            val shadowPm = shadowOf(context.packageManager)
            val chromeCompName = ComponentName("com.android.chrome", "com.google.android.apps.chrome.Main")
            shadowPm.addActivityIfNotPresent(chromeCompName)
            shadowPm.addIntentFilterForActivity(
                chromeCompName,
                IntentFilter(Intent.ACTION_VIEW).apply {
                    addCategory(Intent.CATEGORY_DEFAULT)
                    addDataScheme("https")
                },
            )
            var blockedCallbackCount = 0
            var launchedCount = 0
            val outcome = ExternalIntentGatekeeper.launchIfAllowed(
                context = context,
                intent = docsIntent,
                isPackageBlocked = vm::isExternalPackageBlocked,
                onBlocked = { blockedCallbackCount++ },
                starter = {
                    launchedCount++
                    true
                },
            )
            assertThat(outcome).isEqualTo(ExternalLaunchOutcome.BLOCKED_BY_PROFILE)
            assertThat(blockedCallbackCount).isEqualTo(1)
            assertThat(launchedCount).isEqualTo(0)

            // 3. If Android System Settings itself is Blocked, even Direct apps cannot open App Info!
            repo.updateBaseProfile(
                BaseProfileSettings(
                    appAssignments = mapOf(systemSettingsComp to AppAssignment.Blocked),
                ),
            )
            assertThat(vm.canOpenAppInfo(directComp)).isFalse()
        } finally {
            vmStore.clear()
        }
    }

    @Test
    fun nfcOnlyKeyholeScreen_skipsCameraPromptsOnCameralessDevicesAndSurfacesConsoleFallback() {
        var consoleFallbackClicks = 0
        composeRule.setContent {
            DryToastTheme {
                BarcodeScannerScreen(
                    purpose = BarcodeScanPurpose.KEYHOLE_LOCKED_SETTINGS,
                    hasCameraHardware = false,
                    keyholeLockSummary = KeyholeLockSummary(
                        profileName = "Night Fridge",
                        tagDisplaySummary = "'Fridge Card'",
                        hasNfcTags = true,
                        hasBarcodeTags = false,
                        expiresAtEpochMillis = null,
                    ),
                    hasCameraPermissionOverride = false,
                    enableLiveCameraBind = false,
                    onOpenConsoleCodeFallback = { consoleFallbackClicks++ },
                    onBarcodeDecoded = {},
                    onClose = {},
                )
            }
        }

        composeRule.onNodeWithTag(BarcodeScannerTestTags.NFC_KEYHOLE_CARD).assertIsDisplayed()
        assertThat(composeRule.onAllNodesWithTag(BarcodeScannerTestTags.NO_CAMERA_CARD).fetchSemanticsNodes()).isEmpty()
        assertThat(
            composeRule.onAllNodesWithTag(BarcodeScannerTestTags.PERMISSION_CARD).fetchSemanticsNodes(),
        ).isEmpty()

        composeRule.onNodeWithTag(BarcodeScannerTestTags.CONSOLE_FALLBACK_BUTTON)
            .assertIsDisplayed()
            .performClick()
        assertThat(consoleFallbackClicks).isEqualTo(1)
    }

    @Test
    fun securityChallengeScreens_renderWarningBodiesAndHardenedEscapeButton() {
        var openedDisableHardened = 0
        composeRule.setContent {
            DryToastTheme {
                SettingsLockScreen(
                    isSettingsLocked = true,
                    isHardenedModeActive = true,
                    onConfirmSetSettingsLocked = {},
                    onOpenDisableHardenedMode = { openedDisableHardened++ },
                    onCancel = {},
                    isMultiWindowOverride = false,
                )
            }
        }

        composeRule.onNodeWithText("Settings are currently locked", substring = true)
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithTag(HardenedModeTestTags.OPEN_DISABLE_HARDENED_FROM_LOCK_BUTTON)
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        assertThat(openedDisableHardened).isEqualTo(1)
    }

    @Test
    fun disableHardenedModeScreen_rendersFactoryResetWarningCopy() {
        composeRule.setContent {
            DryToastTheme {
                DisableHardenedModeScreen(
                    isHardenedModeActive = true,
                    onConfirmDisable = {},
                    onCancel = {},
                    isMultiWindowOverride = false,
                )
            }
        }

        composeRule.onNodeWithText("Permanently release Device Owner privileges", substring = true)
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun zxingLumaAnalyzer_usesPlainTextModeMax4SymbolsAndSelectsSymbolClosestToReticleCenter() {
        val options = ZxingLumaAnalyzer.defaultReaderOptions()
        assertThat(options.maxNumberOfSymbols).isEqualTo(4)
        assertThat(options.textMode).isEqualTo(BarcodeReader.TextMode.PLAIN)

        val outerMarketingQr = BarcodeReader.Result(
            BarcodeReader.Format.QR_CODE,
            ByteArray(0),
            "https://promo.example.com",
            BarcodeReader.ContentType.TEXT,
            BarcodeReader.Position(
                Point(20, 20),
                Point(120, 20),
                Point(120, 120),
                Point(20, 120),
                0.0,
            ),
            0,
            "M",
            "]Q1",
            "",
            -1,
            -1,
            "",
            false,
            0,
            null,
        )
        val centeredEan13 = BarcodeReader.Result(
            BarcodeReader.Format.EAN_13,
            ByteArray(0),
            "5000168001234",
            BarcodeReader.ContentType.TEXT,
            BarcodeReader.Position(
                Point(580, 320),
                Point(700, 320),
                Point(700, 400),
                Point(580, 400),
                0.0,
            ),
            0,
            "",
            "]E0",
            "",
            -1,
            -1,
            "",
            false,
            8,
            null,
        )

        val chosen = ZxingLumaAnalyzer.selectClosestValidFrame(
            results = listOf(outerMarketingQr, centeredEan13),
            frameWidth = 1280,
            frameHeight = 720,
        )
        assertThat(chosen).isEqualTo(DecodedBarcodeFrame("5000168001234", BarcodeSymbology.EAN_13))
    }

    @Test
    fun dpcAutoTimeOrdering_protectedEmergencyPackages_dialerFallback_localeSchemaCache_andNonDebuggableNfcGate() =
        runTest {
            val context = ApplicationProvider.getApplicationContext<Application>()
            val callLog = mutableListOf<String>()
            val recordingBridge = object : DpcPolicyBridge {
                override fun isDeviceOwnerApp(packageName: String): Boolean = true
                override fun setPackagesSuspended(
                    admin: ComponentName,
                    packageNames: Array<String>,
                    suspended: Boolean,
                ): Array<String> = emptyArray()
                override fun setUninstallBlocked(
                    admin: ComponentName,
                    packageName: String,
                    uninstallBlocked: Boolean,
                ) = Unit
                override fun setUserControlDisabledPackages(admin: ComponentName, packages: List<String>) = Unit
                override fun setAutoTimeEnabled(admin: ComponentName, enabled: Boolean) {
                    callLog.add("setAutoTimeEnabled:$enabled")
                }
                override fun addUserRestriction(admin: ComponentName, key: String) {
                    callLog.add("addUserRestriction:$key")
                }
                override fun clearUserRestriction(admin: ComponentName, key: String) = Unit
                override fun addPersistentPreferredActivity(
                    admin: ComponentName,
                    filter: IntentFilter,
                    activity: ComponentName,
                ) = Unit
                override fun clearPackagePersistentPreferredActivities(admin: ComponentName, packageName: String) = Unit
                override fun setBackupServiceEnabled(admin: ComponentName, enabled: Boolean) = Unit
                override fun setOrganizationName(admin: ComponentName, title: CharSequence?) = Unit
                override fun setShortSupportMessage(admin: ComponentName, message: CharSequence?) = Unit
                override fun setDeviceOwnerLockScreenInfo(admin: ComponentName, info: CharSequence?) = Unit
                override fun clearDeviceOwnerApp(packageName: String) = Unit
            }

            val controller = AndroidAppAccessController(
                context = context,
                settingsRepository = FakeSettingsRepository(),
                bridge = recordingBridge,
                ioDispatcher = UnconfinedTestDispatcher(testScheduler),
            )
            assertThat(controller.enforceHardenedSelfProtection()).isTrue()
            val autoTimeIndex = callLog.indexOf("setAutoTimeEnabled:true")
            val dateTimeRestrictIndex = callLog.indexOf("addUserRestriction:${UserManager.DISALLOW_CONFIG_DATE_TIME}")
            assertThat(autoTimeIndex).isAtLeast(0)
            assertThat(autoTimeIndex).isLessThan(dateTimeRestrictIndex)

            assertThat(AndroidAppAccessController.PROTECTED_SYSTEM_PACKAGES).containsAtLeast(
                "com.android.emergency",
                "com.google.android.emergency",
                "com.android.permissioncontroller",
                "com.google.android.permissioncontroller",
            )

            // DialerPackageResolver falls back to TelecomManager.systemDialerPackage when defaultDialerPackage is null
            val telecomManager = context.getSystemService(Context.TELECOM_SERVICE) as TelecomManager
            val shadowTelecom = shadowOf(telecomManager)
            shadowTelecom.setDefaultDialerPackage(null)
            shadowTelecom.setSystemDialerPackage("com.oem.systemdialer")
            assertThat(
                DialerPackageResolver.resolveDefaultDialerPackage(
                    context = context,
                    telecomManager = telecomManager,
                ),
            ).isEqualTo("com.oem.systemdialer")
            shadowTelecom.setSystemDialerPackage(null)

            // AndroidAppRestrictionSchemaSource invalidates cached RestrictionEntry titles on warm locale change
            var activeLocale = "en-US"
            var loadCalls = 0
            val schemaSource = AndroidAppRestrictionSchemaSource(
                context = context,
                ioDispatcher = UnconfinedTestDispatcher(testScheduler),
                dialerPackageProvider = { "com.android.dialer" },
                installedPackagesProvider = { listOf("com.android.chrome" to "Chrome") },
                packageVersionCodeProvider = { 100L },
                manifestRestrictionsProvider = {
                    loadCalls++
                    listOf(
                        RestrictionEntry(RestrictionEntry.TYPE_BOOLEAN, "SafeSearch").apply {
                            title = if (activeLocale == "en-US") "Safe Search" else "Suche schützen"
                        },
                    )
                },
                localeTagsProvider = { activeLocale },
            )
            assertThat(schemaSource.getRestrictionsForPackage("com.android.chrome").single().title)
                .isEqualTo("Safe Search")
            assertThat(schemaSource.getRestrictionsForPackage("com.android.chrome").single().title)
                .isEqualTo("Safe Search")
            assertThat(loadCalls).isEqualTo(1)
            activeLocale = "de-DE"
            assertThat(schemaSource.getRestrictionsForPackage("com.android.chrome").single().title)
                .isEqualTo("Suche schützen")
            assertThat(loadCalls).isEqualTo(2)

            // DebugConfigImportReceiver requires android.permission.DUMP in debug manifest
            val receiverInfo = context.packageManager.getReceiverInfo(
                ComponentName(context, "com.garan.drytoast.debug.DebugConfigImportReceiver"),
                PackageManager.GET_META_DATA,
            )
            assertThat(receiverInfo.permission).isEqualTo(android.Manifest.permission.DUMP)

            // NfcTagDispatchActivity ignores EXTRA_TEST_TAG_UID when FLAG_DEBUGGABLE is cleared (release build)
            val originalFlags = context.applicationInfo.flags
            val container = com.garan.drytoast.DryToastAppContainer.from(context)
            val dummyHostActivity = Robolectric.buildActivity(Activity::class.java).setup().get()
            var capturedUid: String? = null
            try {
                context.applicationInfo.flags = originalFlags and ApplicationInfo.FLAG_DEBUGGABLE.inv()
                container.nfcReaderSource.setRegistrationListener(dummyHostActivity) { uid -> capturedUid = uid }
                val spoofedIntent = Intent(context, NfcTagDispatchActivity::class.java).apply {
                    putExtra(NfcTagDispatchActivity.EXTRA_TEST_TAG_UID, "04:AA:BB:CC")
                }
                Robolectric.buildActivity(NfcTagDispatchActivity::class.java, spoofedIntent).setup()
                assertThat(capturedUid).isNull()
            } finally {
                context.applicationInfo.flags = originalFlags
                container.nfcReaderSource.setRegistrationListener(dummyHostActivity, null)
            }
        }
}
