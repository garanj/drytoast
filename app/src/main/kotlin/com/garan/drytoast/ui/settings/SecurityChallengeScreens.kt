package com.garan.drytoast.ui.settings

import android.app.Activity
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.garan.drytoast.R
import com.garan.drytoast.core.security.VerificationDomain
import com.garan.drytoast.ui.util.ImeUtils.findActivity

private val CHALLENGE_MONOLITH_MAX_WIDTH = 480.dp

/**
 * Hidden screen reachable strictly via the external QR-code deep link
 * ([HardenedModeDeepLink.FULL_DISABLE_URI]). Remains accessible even when
 * `isSettingsLocked` is true so scanning the website QR code always provides a clean exit path.
 *
 * Requires a focus-locked 3-digit challenge + 5-minute UTC TOTP 6-digit verification code so
 * single-device screenshot scanning cannot complete deactivation.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
fun DisableHardenedModeScreen(
    isHardenedModeActive: Boolean,
    onConfirmDisable: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
    initialChallenge: String? = null,
    nowEpochMillisProvider: () -> Long = System::currentTimeMillis,
    isMultiWindowOverride: Boolean? = null,
) {
    BackHandler(onBack = onCancel)
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    SecureChallengeWindowEffect(activity)

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .semantics { testTagsAsResourceId = true }
            .testTag(HardenedModeTestTags.DISABLE_SCREEN_ROOT),
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.disable_hardened_mode_title),
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onCancel) {
                        Icon(
                            imageVector = DryToastIcons.ArrowBack,
                            contentDescription = stringResource(R.string.action_go_back),
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { innerPadding ->
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = CHALLENGE_MONOLITH_MAX_WIDTH)
                    .fillMaxSize()
                    .consumeWindowInsets(innerPadding)
                    .verticalScroll(rememberScrollState())
                    .padding(innerPadding)
                    .padding(horizontal = 24.dp)
                    .padding(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = stringResource(R.string.disable_hardened_mode_headline),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onBackground,
                )

                if (isHardenedModeActive) {
                    ChallengeVerificationSection(
                        domain = VerificationDomain.HARDENED_DISABLE,
                        confirmButtonText = stringResource(R.string.action_disable_hardened_mode),
                        confirmButtonTestTag = HardenedModeTestTags.CONFIRM_DISABLE_BUTTON,
                        cancelButtonTestTag = HardenedModeTestTags.CANCEL_DISABLE_BUTTON,
                        onVerified = onConfirmDisable,
                        onCancel = onCancel,
                        initialChallenge = initialChallenge,
                        nowEpochMillisProvider = nowEpochMillisProvider,
                        isMultiWindowOverride = isMultiWindowOverride,
                    )

                    Text(
                        text = stringResource(R.string.disable_hardened_mode_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Text(
                        text = stringResource(R.string.disable_hardened_mode_inactive_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    OutlinedButton(
                        onClick = onCancel,
                        shape = RoundedCornerShape(2.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag(HardenedModeTestTags.CANCEL_DISABLE_BUTTON),
                    ) {
                        Text(
                            text = stringResource(R.string.action_cancel),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Hidden screen reachable strictly via the external QR-code deep link
 * ([HardenedModeDeepLink.FULL_SETTINGS_LOCK_URI]). Remains accessible even when
 * `isSettingsLocked` is true so scanning the website QR code can both lock and unlock
 * Dry Toast Settings using a focus-locked 3-digit challenge + 5-minute UTC TOTP 6-digit code.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
fun SettingsLockScreen(
    isSettingsLocked: Boolean,
    onConfirmSetSettingsLocked: (Boolean) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
    isHardenedModeActive: Boolean = false,
    onOpenDisableHardenedMode: (() -> Unit)? = null,
    initialChallenge: String? = null,
    nowEpochMillisProvider: () -> Long = System::currentTimeMillis,
    isMultiWindowOverride: Boolean? = null,
) {
    BackHandler(onBack = onCancel)
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    SecureChallengeWindowEffect(activity)

    val headlineRes = if (isSettingsLocked) {
        R.string.settings_lock_headline_locked
    } else {
        R.string.settings_lock_headline_unlocked
    }
    val bodyRes = if (isSettingsLocked) {
        R.string.settings_lock_body_locked
    } else {
        R.string.settings_lock_body_unlocked
    }
    val confirmActionRes = if (isSettingsLocked) {
        R.string.action_unlock_settings
    } else {
        R.string.action_lock_settings
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .semantics { testTagsAsResourceId = true }
            .testTag(HardenedModeTestTags.SETTINGS_LOCK_SCREEN_ROOT),
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.settings_lock_title),
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onCancel) {
                        Icon(
                            imageVector = DryToastIcons.ArrowBack,
                            contentDescription = stringResource(R.string.action_go_back),
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { innerPadding ->
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = CHALLENGE_MONOLITH_MAX_WIDTH)
                    .fillMaxSize()
                    .consumeWindowInsets(innerPadding)
                    .verticalScroll(rememberScrollState())
                    .padding(innerPadding)
                    .padding(horizontal = 24.dp)
                    .padding(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = stringResource(headlineRes),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onBackground,
                )

                ChallengeVerificationSection(
                    domain = VerificationDomain.SETTINGS_LOCK,
                    confirmButtonText = stringResource(confirmActionRes),
                    confirmButtonTestTag = HardenedModeTestTags.CONFIRM_SETTINGS_LOCK_BUTTON,
                    cancelButtonTestTag = HardenedModeTestTags.CANCEL_SETTINGS_LOCK_BUTTON,
                    onVerified = { onConfirmSetSettingsLocked(!isSettingsLocked) },
                    onCancel = onCancel,
                    initialChallenge = initialChallenge,
                    nowEpochMillisProvider = nowEpochMillisProvider,
                    isMultiWindowOverride = isMultiWindowOverride,
                )

                Text(
                    text = stringResource(bodyRes),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                if (isHardenedModeActive && onOpenDisableHardenedMode != null) {
                    OutlinedButton(
                        onClick = onOpenDisableHardenedMode,
                        shape = RoundedCornerShape(2.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag(HardenedModeTestTags.OPEN_DISABLE_HARDENED_FROM_LOCK_BUTTON),
                    ) {
                        Text(
                            text = stringResource(R.string.disable_hardened_mode_title),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun SecureChallengeWindowEffect(activity: Activity?) {
    DisposableEffect(activity) {
        val window = activity?.window
        val hadSecureFlag = window != null &&
            (window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE) != 0
        if (window != null && !hadSecureFlag) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        onDispose {
            if (window != null && !hadSecureFlag) {
                window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
        }
    }
}
