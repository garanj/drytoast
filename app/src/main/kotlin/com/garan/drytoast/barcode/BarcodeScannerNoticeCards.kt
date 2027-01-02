package com.garan.drytoast.barcode

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.garan.drytoast.R
import com.garan.drytoast.ui.settings.DryToastIcons
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
internal fun KeyholeScannerBanner(summary: KeyholeLockSummary) {
    val targetDesc = summary.tagDisplaySummary ?: stringResource(R.string.barcode_scanner_keyhole_fallback_tag)
    val instruction = when {
        summary.hasBarcodeTags && summary.hasNfcTags ->
            stringResource(R.string.barcode_scanner_keyhole_instruction_both_format, targetDesc)
        summary.hasBarcodeTags ->
            stringResource(R.string.barcode_scanner_keyhole_instruction_barcode_format, targetDesc)
        else ->
            stringResource(R.string.barcode_scanner_keyhole_instruction_nfc_format)
    }
    val autoUnlockLine = rememberFormattedAutoUnlockTime(summary.expiresAtEpochMillis)

    Surface(
        shape = RoundedCornerShape(4.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .widthIn(max = 440.dp)
            .fillMaxWidth()
            .testTag(BarcodeScannerTestTags.KEYHOLE_BANNER),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = stringResource(
                    R.string.barcode_scanner_keyhole_locked_by_format,
                    summary.profileName.uppercase(),
                ),
                style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 1.2.sp),
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = if (autoUnlockLine != null) {
                    "$instruction · " + stringResource(
                        R.string.barcode_scanner_keyhole_auto_unlock_format,
                        autoUnlockLine,
                    )
                } else {
                    instruction
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * Dedicated non-camera Keyhole unlock card rendered when Settings is locked strictly by an NFC-only
 * trigger (`!summary.hasBarcodeTags`), avoiding unnecessary `CAMERA` permission prompts or camera
 * hardware notices while offering a camera-free Console Code TOTP fallback.
 */
@Composable
internal fun NfcOnlyKeyholeCard(summary: KeyholeLockSummary, onOpenConsoleCodeFallback: (() -> Unit)?) {
    val autoUnlockLine = rememberFormattedAutoUnlockTime(summary.expiresAtEpochMillis)
    Surface(
        shape = RoundedCornerShape(4.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .widthIn(max = 380.dp)
            .fillMaxWidth()
            .testTag(BarcodeScannerTestTags.NFC_KEYHOLE_CARD),
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                imageVector = DryToastIcons.Nfc,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(32.dp),
            )
            Text(
                text = stringResource(
                    R.string.barcode_scanner_keyhole_locked_by_format,
                    summary.profileName.uppercase(),
                ),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
            )
            val tagDetail = summary.tagDisplaySummary
            val bodyBase = stringResource(R.string.barcode_scanner_keyhole_instruction_nfc_format)
            val bodyWithTag = if (!tagDetail.isNullOrBlank()) "$bodyBase ($tagDetail)" else bodyBase
            Text(
                text = if (autoUnlockLine != null) {
                    "$bodyWithTag\n" + stringResource(
                        R.string.barcode_scanner_keyhole_auto_unlock_format,
                        autoUnlockLine,
                    )
                } else {
                    bodyWithTag
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            if (onOpenConsoleCodeFallback != null) {
                Spacer(modifier = Modifier.height(4.dp))
                ConsoleCodeFallbackButton(onClick = onOpenConsoleCodeFallback)
            }
        }
    }
}

@Composable
internal fun ConsoleCodeFallbackButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    OutlinedButton(
        onClick = onClick,
        shape = RoundedCornerShape(4.dp),
        modifier = modifier
            .heightIn(min = 48.dp)
            .testTag(BarcodeScannerTestTags.CONSOLE_FALLBACK_BUTTON),
    ) {
        Text(
            text = stringResource(R.string.action_verify_with_console_code),
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
internal fun ScannerNoticeCard(
    title: String?,
    body: String,
    actionLabel: String?,
    onAction: (() -> Unit)?,
    testTag: String,
    actionButtonTag: String? = null,
    onOpenConsoleCodeFallback: (() -> Unit)? = null,
) {
    Surface(
        shape = RoundedCornerShape(4.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .widthIn(max = 380.dp)
            .fillMaxWidth()
            .testTag(testTag),
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (title != null) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                )
            }
            Text(
                text = body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            if (actionLabel != null && onAction != null) {
                Spacer(modifier = Modifier.height(4.dp))
                Button(
                    onClick = onAction,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .then(
                            if (actionButtonTag != null) Modifier.testTag(actionButtonTag) else Modifier,
                        ),
                ) {
                    Text(text = actionLabel)
                }
            }
            if (onOpenConsoleCodeFallback != null) {
                ConsoleCodeFallbackButton(onClick = onOpenConsoleCodeFallback)
            }
        }
    }
}

@Composable
private fun rememberFormattedAutoUnlockTime(expiresAtEpochMillis: Long?): String? = remember(expiresAtEpochMillis) {
    expiresAtEpochMillis?.let { epochMillis ->
        runCatching {
            DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
                .format(Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()))
        }.getOrNull()
    }
}
