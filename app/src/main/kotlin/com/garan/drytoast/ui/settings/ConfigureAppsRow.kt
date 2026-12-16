package com.garan.drytoast.ui.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.garan.drytoast.R
import com.garan.drytoast.core.model.AppAssignment
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.FrictionChoice
import com.garan.drytoast.core.model.InstalledApp
import com.garan.drytoast.core.model.ProfileDefaultRule
import com.garan.drytoast.core.port.HapticEngine
import com.garan.drytoast.core.port.NoOpHapticEngine
import com.garan.drytoast.ui.motion.DryToastMotion

internal data class ConfigureAppDisplayItem(
    val app: InstalledApp,
    val isInstalled: Boolean,
    val effectiveAssignment: AppAssignment?,
    val supersededComponents: Set<ComponentKey> = emptySet(),
)

internal fun buildConfigureAppDisplayItems(
    availableApps: List<InstalledApp>,
    assignments: Map<ComponentKey, AppAssignment>,
    isCustomProfile: Boolean,
    defaultDialerPackage: String = "",
): List<ConfigureAppDisplayItem> {
    if (assignments.isEmpty()) {
        val alreadySorted = availableApps.zipWithNext().all { (a, b) ->
            a.label.compareTo(b.label, ignoreCase = true) <= 0
        }
        val sortedInstalled = if (alreadySorted) {
            availableApps
        } else {
            availableApps.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.label })
        }
        return sortedInstalled.map { app ->
            ConfigureAppDisplayItem(
                app = app,
                isInstalled = true,
                effectiveAssignment = null,
            )
        }
    }

    val installedComponentSet = availableApps.mapTo(hashSetOf()) { it.component }
    val installedPkgUsers = availableApps.mapTo(hashSetOf()) {
        it.component.packageName to it.component.userSerial
    }

    val orphanedByInstalledPkgUser =
        LinkedHashMap<Pair<String, Long>, MutableList<Map.Entry<ComponentKey, AppAssignment>>>()
    val uninstalledByPkgUser = LinkedHashMap<Pair<String, Long>, MutableList<Map.Entry<ComponentKey, AppAssignment>>>()

    for (entry in assignments.entries) {
        if (defaultDialerPackage.isNotBlank() && entry.key.packageName == defaultDialerPackage) continue
        if (entry.key in installedComponentSet) continue
        val pkgUser = entry.key.packageName to entry.key.userSerial
        if (pkgUser in installedPkgUsers) {
            orphanedByInstalledPkgUser.getOrPut(pkgUser) { mutableListOf() }.add(entry)
        } else {
            uninstalledByPkgUser.getOrPut(pkgUser) { mutableListOf() }.add(entry)
        }
    }

    val combined = ArrayList<ConfigureAppDisplayItem>(availableApps.size + uninstalledByPkgUser.size)
    for (app in availableApps) {
        val pkgUser = app.component.packageName to app.component.userSerial
        val orphaned = orphanedByInstalledPkgUser[pkgUser].orEmpty()
        val effective = assignments[app.component] ?: orphaned.firstOrNull()?.value
        val superseded = if (orphaned.isEmpty()) {
            emptySet()
        } else {
            orphaned.mapTo(linkedSetOf()) { it.key }
        }
        combined.add(
            ConfigureAppDisplayItem(
                app = app,
                isInstalled = true,
                effectiveAssignment = effective,
                supersededComponents = superseded,
            ),
        )
    }

    for ((_, entries) in uninstalledByPkgUser) {
        val primary = entries.firstOrNull { isCustomProfile || it.value !is AppAssignment.Standard } ?: continue
        val extraStale = if (entries.size > 1) {
            entries.mapNotNullTo(linkedSetOf()) { if (it.key != primary.key) it.key else null }
        } else {
            emptySet()
        }
        combined.add(
            ConfigureAppDisplayItem(
                app = InstalledApp(component = primary.key, label = primary.key.packageName),
                isInstalled = false,
                effectiveAssignment = primary.value,
                supersededComponents = extraStale,
            ),
        )
    }

    combined.sortWith(
        compareBy<ConfigureAppDisplayItem, String>(String.CASE_INSENSITIVE_ORDER) { it.app.label }
            .thenBy { it.app.component.id },
    )
    return combined
}

/**
 * Single app row in the unified alphabetical list.
 *
 * In Base Profile mode (`isCustomProfile == false`), renders a single-row layout with the app name on the
 * start and the 3-state [DryToastMultiStateToggle] on the end.
 *
 * In Custom Profile mode (`isCustomProfile == true`), stacks the full-width app name above the 4-state
 * [DryToastProfileOverrideToggle] so app names are never crushed or truncated on narrow displays.
 */
@Composable
internal fun UnifiedAppRow(
    app: InstalledApp,
    assignment: AppAssignment?,
    defaultFriction: FrictionChoice,
    isExpanded: Boolean,
    onToggleExpand: () -> Unit,
    onSelectToggle: (BaseToggleState) -> Unit,
    onUpdateGuardedAssignment: (AppAssignment.Guarded) -> Unit,
    hapticEngine: HapticEngine,
    modifier: Modifier = Modifier,
    isInstalled: Boolean = true,
    isCustomProfile: Boolean = false,
    onSelectOverrideToggle: (BaseToggleState?) -> Unit = {},
) {
    val currentToggleState = when (assignment) {
        is AppAssignment.Blocked -> BaseToggleState.BLOCK
        is AppAssignment.Guarded -> BaseToggleState.GUARD
        else -> BaseToggleState.ALLOW
    }

    val guardedSubtitle = if (assignment is AppAssignment.Guarded) {
        val effectiveFriction = assignment.frictionOverride ?: defaultFriction
        val frictionLabel = frictionChoiceLabel(effectiveFriction)
        if (assignment.frictionOverride != null) {
            stringResource(R.string.guarded_subtitle_override_format, frictionLabel)
        } else {
            stringResource(R.string.guarded_subtitle_default_format, frictionLabel)
        }
    } else {
        null
    }

    val supportingSubtitle = when {
        !isInstalled && guardedSubtitle != null ->
            stringResource(R.string.app_not_installed_with_detail_format, guardedSubtitle)
        !isInstalled ->
            stringResource(R.string.app_not_installed)
        else ->
            guardedSubtitle
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("configure_app_row_${app.component.id}")
            .clickable(
                enabled = assignment is AppAssignment.Guarded,
                onClick = onToggleExpand,
            ),
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val density = LocalDensity.current
            val stackCompactAccessibilityRow =
                !isCustomProfile &&
                    maxWidth < 520.dp &&
                    density.fontScale >= 1.3f
            val inlineToggleWidth = maxOf(
                168.dp,
                with(density) { (MaterialTheme.typography.labelSmall.fontSize.toDp() * 15.2f) },
            ).coerceAtMost(maxWidth * 0.52f)

            if (isCustomProfile) {
                val stackCustomProfileSubtitle = maxWidth < 520.dp && density.fontScale >= 1.3f
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    if (stackCustomProfileSubtitle) {
                        Text(
                            text = app.label,
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (currentToggleState == BaseToggleState.BLOCK) {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (supportingSubtitle != null) {
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = supportingSubtitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = app.label,
                                style = MaterialTheme.typography.bodyLarge,
                                color = if (currentToggleState == BaseToggleState.BLOCK) {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )

                            if (supportingSubtitle != null) {
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = supportingSubtitle,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(4.dp))

                    DryToastProfileOverrideToggle(
                        overrideState = when (assignment) {
                            is AppAssignment.Standard -> BaseToggleState.ALLOW
                            is AppAssignment.Guarded -> BaseToggleState.GUARD
                            is AppAssignment.Blocked -> BaseToggleState.BLOCK
                            null -> null
                        },
                        onOverrideChange = onSelectOverrideToggle,
                        modifier = Modifier.fillMaxWidth(),
                        hapticEngine = hapticEngine,
                    )
                }
            } else if (stackCompactAccessibilityRow) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                ) {
                    Text(
                        text = app.label,
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (currentToggleState == BaseToggleState.BLOCK) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (supportingSubtitle != null) {
                        Text(
                            text = supportingSubtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    DryToastMultiStateToggle(
                        options = BaseToggleState.entries,
                        selected = currentToggleState,
                        onSelect = onSelectToggle,
                        label = { stringResource(it.labelRes) },
                        modifier = Modifier.fillMaxWidth(),
                        hapticEngine = hapticEngine,
                        isResistanceState = { it == BaseToggleState.BLOCK },
                    )
                }
            } else {
                ListItem(
                    headlineContent = {
                        Text(
                            text = app.label,
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (currentToggleState == BaseToggleState.BLOCK) {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    supportingContent = supportingSubtitle?.let { subtitle ->
                        {
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                    trailingContent = {
                        DryToastMultiStateToggle(
                            options = BaseToggleState.entries,
                            selected = currentToggleState,
                            onSelect = onSelectToggle,
                            label = { stringResource(it.labelRes) },
                            modifier = Modifier.width(inlineToggleWidth),
                            hapticEngine = hapticEngine,
                            isResistanceState = { it == BaseToggleState.BLOCK },
                        )
                    },
                )
            }
        }

        // Expandable Friction Override Section for Guarded Apps
        AnimatedVisibility(
            visible = isExpanded && assignment is AppAssignment.Guarded,
            enter = expandVertically(
                animationSpec = DryToastMotion.opticalTween(DryToastMotion.SHUTTER_OPEN_DURATION_MS),
            ) + fadeIn(),
            exit = shrinkVertically(
                animationSpec = DryToastMotion.opticalTween(DryToastMotion.SHUTTER_CLOSE_DURATION_MS),
            ) + fadeOut(),
        ) {
            if (assignment is AppAssignment.Guarded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                        .padding(vertical = 4.dp),
                ) {
                    val hasOverride = assignment.frictionOverride != null
                    ListItem(
                        headlineContent = {
                            Text(
                                text = stringResource(R.string.setting_override_friction),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        },
                        trailingContent = {
                            Switch(
                                checked = hasOverride,
                                onCheckedChange = null,
                            )
                        },
                        colors = ListItemDefaults.colors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .toggleable(
                                value = hasOverride,
                                role = Role.Switch,
                                onValueChange = { checked ->
                                    if (checked) {
                                        onUpdateGuardedAssignment(assignment.copy(frictionOverride = defaultFriction))
                                    } else {
                                        onUpdateGuardedAssignment(assignment.copy(frictionOverride = null))
                                    }
                                },
                            ),
                    )

                    if (hasOverride) {
                        val activeChoice = assignment.frictionOverride ?: defaultFriction
                        Column(modifier = Modifier.selectableGroup()) {
                            FrictionRadioOption(
                                title = stringResource(R.string.friction_typed_intention),
                                selected = activeChoice == FrictionChoice.TYPED_INTENTION,
                                onSelect = {
                                    onUpdateGuardedAssignment(
                                        assignment.copy(frictionOverride = FrictionChoice.TYPED_INTENTION),
                                    )
                                },
                                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            )
                            FrictionRadioOption(
                                title = stringResource(R.string.friction_drag_sort),
                                selected = activeChoice == FrictionChoice.DRAG_SORT,
                                onSelect = {
                                    onUpdateGuardedAssignment(
                                        assignment.copy(frictionOverride = FrictionChoice.DRAG_SORT),
                                    )
                                },
                                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            )
                            FrictionRadioOption(
                                title = stringResource(R.string.friction_caret_tracing),
                                selected = activeChoice == FrictionChoice.CARET_TRACING,
                                onSelect = {
                                    onUpdateGuardedAssignment(
                                        assignment.copy(frictionOverride = FrictionChoice.CARET_TRACING),
                                    )
                                },
                                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            )
                            FrictionRadioOption(
                                title = stringResource(R.string.friction_random),
                                selected = activeChoice == FrictionChoice.RANDOM,
                                onSelect = {
                                    onUpdateGuardedAssignment(
                                        assignment.copy(frictionOverride = FrictionChoice.RANDOM),
                                    )
                                },
                                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            )
                        }
                    }
                }
            }
        }

        HorizontalDivider(
            color = MaterialTheme.colorScheme.outlineVariant,
            thickness = 0.5.dp,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
    }
}

@Composable
internal fun ProfileDefaultRuleHeader(
    selectedRule: ProfileDefaultRule,
    onSelectRule: (ProfileDefaultRule) -> Unit,
    hapticEngine: HapticEngine = NoOpHapticEngine,
) {
    val options = remember { ProfileDefaultRule.entries }
    val fallthroughLabel = stringResource(R.string.profile_default_rule_fallthrough)
    val allowAllLabel = stringResource(R.string.profile_default_rule_allow_all)
    val guardAllLabel = stringResource(R.string.profile_default_rule_guard_all)
    val blockAllLabel = stringResource(R.string.profile_default_rule_block_all)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(horizontal = 20.dp, vertical = 14.dp),
    ) {
        Text(
            text = stringResource(R.string.profile_default_rule_header),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(10.dp))
        DryToastMultiStateToggle(
            options = options,
            selected = selectedRule,
            onSelect = onSelectRule,
            label = { rule ->
                when (rule) {
                    ProfileDefaultRule.FALLTHROUGH -> fallthroughLabel
                    ProfileDefaultRule.ALLOW_ALL -> allowAllLabel
                    ProfileDefaultRule.GUARD_ALL -> guardAllLabel
                    ProfileDefaultRule.BLOCK_ALL -> blockAllLabel
                }
            },
            hapticEngine = hapticEngine,
            height = 48.dp,
            maxLines = 2,
            optionTestTag = { rule -> "profile_default_rule_${rule.name}" },
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(modifier = Modifier.height(8.dp))
        val descriptionRes = when (selectedRule) {
            ProfileDefaultRule.FALLTHROUGH -> R.string.profile_default_rule_fallthrough_desc
            ProfileDefaultRule.ALLOW_ALL -> R.string.profile_default_rule_allow_all_desc
            ProfileDefaultRule.GUARD_ALL -> R.string.profile_default_rule_guard_all_desc
            ProfileDefaultRule.BLOCK_ALL -> R.string.profile_default_rule_block_all_desc
        }
        Text(
            text = stringResource(descriptionRes),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag("profile_default_rule_description"),
        )
    }
    HorizontalDivider(
        color = MaterialTheme.colorScheme.outlineVariant,
        thickness = 1.dp,
    )
}
