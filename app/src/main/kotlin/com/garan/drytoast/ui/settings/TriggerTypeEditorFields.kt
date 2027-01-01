package com.garan.drytoast.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.garan.drytoast.R
import com.garan.drytoast.core.model.CoordinateParseResult
import com.garan.drytoast.core.model.DayOfWeek
import com.garan.drytoast.core.model.GeoTrigger
import com.garan.drytoast.core.model.GeoTriggerMode
import com.garan.drytoast.core.model.LocationFix
import com.garan.drytoast.core.model.NfcTagEntry
import com.garan.drytoast.core.model.NfcTagRegistrationResult
import com.garan.drytoast.core.model.NfcTrigger
import com.garan.drytoast.core.model.NfcTriggerMode
import com.garan.drytoast.core.model.RegisteredTag
import com.garan.drytoast.core.model.TimeOfDay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GeoEditorFields(
    geoMode: GeoTriggerMode,
    onGeoModeChange: (GeoTriggerMode) -> Unit,
    geoRadiusMeters: Int,
    onGeoRadiusChange: (Int) -> Unit,
    coordinateInput: String,
    onCoordinateInputChange: (String) -> Unit,
    parseResult: CoordinateParseResult,
    currentLocation: LocationFix?,
    onUseCurrentLocationClick: () -> Unit,
    onOpenMapAppClick: () -> Unit,
) {
    Text(
        text = stringResource(R.string.trigger_geo_section_mode),
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    Spacer(modifier = Modifier.height(8.dp))

    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
        SegmentedButton(
            selected = geoMode == GeoTriggerMode.INSIDE,
            onClick = { onGeoModeChange(GeoTriggerMode.INSIDE) },
            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
        ) {
            Text(stringResource(R.string.trigger_geo_mode_inside))
        }

        SegmentedButton(
            selected = geoMode == GeoTriggerMode.OUTSIDE,
            onClick = { onGeoModeChange(GeoTriggerMode.OUTSIDE) },
            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
        ) {
            Text(stringResource(R.string.trigger_geo_mode_outside))
        }
    }

    Spacer(modifier = Modifier.height(16.dp))

    Text(
        text = stringResource(R.string.trigger_geo_section_radius),
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    Spacer(modifier = Modifier.height(8.dp))

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        GeoTrigger.PRESET_RADII.forEach { presetMeters ->
            val isSelected = geoRadiusMeters == presetMeters
            FilterChip(
                selected = isSelected,
                onClick = { onGeoRadiusChange(presetMeters) },
                label = {
                    Text(
                        text = GeoTrigger.formatRadius(presetMeters),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    )
                },
                modifier = Modifier.weight(1f),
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

    Spacer(modifier = Modifier.height(16.dp))

    Text(
        text = stringResource(R.string.trigger_geo_section_center),
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    Spacer(modifier = Modifier.height(8.dp))

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedButton(
            onClick = onUseCurrentLocationClick,
            modifier = Modifier
                .weight(1.2f)
                .height(48.dp),
            shape = RoundedCornerShape(4.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
        ) {
            Icon(
                imageVector = DryToastIcons.MyLocation,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = stringResource(R.string.trigger_geo_use_current_location),
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
            )
        }

        OutlinedButton(
            onClick = onOpenMapAppClick,
            modifier = Modifier
                .weight(0.8f)
                .height(48.dp),
            shape = RoundedCornerShape(4.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
        ) {
            Icon(
                imageVector = DryToastIcons.OpenInNew,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = stringResource(R.string.trigger_geo_open_map),
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
            )
        }
    }

    Spacer(modifier = Modifier.height(12.dp))

    val isError = coordinateInput.isNotBlank() && parseResult !is CoordinateParseResult.Success
    val supportingMessage = when (parseResult) {
        is CoordinateParseResult.UrlNotSupported ->
            stringResource(R.string.trigger_geo_short_url_unsupported)
        is CoordinateParseResult.Invalid -> {
            if (coordinateInput.isBlank()) {
                stringResource(R.string.trigger_geo_coordinates_tip)
            } else {
                stringResource(R.string.trigger_geo_coordinates_invalid)
            }
        }
        is CoordinateParseResult.Success -> {
            if (currentLocation != null) {
                val dist = parseResult.location.distanceMetersTo(currentLocation)
                stringResource(
                    R.string.trigger_geo_coordinates_valid_distance_format,
                    GeoTrigger.formatDistance(dist),
                )
            } else {
                stringResource(
                    R.string.trigger_geo_coordinates_valid_format,
                    parseResult.location.formattedCoordinates(),
                )
            }
        }
    }

    OutlinedTextField(
        value = coordinateInput,
        onValueChange = onCoordinateInputChange,
        label = { Text(stringResource(R.string.trigger_geo_coordinates_label)) },
        placeholder = { Text(stringResource(R.string.trigger_geo_coordinates_placeholder)) },
        singleLine = true,
        isError = isError,
        supportingText = {
            Text(text = supportingMessage)
        },
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.None,
            autoCorrectEnabled = false,
            imeAction = ImeAction.Done,
        ),
        modifier = Modifier.fillMaxWidth(),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NfcEditorFields(
    nfcMode: NfcTriggerMode,
    onNfcModeChange: (NfcTriggerMode) -> Unit,
    nfcDurationMinutes: Int,
    onNfcDurationMinutesChange: (Int) -> Unit,
    nfcMaxDailyUses: Int?,
    onNfcMaxDailyUsesChange: (Int?) -> Unit,
    nfcAutoLockDays: Set<DayOfWeek>,
    onNfcAutoLockDaysChange: (Set<DayOfWeek>) -> Unit,
    nfcAutoLockTime: TimeOfDay,
    onEditNfcAutoLockTimeClick: () -> Unit,
    nfcAutoLockSafetyMinutes: Int?,
    onNfcAutoLockSafetyMinutesChange: (Int?) -> Unit,
    nfcLockSettingsWhileActive: Boolean,
    onNfcLockSettingsWhileActiveChange: (Boolean) -> Unit,
    nfcTags: List<NfcTagEntry>,
    onTagLabelChange: (uid: String, label: String) -> Unit,
    onRemoveTag: (uid: String) -> Unit,
    lastRegistrationResult: NfcTagRegistrationResult? = null,
    breakGlassCollisionUid: String? = null,
    allowNfcHardware: Boolean = true,
    allowCameraHardware: Boolean = false,
    onOpenBarcodeScanner: () -> Unit = {},
    barcodeTags: List<RegisteredTag.Barcode> = emptyList(),
    newlyAddedBarcodeTagId: String? = null,
    onClearAutoFocusBarcodeTagId: () -> Unit = {},
    onBarcodeLabelChange: (id: String, label: String) -> Unit = { _, _ -> },
    onRemoveBarcodeTag: (id: String) -> Unit = {},
) {
    Text(
        text = stringResource(R.string.trigger_nfc_section_mode),
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    Spacer(modifier = Modifier.height(8.dp))

    NfcActivationModeSelector(
        nfcMode = nfcMode,
        onNfcModeChange = onNfcModeChange,
    )

    Spacer(modifier = Modifier.height(6.dp))

    Text(
        text = stringResource(
            when (nfcMode) {
                NfcTriggerMode.TOGGLE_ON_TAP -> R.string.trigger_nfc_mode_toggle_desc
                NfcTriggerMode.TIMED_SESSION -> R.string.trigger_nfc_mode_timed_desc
                NfcTriggerMode.AUTO_LOCK -> R.string.trigger_nfc_mode_auto_lock_desc
            },
        ),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    if (nfcMode == NfcTriggerMode.TIMED_SESSION) {
        Spacer(modifier = Modifier.height(16.dp))

        Text(
            text = stringResource(R.string.trigger_nfc_section_duration),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            NfcTrigger.DURATION_PRESETS_MINUTES.forEach { presetMinutes ->
                val isSelected = nfcDurationMinutes == presetMinutes
                FilterChip(
                    selected = isSelected,
                    onClick = { onNfcDurationMinutesChange(presetMinutes) },
                    label = {
                        Text(
                            text = NfcTrigger.formatDuration(presetMinutes),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        )
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag(ProfilesTestTags.triggerEditorNfcDuration(presetMinutes)),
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

        Spacer(modifier = Modifier.height(16.dp))

        Text(
            text = stringResource(R.string.trigger_nfc_section_max_uses),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Spacer(modifier = Modifier.height(8.dp))

        val maxUsesLabel = when (nfcMaxDailyUses) {
            null -> stringResource(R.string.trigger_nfc_max_uses_unlimited)
            1 -> stringResource(R.string.trigger_nfc_max_uses_one)
            else -> stringResource(R.string.trigger_nfc_max_uses_format, nfcMaxDailyUses)
        }
        val canDecrement = nfcMaxDailyUses != null
        val canIncrement = nfcMaxDailyUses == null || nfcMaxDailyUses < NfcTrigger.MAX_DAILY_USES

        ListItem(
            headlineContent = {
                Text(
                    text = maxUsesLabel,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.testTag(ProfilesTestTags.TRIGGER_EDITOR_NFC_MAX_USES_VALUE),
                )
            },
            supportingContent = {
                Text(
                    text = stringResource(R.string.trigger_nfc_max_uses_supporting),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            trailingContent = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    IconButton(
                        onClick = {
                            val current = nfcMaxDailyUses ?: return@IconButton
                            val next = if (current <= NfcTrigger.MIN_DAILY_USES) null else current - 1
                            onNfcMaxDailyUsesChange(next)
                        },
                        enabled = canDecrement,
                        modifier = Modifier.testTag(ProfilesTestTags.TRIGGER_EDITOR_NFC_MAX_USES_DECREMENT),
                    ) {
                        Icon(
                            imageVector = DryToastIcons.Remove,
                            contentDescription = stringResource(R.string.cd_decrease_max_daily_uses),
                            tint = if (canDecrement) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                MaterialTheme.colorScheme.outlineVariant
                            },
                        )
                    }

                    IconButton(
                        onClick = {
                            val current = nfcMaxDailyUses
                            val next = if (current == null) {
                                NfcTrigger.MIN_DAILY_USES
                            } else {
                                (current + 1).coerceAtMost(NfcTrigger.MAX_DAILY_USES)
                            }
                            onNfcMaxDailyUsesChange(next)
                        },
                        enabled = canIncrement,
                        modifier = Modifier.testTag(ProfilesTestTags.TRIGGER_EDITOR_NFC_MAX_USES_INCREMENT),
                    ) {
                        Icon(
                            imageVector = DryToastIcons.Add,
                            contentDescription = stringResource(R.string.cd_increase_max_daily_uses),
                            tint = if (canIncrement) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                MaterialTheme.colorScheme.outlineVariant
                            },
                        )
                    }
                }
            },
            colors = ListItemDefaults.colors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
    } else if (nfcMode == NfcTriggerMode.AUTO_LOCK) {
        NfcAutoLockEditorFields(
            autoLockDays = nfcAutoLockDays,
            onAutoLockDaysChange = onNfcAutoLockDaysChange,
            autoLockTime = nfcAutoLockTime,
            onEditAutoLockTimeClick = onEditNfcAutoLockTimeClick,
            autoLockSafetyMinutes = nfcAutoLockSafetyMinutes,
            onAutoLockSafetyMinutesChange = onNfcAutoLockSafetyMinutesChange,
        )
    }

    NfcLockSettingsWhileActiveRow(
        checked = nfcLockSettingsWhileActive,
        onCheckedChange = onNfcLockSettingsWhileActiveChange,
    )

    Spacer(modifier = Modifier.height(16.dp))

    Text(
        text = stringResource(R.string.trigger_nfc_section_registered_tags),
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    Spacer(modifier = Modifier.height(8.dp))

    val errorMessage = if (breakGlassCollisionUid != null) {
        stringResource(R.string.trigger_nfc_error_break_glass_format, breakGlassCollisionUid)
    } else {
        when (lastRegistrationResult) {
            is NfcTagRegistrationResult.UnsupportedCard ->
                stringResource(R.string.trigger_nfc_error_unsupported_format, lastRegistrationResult.uid)
            is NfcTagRegistrationResult.ReadOnlyTag ->
                stringResource(R.string.trigger_nfc_error_read_only_format, lastRegistrationResult.uid)
            is NfcTagRegistrationResult.InsufficientCapacity ->
                stringResource(
                    R.string.trigger_nfc_error_insufficient_capacity_format,
                    lastRegistrationResult.maxSizeBytes,
                    lastRegistrationResult.requiredBytes,
                )
            is NfcTagRegistrationResult.WriteInterrupted ->
                stringResource(R.string.trigger_nfc_error_write_interrupted_format, lastRegistrationResult.uid)
            is NfcTagRegistrationResult.Success, null -> null
        }
    }
    val isRegistrationError = errorMessage != null

    if (allowNfcHardware || isRegistrationError) {
        ListItem(
            leadingContent = {
                Icon(
                    imageVector = DryToastIcons.Nfc,
                    contentDescription = null,
                    tint = if (isRegistrationError) {
                        MaterialTheme.colorScheme.onErrorContainer
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                    modifier = Modifier.size(22.dp),
                )
            },
            headlineContent = {
                Text(
                    text = stringResource(R.string.trigger_nfc_scan_headline),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isRegistrationError) {
                        MaterialTheme.colorScheme.onErrorContainer
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                )
            },
            supportingContent = {
                Text(
                    text = errorMessage ?: stringResource(
                        if (nfcTags.isEmpty() && barcodeTags.isEmpty()) {
                            R.string.trigger_nfc_scan_supporting_empty
                        } else {
                            R.string.trigger_nfc_scan_supporting_additional
                        },
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isRegistrationError) {
                        MaterialTheme.colorScheme.onErrorContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            },
            colors = ListItemDefaults.colors(
                containerColor = if (isRegistrationError) {
                    MaterialTheme.colorScheme.errorContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerLow
                },
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag(ProfilesTestTags.TRIGGER_EDITOR_NFC_REGISTRATION_STATUS),
        )
    }

    BarcodeRegisteredTagsEditorSection(
        allowCameraHardware = allowCameraHardware,
        onOpenBarcodeScanner = onOpenBarcodeScanner,
        barcodeTags = barcodeTags,
        newlyAddedBarcodeTagId = newlyAddedBarcodeTagId,
        onClearAutoFocusBarcodeTagId = onClearAutoFocusBarcodeTagId,
        onBarcodeLabelChange = onBarcodeLabelChange,
        onRemoveBarcodeTag = onRemoveBarcodeTag,
    )

    if (nfcTags.isNotEmpty()) {
        Spacer(modifier = Modifier.height(12.dp))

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
    }
}
