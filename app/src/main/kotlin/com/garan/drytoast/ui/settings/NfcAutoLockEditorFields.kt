package com.garan.drytoast.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.garan.drytoast.R
import com.garan.drytoast.core.model.DayOfWeek
import com.garan.drytoast.core.model.NfcTrigger
import com.garan.drytoast.core.model.NfcTriggerMode
import com.garan.drytoast.core.model.TimeOfDay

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
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            options.forEachIndexed { index, (mode, labelRes, tag) ->
                SegmentedButton(
                    selected = nfcMode == mode,
                    onClick = { onNfcModeChange(mode) },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                    icon = {},
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag(tag),
                ) {
                    Text(
                        text = stringResource(labelRes),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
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
    autoLockSafetyMinutes: Int?,
    onAutoLockSafetyMinutesChange: (Int?) -> Unit,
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

    Spacer(modifier = Modifier.height(16.dp))

    Text(
        text = stringResource(R.string.trigger_nfc_section_safety_unlock),
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    Spacer(modifier = Modifier.height(8.dp))

    val safetyOptions: List<Int?> = NfcTrigger.AUTO_LOCK_SAFETY_PRESETS_MINUTES + listOf<Int?>(null)
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        safetyOptions.forEach { presetMinutes ->
            val isSelected = autoLockSafetyMinutes == presetMinutes
            val chipLabel = if (presetMinutes == null) {
                stringResource(R.string.trigger_nfc_safety_tag_only)
            } else {
                NfcTrigger.formatDuration(presetMinutes)
            }
            FilterChip(
                selected = isSelected,
                onClick = { onAutoLockSafetyMinutesChange(presetMinutes) },
                label = {
                    Text(
                        text = chipLabel,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    )
                },
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag(ProfilesTestTags.triggerEditorNfcAutoLockSafety(presetMinutes)),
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

    Spacer(modifier = Modifier.height(6.dp))

    val safetySupporting = if (autoLockSafetyMinutes != null) {
        stringResource(
            R.string.trigger_nfc_safety_timed_supporting_format,
            NfcTrigger.formatDuration(autoLockSafetyMinutes),
        )
    } else {
        stringResource(R.string.trigger_nfc_safety_tag_only_warning)
    }
    Text(
        text = safetySupporting,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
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
