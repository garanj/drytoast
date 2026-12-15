package com.garan.drytoast.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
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
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.garan.drytoast.R
import com.garan.drytoast.core.model.BaseProfileSettings
import com.garan.drytoast.core.model.FrictionChoice
import com.garan.drytoast.core.model.InstalledApp
import com.garan.drytoast.core.model.ThemeMode

@Composable
internal fun SettingsSectionHeader(title: String, modifier: Modifier = Modifier) {
    Text(
        text = title.uppercase(),
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 4.dp),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SettingsThemeModeSelector(
    selectedMode: ThemeMode,
    onSelectMode: (ThemeMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val options = ThemeMode.entries
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .testTag(SettingsTestTags.THEME_MODE_SELECTOR),
    ) {
        Text(
            text = stringResource(R.string.setting_theme),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(bottom = 10.dp),
        )
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            options.forEachIndexed { index, mode ->
                val labelRes = when (mode) {
                    ThemeMode.DARK -> R.string.theme_mode_dark
                    ThemeMode.LIGHT -> R.string.theme_mode_light
                    ThemeMode.SYSTEM -> R.string.theme_mode_system
                }
                val tag = when (mode) {
                    ThemeMode.DARK -> SettingsTestTags.THEME_MODE_DARK
                    ThemeMode.LIGHT -> SettingsTestTags.THEME_MODE_LIGHT
                    ThemeMode.SYSTEM -> SettingsTestTags.THEME_MODE_SYSTEM
                }
                SegmentedButton(
                    selected = selectedMode == mode,
                    onClick = {
                        if (selectedMode != mode) {
                            onSelectMode(mode)
                        }
                    },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag(tag),
                ) {
                    Text(
                        text = stringResource(labelRes),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
internal fun SettingsToggleItem(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    supportingText: String? = null,
) {
    ListItem(
        headlineContent = {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
            )
        },
        supportingContent = if (supportingText != null) {
            {
                Text(
                    text = supportingText,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        } else {
            null
        },
        trailingContent = {
            Switch(
                checked = checked,
                onCheckedChange = null,
            )
        },
        modifier = modifier
            .fillMaxWidth()
            .toggleable(
                value = checked,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            ),
    )
}

@Composable
internal fun SettingsMasterNavItem(
    headline: String,
    summary: String,
    isMasterPane: Boolean,
    isSelected: Boolean,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ListItem(
        headlineContent = {
            Text(
                text = headline,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
            )
        },
        supportingContent = {
            Text(
                text = summary,
                style = MaterialTheme.typography.bodySmall,
            )
        },
        trailingContent = {
            Icon(
                imageVector = DryToastIcons.ChevronRight,
                contentDescription = null,
                tint = if (isSelected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        },
        colors = ListItemDefaults.colors(
            containerColor = if (isSelected) {
                MaterialTheme.colorScheme.surfaceContainerHigh
            } else {
                MaterialTheme.colorScheme.background
            },
        ),
        modifier = modifier
            .fillMaxWidth()
            .semantics { if (isMasterPane) selected = isSelected }
            .testTag(testTag)
            .clickable(onClick = onClick),
    )
}

@Composable
internal fun SettingsChevronItem(
    headline: String,
    summary: String,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    dimHeadlineWhenDisabled: Boolean = false,
) {
    ListItem(
        headlineContent = {
            if (dimHeadlineWhenDisabled) {
                Text(
                    text = headline,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (enabled) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            } else {
                Text(
                    text = headline,
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
        },
        supportingContent = {
            Text(
                text = summary,
                style = MaterialTheme.typography.bodySmall,
            )
        },
        trailingContent = {
            Icon(
                imageVector = DryToastIcons.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        modifier = modifier
            .fillMaxWidth()
            .testTag(testTag)
            .clickable(enabled = enabled, onClick = onClick),
    )
}

@Composable
internal fun FrictionRadioOption(
    title: String,
    selected: Boolean,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surface,
) {
    ListItem(
        leadingContent = {
            RadioButton(
                selected = selected,
                onClick = null,
            )
        },
        headlineContent = {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                color = if (selected) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        },
        colors = ListItemDefaults.colors(containerColor = containerColor),
        modifier = modifier
            .fillMaxWidth()
            .selectable(
                selected = selected,
                role = Role.RadioButton,
                onClick = onSelect,
            ),
    )
}

@Composable
internal fun frictionChoiceLabel(choice: FrictionChoice): String = when (choice) {
    FrictionChoice.TYPED_INTENTION -> stringResource(R.string.friction_typed_intention)
    FrictionChoice.DRAG_SORT -> stringResource(R.string.friction_drag_sort)
    FrictionChoice.CARET_TRACING -> stringResource(R.string.friction_caret_tracing)
    FrictionChoice.RANDOM -> stringResource(R.string.friction_random)
}

@Composable
internal fun formatGuardedGraceOptionLabel(minutes: Int): String = when (minutes) {
    0 -> stringResource(R.string.guarded_grace_immediate)
    1 -> stringResource(R.string.guarded_grace_minutes_one)
    else -> stringResource(R.string.guarded_grace_minutes_format, minutes)
}

internal fun LazyListScope.settingsQuickActionsSection(
    quickActions: List<InstalledApp>,
    onRemoveQuickActionItem: (InstalledApp) -> Unit,
    onShowAddQuickActionSheet: () -> Unit,
    onMoveQuickActionUp: (InstalledApp) -> Unit = {},
    onMoveQuickActionDown: (InstalledApp) -> Unit = {},
) {
    item(key = "header_quick_actions") {
        SettingsSectionHeader(title = stringResource(R.string.section_quick_actions))
    }

    if (quickActions.isEmpty()) {
        item(key = "quick_actions_empty") {
            ListItem(
                headlineContent = {
                    Text(
                        text = stringResource(R.string.label_empty),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
            )
        }
    } else {
        val totalQuickActions = quickActions.size
        quickActions.forEachIndexed { index, quickApp ->
            item(key = "quick_action_${quickApp.quickActionKey}") {
                val slotFormatted = String.format(java.util.Locale.ROOT, "%02d", index + 1)
                val canMoveUp = index > 0
                val canMoveDown = index < totalQuickActions - 1

                ListItem(
                    leadingContent = {
                        Text(
                            text = slotFormatted,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                    headlineContent = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (quickApp.isShortcut) {
                                Icon(
                                    imageVector = DryToastIcons.ShortcutArrow,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                            }
                            Text(
                                text = quickApp.label,
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        }
                    },
                    supportingContent = if (quickApp.isShortcut) {
                        {
                            Text(
                                text = quickApp.parentAppLabel.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    } else {
                        null
                    },
                    trailingContent = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (totalQuickActions > 1) {
                                IconButton(
                                    onClick = { onMoveQuickActionUp(quickApp) },
                                    enabled = canMoveUp,
                                    modifier = Modifier
                                        .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                                        .testTag(SettingsTestTags.quickActionMoveUp(quickApp.quickActionKey)),
                                ) {
                                    Icon(
                                        imageVector = DryToastIcons.KeyboardArrowUp,
                                        contentDescription = stringResource(R.string.cd_move_quick_action_up),
                                        tint = if (canMoveUp) {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        } else {
                                            MaterialTheme.colorScheme.outlineVariant
                                        },
                                    )
                                }
                                IconButton(
                                    onClick = { onMoveQuickActionDown(quickApp) },
                                    enabled = canMoveDown,
                                    modifier = Modifier
                                        .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                                        .testTag(SettingsTestTags.quickActionMoveDown(quickApp.quickActionKey)),
                                ) {
                                    Icon(
                                        imageVector = DryToastIcons.KeyboardArrowDown,
                                        contentDescription = stringResource(R.string.cd_move_quick_action_down),
                                        tint = if (canMoveDown) {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        } else {
                                            MaterialTheme.colorScheme.outlineVariant
                                        },
                                    )
                                }
                            }
                            IconButton(
                                onClick = { onRemoveQuickActionItem(quickApp) },
                                modifier = Modifier
                                    .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                                    .testTag(SettingsTestTags.quickActionDelete(quickApp.quickActionKey)),
                            ) {
                                Icon(
                                    imageVector = DryToastIcons.Delete,
                                    contentDescription = stringResource(R.string.cd_delete),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    },
                )
            }
        }
    }

    if (quickActions.size < BaseProfileSettings.MAX_QUICK_ACTIONS) {
        item(key = "quick_action_add") {
            ListItem(
                leadingContent = {
                    Icon(
                        imageVector = DryToastIcons.Add,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                },
                headlineContent = {
                    Text(
                        text = stringResource(R.string.cd_add),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(SettingsTestTags.ADD_QUICK_ACTION)
                    .clickable(onClick = onShowAddQuickActionSheet),
            )
        }
    }

    item(key = "divider_1") {
        HorizontalDivider(
            color = MaterialTheme.colorScheme.outlineVariant,
            thickness = 1.dp,
            modifier = Modifier.padding(top = 8.dp),
        )
    }
}

internal fun LazyListScope.settingsBottomSections(
    currentFriction: FrictionChoice,
    isSettingsLocked: Boolean,
    onUpdateDefaultFriction: (FrictionChoice) -> Unit,
    onShowExportConfigSheet: () -> Unit,
    onRequestImport: () -> Unit,
    onOpenDocs: (String) -> Unit,
    onOpenSecondDeviceUrl: (String) -> Unit,
    onSendFeedback: () -> Unit,
    showRateOnPlay: Boolean = false,
    onRateOnPlay: () -> Unit = {},
) {
    // SECTION 4: DEFAULT FRICTION
    item(key = "header_default_friction") {
        SettingsSectionHeader(title = stringResource(R.string.label_default_friction))
    }

    item(key = "default_friction_group") {
        Column(modifier = Modifier.selectableGroup()) {
            FrictionRadioOption(
                title = stringResource(R.string.friction_typed_intention),
                selected = currentFriction == FrictionChoice.TYPED_INTENTION,
                onSelect = { onUpdateDefaultFriction(FrictionChoice.TYPED_INTENTION) },
            )
            FrictionRadioOption(
                title = stringResource(R.string.friction_drag_sort),
                selected = currentFriction == FrictionChoice.DRAG_SORT,
                onSelect = { onUpdateDefaultFriction(FrictionChoice.DRAG_SORT) },
            )
            FrictionRadioOption(
                title = stringResource(R.string.friction_caret_tracing),
                selected = currentFriction == FrictionChoice.CARET_TRACING,
                onSelect = { onUpdateDefaultFriction(FrictionChoice.CARET_TRACING) },
            )
            FrictionRadioOption(
                title = stringResource(R.string.friction_random),
                selected = currentFriction == FrictionChoice.RANDOM,
                onSelect = { onUpdateDefaultFriction(FrictionChoice.RANDOM) },
            )
        }
    }

    item(key = "divider_4") {
        HorizontalDivider(
            color = MaterialTheme.colorScheme.outlineVariant,
            thickness = 1.dp,
            modifier = Modifier.padding(top = 8.dp),
        )
    }

    // SECTION 5: BACKUP & RESTORE
    item(key = "header_backup_and_restore") {
        SettingsSectionHeader(title = stringResource(R.string.section_backup_and_restore))
    }

    item(key = "action_export_config") {
        SettingsChevronItem(
            headline = stringResource(R.string.setting_export_config_title),
            summary = stringResource(R.string.setting_export_config_summary),
            testTag = SettingsTestTags.EXPORT_CONFIG_ACTION,
            onClick = onShowExportConfigSheet,
        )
    }

    item(key = "action_import_config") {
        val importEnabled = !isSettingsLocked
        SettingsChevronItem(
            headline = stringResource(R.string.setting_import_config_title),
            summary = stringResource(
                if (importEnabled) {
                    R.string.setting_import_config_summary
                } else {
                    R.string.setting_import_config_locked_summary
                },
            ),
            testTag = SettingsTestTags.IMPORT_CONFIG_ACTION,
            enabled = importEnabled,
            dimHeadlineWhenDisabled = true,
            onClick = onRequestImport,
        )
    }

    item(key = "divider_5") {
        HorizontalDivider(
            color = MaterialTheme.colorScheme.outlineVariant,
            thickness = 1.dp,
            modifier = Modifier.padding(top = 8.dp),
        )
    }

    // SECTION 6: GUIDE & CONSOLE
    item(key = "header_guide_and_console") {
        SettingsSectionHeader(title = stringResource(R.string.section_guide_and_console))
    }

    item(key = "link_docs") {
        val docsUrl = stringResource(R.string.docs_website_url)
        SettingsChevronItem(
            headline = stringResource(R.string.setting_docs_title),
            summary = stringResource(R.string.setting_docs_summary),
            testTag = SettingsTestTags.DOCS_LINK_ROW,
            onClick = { onOpenDocs(docsUrl) },
        )
    }

    item(key = "link_console") {
        val consoleUrl = stringResource(R.string.console_website_url)
        SettingsChevronItem(
            headline = stringResource(R.string.setting_console_title),
            summary = stringResource(R.string.setting_console_summary),
            testTag = SettingsTestTags.CONSOLE_LINK_ROW,
            onClick = { onOpenSecondDeviceUrl(consoleUrl) },
        )
    }

    item(key = "action_feedback") {
        OutlinedButton(
            onClick = onSendFeedback,
            shape = RoundedCornerShape(2.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = 16.dp,
                    end = 16.dp,
                    top = 20.dp,
                    bottom = if (showRateOnPlay) 4.dp else 20.dp,
                )
                .testTag(SettingsTestTags.FEEDBACK_BUTTON),
        ) {
            Text(
                text = stringResource(R.string.action_feedback_is_a_gift),
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }

    if (showRateOnPlay) {
        item(key = "action_rate_on_play") {
            TextButton(
                onClick = onRateOnPlay,
                shape = RoundedCornerShape(2.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, bottom = 16.dp)
                    .heightIn(min = 48.dp)
                    .testTag(SettingsTestTags.RATE_ON_PLAY_BUTTON),
            ) {
                Text(
                    text = stringResource(R.string.action_rate_on_play),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
