package com.garan.drytoast.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonColors
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.garan.drytoast.R
import com.garan.drytoast.core.model.DayOfWeek
import com.garan.drytoast.core.model.NfcTriggerMode
import com.garan.drytoast.core.model.RegisteredTag
import com.garan.drytoast.core.model.TimeOfDay

/**
 * High-contrast [SegmentedButtonColors] for controls hosted inside `ModalBottomSheet`s whose
 * `surfaceContainer` background matches Dry Toast's `secondaryContainer` token.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun triggerEditorSegmentedButtonColors(): SegmentedButtonColors = SegmentedButtonDefaults.colors(
    activeContainerColor = MaterialTheme.colorScheme.primary,
    activeContentColor = MaterialTheme.colorScheme.onPrimary,
    activeBorderColor = MaterialTheme.colorScheme.primary,
    inactiveContainerColor = MaterialTheme.colorScheme.surface,
    inactiveContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    inactiveBorderColor = MaterialTheme.colorScheme.outlineVariant,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NfcActivationModeSelector(nfcMode: NfcTriggerMode, onNfcModeChange: (NfcTriggerMode) -> Unit) {
    val options = listOf(
        Triple(
            NfcTriggerMode.TOGGLE_ON_TAP,
            R.string.trigger_nfc_mode_toggle,
            ProfilesTestTags.TRIGGER_EDITOR_NFC_MODE_TOGGLE,
        ),
        Triple(
            NfcTriggerMode.TIMED_SESSION,
            R.string.trigger_nfc_mode_timed,
            ProfilesTestTags.TRIGGER_EDITOR_NFC_MODE_TIMED,
        ),
        Triple(
            NfcTriggerMode.AUTO_LOCK,
            R.string.trigger_nfc_mode_auto_lock,
            ProfilesTestTags.TRIGGER_EDITOR_NFC_MODE_AUTO_LOCK,
        ),
    )

    if (LocalDensity.current.fontScale >= 1.25f) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            options.forEach { (mode, labelRes, tag) ->
                val isSelected = nfcMode == mode
                FilterChip(
                    selected = isSelected,
                    onClick = { onNfcModeChange(mode) },
                    label = {
                        Text(
                            text = stringResource(labelRes),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag(tag),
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
    } else {
        val segmentedColors = triggerEditorSegmentedButtonColors()
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            options.forEachIndexed { index, (mode, labelRes, tag) ->
                val isSelected = nfcMode == mode
                SegmentedButton(
                    selected = isSelected,
                    onClick = { onNfcModeChange(mode) },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                    colors = segmentedColors,
                    icon = {},
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag(tag),
                ) {
                    Text(
                        text = stringResource(labelRes),
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NfcAutoLockEditorFields(
    autoLockDays: Set<DayOfWeek>,
    onAutoLockDaysChange: (Set<DayOfWeek>) -> Unit,
    autoLockTime: TimeOfDay,
    onEditAutoLockTimeClick: () -> Unit,
    autoLockHasEndTime: Boolean,
    onAutoLockHasEndTimeChange: (Boolean) -> Unit,
    autoLockEndTime: TimeOfDay,
    onEditAutoLockEndTimeClick: () -> Unit,
    lockSettingsWhileActive: Boolean = true,
) {
    val currentLocale = LocalLocale.current.platformLocale

    Spacer(modifier = Modifier.height(16.dp))

    Text(
        text = stringResource(R.string.trigger_schedule_section_active_days),
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    Spacer(modifier = Modifier.height(8.dp))

    if (LocalDensity.current.fontScale >= 1.25f) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            DayOfWeek.entries.forEach { day ->
                val isSelected = day in autoLockDays
                FilterChip(
                    selected = isSelected,
                    onClick = {
                        onAutoLockDaysChange(
                            if (isSelected) autoLockDays - day else autoLockDays + day,
                        )
                    },
                    label = {
                        Text(
                            text = day.shortName(currentLocale),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        )
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag(ProfilesTestTags.triggerEditorNfcAutoLockDay(day)),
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
    } else {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            DayOfWeek.entries.forEach { day ->
                val isSelected = day in autoLockDays
                Surface(
                    shape = RoundedCornerShape(4.dp),
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.surface
                    },
                    border = BorderStroke(
                        1.dp,
                        if (isSelected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.outlineVariant
                        },
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag(ProfilesTestTags.triggerEditorNfcAutoLockDay(day))
                        .toggleable(
                            value = isSelected,
                            role = Role.Checkbox,
                            onValueChange = {
                                onAutoLockDaysChange(
                                    if (isSelected) autoLockDays - day else autoLockDays + day,
                                )
                            },
                        ),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = day.narrowName(currentLocale),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.onPrimary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                }
            }
        }
    }

    Spacer(modifier = Modifier.height(12.dp))

    ListItem(
        leadingContent = {
            Icon(
                imageVector = DryToastIcons.Schedule,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        headlineContent = { Text(stringResource(R.string.trigger_nfc_auto_lock_time)) },
        trailingContent = {
            Text(
                text = autoLockTime.formatted(),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
            )
        },
        colors = ListItemDefaults.colors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(ProfilesTestTags.TRIGGER_EDITOR_NFC_AUTO_LOCK_TIME)
            .clickable(onClick = onEditAutoLockTimeClick),
    )

    Spacer(modifier = Modifier.height(8.dp))

    ListItem(
        headlineContent = { Text(stringResource(R.string.trigger_nfc_section_safety_unlock)) },
        supportingContent = {
            Text(
                text = stringResource(
                    if (!autoLockHasEndTime && lockSettingsWhileActive) {
                        R.string.trigger_nfc_safety_tag_only_warning
                    } else {
                        R.string.trigger_nfc_safety_tag_only
                    },
                ),
            )
        },
        trailingContent = {
            Switch(
                checked = autoLockHasEndTime,
                onCheckedChange = null,
            )
        },
        colors = ListItemDefaults.colors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(ProfilesTestTags.triggerEditorNfcAutoLockSafety(null))
            .toggleable(
                value = autoLockHasEndTime,
                role = Role.Switch,
                onValueChange = onAutoLockHasEndTimeChange,
            ),
    )

    if (autoLockHasEndTime) {
        val isOvernight = autoLockEndTime < autoLockTime
        val isSameAsStart = autoLockEndTime == autoLockTime
        ListItem(
            leadingContent = {
                Icon(
                    imageVector = DryToastIcons.Schedule,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            headlineContent = { Text(stringResource(R.string.trigger_nfc_auto_lock_end_time)) },
            supportingContent = when {
                isSameAsStart -> {
                    {
                        Text(
                            text = stringResource(R.string.trigger_nfc_scheduled_same_time_error),
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
                isOvernight -> {
                    {
                        Text(
                            text = stringResource(
                                R.string.trigger_schedule_ends_next_day_format,
                                autoLockEndTime.formatted(),
                            ),
                        )
                    }
                }
                else -> null
            },
            trailingContent = {
                Text(
                    text = autoLockEndTime.formatted(),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isSameAsStart) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                )
            },
            colors = ListItemDefaults.colors(
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag(ProfilesTestTags.TRIGGER_EDITOR_NFC_AUTO_LOCK_END_TIME)
                .clickable(onClick = onEditAutoLockEndTimeClick),
        )
    }
}

@Composable
internal fun NfcLockSettingsWhileActiveRow(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Spacer(modifier = Modifier.height(12.dp))

    ListItem(
        headlineContent = { Text(stringResource(R.string.trigger_nfc_lock_settings_title)) },
        supportingContent = { Text(stringResource(R.string.trigger_nfc_lock_settings_supporting)) },
        trailingContent = {
            Switch(
                checked = checked,
                onCheckedChange = null,
            )
        },
        colors = ListItemDefaults.colors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(ProfilesTestTags.TRIGGER_EDITOR_NFC_LOCK_SETTINGS_WHILE_ACTIVE)
            .toggleable(
                value = checked,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            ),
    )
}

internal data class BarcodeTriggerEditorBridge(
    val allowNfcHardware: Boolean = true,
    val allowCameraHardware: Boolean = false,
    val pendingRegistration: PendingDraftBarcodeRegistration? = null,
    val onConsumePendingRegistration: () -> Unit = {},
    val onOpenBarcodeScanner: (
        draftSessionId: String,
        seedBarcodeTagIds: Set<String>,
        draftBarcodeTags: List<RegisteredTag.Barcode>,
    ) -> Unit = { _, _, _ -> },
)

internal val LocalBarcodeTriggerEditorBridge = compositionLocalOf { BarcodeTriggerEditorBridge() }
