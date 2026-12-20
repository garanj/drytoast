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
import androidx.compose.material3.Checkbox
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
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.InstalledApp
import com.garan.drytoast.core.onboarding.OnboardingDistractionSuggester
import com.garan.drytoast.core.port.HapticEngine
import com.garan.drytoast.ui.settings.DryToastIcons
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableSet

@Composable
internal fun OnboardingGuardDistractionsPage(
    availableApps: ImmutableList<InstalledApp>,
    gamePackageNames: ImmutableSet<String>,
    pinnedQuickActions: ImmutableList<InstalledApp>,
    selectedGuardedComponents: ImmutableSet<ComponentKey>,
    dialerPackageName: String?,
    hapticEngine: HapticEngine,
    onGuardedComponentsChanged: (Set<ComponentKey>) -> Unit,
    modifier: Modifier = Modifier,
) {
    val isCompactHeight = LocalConfiguration.current.screenHeightDp < 440
    val latestSelected by rememberUpdatedState(selectedGuardedComponents)
    val latestOnChanged by rememberUpdatedState(onGuardedComponentsChanged)
    var filterQuery by rememberSaveable { mutableStateOf("") }

    val partitioned = remember(availableApps, gamePackageNames, pinnedQuickActions, dialerPackageName) {
        OnboardingDistractionSuggester.suggest(
            installedApps = availableApps,
            gamePackageNames = gamePackageNames,
            pinnedQuickActions = pinnedQuickActions,
            dialerPackageName = dialerPackageName,
        )
    }

    val suggestedApps = partitioned.suggested
    val otherApps = partitioned.remaining

    val trimmedFilter = filterQuery.trim()
    val filteredMatches = remember(trimmedFilter, suggestedApps, otherApps) {
        if (trimmedFilter.isEmpty()) {
            emptyList()
        } else {
            (suggestedApps + otherApps)
                .filter { it.label.contains(trimmedFilter, ignoreCase = true) }
                .sortedBy { it.label.lowercase() }
        }
    }

    fun toggleApp(app: InstalledApp) {
        val current = latestSelected
        val key = app.component
        if (key in current) {
            hapticEngine.rotaryDetent()
            latestOnChanged(current - key)
        } else {
            hapticEngine.targetSnap()
            latestOnChanged(current + key)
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
                .verticalScroll(rememberScrollState())
                .imePadding()
                .padding(horizontal = 24.dp, vertical = if (isCompactHeight) 16.dp else 28.dp)
                .testTag(OnboardingTestTags.PAGE_CONTENT),
        ) {
            Text(
                text = stringResource(R.string.onboarding_guard_eyebrow),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.onboarding_guard_title),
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
                    text = stringResource(R.string.onboarding_guard_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = stringResource(R.string.onboarding_guard_counter_format, selectedGuardedComponents.size),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.testTag(OnboardingTestTags.GUARD_COUNTER),
                )
            }

            Spacer(modifier = Modifier.height(if (isCompactHeight) 12.dp else 18.dp))

            GuardFilterBar(
                query = filterQuery,
                onQueryChange = { filterQuery = it },
                onClear = { filterQuery = "" },
            )

            Spacer(modifier = Modifier.height(16.dp))

            if (availableApps.isEmpty()) {
                Text(
                    text = stringResource(R.string.onboarding_step4_empty_apps),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 12.dp),
                )
            } else if (trimmedFilter.isNotEmpty()) {
                if (filteredMatches.isEmpty()) {
                    Text(
                        text = stringResource(R.string.onboarding_step4_empty_apps),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 12.dp),
                    )
                } else {
                    filteredMatches.forEach { app ->
                        GuardCandidateRow(
                            app = app,
                            isChecked = app.component in selectedGuardedComponents,
                            onToggle = { toggleApp(app) },
                        )
                    }
                }
            } else {
                if (suggestedApps.isNotEmpty()) {
                    Text(
                        text = stringResource(R.string.onboarding_guard_suggested_header),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp, bottom = 6.dp),
                    )
                    suggestedApps.forEach { app ->
                        GuardCandidateRow(
                            app = app,
                            isChecked = app.component in selectedGuardedComponents,
                            onToggle = { toggleApp(app) },
                        )
                    }
                } else {
                    Text(
                        text = stringResource(R.string.onboarding_guard_none_suggested),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 12.dp),
                    )
                }

                if (otherApps.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(if (suggestedApps.isNotEmpty()) 12.dp else 4.dp))
                    Text(
                        text = stringResource(R.string.onboarding_step4_section_all_apps),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp, bottom = 6.dp),
                    )
                    otherApps.forEach { app ->
                        GuardCandidateRow(
                            app = app,
                            isChecked = app.component in selectedGuardedComponents,
                            onToggle = { toggleApp(app) },
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun GuardFilterBar(query: String, onQueryChange: (String) -> Unit, onClear: () -> Unit) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (query.isEmpty()) {
                    Text(
                        text = stringResource(R.string.onboarding_step4_filter_placeholder),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                        color = MaterialTheme.colorScheme.onSurface,
                        textDirection = TextDirection.Content,
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(OnboardingTestTags.GUARD_FILTER_INPUT),
                )
            }
            if (query.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .clickable(role = Role.Button, onClick = onClear),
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
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, thickness = 1.dp)
    }
}

@Composable
private fun GuardCandidateRow(app: InstalledApp, isChecked: Boolean, onToggle: () -> Unit) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp)
                .toggleable(
                    value = isChecked,
                    role = Role.Checkbox,
                    onValueChange = { onToggle() },
                )
                .padding(vertical = 10.dp)
                .testTag(OnboardingTestTags.guardCandidate(app.component.id)),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = app.label,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (isChecked) FontWeight.SemiBold else FontWeight.Normal,
                color = if (isChecked) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.weight(1f),
            )
            Checkbox(
                checked = isChecked,
                onCheckedChange = null,
            )
        }
        HorizontalDivider(
            color = MaterialTheme.colorScheme.outlineVariant,
            thickness = 1.dp,
        )
    }
}
