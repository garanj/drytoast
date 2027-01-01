package com.garan.drytoast.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.garan.drytoast.R
import com.garan.drytoast.core.model.AppShortcut
import com.garan.drytoast.core.model.BarcodeScanButtonVisibility
import com.garan.drytoast.core.model.GeneralSettings
import com.garan.drytoast.core.model.InstalledApp
import com.garan.drytoast.ui.search.SearchKeyboardOptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
internal fun AddQuickActionBottomSheet(
    availableApps: List<InstalledApp>,
    quickActions: List<InstalledApp>,
    onAddQuickAction: (InstalledApp) -> Unit,
    onDismiss: () -> Unit,
    availableShortcuts: List<AppShortcut> = emptyList(),
) {
    val sheetState = rememberRestorableModalBottomSheetState()
    var searchQuery by rememberSaveable { mutableStateOf("") }
    val availableToAdd = remember(availableApps, availableShortcuts, quickActions, searchQuery) {
        val pinnedKeys = quickActions.mapTo(hashSetOf()) { it.quickActionKey }
        val candidates = buildList(availableApps.size + availableShortcuts.size) {
            addAll(availableApps)
            for (shortcut in availableShortcuts) {
                add(shortcut.toQuickActionApp())
            }
        }
        candidates
            .filter { it.quickActionKey !in pinnedKeys }
            .filter { candidate ->
                searchQuery.isBlank() ||
                    candidate.label.contains(searchQuery, ignoreCase = true) ||
                    (candidate.parentAppLabel?.contains(searchQuery, ignoreCase = true) == true)
            }
            .sortedWith(
                compareBy<InstalledApp> { (it.parentAppLabel ?: it.label).lowercase() }
                    .thenBy { it.isShortcut }
                    .thenBy { it.label.lowercase() },
            )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
        modifier = Modifier
            .semantics { testTagsAsResourceId = true }
            .testTag(SettingsTestTags.ADD_QUICK_ACTION_SHEET),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
                .heightIn(max = 480.dp)
                .padding(bottom = 16.dp),
        ) {
            Text(
                text = stringResource(R.string.section_quick_actions),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text(stringResource(R.string.search_placeholder)) },
                singleLine = true,
                keyboardOptions = SearchKeyboardOptions,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .testTag(SettingsTestTags.ADD_QUICK_ACTION_SEARCH_INPUT),
            )

            LazyColumn(modifier = Modifier.fillMaxWidth()) {
                items(availableToAdd, key = { it.quickActionKey }) { app ->
                    ListItem(
                        leadingContent = if (app.isShortcut) {
                            {
                                Icon(
                                    imageVector = DryToastIcons.ShortcutArrow,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        } else {
                            null
                        },
                        headlineContent = { Text(app.label) },
                        supportingContent = if (app.isShortcut) {
                            { Text(app.parentAppLabel.orEmpty()) }
                        } else {
                            null
                        },
                        colors = ListItemDefaults.colors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainer,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("add_quick_action_item_${app.quickActionKey}")
                            .clickable {
                                onAddQuickAction(app)
                                onDismiss()
                            },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
internal fun GuardedGracePeriodBottomSheet(
    currentMinutes: Int,
    onSelectMinutes: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberRestorableModalBottomSheetState()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
        modifier = Modifier.semantics { testTagsAsResourceId = true },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(bottom = 16.dp)
                .selectableGroup()
                .testTag(SettingsTestTags.GUARDED_GRACE_PERIOD_SHEET),
        ) {
            Text(
                text = stringResource(R.string.setting_guarded_grace_period),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            Text(
                text = stringResource(R.string.setting_guarded_grace_period_sheet_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
            )

            for (optionMinutes in GeneralSettings.GUARDED_SESSION_GRACE_OPTIONS_MINUTES) {
                FrictionRadioOption(
                    title = formatGuardedGraceOptionLabel(optionMinutes),
                    selected = currentMinutes == optionMinutes,
                    onSelect = {
                        onSelectMinutes(optionMinutes)
                        onDismiss()
                    },
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.testTag(SettingsTestTags.guardedGraceOptionTag(optionMinutes)),
                )
            }
        }
    }
}

@Composable
internal fun ConfirmRequireRebootDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(text = stringResource(R.string.dialog_require_reboot_title))
        },
        text = {
            Text(text = stringResource(R.string.dialog_require_reboot_message))
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                modifier = Modifier.testTag(SettingsTestTags.CONFIRM_REQUIRE_REBOOT_BUTTON),
            ) {
                Text(text = stringResource(R.string.action_enable))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag(SettingsTestTags.CANCEL_REQUIRE_REBOOT_BUTTON),
            ) {
                Text(text = stringResource(R.string.action_cancel))
            }
        },
        modifier = Modifier.testTag(SettingsTestTags.CONFIRM_REQUIRE_REBOOT_DIALOG),
    )
}

@Composable
internal fun ConfirmBlackWallpaperDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(text = stringResource(R.string.dialog_black_wallpaper_title))
        },
        text = {
            Text(text = stringResource(R.string.dialog_black_wallpaper_message))
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                modifier = Modifier.testTag(SettingsTestTags.CONFIRM_BLACK_WALLPAPER_BUTTON),
            ) {
                Text(text = stringResource(R.string.action_apply))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag(SettingsTestTags.CANCEL_BLACK_WALLPAPER_BUTTON),
            ) {
                Text(text = stringResource(R.string.action_cancel))
            }
        },
        modifier = Modifier.testTag(SettingsTestTags.CONFIRM_BLACK_WALLPAPER_DIALOG),
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
internal fun LockScreenTextBottomSheet(
    initialOwnerName: String,
    initialLockScreenInfo: String,
    onSave: (ownerName: String, lockScreenInfo: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberRestorableModalBottomSheetState()
    var ownerName by rememberSaveable(initialOwnerName) { mutableStateOf(initialOwnerName) }
    var lockScreenInfo by rememberSaveable(initialLockScreenInfo) { mutableStateOf(initialLockScreenInfo) }
    val previewName = ownerName.trim().ifEmpty { GeneralSettings.DEFAULT_HARDENED_OWNER_NAME }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .semantics { testTagsAsResourceId = true }
            .testTag(HardenedModeTestTags.LOCK_SCREEN_SHEET),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = stringResource(R.string.setting_lock_screen_text_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )

            OutlinedTextField(
                value = ownerName,
                onValueChange = { ownerName = it },
                label = { Text(stringResource(R.string.setting_lock_screen_owner_name_label)) },
                supportingText = {
                    Text(stringResource(R.string.setting_lock_screen_owner_preview, previewName))
                },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(HardenedModeTestTags.OWNER_NAME_INPUT),
            )

            OutlinedTextField(
                value = lockScreenInfo,
                onValueChange = { lockScreenInfo = it },
                label = { Text(stringResource(R.string.setting_lock_screen_info_label)) },
                placeholder = { Text(stringResource(R.string.setting_lock_screen_info_placeholder)) },
                maxLines = 2,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(HardenedModeTestTags.LOCK_SCREEN_INFO_INPUT),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
                Button(
                    onClick = { onSave(ownerName, lockScreenInfo) },
                    shape = RoundedCornerShape(2.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag(HardenedModeTestTags.LOCK_SCREEN_SAVE_BUTTON),
                ) {
                    Text(stringResource(R.string.action_save))
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SettingsScanButtonVisibilityItem(
    selected: BarcodeScanButtonVisibility,
    onSelect: (BarcodeScanButtonVisibility) -> Unit,
    modifier: Modifier = Modifier,
) {
    val options = listOf(
        BarcodeScanButtonVisibility.AUTO to R.string.setting_scan_button_auto,
        BarcodeScanButtonVisibility.ALWAYS to R.string.setting_scan_button_always,
        BarcodeScanButtonVisibility.HIDDEN to R.string.setting_scan_button_hidden,
    )
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Text(
            text = stringResource(R.string.setting_scan_button_visibility),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(modifier = Modifier.height(8.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            options.forEach { (visibility, labelRes) ->
                val isSelected = selected == visibility
                FilterChip(
                    selected = isSelected,
                    onClick = { onSelect(visibility) },
                    label = {
                        Text(
                            text = stringResource(labelRes),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        )
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("settings_scan_button_visibility_${visibility.name.lowercase()}"),
                    shape = RoundedCornerShape(4.dp),
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = true,
                        selected = isSelected,
                        borderColor = MaterialTheme.colorScheme.outlineVariant,
                        selectedBorderColor = MaterialTheme.colorScheme.primary,
                    ),
                )
            }
        }
    }
}

@Composable
internal fun SettingsConfirmationDialogsHost(
    showConfirmRequireRebootDialog: Boolean,
    onDismissRequireRebootDialog: () -> Unit,
    onUpdateRequireReboot: (Boolean) -> Unit,
    showExportConfigSheet: Boolean,
    onDismissExportConfigSheet: () -> Unit,
    onRequestExport: (String?) -> Unit,
    showImportPassphraseSheet: Boolean,
    importPassphraseError: String?,
    isImportWorking: Boolean,
    onDismissImportPassphraseSheet: () -> Unit,
    onSubmitImportPassphrase: (String) -> Unit,
    showImportV1WarningDialog: Boolean,
    onConfirmImportV1Overwrite: () -> Unit,
    onDismissImportV1Warning: () -> Unit,
    showConfirmBlackWallpaperDialog: Boolean,
    onDismissConfirmBlackWallpaperDialog: () -> Unit,
    onApplyPureBlackWallpaper: () -> Unit,
    onApplyPureBlackWallpaperAsync: (suspend () -> Boolean)?,
    coroutineScope: CoroutineScope,
    snackbarHostState: SnackbarHostState,
    blackWallpaperAppliedMessage: String,
) {
    if (showConfirmRequireRebootDialog) {
        ConfirmRequireRebootDialog(
            onConfirm = {
                onDismissRequireRebootDialog()
                onUpdateRequireReboot(true)
            },
            onDismiss = onDismissRequireRebootDialog,
        )
    }
    if (showExportConfigSheet) {
        ExportConfigBottomSheet(
            onDismiss = onDismissExportConfigSheet,
            onConfirmExport = { passphrase ->
                onDismissExportConfigSheet()
                onRequestExport(passphrase)
            },
        )
    }
    if (showImportPassphraseSheet) {
        ImportPassphraseBottomSheet(
            errorMessage = importPassphraseError,
            isWorking = isImportWorking,
            onDismiss = onDismissImportPassphraseSheet,
            onSubmitPassphrase = onSubmitImportPassphrase,
        )
    }
    if (showImportV1WarningDialog) {
        ConfirmImportV1OverwriteDialog(
            onConfirm = onConfirmImportV1Overwrite,
            onDismiss = onDismissImportV1Warning,
        )
    }
    if (showConfirmBlackWallpaperDialog) {
        ConfirmBlackWallpaperDialog(
            onConfirm = {
                onDismissConfirmBlackWallpaperDialog()
                if (onApplyPureBlackWallpaperAsync != null) {
                    coroutineScope.launch {
                        if (onApplyPureBlackWallpaperAsync()) {
                            snackbarHostState.currentSnackbarData?.dismiss()
                            snackbarHostState.showSnackbar(blackWallpaperAppliedMessage)
                        }
                    }
                } else {
                    onApplyPureBlackWallpaper()
                    coroutineScope.launch {
                        snackbarHostState.currentSnackbarData?.dismiss()
                        snackbarHostState.showSnackbar(blackWallpaperAppliedMessage)
                    }
                }
            },
            onDismiss = onDismissConfirmBlackWallpaperDialog,
        )
    }
}
