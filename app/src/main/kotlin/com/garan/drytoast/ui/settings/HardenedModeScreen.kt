package com.garan.drytoast.ui.settings

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.garan.drytoast.R
import com.garan.drytoast.core.model.GeneralSettings
import kotlinx.coroutines.launch

/**
 * Validates the QR-code deep link URIs used to open:
 * - [DisableHardenedModeScreen] (`drytoast://hardened/disable?key=...`)
 * - [SettingsLockScreen] (`drytoast://settings/lock?key=...`)
 *
 * The 64-character hex tokens prevent casually typing a short URL on the phone itself, while
 * the target screens additionally require a focus-locked 3-digit challenge + 5-minute TOTP
 * verification code so single-device screenshot scanning cannot complete the action.
 */
object HardenedModeDeepLink {
    const val SCHEME = "drytoast"
    const val HOST = "hardened"
    const val PATH_DISABLE = "/disable"
    const val HOST_SETTINGS = "settings"
    const val PATH_SETTINGS_LOCK = "/lock"
    const val QUERY_PARAM_KEY = "key"
    const val DISABLE_KEY = "4e07408562bedb8b60ce05c1decfe3ad16b72230967de01f640b7e4729b49fce"
    const val SETTINGS_LOCK_KEY = "8b2f91c4e7d03a65f1298e4c7b3a1d509e6f2c8a4b7d1e3f5a9c2e4b6d8f0a1c"
    const val FULL_DISABLE_URI = "$SCHEME://$HOST$PATH_DISABLE?$QUERY_PARAM_KEY=$DISABLE_KEY"
    const val FULL_SETTINGS_LOCK_URI = "$SCHEME://$HOST_SETTINGS$PATH_SETTINGS_LOCK?$QUERY_PARAM_KEY=$SETTINGS_LOCK_KEY"
    private const val EXTRA_CONSUMED = "com.garan.drytoast.extra.DISABLE_DEEP_LINK_CONSUMED"

    fun isValidDisableIntent(intent: Intent?): Boolean {
        if (intent?.action != Intent.ACTION_VIEW) return false
        if (intent.getBooleanExtra(EXTRA_CONSUMED, false)) return false
        val uri = intent.data ?: return false
        return uri.scheme == SCHEME &&
            uri.host == HOST &&
            uri.path == PATH_DISABLE &&
            uri.getQueryParameter(QUERY_PARAM_KEY) == DISABLE_KEY
    }

    fun isValidSettingsLockIntent(intent: Intent?): Boolean {
        if (intent?.action != Intent.ACTION_VIEW) return false
        if (intent.getBooleanExtra(EXTRA_CONSUMED, false)) return false
        val uri = intent.data ?: return false
        return uri.scheme == SCHEME &&
            uri.host == HOST_SETTINGS &&
            uri.path == PATH_SETTINGS_LOCK &&
            uri.getQueryParameter(QUERY_PARAM_KEY) == SETTINGS_LOCK_KEY
    }

    fun markConsumed(intent: Intent?) {
        intent?.putExtra(EXTRA_CONSUMED, true)
    }
}

object HardenedModeTestTags {
    const val SCREEN_LIST = "hardened_mode_list"
    const val STATUS_CARD = "hardened_mode_status_card"
    const val BLOCK_NEW_APP_INSTALLS_ROW = "hardened_mode_block_new_app_installs_row"
    const val BLOCK_NEW_APP_INSTALLS_SWITCH = "hardened_mode_block_new_app_installs_switch"
    const val LOCK_SCREEN_TEXT_ROW = "hardened_mode_lock_screen_text_row"
    const val LOCK_SCREEN_SHEET = "hardened_mode_lock_screen_sheet"
    const val OWNER_NAME_INPUT = "hardened_mode_owner_name_input"
    const val LOCK_SCREEN_INFO_INPUT = "hardened_mode_lock_screen_info_input"
    const val LOCK_SCREEN_SAVE_BUTTON = "hardened_mode_lock_screen_save_button"
    const val COMPANION_CONSOLE_ROW = "hardened_mode_companion_console_row"
    const val OPEN_WEBSITE_BUTTON = "hardened_mode_open_website_button"
    const val DISABLE_SCREEN_ROOT = "disable_hardened_mode_screen"
    const val CONFIRM_DISABLE_BUTTON = "disable_hardened_mode_confirm_button"
    const val CANCEL_DISABLE_BUTTON = "disable_hardened_mode_cancel_button"
    const val SETTINGS_LOCK_SCREEN_ROOT = "settings_lock_screen"
    const val CHALLENGE_SECTION = "challenge_verification_section"
    const val CONFIRM_SETTINGS_LOCK_BUTTON = "settings_lock_confirm_button"
    const val CANCEL_SETTINGS_LOCK_BUTTON = "settings_lock_cancel_button"
    const val OPEN_DISABLE_HARDENED_FROM_LOCK_BUTTON = "settings_lock_open_disable_hardened_button"
    const val CHALLENGE_CODE_VALUE = "challenge_code_value"
    const val RESPONSE_CODE_DISPLAY = "challenge_response_display"
    const val CHALLENGE_ERROR_TEXT = "challenge_error_text"
    const val CHALLENGE_MULTI_WINDOW_NOTICE = "challenge_multi_window_notice"
    const val KEYPAD_CLEAR = "challenge_key_clear"
    const val KEYPAD_BACKSPACE = "challenge_key_backspace"

    fun keypadDigitTag(digit: Int): String = "challenge_key_$digit"
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
fun HardenedModeScreen(
    isHardenedModeActive: Boolean,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    blockNewAppInstalls: Boolean = false,
    hardenedOwnerName: String = GeneralSettings.DEFAULT_HARDENED_OWNER_NAME,
    hardenedLockScreenInfo: String = "",
    isSettingsLocked: Boolean = false,
    onToggleBlockNewAppInstalls: (Boolean) -> Unit = {},
    onSaveLockScreenText: (ownerName: String, lockScreenInfo: String) -> Unit = { _, _ -> },
    onOpenWebsite: ((String) -> Unit)? = null,
) {
    val hideBackArrow = LocalHideSettingsDetailBackArrow.current
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    var pendingSecondDeviceUrl by rememberSaveable { mutableStateOf<String?>(null) }
    var showLockScreenTextSheet by rememberSaveable { mutableStateOf(false) }

    val openWebsiteHandler: (String) -> Unit = onOpenWebsite ?: { url ->
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .semantics { testTagsAsResourceId = true }
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                TopAppBar(
                    modifier = Modifier
                        .widthIn(max = SETTINGS_MEDIUM_MAX_WIDTH)
                        .fillMaxWidth(),
                    title = {
                        Text(
                            text = stringResource(R.string.hardened_mode_title),
                            style = MaterialTheme.typography.titleLarge,
                        )
                    },
                    navigationIcon = {
                        if (!hideBackArrow) {
                            IconButton(onClick = onBack) {
                                Icon(
                                    imageVector = DryToastIcons.ArrowBack,
                                    contentDescription = stringResource(R.string.action_go_back),
                                )
                            }
                        }
                    },
                    scrollBehavior = scrollBehavior,
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    ),
                )
            }
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { innerPadding ->
        SettingsContentFrame {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag(HardenedModeTestTags.SCREEN_LIST)
                    .consumeWindowInsets(innerPadding),
                contentPadding = innerPadding,
            ) {
                item(key = "status_banner") {
                    val statusLabel = if (isHardenedModeActive) {
                        stringResource(R.string.hardened_mode_status_active_label)
                    } else {
                        stringResource(R.string.hardened_mode_status_inactive_label)
                    }
                    val statusBody = if (isHardenedModeActive) {
                        stringResource(R.string.hardened_mode_status_active_body)
                    } else {
                        stringResource(R.string.hardened_mode_status_inactive_body)
                    }
                    val containerColor = if (isHardenedModeActive) {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerLow
                    }

                    ListItem(
                        headlineContent = {
                            Text(
                                text = statusLabel,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = if (isHardenedModeActive) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        },
                        supportingContent = {
                            Text(
                                text = statusBody,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        },
                        colors = ListItemDefaults.colors(containerColor = containerColor),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag(HardenedModeTestTags.STATUS_CARD),
                    )
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant,
                        thickness = 1.dp,
                    )
                }

                if (isHardenedModeActive) {
                    item(key = "header_controls") {
                        SettingsSectionHeader(title = stringResource(R.string.hardened_mode_section_controls))
                    }

                    item(key = "toggle_block_new_app_installs") {
                        ListItem(
                            headlineContent = {
                                Text(
                                    text = stringResource(R.string.setting_block_new_app_installs_title),
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                            },
                            supportingContent = {
                                Text(
                                    text = stringResource(R.string.setting_block_new_app_installs_summary),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            },
                            trailingContent = {
                                Switch(
                                    checked = blockNewAppInstalls,
                                    onCheckedChange = null,
                                    enabled = !isSettingsLocked,
                                    modifier = Modifier.testTag(HardenedModeTestTags.BLOCK_NEW_APP_INSTALLS_SWITCH),
                                )
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag(HardenedModeTestTags.BLOCK_NEW_APP_INSTALLS_ROW)
                                .toggleable(
                                    value = blockNewAppInstalls,
                                    enabled = !isSettingsLocked,
                                    role = Role.Switch,
                                    onValueChange = onToggleBlockNewAppInstalls,
                                ),
                        )
                    }

                    item(key = "lock_screen_text_row") {
                        val effectiveName = hardenedOwnerName.trim().ifEmpty {
                            GeneralSettings.DEFAULT_HARDENED_OWNER_NAME
                        }
                        val ownerPreview = stringResource(R.string.setting_lock_screen_owner_preview, effectiveName)
                        val summaryText = if (hardenedLockScreenInfo.isNotBlank()) {
                            "$ownerPreview · ${hardenedLockScreenInfo.trim()}"
                        } else {
                            ownerPreview
                        }
                        ListItem(
                            headlineContent = {
                                Text(
                                    text = stringResource(R.string.setting_lock_screen_text_title),
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                            },
                            supportingContent = {
                                Text(
                                    text = summaryText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            },
                            trailingContent = {
                                Icon(
                                    imageVector = DryToastIcons.ChevronRight,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag(HardenedModeTestTags.LOCK_SCREEN_TEXT_ROW)
                                .clickable(enabled = !isSettingsLocked) {
                                    showLockScreenTextSheet = true
                                },
                        )
                    }

                    item(key = "divider_controls") {
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant,
                            thickness = 1.dp,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                }

                // SECTION 1: WHAT HARDENED MODE ENFORCES
                item(key = "header_capabilities") {
                    SettingsSectionHeader(title = stringResource(R.string.hardened_mode_section_capabilities))
                }

                item(key = "cap_suspend") {
                    HardenedFeatureRow(
                        title = stringResource(R.string.hardened_mode_cap_suspend_title),
                        body = stringResource(R.string.hardened_mode_cap_suspend_body),
                    )
                }

                item(key = "cap_home") {
                    HardenedFeatureRow(
                        title = stringResource(R.string.hardened_mode_cap_home_title),
                        body = stringResource(R.string.hardened_mode_cap_home_body),
                    )
                }

                item(key = "cap_tamper") {
                    HardenedFeatureRow(
                        title = stringResource(R.string.hardened_mode_cap_tamper_title),
                        body = stringResource(R.string.hardened_mode_cap_tamper_body),
                    )
                }

                item(key = "divider_1") {
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant,
                        thickness = 1.dp,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }

                // SECTION 2: COMPANION COMMITMENT LAYERS
                item(key = "header_companion") {
                    SettingsSectionHeader(title = stringResource(R.string.hardened_mode_section_companion))
                }

                item(key = "companion_intro") {
                    Text(
                        text = stringResource(R.string.hardened_mode_companion_intro),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }

                item(key = "companion_reboot") {
                    HardenedFeatureRow(
                        title = stringResource(R.string.hardened_mode_companion_reboot_title),
                        body = stringResource(R.string.hardened_mode_companion_reboot_body),
                    )
                }

                item(key = "companion_adb") {
                    val consoleUrl = stringResource(R.string.console_website_url)
                    ListItem(
                        headlineContent = {
                            Text(
                                text = stringResource(R.string.hardened_mode_companion_adb_title),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        },
                        supportingContent = {
                            Text(
                                text = stringResource(R.string.hardened_mode_companion_adb_body),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        },
                        trailingContent = {
                            Icon(
                                imageVector = DryToastIcons.ChevronRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag(HardenedModeTestTags.COMPANION_CONSOLE_ROW)
                            .clickable { pendingSecondDeviceUrl = consoleUrl },
                    )
                }

                item(key = "divider_2") {
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant,
                        thickness = 1.dp,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }

                // SECTION 3: SETUP & REMOVAL
                item(key = "header_setup") {
                    SettingsSectionHeader(title = stringResource(R.string.hardened_mode_section_setup))
                }

                item(key = "setup_intro") {
                    Text(
                        text = stringResource(R.string.hardened_mode_setup_intro),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }

                item(key = "open_website_button") {
                    val websiteUrl = stringResource(R.string.hardened_mode_website_url)
                    OutlinedButton(
                        onClick = { pendingSecondDeviceUrl = websiteUrl },
                        shape = RoundedCornerShape(2.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                            .heightIn(min = 48.dp)
                            .testTag(HardenedModeTestTags.OPEN_WEBSITE_BUTTON),
                    ) {
                        Text(
                            text = stringResource(R.string.action_open_hardened_mode_website),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }

                item(key = "bottom_spacer") {
                    Spacer(modifier = Modifier.height(24.dp))
                }
            }
        }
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

    if (showLockScreenTextSheet && isHardenedModeActive && !isSettingsLocked) {
        LockScreenTextBottomSheet(
            initialOwnerName = hardenedOwnerName,
            initialLockScreenInfo = hardenedLockScreenInfo,
            onSave = { ownerName, info ->
                onSaveLockScreenText(ownerName, info)
                showLockScreenTextSheet = false
            },
            onDismiss = { showLockScreenTextSheet = false },
        )
    }
}

@Composable
private fun HardenedFeatureRow(title: String, body: String, modifier: Modifier = Modifier) {
    ListItem(
        headlineContent = {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
        },
        supportingContent = {
            Text(
                text = body,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        },
        modifier = modifier.fillMaxWidth(),
    )
}
