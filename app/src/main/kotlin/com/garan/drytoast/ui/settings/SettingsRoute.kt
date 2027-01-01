package com.garan.drytoast.ui.settings

import android.content.Context
import android.content.res.Resources
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import com.garan.drytoast.R
import com.garan.drytoast.core.backup.ConfigBackupCodec
import com.garan.drytoast.core.backup.ConfigImportError
import com.garan.drytoast.core.port.HapticEngine
import com.garan.drytoast.core.port.NoOpHapticEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.InputStreamReader

/**
 * Stateful Navigation 3 route coordinator for [DryToastSettingsScreen].
 *
 * Isolates SAF JSON export/import `ActivityResultLauncher`s, bounded UTF-8 file I/O, and
 * localized import-error formatting from `MainActivity` and `DryToastNavHost`.
 */
@Composable
internal fun SettingsRoute(
    settingsUiState: SettingsUiState,
    settingsViewModel: SettingsViewModel,
    onBack: () -> Unit,
    onNavigateToConfigureApps: () -> Unit,
    onNavigateToProfiles: () -> Unit,
    onNavigateToAppearance: () -> Unit = {},
    onNavigateToHardenedMode: () -> Unit,
    onNavigateToBreakGlass: () -> Unit,
    onApplyPureBlackWallpaperAsync: suspend () -> Boolean,
    onSendFeedback: () -> Unit,
    hapticEngine: HapticEngine = NoOpHapticEngine,
    onNavigateToManagedApps: () -> Unit = {},
    onNavigateToUrlLists: () -> Unit = {},
    hasCameraHardware: Boolean = false,
) {
    val context = LocalContext.current
    val showRateOnPlay = remember(context) { PlayStoreIntentFactory.isPlayStoreAvailable(context) }
    val resources by rememberUpdatedState(LocalResources.current)
    val coroutineScope = rememberCoroutineScope()
    var backupStatusMessage by rememberSaveable { mutableStateOf<String?>(null) }

    val exportDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri == null) {
            settingsViewModel.cancelPendingExportRequest()
            return@rememberLauncherForActivityResult
        }
        coroutineScope.launch {
            val encoded = try {
                settingsViewModel.consumePendingExportJson()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (encoded == null) {
                backupStatusMessage = resources.getString(R.string.backup_export_failed)
                return@launch
            }
            val wroteSuccessfully = try {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { stream ->
                        stream.write(encoded.toByteArray(Charsets.UTF_8))
                        stream.flush()
                    } ?: error("Unable to open destination file")
                }
                true
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
            backupStatusMessage = if (wroteSuccessfully) {
                resources.getString(R.string.backup_export_success)
            } else {
                resources.getString(R.string.backup_export_failed)
            }
        }
    }

    val importDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        coroutineScope.launch {
            val rawJson = try {
                withContext(Dispatchers.IO) {
                    readBoundedUtf8Text(context, uri)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (rawJson == null) {
                backupStatusMessage = resources.getString(R.string.backup_import_read_failed)
                return@launch
            }
            when (val outcome = settingsViewModel.handlePickedImportJson(rawJson)) {
                is ConfigImportOutcome.Success -> {
                    backupStatusMessage = resources.getString(
                        if (outcome.stagedForReboot) {
                            R.string.backup_import_staged
                        } else {
                            R.string.backup_import_success
                        },
                    )
                }
                is ConfigImportOutcome.PassphraseRequired,
                is ConfigImportOutcome.ConfirmV1Overwrite,
                -> Unit
                is ConfigImportOutcome.SettingsLocked -> {
                    backupStatusMessage = resources.getString(R.string.backup_import_locked)
                }
                is ConfigImportOutcome.Error -> {
                    backupStatusMessage = formatImportError(resources, outcome.reason, outcome.detail)
                }
            }
        }
    }

    val defaultExportFilename = stringResource(R.string.backup_default_filename)
    val wrongPassphraseMessage = if (settingsUiState.hasImportPassphraseError) {
        stringResource(R.string.backup_import_wrong_passphrase)
    } else {
        null
    }

    DryToastSettingsScreen(
        uiState = settingsUiState,
        onBack = onBack,
        onNavigateToConfigureApps = onNavigateToConfigureApps,
        onNavigateToProfiles = onNavigateToProfiles,
        onNavigateToAppearance = onNavigateToAppearance,
        onNavigateToHardenedMode = onNavigateToHardenedMode,
        onNavigateToBreakGlass = onNavigateToBreakGlass,
        onNavigateToManagedApps = onNavigateToManagedApps,
        onNavigateToUrlLists = onNavigateToUrlLists,
        onUpdateThemeMode = settingsViewModel::updateThemeMode,
        onUpdateShowUnlocks = settingsViewModel::updateShowUnlocks,
        onUpdateShowRest = settingsViewModel::updateShowRest,
        onUpdateShowDialerIcon = settingsViewModel::updateShowDialerIcon,
        onUpdateShowHelpIcon = settingsViewModel::updateShowHelpIcon,
        onUpdateShowSettingsIcon = settingsViewModel::updateShowSettingsIcon,
        hasCameraHardware = hasCameraHardware,
        onUpdateBarcodeScanButtonVisibility = settingsViewModel::updateBarcodeScanButtonVisibility,
        onUpdateShowAppShortcuts = settingsViewModel::updateShowAppShortcutsInSearch,
        onUpdateRequireFullTyping = settingsViewModel::updateRequireFullTyping,
        onUpdateDefaultFriction = settingsViewModel::updateDefaultFriction,
        onAddQuickAction = settingsViewModel::addQuickAction,
        onRemoveQuickAction = settingsViewModel::removeQuickAction,
        onRemoveQuickActionItem = settingsViewModel::removeQuickActionItem,
        onMoveQuickActionUp = settingsViewModel::moveQuickActionUp,
        onMoveQuickActionDown = settingsViewModel::moveQuickActionDown,
        hapticEngine = hapticEngine,
        onUpdateRequireReboot = settingsViewModel::updateRequireRebootForSettingsChange,
        onUpdateGuardedSessionGraceMinutes = settingsViewModel::updateGuardedSessionGraceMinutes,
        onDiscardPendingChanges = settingsViewModel::discardPendingChanges,
        onApplyPureBlackWallpaperAsync = onApplyPureBlackWallpaperAsync,
        onSendFeedback = onSendFeedback,
        showRateOnPlay = showRateOnPlay,
        onRateOnPlay = {
            runCatching {
                context.startActivity(PlayStoreIntentFactory.createRateOnPlayIntent(context.packageName))
            }
        },
        onRequestExport = { passphrase ->
            settingsViewModel.stageExportRequest(passphrase)
            exportDocumentLauncher.launch(defaultExportFilename)
        },
        onRequestImport = {
            importDocumentLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
        },
        showImportPassphraseSheet = settingsUiState.showImportPassphraseSheet,
        importPassphraseError = wrongPassphraseMessage,
        isImportWorking = settingsUiState.isImportWorking,
        onSubmitImportPassphrase = { passphrase ->
            coroutineScope.launch {
                val outcome = settingsViewModel.submitPendingImportPassphrase(passphrase)
                    ?: return@launch
                when (outcome) {
                    is ConfigImportOutcome.Success -> {
                        backupStatusMessage = resources.getString(
                            if (outcome.stagedForReboot) {
                                R.string.backup_import_staged
                            } else {
                                R.string.backup_import_success
                            },
                        )
                    }
                    is ConfigImportOutcome.PassphraseRequired,
                    is ConfigImportOutcome.ConfirmV1Overwrite,
                    -> Unit
                    is ConfigImportOutcome.SettingsLocked -> {
                        backupStatusMessage = resources.getString(R.string.backup_import_locked)
                    }
                    is ConfigImportOutcome.Error -> {
                        if (outcome.reason != ConfigImportError.INVALID_PASSPHRASE_OR_TAMPERED) {
                            backupStatusMessage = formatImportError(resources, outcome.reason, outcome.detail)
                        }
                    }
                }
            }
        },
        onDismissImportPassphraseSheet = settingsViewModel::dismissImportPassphraseSheet,
        showImportV1WarningDialog = settingsUiState.showImportV1WarningDialog,
        onConfirmImportV1Overwrite = {
            coroutineScope.launch {
                val outcome = settingsViewModel.confirmPendingV1Import() ?: return@launch
                when (outcome) {
                    is ConfigImportOutcome.Success -> {
                        backupStatusMessage = resources.getString(
                            if (outcome.stagedForReboot) {
                                R.string.backup_import_staged
                            } else {
                                R.string.backup_import_success
                            },
                        )
                    }
                    is ConfigImportOutcome.SettingsLocked -> {
                        backupStatusMessage = resources.getString(R.string.backup_import_locked)
                    }
                    is ConfigImportOutcome.Error -> {
                        backupStatusMessage = formatImportError(resources, outcome.reason, outcome.detail)
                    }
                    is ConfigImportOutcome.PassphraseRequired,
                    is ConfigImportOutcome.ConfirmV1Overwrite,
                    -> Unit
                }
            }
        },
        onDismissImportV1Warning = settingsViewModel::dismissPendingV1Import,
        backupStatusMessage = backupStatusMessage,
        onClearBackupStatusMessage = { backupStatusMessage = null },
        onOpenQuickActionPicker = settingsViewModel::ensureLoaded,
    )
}

internal fun readBoundedUtf8Text(context: Context, uri: Uri): String? {
    val stream = context.contentResolver.openInputStream(uri) ?: return null
    val maxReadChars = ConfigBackupCodec.MAX_INPUT_CHARS + 1
    val sb = StringBuilder()
    val buffer = CharArray(8192)
    InputStreamReader(stream, Charsets.UTF_8).use { reader ->
        while (sb.length < maxReadChars) {
            val read = reader.read(buffer, 0, minOf(buffer.size, maxReadChars - sb.length))
            if (read < 0) break
            sb.append(buffer, 0, read)
        }
    }
    return sb.toString()
}

internal fun formatImportError(resources: Resources, reason: ConfigImportError, detail: String): String =
    when (reason) {
        ConfigImportError.INPUT_TOO_LARGE -> resources.getString(R.string.backup_import_too_large)
        ConfigImportError.UNSUPPORTED_VERSION -> resources.getString(R.string.backup_import_unsupported_version)
        ConfigImportError.INVALID_PASSPHRASE_OR_TAMPERED ->
            resources.getString(R.string.backup_import_wrong_passphrase)
        ConfigImportError.INVALID_CONFIG_VALUES ->
            resources.getString(R.string.backup_import_invalid_values_format, detail)
        ConfigImportError.EMPTY_INPUT,
        ConfigImportError.INVALID_JSON,
        ConfigImportError.UNSUPPORTED_FORMAT,
        ConfigImportError.MISSING_CONFIG_PAYLOAD,
        ConfigImportError.MISSING_CRYPTO_PAYLOAD,
        ConfigImportError.UNSUPPORTED_CRYPTO_PARAMETERS,
        ConfigImportError.CORRUPT_CRYPTO_DATA,
        -> resources.getString(R.string.backup_import_invalid_format)
    }
