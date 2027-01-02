package com.garan.drytoast.ui.settings

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.garan.drytoast.R
import com.garan.drytoast.core.model.AppAssignment
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.FrictionChoice
import com.garan.drytoast.core.model.InstalledApp
import com.garan.drytoast.core.model.ThemeMode
import com.garan.drytoast.core.port.HapticEngine
import com.garan.drytoast.core.port.NoOpHapticEngine
import kotlinx.coroutines.launch

object SettingsTestTags {
    const val SETTINGS_LIST = "settings_list"
    const val THEME_MODE_SELECTOR = "settings_theme_mode_selector"
    const val THEME_MODE_DARK = "settings_theme_mode_dark"
    const val THEME_MODE_LIGHT = "settings_theme_mode_light"
    const val THEME_MODE_SYSTEM = "settings_theme_mode_system"
    const val NAV_PROFILES = "settings_nav_profiles"
    const val NAV_APPEARANCE = "settings_nav_appearance"
    const val NAV_CONFIGURE_APPS = "settings_nav_configure_apps"
    const val NAV_MANAGED_APPS = "settings_nav_managed_apps"
    const val NAV_URL_LISTS = "settings_nav_url_lists"
    const val ADD_QUICK_ACTION = "settings_add_quick_action"
    const val ADD_QUICK_ACTION_SHEET = "settings_add_quick_action_sheet"
    const val ADD_QUICK_ACTION_SEARCH_INPUT = "settings_add_quick_action_search_input"
    const val PENDING_REBOOT_BANNER = "settings_pending_reboot_banner"
    const val DISCARD_PENDING_CHANGES_BUTTON = "settings_discard_pending_changes"
    const val TOGGLE_SHOW_DIALER_ICON = "settings_toggle_show_dialer_icon"
    const val TOGGLE_SHOW_HELP_ICON = "settings_toggle_show_help_icon"
    const val TOGGLE_SHOW_SETTINGS_ICON = "settings_toggle_show_settings_icon"
    const val TOGGLE_SHOW_APP_SHORTCUTS = "settings_toggle_show_app_shortcuts"
    const val TOGGLE_REQUIRE_REBOOT = "settings_toggle_require_reboot"
    const val NAV_HARDENED_MODE = "settings_nav_hardened_mode"
    const val NAV_BREAK_GLASS = "settings_nav_break_glass"
    const val GUARDED_GRACE_PERIOD_ROW = "settings_guarded_grace_period_row"
    const val GUARDED_GRACE_PERIOD_SHEET = "settings_guarded_grace_period_sheet"
    const val CONFIRM_REQUIRE_REBOOT_DIALOG = "settings_confirm_require_reboot_dialog"
    const val CONFIRM_REQUIRE_REBOOT_BUTTON = "settings_confirm_require_reboot_button"
    const val CANCEL_REQUIRE_REBOOT_BUTTON = "settings_cancel_require_reboot_button"
    const val SET_BLACK_WALLPAPER_ACTION = "settings_set_black_wallpaper"
    const val CONFIRM_BLACK_WALLPAPER_DIALOG = "settings_confirm_black_wallpaper_dialog"
    const val CONFIRM_BLACK_WALLPAPER_BUTTON = "settings_confirm_black_wallpaper_button"
    const val CANCEL_BLACK_WALLPAPER_BUTTON = "settings_cancel_black_wallpaper_button"
    const val DOCS_LINK_ROW = "settings_docs_link_row"
    const val CONSOLE_LINK_ROW = "settings_console_link_row"
    const val FEEDBACK_BUTTON = "settings_feedback_button"
    const val RATE_ON_PLAY_BUTTON = "settings_rate_on_play_button"
    const val EXPORT_CONFIG_ACTION = "settings_export_config_action"
    const val IMPORT_CONFIG_ACTION = "settings_import_config_action"
    const val EXPORT_CONFIG_SHEET = "settings_export_config_sheet"
    const val EXPORT_PASSPHRASE_INPUT = "settings_export_passphrase_input"
    const val EXPORT_CONFIRM_PASSPHRASE_INPUT = "settings_export_confirm_passphrase_input"
    const val EXPORT_CONFIRM_BUTTON = "settings_export_confirm_button"
    const val EXPORT_CANCEL_BUTTON = "settings_export_cancel_button"
    const val IMPORT_PASSPHRASE_SHEET = "settings_import_passphrase_sheet"
    const val IMPORT_PASSPHRASE_INPUT = "settings_import_passphrase_input"
    const val IMPORT_PASSPHRASE_ERROR = "settings_import_passphrase_error"
    const val IMPORT_UNLOCK_BUTTON = "settings_import_unlock_button"
    const val IMPORT_CANCEL_BUTTON = "settings_import_cancel_button"

    fun guardedGraceOptionTag(minutes: Int): String = "settings_guarded_grace_option_$minutes"
    fun quickActionMoveUp(quickActionKey: String): String = "settings_quick_action_move_up_$quickActionKey"
    fun quickActionMoveDown(quickActionKey: String): String = "settings_quick_action_move_down_$quickActionKey"
    fun quickActionDelete(quickActionKey: String): String = "settings_quick_action_delete_$quickActionKey"
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
fun DryToastSettingsScreen(
    uiState: SettingsUiState,
    onBack: () -> Unit,
    onNavigateToConfigureApps: () -> Unit,
    onUpdateShowUnlocks: (Boolean) -> Unit,
    onUpdateShowRest: (Boolean) -> Unit,
    onUpdateRequireFullTyping: (Boolean) -> Unit,
    onUpdateDefaultFriction: (FrictionChoice) -> Unit,
    onAddQuickAction: (InstalledApp) -> Unit,
    onRemoveQuickAction: (ComponentKey) -> Unit,
    modifier: Modifier = Modifier,
    onNavigateToProfiles: () -> Unit = {},
    onNavigateToAppearance: () -> Unit = {},
    onNavigateToHardenedMode: () -> Unit = {},
    onNavigateToBreakGlass: () -> Unit = {},
    onNavigateToManagedApps: () -> Unit = {},
    onNavigateToUrlLists: () -> Unit = {},
    onUpdateThemeMode: (ThemeMode) -> Unit = {},
    onUpdateShowDialerIcon: (Boolean) -> Unit = {},
    onUpdateShowHelpIcon: (Boolean) -> Unit = {},
    onUpdateShowSettingsIcon: (Boolean) -> Unit = {},
    hasCameraHardware: Boolean = false,
    onUpdateBarcodeScanButtonVisibility: (com.garan.drytoast.core.model.BarcodeScanButtonVisibility) -> Unit = {},
    onUpdateShowAppShortcuts: (Boolean) -> Unit = {},
    onRemoveQuickActionItem: ((InstalledApp) -> Unit)? = null,
    onMoveQuickActionUp: (InstalledApp) -> Unit = {},
    onMoveQuickActionDown: (InstalledApp) -> Unit = {},
    hapticEngine: HapticEngine = NoOpHapticEngine,
    onUpdateRequireReboot: (Boolean) -> Unit = {},
    onUpdateGuardedSessionGraceMinutes: (Int) -> Unit = {},
    onDiscardPendingChanges: () -> Unit = {},
    onApplyPureBlackWallpaper: () -> Unit = {},
    onApplyPureBlackWallpaperAsync: (suspend () -> Boolean)? = null,
    onSendFeedback: () -> Unit = {},
    showRateOnPlay: Boolean = false,
    onRateOnPlay: () -> Unit = {},
    onOpenWebsite: ((String) -> Unit)? = null,
    onRequestExport: (passphrase: String?) -> Unit = {},
    onRequestImport: () -> Unit = {},
    showImportPassphraseSheet: Boolean = false,
    importPassphraseError: String? = null,
    isImportWorking: Boolean = false,
    onSubmitImportPassphrase: (String) -> Unit = {},
    onDismissImportPassphraseSheet: () -> Unit = {},
    showImportV1WarningDialog: Boolean = false,
    onConfirmImportV1Overwrite: () -> Unit = {},
    onDismissImportV1Warning: () -> Unit = {},
    backupStatusMessage: String? = null,
    onClearBackupStatusMessage: () -> Unit = {},
    onOpenQuickActionPicker: () -> Unit = {},
) {
    val isMasterPane = LocalIsSettingsMasterPane.current
    val isMasterWithPushedDetail = LocalIsSettingsMasterWithPushedDetail.current
    val selectedDetail = LocalSelectedSettingsDetail.current
    BackHandler(enabled = !isMasterWithPushedDetail, onBack = onBack)

    val context = LocalContext.current
    val openWebsiteHandler: (String) -> Unit = onOpenWebsite ?: { url ->
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }

    var showAddQuickActionSheet by rememberSaveable { mutableStateOf(false) }
    var showGuardedGraceSheet by rememberSaveable { mutableStateOf(false) }
    var showExportConfigSheet by rememberSaveable { mutableStateOf(false) }
    var showConfirmRequireRebootDialog by rememberSaveable { mutableStateOf(false) }
    var showConfirmBlackWallpaperDialog by rememberSaveable { mutableStateOf(false) }
    var pendingSecondDeviceUrl by rememberSaveable { mutableStateOf<String?>(null) }
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    val blackWallpaperAppliedMessage = stringResource(R.string.toast_black_wallpaper_applied)

    LaunchedEffect(backupStatusMessage) {
        if (backupStatusMessage != null) {
            snackbarHostState.showSnackbar(backupStatusMessage)
            onClearBackupStatusMessage()
        }
    }

    val guardedCount = uiState.baseProfile.appAssignments.values.count { it is AppAssignment.Guarded }
    val blockedCount = uiState.baseProfile.appAssignments.values.count { it is AppAssignment.Blocked }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .semantics { testTagsAsResourceId = true }
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.settings_title),
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = DryToastIcons.ArrowBack,
                            contentDescription = stringResource(R.string.action_go_back),
                        )
                    }
                },
                scrollBehavior = scrollBehavior,
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                ),
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { innerPadding ->
        SettingsContentFrame {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag(SettingsTestTags.SETTINGS_LIST)
                    .consumeWindowInsets(innerPadding),
                contentPadding = innerPadding,
            ) {
                if (uiState.hasPendingRebootChanges) {
                    item(key = "pending_reboot_banner") {
                        ListItem(
                            headlineContent = {
                                Text(
                                    text = stringResource(R.string.banner_pending_reboot_title),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            },
                            supportingContent = {
                                Text(
                                    text = stringResource(R.string.banner_pending_reboot_body),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            },
                            trailingContent = {
                                TextButton(
                                    onClick = onDiscardPendingChanges,
                                    modifier = Modifier.testTag(SettingsTestTags.DISCARD_PENDING_CHANGES_BUTTON),
                                ) {
                                    Text(text = stringResource(R.string.action_discard_pending_changes))
                                }
                            },
                            colors = ListItemDefaults.colors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag(SettingsTestTags.PENDING_REBOOT_BANNER),
                        )
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant,
                            thickness = 1.dp,
                        )
                    }
                }

                settingsQuickActionsSection(
                    quickActions = uiState.baseProfile.quickActions,
                    onRemoveQuickActionItem = onRemoveQuickActionItem ?: { onRemoveQuickAction(it.component) },
                    onMoveQuickActionUp = { item ->
                        hapticEngine.rotaryDetent()
                        onMoveQuickActionUp(item)
                    },
                    onMoveQuickActionDown = { item ->
                        hapticEngine.rotaryDetent()
                        onMoveQuickActionDown(item)
                    },
                    onShowAddQuickActionSheet = { showAddQuickActionSheet = true },
                )

                // SECTION 2: PROFILES & APP CONFIGURATION
                item(key = "header_app_config") {
                    SettingsSectionHeader(title = stringResource(R.string.section_app_configuration))
                }

                item(key = "nav_profiles") {
                    val profileCount = uiState.customProfiles.size
                    val enabledCount = uiState.customProfiles.count { it.enabled }
                    val summary = when {
                        profileCount == 0 -> stringResource(R.string.setting_custom_profiles_empty)
                        profileCount == 1 && enabledCount == 1 ->
                            stringResource(R.string.setting_custom_profiles_one_enabled)
                        profileCount == 1 ->
                            stringResource(R.string.setting_custom_profiles_one_disabled)
                        else -> stringResource(
                            R.string.setting_custom_profiles_count_format,
                            profileCount,
                            enabledCount,
                        )
                    }
                    SettingsMasterNavItem(
                        headline = stringResource(R.string.setting_custom_profiles),
                        summary = summary,
                        isMasterPane = isMasterPane,
                        isSelected = isMasterPane && selectedDetail == SettingsDetailSection.PROFILES,
                        testTag = SettingsTestTags.NAV_PROFILES,
                        onClick = onNavigateToProfiles,
                    )
                }

                item(key = "nav_configure_apps") {
                    SettingsMasterNavItem(
                        headline = stringResource(R.string.action_configure_default_apps),
                        summary = stringResource(
                            R.string.setting_default_apps_summary_format,
                            guardedCount,
                            blockedCount,
                        ),
                        isMasterPane = isMasterPane,
                        isSelected = isMasterPane && selectedDetail == SettingsDetailSection.CONFIGURE_APPS,
                        testTag = SettingsTestTags.NAV_CONFIGURE_APPS,
                        onClick = onNavigateToConfigureApps,
                    )
                }

                if (uiState.isHardenedModeActive) {
                    settingsManagedAppRestrictionsItems(
                        configuredAppsCount = uiState.baseProfile.appRestrictions.size,
                        urlListCount = uiState.savedUrlLists.size,
                        isMasterPane = isMasterPane,
                        selectedDetail = selectedDetail,
                        onNavigateToManagedApps = onNavigateToManagedApps,
                        onNavigateToUrlLists = onNavigateToUrlLists,
                    )
                }

                item(key = "divider_2") {
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant,
                        thickness = 1.dp,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }

                // SECTION 3: GENERAL
                item(key = "header_general") {
                    SettingsSectionHeader(title = stringResource(R.string.section_general))
                }

                item(key = "nav_appearance") {
                    val modeLabel = when (uiState.general.themeMode) {
                        ThemeMode.DARK -> stringResource(R.string.theme_mode_dark)
                        ThemeMode.LIGHT -> stringResource(R.string.theme_mode_light)
                        ThemeMode.SYSTEM -> stringResource(R.string.theme_mode_system)
                    }
                    val appearanceSummary = stringResource(
                        R.string.appearance_nav_summary,
                        modeLabel,
                        themeTintLabel(uiState.general.themeTint),
                        homeTypefaceLabel(uiState.general.homeTypeface),
                    )
                    SettingsMasterNavItem(
                        headline = stringResource(R.string.appearance_title),
                        summary = appearanceSummary,
                        isMasterPane = isMasterPane,
                        isSelected = isMasterPane && selectedDetail == SettingsDetailSection.APPEARANCE,
                        testTag = SettingsTestTags.NAV_APPEARANCE,
                        onClick = onNavigateToAppearance,
                    )
                }

                item(key = "toggle_show_unlocks") {
                    SettingsToggleItem(
                        label = stringResource(R.string.setting_show_unlocks),
                        checked = uiState.general.showUnlocks,
                        onCheckedChange = onUpdateShowUnlocks,
                    )
                }

                item(key = "toggle_show_rest") {
                    SettingsToggleItem(
                        label = stringResource(R.string.setting_show_rest),
                        checked = uiState.general.showRest,
                        onCheckedChange = onUpdateShowRest,
                    )
                }

                item(key = "toggle_show_dialer_icon") {
                    SettingsToggleItem(
                        label = stringResource(R.string.setting_show_dialer_icon),
                        checked = uiState.general.showDialerIcon,
                        onCheckedChange = onUpdateShowDialerIcon,
                        modifier = Modifier.testTag(SettingsTestTags.TOGGLE_SHOW_DIALER_ICON),
                    )
                }

                item(key = "toggle_show_help_icon") {
                    SettingsToggleItem(
                        label = stringResource(R.string.setting_show_help_icon),
                        checked = uiState.general.showHelpIcon,
                        onCheckedChange = onUpdateShowHelpIcon,
                        modifier = Modifier.testTag(SettingsTestTags.TOGGLE_SHOW_HELP_ICON),
                    )
                }

                item(key = "toggle_show_settings_icon") {
                    SettingsToggleItem(
                        label = stringResource(R.string.setting_show_settings_icon),
                        checked = uiState.general.showSettingsIcon,
                        onCheckedChange = onUpdateShowSettingsIcon,
                        modifier = Modifier.testTag(SettingsTestTags.TOGGLE_SHOW_SETTINGS_ICON),
                    )
                }

                if (hasCameraHardware ||
                    uiState.general.barcodeScanButtonVisibility !=
                    com.garan.drytoast.core.model.BarcodeScanButtonVisibility.AUTO
                ) {
                    item(key = "scan_button_visibility") {
                        SettingsScanButtonVisibilityItem(
                            selected = uiState.general.barcodeScanButtonVisibility,
                            onSelect = onUpdateBarcodeScanButtonVisibility,
                        )
                    }
                }

                item(key = "toggle_show_app_shortcuts") {
                    SettingsToggleItem(
                        label = stringResource(R.string.setting_show_app_shortcuts),
                        checked = uiState.general.showAppShortcutsInSearch,
                        onCheckedChange = onUpdateShowAppShortcuts,
                        modifier = Modifier.testTag(SettingsTestTags.TOGGLE_SHOW_APP_SHORTCUTS),
                    )
                }

                item(key = "toggle_require_full_typing") {
                    SettingsToggleItem(
                        label = stringResource(R.string.setting_require_full_typing),
                        checked = uiState.general.requireFullTypingOfGuardedApps,
                        onCheckedChange = onUpdateRequireFullTyping,
                    )
                }

                item(key = "toggle_require_reboot") {
                    SettingsToggleItem(
                        label = stringResource(R.string.setting_require_reboot),
                        supportingText = stringResource(R.string.setting_require_reboot_summary),
                        checked = uiState.general.requireRebootForSettingsChange,
                        onCheckedChange = { newChecked ->
                            if (newChecked && !uiState.isRequireRebootActiveOnLive) {
                                showConfirmRequireRebootDialog = true
                            } else {
                                onUpdateRequireReboot(newChecked)
                            }
                        },
                        modifier = Modifier.testTag(SettingsTestTags.TOGGLE_REQUIRE_REBOOT),
                    )
                }

                item(key = "nav_hardened_mode") {
                    val summary = if (uiState.isHardenedModeActive) {
                        stringResource(R.string.setting_hardened_mode_active_summary)
                    } else {
                        stringResource(R.string.setting_hardened_mode_inactive_summary)
                    }
                    SettingsMasterNavItem(
                        headline = stringResource(R.string.setting_hardened_mode),
                        summary = summary,
                        isMasterPane = isMasterPane,
                        isSelected = isMasterPane && selectedDetail == SettingsDetailSection.HARDENED_MODE,
                        testTag = SettingsTestTags.NAV_HARDENED_MODE,
                        onClick = onNavigateToHardenedMode,
                    )
                }

                item(key = "nav_break_glass") {
                    val nowMillis = System.currentTimeMillis()
                    val breakGlassRemainingMin = uiState.breakGlassUntilEpochMillis?.let { until ->
                        val diff = until - nowMillis
                        if (diff > 0L) ((diff + 59_999L) / 60_000L).toInt().coerceAtLeast(1) else 0
                    } ?: 0
                    val summary = when {
                        breakGlassRemainingMin > 0 ->
                            stringResource(R.string.setting_break_glass_active_summary, breakGlassRemainingMin)
                        uiState.general.hasAnyBreakGlassTag ->
                            stringResource(
                                R.string.setting_break_glass_configured_summary,
                                uiState.general.breakGlassDurationMinutes,
                            )
                        else -> stringResource(R.string.setting_break_glass_unconfigured)
                    }
                    SettingsMasterNavItem(
                        headline = stringResource(R.string.setting_break_glass),
                        summary = summary,
                        isMasterPane = isMasterPane,
                        isSelected = isMasterPane && selectedDetail == SettingsDetailSection.BREAK_GLASS,
                        testTag = SettingsTestTags.NAV_BREAK_GLASS,
                        onClick = onNavigateToBreakGlass,
                    )
                }

                if (uiState.isHardenedModeActive) {
                    item(key = "setting_guarded_grace_period") {
                        SettingsChevronItem(
                            headline = stringResource(R.string.setting_guarded_grace_period),
                            summary = formatGuardedGraceOptionLabel(uiState.general.guardedSessionGraceMinutes),
                            testTag = SettingsTestTags.GUARDED_GRACE_PERIOD_ROW,
                            onClick = { showGuardedGraceSheet = true },
                        )
                    }
                }

                item(key = "action_set_black_wallpaper") {
                    SettingsChevronItem(
                        headline = stringResource(R.string.action_set_black_wallpaper),
                        summary = stringResource(R.string.action_set_black_wallpaper_summary),
                        testTag = SettingsTestTags.SET_BLACK_WALLPAPER_ACTION,
                        onClick = { showConfirmBlackWallpaperDialog = true },
                    )
                }

                item(key = "divider_3") {
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant,
                        thickness = 1.dp,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }

                settingsBottomSections(
                    currentFriction = uiState.baseProfile.defaultFriction,
                    isSettingsLocked = uiState.isSettingsLocked,
                    onUpdateDefaultFriction = onUpdateDefaultFriction,
                    onShowExportConfigSheet = { showExportConfigSheet = true },
                    onRequestImport = onRequestImport,
                    onOpenDocs = openWebsiteHandler,
                    onOpenSecondDeviceUrl = { url -> pendingSecondDeviceUrl = url },
                    onSendFeedback = onSendFeedback,
                    showRateOnPlay = showRateOnPlay,
                    onRateOnPlay = onRateOnPlay,
                )
            }
        }
    }

    if (showAddQuickActionSheet) {
        LaunchedEffect(Unit) {
            onOpenQuickActionPicker()
        }
        AddQuickActionBottomSheet(
            availableApps = uiState.availableApps,
            availableShortcuts = uiState.availableShortcuts,
            quickActions = uiState.baseProfile.quickActions,
            onAddQuickAction = onAddQuickAction,
            onDismiss = { showAddQuickActionSheet = false },
        )
    }

    if (showGuardedGraceSheet && uiState.isHardenedModeActive) {
        GuardedGracePeriodBottomSheet(
            currentMinutes = uiState.general.guardedSessionGraceMinutes,
            onSelectMinutes = onUpdateGuardedSessionGraceMinutes,
            onDismiss = { showGuardedGraceSheet = false },
        )
    }

    pendingSecondDeviceUrl?.let { targetUrl ->
        SecondDeviceLinkBottomSheet(
            url = targetUrl,
            onOpenHere = openWebsiteHandler,
            onDismiss = { pendingSecondDeviceUrl = null },
            onShowMessage = { message ->
                coroutineScope.launch {
                    snackbarHostState.currentSnackbarData?.dismiss()
                    snackbarHostState.showSnackbar(message)
                }
            },
        )
    }

    SettingsConfirmationDialogsHost(
        showConfirmRequireRebootDialog = showConfirmRequireRebootDialog,
        onDismissRequireRebootDialog = { showConfirmRequireRebootDialog = false },
        onUpdateRequireReboot = onUpdateRequireReboot,
        showExportConfigSheet = showExportConfigSheet,
        onDismissExportConfigSheet = { showExportConfigSheet = false },
        onRequestExport = onRequestExport,
        showImportPassphraseSheet = showImportPassphraseSheet,
        importPassphraseError = importPassphraseError,
        isImportWorking = isImportWorking,
        onDismissImportPassphraseSheet = onDismissImportPassphraseSheet,
        onSubmitImportPassphrase = onSubmitImportPassphrase,
        showImportV1WarningDialog = showImportV1WarningDialog,
        onConfirmImportV1Overwrite = onConfirmImportV1Overwrite,
        onDismissImportV1Warning = onDismissImportV1Warning,
        showConfirmBlackWallpaperDialog = showConfirmBlackWallpaperDialog,
        onDismissConfirmBlackWallpaperDialog = { showConfirmBlackWallpaperDialog = false },
        onApplyPureBlackWallpaper = onApplyPureBlackWallpaper,
        onApplyPureBlackWallpaperAsync = onApplyPureBlackWallpaperAsync,
        coroutineScope = coroutineScope,
        snackbarHostState = snackbarHostState,
        blackWallpaperAppliedMessage = blackWallpaperAppliedMessage,
    )
}
