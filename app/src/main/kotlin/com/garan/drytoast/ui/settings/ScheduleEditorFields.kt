package com.garan.drytoast.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import com.garan.drytoast.core.model.ScheduleTrigger
import com.garan.drytoast.core.model.TimeWindow
import com.garan.drytoast.core.port.HapticEngine

internal fun buildDraftScheduleTrigger(
    selectedDays: Set<DayOfWeek>,
    sameScheduleEveryDay: Boolean,
    uniformAllDay: Boolean,
    uniformWindow: TimeWindow,
    perDayAllDayDays: Set<DayOfWeek>,
    perDayWindows: Map<DayOfWeek, TimeWindow>,
): ScheduleTrigger {
    val dailyMap = selectedDays.associateWith { day ->
        if (sameScheduleEveryDay) {
            if (uniformAllDay) TimeWindow.ALL_DAY else uniformWindow
        } else if (day in perDayAllDayDays) {
            TimeWindow.ALL_DAY
        } else {
            perDayWindows[day] ?: uniformWindow
        }
    }
    return ScheduleTrigger(
        dailyWindows = dailyMap,
        sameScheduleEveryDay = sameScheduleEveryDay,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ScheduleEditorFields(
    selectedDays: Set<DayOfWeek>,
    onSelectedDaysChange: (Set<DayOfWeek>) -> Unit,
    sameScheduleEveryDay: Boolean,
    onSameScheduleEveryDayChange: (Boolean) -> Unit,
    uniformAllDay: Boolean,
    onUniformAllDayChange: (Boolean) -> Unit,
    uniformWindow: TimeWindow,
    perDayAllDayDays: Set<DayOfWeek>,
    onPerDayAllDayDaysChange: (Set<DayOfWeek>) -> Unit,
    perDayWindows: Map<DayOfWeek, TimeWindow>,
    onSelectTimeEdit: (TimeEditTarget) -> Unit,
    hapticEngine: HapticEngine,
) {
    val currentLocale = LocalLocale.current.platformLocale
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
                val isSelected = day in selectedDays
                FilterChip(
                    selected = isSelected,
                    onClick = {
                        hapticEngine.rotaryDetent()
                        onSelectedDaysChange(
                            if (isSelected) selectedDays - day else selectedDays + day,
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
                        .testTag(ProfilesTestTags.triggerEditorScheduleDay(day)),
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
                val isSelected = day in selectedDays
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
                        .testTag(ProfilesTestTags.triggerEditorScheduleDay(day))
                        .toggleable(
                            value = isSelected,
                            role = Role.Checkbox,
                            onValueChange = {
                                hapticEngine.rotaryDetent()
                                onSelectedDaysChange(
                                    if (isSelected) selectedDays - day else selectedDays + day,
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
        headlineContent = { Text(stringResource(R.string.trigger_schedule_same_every_day)) },
        supportingContent = { Text(stringResource(R.string.trigger_schedule_same_every_day_supporting)) },
        trailingContent = {
            Switch(
                checked = sameScheduleEveryDay,
                onCheckedChange = null,
            )
        },
        colors = ListItemDefaults.colors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(ProfilesTestTags.TRIGGER_EDITOR_SCHEDULE_SAME_EVERY_DAY)
            .toggleable(
                value = sameScheduleEveryDay,
                role = Role.Switch,
                onValueChange = { useUniform ->
                    hapticEngine.rotaryDetent()
                    onSameScheduleEveryDayChange(useUniform)
                },
            ),
    )

    HorizontalDivider(
        color = MaterialTheme.colorScheme.outlineVariant,
        thickness = 1.dp,
    )

    if (sameScheduleEveryDay) {
        ListItem(
            headlineContent = { Text(stringResource(R.string.trigger_schedule_all_day)) },
            supportingContent = { Text(stringResource(R.string.trigger_schedule_all_day_supporting)) },
            trailingContent = {
                Switch(
                    checked = uniformAllDay,
                    onCheckedChange = null,
                )
            },
            colors = ListItemDefaults.colors(
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag(ProfilesTestTags.TRIGGER_EDITOR_SCHEDULE_ALL_DAY)
                .toggleable(
                    value = uniformAllDay,
                    role = Role.Switch,
                    onValueChange = { enabled ->
                        hapticEngine.rotaryDetent()
                        onUniformAllDayChange(enabled)
                    },
                ),
        )

        if (!uniformAllDay) {
            val startFormatted = uniformWindow.startTime.formatted()
            val endFormatted = uniformWindow.endTime.formatted()
            val hasZeroDuration = uniformWindow.startTime == uniformWindow.endTime

            ListItem(
                leadingContent = {
                    Icon(
                        imageVector = DryToastIcons.Schedule,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                headlineContent = { Text(stringResource(R.string.trigger_schedule_start_time)) },
                trailingContent = {
                    Text(
                        text = startFormatted,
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
                    .testTag(ProfilesTestTags.TRIGGER_EDITOR_SCHEDULE_START_TIME)
                    .clickable { onSelectTimeEdit(TimeEditTarget.UniformStart) },
            )

            ListItem(
                leadingContent = {
                    Icon(
                        imageVector = DryToastIcons.Schedule,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                headlineContent = { Text(stringResource(R.string.trigger_schedule_end_time)) },
                supportingContent = when {
                    hasZeroDuration -> {
                        {
                            Text(
                                text = stringResource(R.string.trigger_schedule_zero_duration_error),
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.testTag(
                                    ProfilesTestTags.TRIGGER_EDITOR_SCHEDULE_ZERO_DURATION_ERROR,
                                ),
                            )
                        }
                    }
                    uniformWindow.isOvernight -> {
                        { Text(stringResource(R.string.trigger_schedule_ends_next_day_format, endFormatted)) }
                    }
                    else -> null
                },
                trailingContent = {
                    Text(
                        text = endFormatted,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (hasZeroDuration) {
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
                    .testTag(ProfilesTestTags.TRIGGER_EDITOR_SCHEDULE_END_TIME)
                    .clickable { onSelectTimeEdit(TimeEditTarget.UniformEnd) },
            )
        }
    } else {
        val orderedSelectedDays = DayOfWeek.entries.filter { it in selectedDays }
        if (orderedSelectedDays.isEmpty()) {
            Text(
                text = stringResource(R.string.trigger_schedule_select_day_prompt),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 16.dp),
            )
        } else {
            orderedSelectedDays.forEachIndexed { index, day ->
                val isDayAllDay = day in perDayAllDayDays
                val dayWindow = perDayWindows[day] ?: uniformWindow
                val hasZeroDuration = !isDayAllDay && dayWindow.startTime == dayWindow.endTime
                val nextDayShort = day.nextDay().shortName(currentLocale)
                val dayShort = day.shortName(currentLocale)

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = day.displayName(currentLocale),
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(end = 8.dp),
                        )
                        FilterChip(
                            selected = isDayAllDay,
                            onClick = {
                                hapticEngine.rotaryDetent()
                                onPerDayAllDayDaysChange(
                                    if (isDayAllDay) perDayAllDayDays - day else perDayAllDayDays + day,
                                )
                            },
                            label = {
                                Text(
                                    text = stringResource(R.string.trigger_schedule_all_day),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (isDayAllDay) FontWeight.Bold else FontWeight.Medium,
                                )
                            },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag(ProfilesTestTags.triggerEditorScheduleDayAllDay(day)),
                            shape = RoundedCornerShape(4.dp),
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = MaterialTheme.colorScheme.surface,
                                labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                selectedContainerColor = MaterialTheme.colorScheme.primary,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = isDayAllDay,
                                borderColor = MaterialTheme.colorScheme.outlineVariant,
                                selectedBorderColor = MaterialTheme.colorScheme.primary,
                            ),
                        )
                    }

                    if (!isDayAllDay) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
                                onClick = { onSelectTimeEdit(TimeEditTarget.DayStart(day)) },
                                shape = RoundedCornerShape(4.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag(ProfilesTestTags.triggerEditorScheduleDayStart(day)),
                            ) {
                                Text(
                                    text = dayWindow.startTime.formatted(),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }

                            Text(
                                text = "–",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )

                            OutlinedButton(
                                onClick = { onSelectTimeEdit(TimeEditTarget.DayEnd(day)) },
                                shape = RoundedCornerShape(4.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag(ProfilesTestTags.triggerEditorScheduleDayEnd(day)),
                            ) {
                                Text(
                                    text = dayWindow.endTime.formatted(),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (hasZeroDuration) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.primary
                                    },
                                )
                            }
                        }
                    }

                    if (hasZeroDuration) {
                        Text(
                            text = stringResource(R.string.trigger_schedule_zero_duration_error),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.testTag(
                                ProfilesTestTags.TRIGGER_EDITOR_SCHEDULE_ZERO_DURATION_ERROR,
                            ),
                        )
                    } else if (!isDayAllDay && dayWindow.isOvernight) {
                        Text(
                            text = stringResource(
                                R.string.trigger_schedule_per_day_overnight_format,
                                dayWindow.startTime.formatted(),
                                dayShort,
                                dayWindow.endTime.formatted(),
                                nextDayShort,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }

                if (index < orderedSelectedDays.lastIndex) {
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant,
                        thickness = 0.5.dp,
                    )
                }
            }
        }
    }
}
