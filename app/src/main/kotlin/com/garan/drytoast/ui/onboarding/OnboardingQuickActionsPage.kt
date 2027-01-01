package com.garan.drytoast.ui.onboarding

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import com.garan.drytoast.R
import com.garan.drytoast.core.model.BaseProfileSettings
import com.garan.drytoast.core.model.InstalledApp
import com.garan.drytoast.core.onboarding.OnboardingEssentialSuggester
import com.garan.drytoast.core.port.HapticEngine
import com.garan.drytoast.ui.settings.DryToastIcons
import kotlinx.collections.immutable.ImmutableList

@Composable
internal fun OnboardingQuickActionsPage(
    availableApps: ImmutableList<InstalledApp>,
    selectedQuickActions: ImmutableList<InstalledApp>,
    dialerPackageName: String?,
    hapticEngine: HapticEngine,
    onQuickActionsChanged: (List<InstalledApp>) -> Unit,
    modifier: Modifier = Modifier,
) {
    val isCompactHeight = LocalConfiguration.current.screenHeightDp < 440
    val latestSelectedQuickActions by rememberUpdatedState(selectedQuickActions)
    val latestOnQuickActionsChanged by rememberUpdatedState(onQuickActionsChanged)
    var filterQuery by rememberSaveable { mutableStateOf(String()) }

    val partitioned = remember(availableApps, dialerPackageName) {
        OnboardingEssentialSuggester.suggest(
            installedApps = availableApps,
            dialerPackageName = dialerPackageName,
        )
    }

    val slotByKey = remember(selectedQuickActions) {
        buildMap(selectedQuickActions.size) {
            selectedQuickActions.forEachIndexed { index, app ->
                put(app.quickActionKey, index + 1)
            }
        }
    }

    val suggestedApps = partitioned.suggested
    val suggestedKeys = remember(suggestedApps) {
        suggestedApps.mapTo(HashSet(suggestedApps.size)) { it.quickActionKey }
    }

    // Include any pre-selected apps that were not in the automatic suggested bucket so they can always be toggled
    val allOtherApps = remember(partitioned.remaining, selectedQuickActions, suggestedKeys) {
        val remainingKeys = partitioned.remaining.mapTo(HashSet(partitioned.remaining.size)) { it.quickActionKey }
        val extraSelected = selectedQuickActions.filter { app ->
            app.quickActionKey !in suggestedKeys && app.quickActionKey !in remainingKeys
        }
        (extraSelected + partitioned.remaining).sortedBy { it.label.lowercase() }
    }

    val trimmedFilter = filterQuery.trim()
    val filteredMatches = remember(trimmedFilter, suggestedApps, allOtherApps) {
        if (trimmedFilter.isEmpty()) {
            emptyList()
        } else {
            (suggestedApps + allOtherApps)
                .filter { it.label.contains(trimmedFilter, ignoreCase = true) }
                .sortedBy { it.label.lowercase() }
        }
    }

    fun toggleCandidate(candidate: InstalledApp) {
        val liveSelected = latestSelectedQuickActions
        val existingIndex = liveSelected.indexOfFirst { it.quickActionKey == candidate.quickActionKey }
        if (existingIndex >= 0) {
            hapticEngine.rotaryDetent()
            val updated = liveSelected.filterNot { it.quickActionKey == candidate.quickActionKey }
            latestOnQuickActionsChanged(updated)
        } else if (liveSelected.size < BaseProfileSettings.MAX_QUICK_ACTIONS) {
            hapticEngine.targetSnap()
            latestOnQuickActionsChanged(liveSelected + candidate)
        } else {
            hapticEngine.resistanceDetent()
        }
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = ONBOARDING_CEREMONIAL_MAX_WIDTH)
                .fillMaxSize()
                .imePadding()
                .testTag(OnboardingTestTags.PAGE_CONTENT)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = if (isCompactHeight) 16.dp else 24.dp),
        ) {
            Text(
                text = stringResource(R.string.onboarding_quick_start_step2_eyebrow),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.onboarding_step4_title),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Text(
                    text = stringResource(R.string.onboarding_step4_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = stringResource(
                        R.string.onboarding_step4_counter_format,
                        selectedQuickActions.size,
                        BaseProfileSettings.MAX_QUICK_ACTIONS,
                    ),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.testTag(OnboardingTestTags.QUICK_ACTIONS_COUNTER),
                )
            }

            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.onboarding_step2_dialer_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(modifier = Modifier.height(if (isCompactHeight) 10.dp else 14.dp))

            OnboardingHairlineFilterField(
                query = filterQuery,
                onQueryChange = { filterQuery = it },
                onClear = { filterQuery = String() },
            )

            Spacer(modifier = Modifier.height(12.dp))

            if (trimmedFilter.isNotEmpty()) {
                if (filteredMatches.isEmpty()) {
                    Text(
                        text = stringResource(R.string.onboarding_step4_empty_apps),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 16.dp),
                    )
                } else {
                    filteredMatches.forEach { app ->
                        OnboardingQuickActionCandidateRow(
                            app = app,
                            assignedSlot = slotByKey[app.quickActionKey],
                            onToggle = { toggleCandidate(app) },
                        )
                    }
                }
            } else {
                if (suggestedApps.isNotEmpty()) {
                    OnboardingQuickActionSectionLabel(
                        title = stringResource(R.string.onboarding_step4_section_suggested),
                    )
                    suggestedApps.forEach { app ->
                        OnboardingQuickActionCandidateRow(
                            app = app,
                            assignedSlot = slotByKey[app.quickActionKey],
                            onToggle = { toggleCandidate(app) },
                        )
                    }
                }

                if (allOtherApps.isNotEmpty()) {
                    if (suggestedApps.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(12.dp))
                    }
                    OnboardingQuickActionSectionLabel(
                        title = stringResource(R.string.onboarding_step4_section_all_apps),
                    )
                    allOtherApps.forEach { app ->
                        OnboardingQuickActionCandidateRow(
                            app = app,
                            assignedSlot = slotByKey[app.quickActionKey],
                            onToggle = { toggleCandidate(app) },
                        )
                    }
                } else if (suggestedApps.isEmpty()) {
                    Text(
                        text = stringResource(R.string.onboarding_step4_empty_apps),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 16.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun OnboardingHairlineFilterField(query: String, onQueryChange: (String) -> Unit, onClear: () -> Unit) {
    val baseBodyLarge = MaterialTheme.typography.bodyLarge
    val inputStyle = remember(baseBodyLarge) {
        baseBodyLarge.copy(textDirection = TextDirection.ContentOrLtr)
    }
    val placeholderStyle = remember(baseBodyLarge) {
        baseBodyLarge.copy(textDirection = TextDirection.Content)
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                textStyle = inputStyle.copy(color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                modifier = Modifier
                    .weight(1f)
                    .testTag(OnboardingTestTags.QUICK_ACTIONS_FILTER_INPUT),
                decorationBox = { innerTextField ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (query.isEmpty()) {
                            Text(
                                text = stringResource(R.string.onboarding_step4_filter_placeholder),
                                style = placeholderStyle,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        innerTextField()
                    }
                },
            )
            if (query.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .clickable(onClick = onClear),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = DryToastIcons.Close,
                        contentDescription = stringResource(R.string.cd_delete),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
        HorizontalDivider(
            color = MaterialTheme.colorScheme.outlineVariant,
            thickness = 1.dp,
        )
    }
}

@Composable
private fun OnboardingQuickActionSectionLabel(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 6.dp, bottom = 6.dp),
    )
}

@Composable
private fun OnboardingQuickActionCandidateRow(app: InstalledApp, assignedSlot: Int?, onToggle: () -> Unit) {
    val isSelected = assignedSlot != null
    val slotText = if (assignedSlot != null) {
        stringResource(R.string.onboarding_step4_slot_format, assignedSlot)
    } else {
        stringResource(R.string.onboarding_step4_slot_unassigned)
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 52.dp)
                .toggleable(
                    value = isSelected,
                    role = Role.Checkbox,
                    onValueChange = { onToggle() },
                )
                .padding(vertical = 10.dp)
                .testTag(OnboardingTestTags.quickActionCandidate(app.quickActionKey)),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = slotText,
                style = MaterialTheme.typography.labelLarge,
                color = if (isSelected) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.outlineVariant
                },
                modifier = Modifier.widthIn(min = 32.dp),
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = app.label,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (isSelected) FontWeight.Medium else FontWeight.Normal,
                color = if (isSelected) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.weight(1f),
            )
            if (isSelected) {
                Spacer(modifier = Modifier.width(12.dp))
                Icon(
                    imageVector = DryToastIcons.Check,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        HorizontalDivider(
            color = MaterialTheme.colorScheme.outlineVariant,
            thickness = 1.dp,
        )
    }
}
