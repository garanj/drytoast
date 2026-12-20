package com.garan.drytoast.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.garan.drytoast.R
import com.garan.drytoast.core.model.AppRestrictionDefinition
import com.garan.drytoast.core.model.ProfileDefaultRule
import com.garan.drytoast.core.model.RestrictionOverride
import com.garan.drytoast.core.model.RestrictionValue
import com.garan.drytoast.core.model.SavedUrlList
import com.garan.drytoast.core.restrictions.AppRestrictionDenylist
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList

enum class RestrictionFilter {
    COMMON,
    SET,
    ALL,
}

@Composable
internal fun AppRestrictionEditorRoute(
    profileId: String?,
    packageName: String,
    appLabel: String,
    settingsUiState: SettingsUiState,
    settingsViewModel: SettingsViewModel,
    onNavigateToUrlLists: () -> Unit,
    onBack: () -> Unit,
) {
    var definitions by remember(packageName) {
        mutableStateOf<ImmutableList<AppRestrictionDefinition>>(persistentListOf())
    }
    var isLoading by remember(packageName) { mutableStateOf(true) }

    LaunchedEffect(packageName) {
        isLoading = true
        definitions = settingsViewModel.loadRestrictionsForPackage(packageName).toImmutableList()
        isLoading = false
    }

    val targetProfile = profileId?.let { id ->
        settingsUiState.customProfiles.firstOrNull { it.id == id }
    }
    val isAwaitingProfile = profileId != null && !settingsUiState.isSettingsLoaded
    LaunchedEffect(profileId, settingsUiState.isSettingsLoaded, targetProfile) {
        if (profileId != null && settingsUiState.isSettingsLoaded && targetProfile == null) {
            onBack()
        }
    }
    val baseValues = settingsUiState.baseProfile.appRestrictions[packageName].orEmpty()
    val profileOverrides = targetProfile?.appRestrictions?.get(packageName).orEmpty()

    AppRestrictionEditorScreen(
        appLabel = appLabel.ifBlank { packageName },
        packageName = packageName,
        definitions = definitions,
        baseValues = baseValues,
        profileOverrides = profileOverrides,
        savedUrlLists = settingsUiState.savedUrlLists,
        isCustomProfile = profileId != null,
        customProfileName = targetProfile?.name,
        profileDefaultRule = targetProfile?.defaultRule ?: ProfileDefaultRule.FALLTHROUGH,
        isLoading = isLoading || isAwaitingProfile,
        onUpdateBaseValue = { key, value ->
            if (profileId == null) {
                settingsViewModel.updateBaseAppRestriction(packageName, key, value)
            }
        },
        onUpdateProfileOverride = { key, override ->
            targetProfile?.let { profile ->
                settingsViewModel.updateCustomProfileAppRestriction(profile.id, packageName, key, override)
            }
        },
        onNavigateToUrlLists = onNavigateToUrlLists,
        onBack = onBack,
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
fun AppRestrictionEditorScreen(
    appLabel: String,
    packageName: String,
    definitions: ImmutableList<AppRestrictionDefinition>,
    baseValues: Map<String, RestrictionValue>,
    profileOverrides: Map<String, RestrictionOverride>,
    savedUrlLists: ImmutableList<SavedUrlList>,
    onUpdateBaseValue: (key: String, value: RestrictionValue?) -> Unit,
    onUpdateProfileOverride: (key: String, override: RestrictionOverride?) -> Unit,
    onNavigateToUrlLists: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    isCustomProfile: Boolean = false,
    customProfileName: String? = null,
    profileDefaultRule: ProfileDefaultRule = ProfileDefaultRule.FALLTHROUGH,
    isLoading: Boolean = false,
) {
    BackHandler(onBack = onBack)

    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    val commonDefs = remember(definitions) {
        definitions.filter { it.key in AppRestrictionDenylist.COMMON_RESTRICTION_KEY_SET }
    }
    val setDefs = remember(definitions, baseValues, profileOverrides, isCustomProfile) {
        definitions.filter { def ->
            if (isCustomProfile) def.key in profileOverrides else def.key in baseValues
        }
    }

    var selectedFilter by rememberSaveable(packageName) {
        mutableStateOf(RestrictionFilter.COMMON)
    }
    LaunchedEffect(definitions.size, commonDefs.size) {
        if (definitions.isNotEmpty() && commonDefs.isEmpty() && selectedFilter == RestrictionFilter.COMMON) {
            selectedFilter = RestrictionFilter.ALL
        }
    }

    val filteredDefs = remember(selectedFilter, commonDefs, setDefs, definitions) {
        when (selectedFilter) {
            RestrictionFilter.COMMON -> commonDefs
            RestrictionFilter.SET -> setDefs
            RestrictionFilter.ALL -> definitions
        }
    }

    var activeEditorKey by rememberSaveable(packageName, isCustomProfile, customProfileName) {
        mutableStateOf<String?>(null)
    }
    val editorScopeKey = "$packageName:" + if (isCustomProfile) customProfileName.orEmpty() else "base"

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .semantics { testTagsAsResourceId = true }
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = SETTINGS_MEDIUM_MAX_WIDTH)
                        .fillMaxWidth(),
                ) {
                    TopAppBar(
                        title = {
                            Column {
                                Text(
                                    text = appLabel,
                                    style = MaterialTheme.typography.titleLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (customProfileName != null) {
                                    Text(
                                        text = customProfileName,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        },
                        navigationIcon = {
                            IconButton(onClick = onBack) {
                                Icon(
                                    imageVector = DryToastIcons.ArrowBack,
                                    contentDescription = stringResource(R.string.action_go_back),
                                )
                            }
                        },
                        scrollBehavior = scrollBehavior,
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = MaterialTheme.colorScheme.surface,
                            scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        ),
                    )

                    RestrictionFilterBar(
                        selected = selectedFilter,
                        commonCount = commonDefs.size,
                        setCount = setDefs.size,
                        allCount = definitions.size,
                        onSelect = { selectedFilter = it },
                    )
                }
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant,
                    thickness = 1.dp,
                )
            }
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { innerPadding ->
        SettingsContentFrame {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .consumeWindowInsets(innerPadding)
                    .testTag(RestrictionsTestTags.EDITOR_LIST),
                contentPadding = innerPadding,
            ) {
                if (isCustomProfile && profileDefaultRule == ProfileDefaultRule.ALLOW_ALL) {
                    item(key = "allow_all_notice") {
                        ListItem(
                            headlineContent = {
                                Text(
                                    text = stringResource(R.string.restrictions_allow_all_notice),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            },
                            colors = ListItemDefaults.colors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag(RestrictionsTestTags.EDITOR_ALLOW_ALL_NOTICE),
                        )
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant,
                            thickness = 1.dp,
                        )
                    }
                }

                if (isLoading) {
                    item(key = "loading") {
                        Column(
                            modifier = Modifier
                                .fillParentMaxWidth()
                                .testTag(RestrictionsTestTags.EDITOR_LOADING),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            LinearProgressIndicator(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(2.dp),
                                color = MaterialTheme.colorScheme.primary,
                                trackColor = MaterialTheme.colorScheme.outlineVariant,
                            )
                            Spacer(modifier = Modifier.height(32.dp))
                            Text(
                                text = stringResource(R.string.restrictions_loading),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(horizontal = 24.dp),
                            )
                        }
                    }
                } else if (filteredDefs.isEmpty()) {
                    item(key = "empty") {
                        Box(
                            modifier = Modifier
                                .fillParentMaxWidth()
                                .padding(horizontal = 24.dp, vertical = 64.dp)
                                .testTag(RestrictionsTestTags.EDITOR_EMPTY),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = stringResource(R.string.restrictions_empty_filter),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                } else {
                    items(filteredDefs, key = { it.key }) { def ->
                        RestrictionSummaryRow(
                            definition = def,
                            baseValue = baseValues[def.key],
                            profileOverride = profileOverrides[def.key],
                            isCustomProfile = isCustomProfile,
                            onClick = { activeEditorKey = def.key },
                        )
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant,
                            thickness = 1.dp,
                        )
                    }
                }
            }
        }
    }

    val activeEditorDef = activeEditorKey?.let { key -> definitions.firstOrNull { it.key == key } }
    if (activeEditorDef != null) {
        RestrictionEditorSheet(
            definition = activeEditorDef,
            baseValue = baseValues[activeEditorDef.key],
            profileOverride = profileOverrides[activeEditorDef.key],
            savedUrlLists = savedUrlLists,
            isCustomProfile = isCustomProfile,
            editorScopeKey = editorScopeKey,
            onUpdateBaseValue = { value -> onUpdateBaseValue(activeEditorDef.key, value) },
            onUpdateProfileOverride = { override -> onUpdateProfileOverride(activeEditorDef.key, override) },
            onNavigateToUrlLists = onNavigateToUrlLists,
            onDismiss = { activeEditorKey = null },
        )
    }
}

@Composable
private fun RestrictionFilterBar(
    selected: RestrictionFilter,
    commonCount: Int,
    setCount: Int,
    allCount: Int,
    onSelect: (RestrictionFilter) -> Unit,
) {
    val chips = listOf(
        Triple(
            RestrictionFilter.COMMON,
            stringResource(R.string.restrictions_filter_common, commonCount),
            RestrictionsTestTags.EDITOR_FILTER_COMMON,
        ),
        Triple(
            RestrictionFilter.SET,
            stringResource(R.string.restrictions_filter_set, setCount),
            RestrictionsTestTags.EDITOR_FILTER_SET,
        ),
        Triple(
            RestrictionFilter.ALL,
            stringResource(R.string.restrictions_filter_all, allCount),
            RestrictionsTestTags.EDITOR_FILTER_ALL,
        ),
    )
    LazyRow(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items(chips, key = { it.first.name }) { (filter, label, tag) ->
            val isSelected = selected == filter
            FilterChip(
                selected = isSelected,
                onClick = { onSelect(filter) },
                label = {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    )
                },
                shape = RoundedCornerShape(4.dp),
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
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
                modifier = Modifier.testTag(tag),
            )
        }
    }
}

@Composable
private fun RestrictionSummaryRow(
    definition: AppRestrictionDefinition,
    baseValue: RestrictionValue?,
    profileOverride: RestrictionOverride?,
    isCustomProfile: Boolean,
    onClick: () -> Unit,
) {
    val (statusText, isConfigured) = if (isCustomProfile) {
        when (profileOverride) {
            null -> {
                val inherited = if (baseValue != null) {
                    "${stringResource(R.string.restrictions_mode_inherit)} · " +
                        formatRestrictionSummary(baseValue, definition)
                } else {
                    stringResource(R.string.restrictions_mode_inherit)
                }
                inherited to false
            }
            is RestrictionOverride.Set -> {
                val summary = formatRestrictionSummary(profileOverride.value, definition)
                "${stringResource(R.string.restrictions_mode_set)} · $summary" to true
            }
            is RestrictionOverride.Clear -> {
                stringResource(R.string.restrictions_mode_clear) to true
            }
        }
    } else {
        if (baseValue != null) {
            val summary = formatRestrictionSummary(baseValue, definition)
            "${stringResource(R.string.restrictions_mode_set)} · $summary" to true
        } else {
            stringResource(R.string.restrictions_mode_not_set) to false
        }
    }

    ListItem(
        headlineContent = {
            Text(
                text = definition.title.ifBlank { definition.key },
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        },
        supportingContent = {
            Text(
                text = statusText,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = if (isConfigured) FontWeight.Medium else FontWeight.Normal,
                color = if (isConfigured) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        trailingContent = {
            Icon(
                imageVector = DryToastIcons.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        colors = ListItemDefaults.colors(
            containerColor = MaterialTheme.colorScheme.background,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 56.dp)
            .clickable(onClick = onClick)
            .testTag(RestrictionsTestTags.restrictionRow(definition.key)),
    )
}
