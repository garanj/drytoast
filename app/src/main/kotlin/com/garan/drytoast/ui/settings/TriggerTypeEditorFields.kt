package com.garan.drytoast.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLocale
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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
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

    val geoSegmentedColors = triggerEditorSegmentedButtonColors()
    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
        SegmentedButton(
            selected = geoMode == GeoTriggerMode.INSIDE,
            onClick = { onGeoModeChange(GeoTriggerMode.INSIDE) },
            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
            colors = geoSegmentedColors,
        ) {
            Text(stringResource(R.string.trigger_geo_mode_inside))
        }

        SegmentedButton(
            selected = geoMode == GeoTriggerMode.OUTSIDE,
            onClick = { onGeoModeChange(GeoTriggerMode.OUTSIDE) },
            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
            colors = geoSegmentedColors,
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

    val resources = LocalContext.current.resources
    val isLargeFont = LocalDensity.current.fontScale >= 1.25f

    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        GeoTrigger.PRESET_RADII.forEach { presetMeters ->
            val isSelected = geoRadiusMeters == presetMeters
            FilterChip(
                selected = isSelected,
                onClick = { onGeoRadiusChange(presetMeters) },
                label = {
                    Text(
                        text = formatRadiusLocalized(presetMeters, resources),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    )
                },
                modifier = if (isLargeFont) {
                    Modifier.heightIn(min = 48.dp)
                } else {
                    Modifier.weight(1f).heightIn(min = 48.dp)
                },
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

    @Composable
    fun LocationActionButton(
        icon: androidx.compose.ui.graphics.vector.ImageVector,
        labelRes: Int,
        onClick: () -> Unit,
        buttonModifier: Modifier,
    ) {
        OutlinedButton(
            onClick = onClick,
            modifier = buttonModifier.heightIn(min = 48.dp),
            shape = RoundedCornerShape(4.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
        ) {
            Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = stringResource(labelRes),
                style = MaterialTheme.typography.labelMedium,
                maxLines = if (isLargeFont) 2 else 1,
            )
        }
    }

    if (isLargeFont) {
        Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            LocationActionButton(
                icon = DryToastIcons.MyLocation,
                labelRes = R.string.trigger_geo_use_current_location,
                onClick = onUseCurrentLocationClick,
                buttonModifier = Modifier.fillMaxWidth(),
            )
            LocationActionButton(
                icon = DryToastIcons.OpenInNew,
                labelRes = R.string.trigger_geo_open_map,
                onClick = onOpenMapAppClick,
                buttonModifier = Modifier.fillMaxWidth(),
            )
        }
    } else {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LocationActionButton(
                icon = DryToastIcons.MyLocation,
                labelRes = R.string.trigger_geo_use_current_location,
                onClick = onUseCurrentLocationClick,
                buttonModifier = Modifier.weight(1.2f),
            )
            LocationActionButton(
                icon = DryToastIcons.OpenInNew,
                labelRes = R.string.trigger_geo_open_map,
                onClick = onOpenMapAppClick,
                buttonModifier = Modifier.weight(0.8f),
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
                    formatDistanceLocalized(dist, resources),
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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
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
    nfcAutoLockHasEndTime: Boolean = true,
    onNfcAutoLockHasEndTimeChange: (Boolean) -> Unit = {},
    nfcAutoLockEndTime: TimeOfDay = TimeOfDay(17, 0),
    onEditNfcAutoLockEndTimeClick: () -> Unit = {},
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

    Spacer(modifier = Modifier.height(8.dp))

    val context = LocalContext.current
    val currentLocale = LocalLocale.current.platformLocale
    val modeSummaryText = when (nfcMode) {
        NfcTriggerMode.TOGGLE_ON_TAP -> stringResource(R.string.trigger_nfc_mode_toggle_desc)
        NfcTriggerMode.TIMED_SESSION -> stringResource(R.string.trigger_nfc_mode_timed_desc)
        NfcTriggerMode.AUTO_LOCK -> {
            if (nfcAutoLockDays.isEmpty()) {
                stringResource(R.string.trigger_nfc_mode_auto_lock_desc)
            } else {
                val daysLabel = formatSelectedDaysSummary(nfcAutoLockDays, context.resources, currentLocale)
                val startClock = nfcAutoLockTime.formatted()
                if (nfcAutoLockHasEndTime) {
                    val endClock = nfcAutoLockEndTime.formatted()
                    if (nfcAutoLockEndTime < nfcAutoLockTime) {
                        stringResource(
                            R.string.trigger_nfc_safety_timed_supporting_format,
                            startClock,
                            daysLabel,
                            endClock,
                        )
                    } else {
                        stringResource(
                            R.string.trigger_nfc_mode_auto_lock_live_timed_format,
                            startClock,
                            daysLabel,
                            endClock,
                        )
                    }
                } else {
                    stringResource(
                        R.string.trigger_nfc_mode_auto_lock_live_tag_only_format,
                        startClock,
                        daysLabel,
                    )
                }
            }
        }
    }
    if (nfcMode == NfcTriggerMode.AUTO_LOCK) {
        Surface(
            shape = RoundedCornerShape(4.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = modeSummaryText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(12.dp),
            )
        }
    } else {
        Text(
            text = modeSummaryText,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    if (nfcMode == NfcTriggerMode.TIMED_SESSION) {
        Spacer(modifier = Modifier.height(16.dp))

        Text(
            text = stringResource(R.string.trigger_nfc_section_duration),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Spacer(modifier = Modifier.height(8.dp))

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            NfcTrigger.DURATION_PRESETS_MINUTES.forEach { presetMinutes ->
                val isSelected = nfcDurationMinutes == presetMinutes
                FilterChip(
                    selected = isSelected,
                    onClick = { onNfcDurationMinutesChange(presetMinutes) },
                    label = {
                        Text(
                            text = formatDurationLocalized(presetMinutes, context.resources),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        )
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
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
            autoLockHasEndTime = nfcAutoLockHasEndTime,
            onAutoLockHasEndTimeChange = onNfcAutoLockHasEndTimeChange,
            autoLockEndTime = nfcAutoLockEndTime,
            onEditAutoLockEndTimeClick = onEditNfcAutoLockEndTimeClick,
            lockSettingsWhileActive = nfcLockSettingsWhileActive,
        )
    }

    NfcLockSettingsWhileActiveRow(
        checked = nfcLockSettingsWhileActive,
        onCheckedChange = onNfcLockSettingsWhileActiveChange,
    )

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

    TagRegistrationAndBoundListSection(
        allowNfcHardware = allowNfcHardware,
        allowCameraHardware = allowCameraHardware,
        nfcErrorMessage = errorMessage,
        onOpenBarcodeScanner = onOpenBarcodeScanner,
        nfcTags = nfcTags,
        onTagLabelChange = onTagLabelChange,
        onRemoveTag = onRemoveTag,
        barcodeTags = barcodeTags,
        newlyAddedBarcodeTagId = newlyAddedBarcodeTagId,
        onClearAutoFocusBarcodeTagId = onClearAutoFocusBarcodeTagId,
        onBarcodeLabelChange = onBarcodeLabelChange,
        onRemoveBarcodeTag = onRemoveBarcodeTag,
    )
}
