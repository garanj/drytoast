package com.garan.drytoast.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import com.garan.drytoast.BarcodeScanPurpose
import com.garan.drytoast.DryToastRoute
import com.garan.drytoast.R
import com.garan.drytoast.barcode.BarcodeScannerScreen
import com.garan.drytoast.barcode.barcodeRejectionReasonMessage
import com.garan.drytoast.core.cascading.NfcTapOutcome
import com.garan.drytoast.core.model.BarcodeTagRejectionReason
import com.garan.drytoast.core.model.BarcodeTagValidationResult
import com.garan.drytoast.core.model.BarcodeTagValidator
import com.garan.drytoast.core.model.LocationFix
import com.garan.drytoast.core.model.NfcTagRegistrationResult
import com.garan.drytoast.core.model.ProfileTrigger
import com.garan.drytoast.core.model.RegisteredTag
import com.garan.drytoast.core.model.RuntimeRescueAction
import com.garan.drytoast.core.model.ScannedTag
import com.garan.drytoast.core.port.HapticEngine
import com.garan.drytoast.ui.search.SearchUiState
import com.garan.drytoast.ui.search.SearchViewModel
import com.garan.drytoast.ui.settings.AppearanceEditorRoute
import com.garan.drytoast.ui.settings.BreakGlassScreen
import com.garan.drytoast.ui.settings.DisableHardenedModeScreen
import com.garan.drytoast.ui.settings.HardenedModeScreen
import com.garan.drytoast.ui.settings.SettingsDetailSection
import com.garan.drytoast.ui.settings.SettingsLockScreen
import com.garan.drytoast.ui.settings.SettingsTwoPaneSceneStrategy
import com.garan.drytoast.ui.settings.SettingsViewModel
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Narrow Activity-hosted platform callbacks passed into [DryToastNavHost] without exposing an
 * `Activity` reference to Compose navigation entries or ViewModels (`AGENTS.md` Prime Invariant #6).
 */
@Stable
internal class MainActivityHostActions(
    val onRequestDefaultLauncher: () -> Unit = {},
    val canScheduleExactAlarms: () -> Boolean = { true },
    val onRequestExactAlarmPermission: () -> Unit = {},
    val onResolveBackgroundLocationCapability: () -> Unit = {},
    val onOpenNfcSettings: () -> Boolean = { false },
    val onRequestLocation: (((LocationFix) -> Unit)?) -> Unit = {},
    val onOpenExternalMap: (LocationFix?) -> Unit = {},
    val onDismissIme: () -> Unit = {},
    val onShowSettingsLockedToast: () -> Unit = {},
    val onApplyPureBlackWallpaper: () -> Unit = {},
    val onApplyPureBlackWallpaperAsync: suspend () -> Boolean = { false },
    val onSendFeedback: () -> Unit = {},
    val onBindNfcScanListener: (((String) -> Unit)?) -> Unit = {},
    val onBindNfcRegistrationListener: (((NfcTagRegistrationResult) -> Unit)?) -> Unit = {},
    val onConfirmDisableHardenedMode: (onCompletePopBackStack: () -> Unit) -> Unit = { it() },
    val onConfirmSetSettingsLocked: (locked: Boolean, onCompletePopBackStack: () -> Unit) -> Unit = { _, pop ->
        pop()
    },
    val hasNfcHardware: () -> Boolean = { true },
    val hasCameraHardware: () -> Boolean = { false },
    val cameraPermissionOverrideForTesting: () -> Boolean? = { null },
    val cameraDisabledByPrivacyOverrideForTesting: () -> Boolean? = { null },
    val torchAvailableOverrideForTesting: () -> Boolean? = { null },
    val enableLiveCameraBind: () -> Boolean = { true },
    val onConfigurationSynced: () -> Unit = {},
)

internal fun EntryProviderScope<NavKey>.registerSecurityAndScannerEntries(
    backStack: MutableList<NavKey>,
    searchViewModel: SearchViewModel,
    searchUiStateProvider: () -> SearchUiState,
    resolveSettingsGraphViewModel: @Composable () -> SettingsViewModel,
    hostActions: MainActivityHostActions,
    hapticEngine: HapticEngine,
    nowEpochMillisProvider: () -> Long,
    draftSeedBarcodeTagIdsProvider: () -> Set<String> = { emptySet() },
    draftBarcodeTagsProvider: () -> List<RegisteredTag.Barcode> = { emptyList() },
    onEmitRegisteredProfileBarcode: (targetDraftSessionId: String, tag: RegisteredTag.Barcode) -> Unit = { _, _ -> },
    onBack: () -> Unit,
    onProvideScannerTestHandler: (((ScannedTag.Barcode) -> Unit)?) -> Unit = {},
) {
    entry<DryToastRoute.Appearance>(
        metadata = SettingsTwoPaneSceneStrategy.detailMetadata(
            section = SettingsDetailSection.APPEARANCE,
        ),
    ) {
        val activeSettingsVm = resolveSettingsGraphViewModel()
        AppearanceEditorRoute(
            viewModel = activeSettingsVm,
            activeProfiles = searchUiStateProvider().activeProfiles,
            onBack = onBack,
            hapticEngine = hapticEngine,
        )
    }

    entry<DryToastRoute.HardenedMode>(
        metadata = SettingsTwoPaneSceneStrategy.detailMetadata(
            section = SettingsDetailSection.HARDENED_MODE,
        ),
    ) {
        val activeSettingsVm = resolveSettingsGraphViewModel()
        val settingsUiState by activeSettingsVm.uiState.collectAsStateWithLifecycle()
        LaunchedEffect(activeSettingsVm) {
            activeSettingsVm.refreshHardenedModeStatus()
        }
        HardenedModeScreen(
            isHardenedModeActive = settingsUiState.isHardenedModeActive,
            blockNewAppInstalls = settingsUiState.general.blockNewAppInstalls,
            hardenedOwnerName = settingsUiState.general.effectiveHardenedOwnerName(),
            hardenedLockScreenInfo = settingsUiState.general.hardenedLockScreenInfo,
            isSettingsLocked = settingsUiState.isSettingsLocked,
            onToggleBlockNewAppInstalls = activeSettingsVm::updateBlockNewAppInstalls,
            onSaveLockScreenText = activeSettingsVm::updateHardenedLockScreenText,
            onBack = onBack,
        )
    }

    entry<DryToastRoute.BreakGlass>(
        metadata = SettingsTwoPaneSceneStrategy.detailMetadata(
            section = SettingsDetailSection.BREAK_GLASS,
        ),
    ) {
        val activeSettingsVm = resolveSettingsGraphViewModel()
        val settingsUiState by activeSettingsVm.uiState.collectAsStateWithLifecycle()
        BreakGlassScreen(
            breakGlassTagUid = settingsUiState.general.normalizedBreakGlassTagUid(),
            breakGlassBarcodeTag = settingsUiState.general.normalizedBreakGlassBarcodeTag(),
            breakGlassDurationMinutes = settingsUiState.general.breakGlassDurationMinutes,
            breakGlassUntilEpochMillis = settingsUiState.breakGlassUntilEpochMillis,
            savedTriggers = settingsUiState.savedTriggers,
            isSettingsLocked = settingsUiState.isSettingsLocked,
            onSaveBreakGlassTagUid = activeSettingsVm::updateBreakGlassTagUid,
            onSaveBreakGlassBarcodeTag = activeSettingsVm::updateBreakGlassBarcodeTag,
            onOpenBarcodeScanner = {
                if (backStack.lastOrNull() !is DryToastRoute.BarcodeScanner) {
                    backStack.add(DryToastRoute.BarcodeScanner(BarcodeScanPurpose.REGISTER_BREAK_GLASS))
                }
            },
            allowNfcHardware = hostActions.hasNfcHardware(),
            allowCameraHardware = hostActions.hasCameraHardware(),
            onUpdateDurationMinutes = activeSettingsVm::updateBreakGlassDurationMinutes,
            onEndBreakGlassEarly = activeSettingsVm::endBreakGlassEarly,
            onSetNfcRegistrationListener = hostActions.onBindNfcRegistrationListener,
            nowEpochMillisProvider = nowEpochMillisProvider,
            onBack = onBack,
        )
    }

    entry<DryToastRoute.DisableHardenedMode> {
        val isHardenedModeActive by searchViewModel.isHardenedModeActiveFlow.collectAsStateWithLifecycle()
        LaunchedEffect(Unit) {
            searchViewModel.refreshHardenedModeStatus()
        }
        DisableHardenedModeScreen(
            isHardenedModeActive = isHardenedModeActive,
            nowEpochMillisProvider = nowEpochMillisProvider,
            onConfirmDisable = {
                hostActions.onConfirmDisableHardenedMode(onBack)
            },
            onCancel = onBack,
        )
    }

    entry<DryToastRoute.SettingsLock> {
        val searchUiState = searchUiStateProvider()
        val isHardenedModeActive by searchViewModel.isHardenedModeActiveFlow.collectAsStateWithLifecycle()
        LaunchedEffect(Unit) {
            searchViewModel.refreshHardenedModeStatus()
        }
        SettingsLockScreen(
            isSettingsLocked = searchUiState.isSettingsLocked,
            isHardenedModeActive = isHardenedModeActive,
            nowEpochMillisProvider = nowEpochMillisProvider,
            onConfirmSetSettingsLocked = { locked ->
                hostActions.onConfirmSetSettingsLocked(locked, onBack)
            },
            onOpenDisableHardenedMode = {
                searchViewModel.refreshHardenedModeStatus()
                while (backStack.size > 1) {
                    backStack.removeLastOrNull()
                }
                if (backStack.lastOrNull() != DryToastRoute.DisableHardenedMode) {
                    backStack.add(DryToastRoute.DisableHardenedMode)
                }
            },
            onCancel = onBack,
        )
    }

    entry<DryToastRoute.BarcodeScanner> { route ->
        val searchUiState = searchUiStateProvider()
        val purpose = route.purpose
        val scope = rememberCoroutineScope()
        val view = LocalView.current

        val registrationVm = if (
            purpose == BarcodeScanPurpose.REGISTER_PROFILE_TAG ||
            purpose == BarcodeScanPurpose.REGISTER_BREAK_GLASS
        ) {
            resolveSettingsGraphViewModel()
        } else {
            null
        }
        val registrationState = registrationVm?.uiState?.collectAsStateWithLifecycle()?.value

        var rejectionReason by rememberSaveable { mutableStateOf<BarcodeTagRejectionReason?>(null) }
        var runtimeNoticeRes by rememberSaveable { mutableStateOf<Int?>(null) }
        var isScanCompleted by remember { mutableStateOf(false) }
        val scanInFlight = remember { AtomicBoolean(false) }

        // If Keyhole Scanner is open and the user taps a physical NFC tag via foreground dispatch,
        // Settings unlocks immediately -> transition straight into Settings!
        LaunchedEffect(purpose, searchUiState.isSettingsLocked) {
            if (!isScanCompleted &&
                purpose == BarcodeScanPurpose.KEYHOLE_LOCKED_SETTINGS &&
                !searchUiState.isSettingsLocked
            ) {
                isScanCompleted = true
                if (backStack.lastOrNull() == route) {
                    backStack.removeLastOrNull()
                    if (backStack.lastOrNull() != DryToastRoute.Settings) {
                        searchViewModel.setSettingsSessionGraceActive(true)
                        backStack.add(DryToastRoute.Settings)
                    }
                }
            }
        }

        val rejectionText = rejectionReason?.let { barcodeRejectionReasonMessage(it) }
        val runtimeNoticeText = runtimeNoticeRes?.let { stringResource(it) }
        val announcedMatched = stringResource(R.string.barcode_scanner_announced_matched)
        val announcedRegistered = stringResource(R.string.barcode_scanner_announced_registered)

        BarcodeScannerScreen(
            purpose = purpose,
            hasCameraHardware = hostActions.hasCameraHardware(),
            keyholeLockSummary = searchUiState.keyholeLockSummary,
            onOpenConsoleCodeFallback = if (
                purpose == BarcodeScanPurpose.KEYHOLE_LOCKED_SETTINGS ||
                purpose == BarcodeScanPurpose.RUNTIME
            ) {
                {
                    isScanCompleted = true
                    while (backStack.size > 1) {
                        backStack.removeLastOrNull()
                    }
                    backStack.add(DryToastRoute.SettingsLock)
                }
            } else {
                null
            },
            statusMessage = rejectionText ?: runtimeNoticeText,
            isStatusError = rejectionReason != null || runtimeNoticeRes != null,
            isScanningPaused = isScanCompleted,
            hasCameraPermissionOverride = hostActions.cameraPermissionOverrideForTesting(),
            isCameraDisabledByPrivacyToggleOverride = hostActions.cameraDisabledByPrivacyOverrideForTesting(),
            isTorchAvailableOverride = hostActions.torchAvailableOverrideForTesting(),
            enableLiveCameraBind = hostActions.enableLiveCameraBind(),
            onProvideTestScanHandler = onProvideScannerTestHandler,
            onClose = onBack,
            onBarcodeDecoded = { scanned ->
                if (isScanCompleted || !scanInFlight.compareAndSet(false, true)) {
                    return@BarcodeScannerScreen
                }
                when (purpose) {
                    BarcodeScanPurpose.REGISTER_PROFILE_TAG -> {
                        val vm = registrationVm
                        val regState = registrationState
                        if (vm == null ||
                            regState == null ||
                            !regState.isSettingsLoaded ||
                            regState.isSettingsLocked ||
                            searchUiState.isSettingsLocked
                        ) {
                            scanInFlight.set(false)
                            return@BarcodeScannerScreen
                        }
                        val reservedBg = regState.general.normalizedBreakGlassBarcodeTag()
                        val seedIds = draftSeedBarcodeTagIdsProvider()
                        val otherSavedBarcodes = regState.savedTriggers.flatMap { saved ->
                            (saved.trigger as? ProfileTrigger.Nfc)?.nfc?.barcodeTags.orEmpty()
                                .filter { it.id !in seedIds }
                        }
                        val reservedProfileBarcodes = otherSavedBarcodes + draftBarcodeTagsProvider()
                        val targetSessionId = route.targetDraftSessionId
                        scope.launch {
                            var keepLockedCompleted = false
                            try {
                                val (validation, created) = vm.validateAndCreateBarcodeTag(
                                    rawPayload = scanned.rawPayload,
                                    symbology = scanned.symbology,
                                    reservedBreakGlassBarcode = reservedBg,
                                    reservedProfileBarcodes = reservedProfileBarcodes,
                                )
                                if (searchUiStateProvider().isSettingsLocked) return@launch
                                when (validation) {
                                    is BarcodeTagValidationResult.Rejected -> {
                                        hapticEngine.resistanceDetent()
                                        rejectionReason = validation.reason
                                    }
                                    is BarcodeTagValidationResult.Valid -> {
                                        val createdTag = created ?: return@launch
                                        keepLockedCompleted = true
                                        isScanCompleted = true
                                        rejectionReason = null
                                        hapticEngine.relaySnap()
                                        @Suppress("DEPRECATION")
                                        view.announceForAccessibility(announcedRegistered)
                                        if (targetSessionId != null) {
                                            onEmitRegisteredProfileBarcode(targetSessionId, createdTag)
                                        }
                                        if (backStack.lastOrNull() == route) {
                                            onBack()
                                        }
                                    }
                                }
                            } finally {
                                if (!keepLockedCompleted) {
                                    scanInFlight.set(false)
                                }
                            }
                        }
                    }

                    BarcodeScanPurpose.REGISTER_BREAK_GLASS -> {
                        val vm = registrationVm
                        val regState = registrationState
                        if (vm == null ||
                            regState == null ||
                            !regState.isSettingsLoaded ||
                            regState.isSettingsLocked ||
                            searchUiState.isSettingsLocked
                        ) {
                            scanInFlight.set(false)
                            return@BarcodeScannerScreen
                        }
                        val existingProfileBarcodes = regState.savedTriggers.flatMap { saved ->
                            (saved.trigger as? ProfileTrigger.Nfc)?.nfc?.barcodeTags.orEmpty()
                        }
                        scope.launch {
                            var keepLockedCompleted = false
                            try {
                                val (validation, created) = vm.validateAndCreateBarcodeTag(
                                    rawPayload = scanned.rawPayload,
                                    symbology = scanned.symbology,
                                    reservedProfileBarcodes = existingProfileBarcodes,
                                )
                                if (searchUiStateProvider().isSettingsLocked) return@launch
                                when (validation) {
                                    is BarcodeTagValidationResult.Rejected -> {
                                        hapticEngine.resistanceDetent()
                                        rejectionReason = validation.reason
                                    }
                                    is BarcodeTagValidationResult.Valid -> {
                                        val createdTag = created ?: return@launch
                                        keepLockedCompleted = true
                                        isScanCompleted = true
                                        rejectionReason = null
                                        hapticEngine.relaySnap()
                                        @Suppress("DEPRECATION")
                                        view.announceForAccessibility(announcedRegistered)
                                        vm.updateBreakGlassBarcodeTag(createdTag)
                                        if (backStack.lastOrNull() == route) {
                                            onBack()
                                        }
                                    }
                                }
                            } finally {
                                if (!keepLockedCompleted) {
                                    scanInFlight.set(false)
                                }
                            }
                        }
                    }

                    BarcodeScanPurpose.RUNTIME,
                    BarcodeScanPurpose.KEYHOLE_LOCKED_SETTINGS,
                    -> {
                        val rescue = BarcodeTagValidator.classifyRuntimeRescueUri(scanned.rawPayload)
                        if (rescue != null) {
                            if (backStack.lastOrNull() != route) {
                                scanInFlight.set(false)
                                return@BarcodeScannerScreen
                            }
                            isScanCompleted = true
                            hapticEngine.relaySnap()
                            while (backStack.size > 1) {
                                backStack.removeLastOrNull()
                            }
                            when (rescue) {
                                RuntimeRescueAction.SETTINGS_LOCK -> {
                                    backStack.add(DryToastRoute.SettingsLock)
                                }
                                RuntimeRescueAction.DISABLE_HARDENED_MODE -> {
                                    searchViewModel.refreshHardenedModeStatus()
                                    backStack.add(DryToastRoute.DisableHardenedMode)
                                }
                            }
                            return@BarcodeScannerScreen
                        }

                        scope.launch {
                            var keepLockedCompleted = false
                            try {
                                val result = searchViewModel.processScannedTag(scanned)
                                if (result == null) return@launch
                                when {
                                    result.wasBreakGlass ||
                                        result.outcome == NfcTapOutcome.LATCHED_ON ||
                                        result.outcome == NfcTapOutcome.UNLATCHED_OFF
                                    -> {
                                        keepLockedCompleted = true
                                        isScanCompleted = true
                                        runtimeNoticeRes = null
                                        @Suppress("DEPRECATION")
                                        view.announceForAccessibility(announcedMatched)
                                        if (backStack.lastOrNull() == route) {
                                            if (purpose == BarcodeScanPurpose.KEYHOLE_LOCKED_SETTINGS &&
                                                !result.snapshot.settings.isEffectivelySettingsLocked(
                                                    nowEpochMillisProvider(),
                                                )
                                            ) {
                                                backStack.removeLastOrNull()
                                                if (backStack.lastOrNull() != DryToastRoute.Settings) {
                                                    searchViewModel.setSettingsSessionGraceActive(true)
                                                    backStack.add(DryToastRoute.Settings)
                                                }
                                            } else {
                                                onBack()
                                            }
                                        }
                                    }

                                    result.outcome == NfcTapOutcome.COMPANION_CONDITIONS_NOT_MET -> {
                                        runtimeNoticeRes = R.string.barcode_scanner_companion_unmet_notice
                                    }

                                    result.outcome == NfcTapOutcome.DAILY_LIMIT_REACHED -> {
                                        runtimeNoticeRes = R.string.barcode_scanner_daily_limit_notice
                                    }

                                    result.outcome == NfcTapOutcome.UNRECOGNIZED_TAG -> {
                                        hapticEngine.resistanceDetent()
                                        runtimeNoticeRes = R.string.barcode_scanner_unrecognized_notice
                                    }
                                }
                            } finally {
                                if (!keepLockedCompleted) {
                                    scanInFlight.set(false)
                                }
                            }
                        }
                    }
                }
            },
        )
    }
}
