package com.garan.drytoast.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.garan.drytoast.R
import com.garan.drytoast.barcode.BarcodeScannerIcons
import com.garan.drytoast.core.model.NfcTagEntry
import com.garan.drytoast.core.model.RegisteredTag

/**
 * Displays bound NFC and QR/barcode tags under `REGISTERED TAGS` (when non-empty) followed by
 * equal-level side-by-side peer cards under `ADD A TAG` (`Hold NFC tag` | `Scan QR or barcode`),
 * stacking vertically at accessibility `fontScale >= 1.25f` or on single-capability devices.
 */
@Composable
internal fun TagRegistrationAndBoundListSection(
    allowNfcHardware: Boolean,
    allowCameraHardware: Boolean,
    nfcErrorMessage: String?,
    onOpenBarcodeScanner: () -> Unit,
    nfcTags: List<NfcTagEntry>,
    onTagLabelChange: (uid: String, label: String) -> Unit,
    onRemoveTag: (uid: String) -> Unit,
    barcodeTags: List<RegisteredTag.Barcode>,
    newlyAddedBarcodeTagId: String?,
    onClearAutoFocusBarcodeTagId: () -> Unit,
    onBarcodeLabelChange: (id: String, label: String) -> Unit,
    onRemoveBarcodeTag: (id: String) -> Unit,
) {
    val hasAnyTags = nfcTags.isNotEmpty() || barcodeTags.isNotEmpty()
    if (hasAnyTags) {
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = stringResource(R.string.trigger_nfc_section_registered_tags),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(8.dp))

        nfcTags.forEachIndexed { index, tagEntry ->
            if (index > 0) {
                Spacer(modifier = Modifier.height(8.dp))
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = tagEntry.label,
                    onValueChange = { onTagLabelChange(tagEntry.uid, it) },
                    label = { Text(stringResource(R.string.trigger_nfc_tag_field_label_format, tagEntry.uid)) },
                    placeholder = { Text(stringResource(R.string.trigger_nfc_tag_field_placeholder)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Words,
                        imeAction = ImeAction.Done,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag(ProfilesTestTags.triggerEditorNfcTagLabel(tagEntry.uid)),
                )

                IconButton(
                    onClick = { onRemoveTag(tagEntry.uid) },
                    modifier = Modifier.testTag(ProfilesTestTags.triggerEditorNfcTagRemove(tagEntry.uid)),
                ) {
                    Icon(
                        imageVector = DryToastIcons.Delete,
                        contentDescription = stringResource(R.string.cd_remove_nfc_tag_format, tagEntry.uid),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        barcodeTags.forEachIndexed { index, barcode ->
            if (index > 0 || nfcTags.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
            }
            val focusRequester = remember(barcode.id) { FocusRequester() }
            val shouldAutoFocus = barcode.id == newlyAddedBarcodeTagId
            LaunchedEffect(shouldAutoFocus, barcode.id) {
                if (shouldAutoFocus) {
                    runCatching { focusRequester.requestFocus() }
                    onClearAutoFocusBarcodeTagId()
                }
            }
            val symbologyDisplay = barcode.symbology.name.replace('_', '-')
            val fieldLabel = stringResource(
                R.string.trigger_barcode_tag_field_label_format,
                symbologyDisplay,
                barcode.maskedTail,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = barcode.label,
                    onValueChange = { onBarcodeLabelChange(barcode.id, it) },
                    label = { Text(fieldLabel) },
                    placeholder = { Text(stringResource(R.string.trigger_barcode_tag_field_placeholder)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Words,
                        imeAction = ImeAction.Done,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(focusRequester)
                        .testTag(ProfilesTestTags.triggerEditorBarcodeTagLabel(barcode.id)),
                )

                IconButton(
                    onClick = { onRemoveBarcodeTag(barcode.id) },
                    modifier = Modifier.testTag(ProfilesTestTags.triggerEditorBarcodeTagRemove(barcode.id)),
                ) {
                    Icon(
                        imageVector = DryToastIcons.Delete,
                        contentDescription = stringResource(
                            R.string.cd_remove_barcode_tag_format,
                            barcode.label.ifBlank { barcode.maskedTail },
                        ),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }

    val showNfcCard = allowNfcHardware || nfcErrorMessage != null
    if (showNfcCard || allowCameraHardware) {
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = stringResource(R.string.trigger_tag_section_add_tag),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(8.dp))

        val nfcSupportingText = stringResource(
            if (!hasAnyTags) {
                R.string.trigger_nfc_scan_supporting_empty
            } else {
                R.string.trigger_nfc_scan_supporting_additional
            },
        )
        val useSideBySide = showNfcCard && allowCameraHardware && LocalDensity.current.fontScale < 1.25f
        if (useSideBySide) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Max),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                NfcPeerAddTagCard(
                    supportingText = nfcSupportingText,
                    hasError = nfcErrorMessage != null,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                )
                BarcodePeerAddTagCard(
                    onClick = onOpenBarcodeScanner,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                )
            }
        } else {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (showNfcCard) {
                    NfcPeerAddTagCard(
                        supportingText = nfcSupportingText,
                        hasError = nfcErrorMessage != null,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (allowCameraHardware) {
                    BarcodePeerAddTagCard(
                        onClick = onOpenBarcodeScanner,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }

    if (nfcErrorMessage != null) {
        Spacer(modifier = Modifier.height(8.dp))
        Surface(
            shape = RoundedCornerShape(4.dp),
            color = MaterialTheme.colorScheme.errorContainer,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = nfcErrorMessage,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.padding(12.dp),
            )
        }
    }
}

@Composable
private fun NfcPeerAddTagCard(supportingText: String, hasError: Boolean, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(4.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            1.dp,
            if (hasError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outlineVariant,
        ),
        modifier = modifier
            .heightIn(min = 48.dp)
            .testTag(ProfilesTestTags.TRIGGER_EDITOR_NFC_REGISTRATION_STATUS),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = DryToastIcons.Nfc,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = stringResource(R.string.trigger_nfc_scan_headline),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = supportingText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun BarcodePeerAddTagCard(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(4.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier
            .heightIn(min = 48.dp)
            .testTag(ProfilesTestTags.TRIGGER_EDITOR_SCAN_BARCODE_BUTTON),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = BarcodeScannerIcons.BarcodeScan,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = stringResource(R.string.trigger_barcode_scan_action),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = stringResource(R.string.trigger_barcode_scan_supporting),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
