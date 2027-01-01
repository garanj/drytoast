package com.garan.drytoast.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.garan.drytoast.core.model.BarcodeTagHasher
import com.garan.drytoast.core.model.BarcodeTagRejectionReason
import com.garan.drytoast.core.model.BarcodeTagValidationResult
import com.garan.drytoast.core.model.BarcodeTagValidator
import com.garan.drytoast.core.model.ProfileTrigger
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

internal fun EntryProviderScope<NavKey>.registerSecurityAndScannerEntries(
    backStack: MutableList<NavKey>,
    searchViewModel: SearchViewModel,
    searchUiStateProvider: () -> SearchUiState,
    resolveSettingsGraphViewModel: @Composable () -> SettingsViewModel,
    hostActions: MainActivityHostActions,
    hapticEngine: HapticEngine,
    nowEpochMillisProvider: () -> Long,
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
        SettingsLockScreen(
            isSettingsLocked = searchUiState.isSettingsLocked,
            nowEpochMillisProvider = nowEpochMillisProvider,
            onConfirmSetSettingsLocked = { locked ->
                hostActions.onConfirmSetSettingsLocked(locked, onBack)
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

        // If Keyhole Scanner is open and the user taps a physical NFC tag via foreground dispatch,
        // Settings unlocks immediately -> transition straight into Settings!
        LaunchedEffect(purpose, searchUiState.isSettingsLocked) {
            if (purpose == BarcodeScanPurpose.KEYHOLE_LOCKED_SETTINGS && !searchUiState.isSettingsLocked) {
                if (backStack.lastOrNull() is DryToastRoute.BarcodeScanner) {
                    backStack.removeLastOrNull()
                    if (backStack.lastOrNull() != DryToastRoute.Settings) {
                        backStack.add(DryToastRoute.Settings)
                    }
                }
            }
        }

        var rejectionReason by rememberSaveable { mutableStateOf<BarcodeTagRejectionReason?>(null) }
        var runtimeNoticeRes by rememberSaveable { mutableStateOf<Int?>(null) }
        var isHandlingMatch by remember { mutableStateOf(false) }

        val rejectionText = rejectionReason?.let { barcodeRejectionReasonMessage(it) }
        val runtimeNoticeText = runtimeNoticeRes?.let { stringResource(it) }
        val announcedMatched = stringResource(R.string.barcode_scanner_announced_matched)
        val announcedRegistered = stringResource(R.string.barcode_scanner_announced_registered)

        BarcodeScannerScreen(
            purpose = purpose,
            hasCameraHardware = hostActions.hasCameraHardware(),
            keyholeLockSummary = searchUiState.keyholeLockSummary,
            statusMessage = rejectionText ?: runtimeNoticeText,
            isStatusError = rejectionReason != null || runtimeNoticeRes != null,
            hasCameraPermissionOverride = hostActions.cameraPermissionOverrideForTesting(),
            isCameraDisabledByPrivacyToggleOverride = hostActions.cameraDisabledByPrivacyOverrideForTesting(),
            isTorchAvailableOverride = hostActions.torchAvailableOverrideForTesting(),
            enableLiveCameraBind = hostActions.enableLiveCameraBind(),
            onProvideTestScanHandler = onProvideScannerTestHandler,
            onClose = onBack,
            onBarcodeDecoded = { scanned ->
                if (isHandlingMatch) return@BarcodeScannerScreen
                when (purpose) {
                    BarcodeScanPurpose.REGISTER_PROFILE_TAG -> {
                        val vm = registrationVm ?: return@BarcodeScannerScreen
                        val reservedBg = registrationState?.general?.normalizedBreakGlassBarcodeTag()
                        when (
                            val validation = BarcodeTagValidator.validateForRegistration(
                                rawPayload = scanned.rawPayload,
                                symbology = scanned.symbology,
                                reservedBreakGlassBarcode = reservedBg,
                            )
                        ) {
                            is BarcodeTagValidationResult.Rejected -> {
                                hapticEngine.resistanceDetent()
                                rejectionReason = validation.reason
                            }
                            is BarcodeTagValidationResult.Valid -> {
                                isHandlingMatch = true
                                rejectionReason = null
                                val created = BarcodeTagHasher.createRegisteredBarcode(
                                    rawPayload = scanned.rawPayload,
                                    symbology = scanned.symbology,
                                )
                                hapticEngine.relaySnap()
                                @Suppress("DEPRECATION")
                                view.announceForAccessibility(announcedRegistered)
                                vm.emitRegisteredProfileBarcodeTag(created)
                                onBack()
                            }
                        }
                    }

                    BarcodeScanPurpose.REGISTER_BREAK_GLASS -> {
                        val vm = registrationVm ?: return@BarcodeScannerScreen
                        val existingProfileBarcodes = registrationState?.savedTriggers?.flatMap { saved ->
                            (saved.trigger as? ProfileTrigger.Nfc)?.nfc?.barcodeTags.orEmpty()
                        }.orEmpty()
                        when (
                            val validation = BarcodeTagValidator.validateForRegistration(
                                rawPayload = scanned.rawPayload,
                                symbology = scanned.symbology,
                                reservedProfileBarcodes = existingProfileBarcodes,
                            )
                        ) {
                            is BarcodeTagValidationResult.Rejected -> {
                                hapticEngine.resistanceDetent()
                                rejectionReason = validation.reason
                            }
                            is BarcodeTagValidationResult.Valid -> {
                                isHandlingMatch = true
                                rejectionReason = null
                                val created = BarcodeTagHasher.createRegisteredBarcode(
                                    rawPayload = scanned.rawPayload,
                                    symbology = scanned.symbology,
                                )
                                hapticEngine.relaySnap()
                                @Suppress("DEPRECATION")
                                view.announceForAccessibility(announcedRegistered)
                                vm.updateBreakGlassBarcodeTag(created)
                                onBack()
                            }
                        }
                    }

                    BarcodeScanPurpose.RUNTIME,
                    BarcodeScanPurpose.KEYHOLE_LOCKED_SETTINGS,
                    -> {
                        val rescue = BarcodeTagValidator.classifyRuntimeRescueUri(scanned.rawPayload)
                        if (rescue != null) {
                            isHandlingMatch = true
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
                            val result = searchViewModel.processScannedTag(scanned)
                            if (result == null) return@launch
                            when {
                                result.wasBreakGlass ||
                                    result.outcome == NfcTapOutcome.LATCHED_ON ||
                                    result.outcome == NfcTapOutcome.UNLATCHED_OFF
                                -> {
                                    isHandlingMatch = true
                                    runtimeNoticeRes = null
                                    @Suppress("DEPRECATION")
                                    view.announceForAccessibility(announcedMatched)
                                    if (purpose == BarcodeScanPurpose.KEYHOLE_LOCKED_SETTINGS &&
                                        !result.snapshot.settings.isEffectivelySettingsLocked(nowEpochMillisProvider())
                                    ) {
                                        if (backStack.lastOrNull() is DryToastRoute.BarcodeScanner) {
                                            backStack.removeLastOrNull()
                                        }
                                        if (backStack.lastOrNull() != DryToastRoute.Settings) {
                                            backStack.add(DryToastRoute.Settings)
                                        }
                                    } else {
                                        onBack()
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
                        }
                    }
                }
            },
        )
    }
}
