package com.garan.drytoast.barcode

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.garan.drytoast.BarcodeScanPurpose
import com.garan.drytoast.R
import com.garan.drytoast.core.model.BarcodeTagRejectionReason
import com.garan.drytoast.core.model.ScannedTag
import com.garan.drytoast.schedule.AndroidProfileCapabilityChecker
import com.garan.drytoast.ui.settings.DryToastIcons
import com.garan.drytoast.ui.util.ImeUtils.findActivity

/**
 * Summary displayed in the Keyhole Scanner header when Settings is locked by an active tag latch.
 */
data class KeyholeLockSummary(
    val profileName: String,
    val tagDisplaySummary: String?,
    val hasNfcTags: Boolean,
    val hasBarcodeTags: Boolean,
    val expiresAtEpochMillis: Long?,
)

object BarcodeScannerTestTags {
    const val SCREEN = "barcode_scanner_screen"
    const val CLOSE_BUTTON = "barcode_scanner_close"
    const val TORCH_TOGGLE = "barcode_scanner_torch_toggle"
    const val TOAST_EMBLEM = "barcode_scanner_toast_emblem"
    const val RETICLE = "barcode_scanner_reticle"
    const val KEYHOLE_BANNER = "barcode_scanner_keyhole_banner"
    const val STATUS_BANNER = "barcode_scanner_status_banner"
    const val PERMISSION_CARD = "barcode_scanner_permission_card"
    const val PERMISSION_GRANT_BUTTON = "barcode_scanner_permission_grant"
    const val CAMERA_DISABLED_CARD = "barcode_scanner_camera_disabled_card"
    const val CAMERA_UNAVAILABLE_CARD = "barcode_scanner_camera_unavailable_card"
    const val NO_CAMERA_CARD = "barcode_scanner_no_camera_card"
    const val NFC_KEYHOLE_CARD = "barcode_scanner_nfc_keyhole_card"
    const val CONSOLE_FALLBACK_BUTTON = "barcode_scanner_console_fallback_button"
}

@Composable
internal fun barcodeRejectionReasonMessage(reason: BarcodeTagRejectionReason): String = when (reason) {
    BarcodeTagRejectionReason.RESERVED_DRY_TOAST_URI ->
        stringResource(R.string.barcode_error_reserved_drytoast)
    BarcodeTagRejectionReason.RESERVED_PROVISIONING_PAYLOAD ->
        stringResource(R.string.barcode_error_reserved_provisioning)
    BarcodeTagRejectionReason.RESERVED_CONSOLE_URL ->
        stringResource(R.string.barcode_error_reserved_console)
    BarcodeTagRejectionReason.RESERVED_BACKUP_JSON ->
        stringResource(R.string.barcode_error_reserved_backup)
    BarcodeTagRejectionReason.BREAK_GLASS_COLLISION ->
        stringResource(R.string.barcode_error_break_glass_collision)
    BarcodeTagRejectionReason.PROFILE_TAG_COLLISION ->
        stringResource(R.string.barcode_error_profile_collision)
    BarcodeTagRejectionReason.EMPTY_OR_CONTROL_CHARS,
    BarcodeTagRejectionReason.TOO_SHORT,
    BarcodeTagRejectionReason.TOO_LONG,
    -> stringResource(R.string.barcode_error_invalid_length)
}

/**
 * Minimalist, high-contrast monochrome optical viewfinder for scanning QR and household barcode
 * tags, registering new tags (2-frame confirmation), routing rescue QRs under `BLOCK_ALL`, and
 * surfacing a Keyhole Scanner when Settings is locked by an active tag latch.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun BarcodeScannerScreen(
    purpose: BarcodeScanPurpose,
    hasCameraHardware: Boolean,
    onBarcodeDecoded: (ScannedTag.Barcode) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    keyholeLockSummary: KeyholeLockSummary? = null,
    onOpenConsoleCodeFallback: (() -> Unit)? = null,
    statusMessage: String? = null,
    isStatusError: Boolean = false,
    isScanningPaused: Boolean = false,
    hasCameraPermissionOverride: Boolean? = null,
    isCameraDisabledByPrivacyToggleOverride: Boolean? = null,
    isTorchAvailableOverride: Boolean? = null,
    enableLiveCameraBind: Boolean = !LocalInspectionMode.current,
    onProvideTestScanHandler: (((ScannedTag.Barcode) -> Unit)?) -> Unit = {},
) {
    BackHandler(onBack = onClose)

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val isNfcOnlyKeyhole = purpose == BarcodeScanPurpose.KEYHOLE_LOCKED_SETTINGS &&
        keyholeLockSummary != null &&
        !keyholeLockSummary.hasBarcodeTags
    val showConsoleFallbackOnCards = onOpenConsoleCodeFallback != null &&
        (purpose == BarcodeScanPurpose.KEYHOLE_LOCKED_SETTINGS || purpose == BarcodeScanPurpose.RUNTIME)

    fun openAppPermissionSettings() {
        val appDetails = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", context.packageName, null),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(appDetails) }
    }

    fun resolveCurrentPermissionGranted(): Boolean = hasCameraPermissionOverride
        ?: (
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
            )

    var runtimePermissionGranted by remember { mutableStateOf(resolveCurrentPermissionGranted()) }
    var dpmCameraDisabled by remember {
        mutableStateOf(AndroidProfileCapabilityChecker.isCameraDisabledByDevicePolicy(context))
    }
    LaunchedEffect(hasCameraPermissionOverride) {
        runtimePermissionGranted = resolveCurrentPermissionGranted()
    }
    DisposableEffect(lifecycleOwner, context, hasCameraPermissionOverride) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                runtimePermissionGranted = resolveCurrentPermissionGranted()
                dpmCameraDisabled = AndroidProfileCapabilityChecker.isCameraDisabledByDevicePolicy(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var permissionDeniedOnce by rememberSaveable { mutableStateOf(false) }
    var hadRationaleBeforeRequest by remember { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        runtimePermissionGranted = granted
        if (!granted) {
            permissionDeniedOnce = true
            val activity = context.findActivity()
            val hasRationaleAfter = activity != null &&
                ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.CAMERA)
            if (!hadRationaleBeforeRequest && !hasRationaleAfter) {
                openAppPermissionSettings()
            }
        }
    }

    var torchEnabled by rememberSaveable { mutableStateOf(false) }
    var liveTorchAvailable by remember { mutableStateOf(false) }
    var liveCameraUnavailableReason by remember { mutableStateOf<ScannerCameraUnavailableReason?>(null) }

    val torchAvailable = isTorchAvailableOverride ?: liveTorchAvailable
    val effectiveUnavailableReason = when {
        isCameraDisabledByPrivacyToggleOverride == true || dpmCameraDisabled ->
            ScannerCameraUnavailableReason.DISABLED_OR_BLOCKED
        isCameraDisabledByPrivacyToggleOverride == false -> null
        else -> liveCameraUnavailableReason
    }
    val requiredMatches = when (purpose) {
        BarcodeScanPurpose.REGISTER_PROFILE_TAG,
        BarcodeScanPurpose.REGISTER_BREAK_GLASS,
        -> 2
        BarcodeScanPurpose.RUNTIME,
        BarcodeScanPurpose.KEYHOLE_LOCKED_SETTINGS,
        -> 1
    }

    val currentOnDecoded by rememberUpdatedState(onBarcodeDecoded)
    DisposableEffect(onProvideTestScanHandler) {
        onProvideTestScanHandler { scanned -> currentOnDecoded(scanned) }
        onDispose { onProvideTestScanHandler(null) }
    }

    val titleText = when (purpose) {
        BarcodeScanPurpose.REGISTER_PROFILE_TAG -> stringResource(R.string.barcode_scanner_title_register)
        BarcodeScanPurpose.REGISTER_BREAK_GLASS -> stringResource(R.string.barcode_scanner_title_break_glass)
        BarcodeScanPurpose.RUNTIME,
        BarcodeScanPurpose.KEYHOLE_LOCKED_SETTINGS,
        -> stringResource(R.string.barcode_scanner_title_runtime)
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .semantics { testTagsAsResourceId = true }
            .testTag(BarcodeScannerTestTags.SCREEN),
    ) {
        if (!isNfcOnlyKeyhole &&
            hasCameraHardware &&
            runtimePermissionGranted &&
            !dpmCameraDisabled &&
            enableLiveCameraBind
        ) {
            BarcodeScannerCameraPreview(
                requiredConsecutiveMatches = requiredMatches,
                isScanningPaused = isScanningPaused,
                torchEnabled = torchEnabled,
                onTorchAvailableChanged = { liveTorchAvailable = it },
                onCameraUnavailableReasonChanged = { liveCameraUnavailableReason = it },
                onBarcodeDecoded = { scanned -> currentOnDecoded(scanned) },
                modifier = Modifier.fillMaxSize(),
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Top instrument header: Monochrome Toast mark + title + Torch + Close
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_launcher_monochrome),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier
                            .size(32.dp)
                            .testTag(BarcodeScannerTestTags.TOAST_EMBLEM),
                    )
                    Text(
                        text = titleText,
                        style = MaterialTheme.typography.labelLarge.copy(letterSpacing = 1.6.sp),
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (!isNfcOnlyKeyhole &&
                        hasCameraHardware &&
                        runtimePermissionGranted &&
                        effectiveUnavailableReason == null &&
                        torchAvailable
                    ) {
                        val torchCd = stringResource(
                            if (torchEnabled) {
                                R.string.barcode_scanner_torch_on
                            } else {
                                R.string.barcode_scanner_torch_off
                            },
                        )
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = if (torchEnabled) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            },
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier
                                .size(48.dp)
                                .testTag(BarcodeScannerTestTags.TORCH_TOGGLE)
                                .toggleable(
                                    value = torchEnabled,
                                    role = Role.Switch,
                                    onValueChange = { torchEnabled = it },
                                )
                                .semantics { contentDescription = torchCd },
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = if (torchEnabled) {
                                        BarcodeScannerIcons.FlashOn
                                    } else {
                                        BarcodeScannerIcons.FlashOff
                                    },
                                    contentDescription = null,
                                    tint = if (torchEnabled) {
                                        MaterialTheme.colorScheme.onPrimary
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }

                    IconButton(
                        onClick = onClose,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag(BarcodeScannerTestTags.CLOSE_BUTTON),
                    ) {
                        Icon(
                            imageVector = DryToastIcons.Close,
                            contentDescription = stringResource(R.string.action_close),
                            tint = MaterialTheme.colorScheme.onBackground,
                        )
                    }
                }
            }

            if (purpose == BarcodeScanPurpose.KEYHOLE_LOCKED_SETTINGS &&
                keyholeLockSummary != null &&
                !isNfcOnlyKeyhole
            ) {
                Spacer(modifier = Modifier.height(12.dp))
                KeyholeScannerBanner(summary = keyholeLockSummary)
            }

            Spacer(modifier = Modifier.weight(1f))

            when {
                isNfcOnlyKeyhole -> {
                    NfcOnlyKeyholeCard(
                        summary = keyholeLockSummary,
                        onOpenConsoleCodeFallback = onOpenConsoleCodeFallback,
                    )
                }

                !hasCameraHardware -> {
                    ScannerNoticeCard(
                        title = null,
                        body = stringResource(R.string.barcode_scanner_no_camera_notice),
                        actionLabel = null,
                        onAction = null,
                        testTag = BarcodeScannerTestTags.NO_CAMERA_CARD,
                        onOpenConsoleCodeFallback = onOpenConsoleCodeFallback.takeIf { showConsoleFallbackOnCards },
                    )
                }

                !runtimePermissionGranted -> {
                    ScannerNoticeCard(
                        title = stringResource(R.string.barcode_scanner_permission_title),
                        body = stringResource(R.string.barcode_scanner_permission_body),
                        actionLabel = stringResource(R.string.barcode_scanner_permission_action),
                        onAction = {
                            val activity = context.findActivity()
                            val canShowRationale = activity != null &&
                                ActivityCompat.shouldShowRequestPermissionRationale(
                                    activity,
                                    Manifest.permission.CAMERA,
                                )
                            if (permissionDeniedOnce && !canShowRationale) {
                                openAppPermissionSettings()
                            } else {
                                hadRationaleBeforeRequest = canShowRationale
                                permissionLauncher.launch(Manifest.permission.CAMERA)
                            }
                        },
                        testTag = BarcodeScannerTestTags.PERMISSION_CARD,
                        actionButtonTag = BarcodeScannerTestTags.PERMISSION_GRANT_BUTTON,
                        onOpenConsoleCodeFallback = onOpenConsoleCodeFallback.takeIf { showConsoleFallbackOnCards },
                    )
                }

                effectiveUnavailableReason == ScannerCameraUnavailableReason.DISABLED_OR_BLOCKED -> {
                    ScannerNoticeCard(
                        title = null,
                        body = stringResource(R.string.barcode_scanner_camera_disabled_notice),
                        actionLabel = null,
                        onAction = null,
                        testTag = BarcodeScannerTestTags.CAMERA_DISABLED_CARD,
                        onOpenConsoleCodeFallback = onOpenConsoleCodeFallback.takeIf { showConsoleFallbackOnCards },
                    )
                }

                effectiveUnavailableReason == ScannerCameraUnavailableReason.IN_USE_OR_UNAVAILABLE -> {
                    ScannerNoticeCard(
                        title = null,
                        body = stringResource(R.string.barcode_scanner_camera_unavailable_notice),
                        actionLabel = null,
                        onAction = null,
                        testTag = BarcodeScannerTestTags.CAMERA_UNAVAILABLE_CARD,
                        onOpenConsoleCodeFallback = onOpenConsoleCodeFallback.takeIf { showConsoleFallbackOnCards },
                    )
                }

                else -> {
                    MonochromeCornerTickReticle(
                        modifier = Modifier
                            .widthIn(max = 280.dp)
                            .fillMaxWidth(0.82f)
                            .height(220.dp)
                            .testTag(BarcodeScannerTestTags.RETICLE),
                    )
                }
            }

            Spacer(modifier = Modifier.weight(1f))

            if (statusMessage != null) {
                Surface(
                    shape = RoundedCornerShape(4.dp),
                    color = if (isStatusError) {
                        MaterialTheme.colorScheme.errorContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                    border = BorderStroke(
                        1.dp,
                        if (isStatusError) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.outlineVariant
                        },
                    ),
                    modifier = Modifier
                        .widthIn(max = 420.dp)
                        .fillMaxWidth()
                        .semantics { liveRegion = LiveRegionMode.Polite }
                        .testTag(BarcodeScannerTestTags.STATUS_BANNER),
                ) {
                    Text(
                        text = statusMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isStatusError) {
                            MaterialTheme.colorScheme.onErrorContainer
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
            }

            if (!isNfcOnlyKeyhole &&
                hasCameraHardware &&
                runtimePermissionGranted &&
                effectiveUnavailableReason == null
            ) {
                if (purpose == BarcodeScanPurpose.KEYHOLE_LOCKED_SETTINGS && onOpenConsoleCodeFallback != null) {
                    ConsoleCodeFallbackButton(onClick = onOpenConsoleCodeFallback)
                    Spacer(modifier = Modifier.height(8.dp))
                }
                Surface(
                    shape = RoundedCornerShape(4.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.88f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Text(
                        text = stringResource(R.string.barcode_scanner_hold_steady_hint),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            }
        }
    }
}
