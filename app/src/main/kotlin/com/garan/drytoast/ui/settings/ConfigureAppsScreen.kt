package com.garan.drytoast.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.garan.drytoast.R
import com.garan.drytoast.core.model.AppAssignment
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.CustomProfile
import com.garan.drytoast.core.model.FrictionChoice
import com.garan.drytoast.core.model.InstalledApp
import com.garan.drytoast.core.model.ProfileDefaultRule
import com.garan.drytoast.core.port.HapticEngine
import com.garan.drytoast.core.port.NoOpHapticEngine
import kotlinx.collections.immutable.ImmutableList

/**
 * Filter categories for auditing and managing app assignments.
 */
enum class AppListFilter {
    ALL,
    BLOCKED,
    GUARDED,
    ALLOW,
    DEFAULT,
}

/**
 * Shared route entry point used by both the `SettingsTwoPaneSceneStrategy` default detail pane
 * (`profileId == null`) and `entry<DryToastRoute.ConfigureApps>`, eliminating duplicated state wiring.
 */
@Composable
internal fun ConfigureAppsRoute(
    profileId: String?,
    settingsUiState: SettingsUiState,
    settingsViewModel: SettingsViewModel,
    hapticEngine: HapticEngine,
    baseConfigureAppsFilter: AppListFilter,
    onBaseConfigureAppsFilterChange: (AppListFilter) -> Unit,
    baseConfigureAppsExpandedAppId: String?,
    onBaseConfigureAppsExpandedAppIdChange: (String?) -> Unit,
    onBack: () -> Unit,
    ensureLoadedOnMount: Boolean = true,
) {
    if (ensureLoadedOnMount) {
        LaunchedEffect(Unit) {
            settingsViewModel.ensureLoaded()
        }
    }
    val targetProfile: CustomProfile? = if (profileId != null) {
        settingsUiState.customProfiles.firstOrNull { it.id == profileId }
    } else {
        null
    }
    val initialAssignments = targetProfile?.appAssignments ?: settingsUiState.baseProfile.appAssignments
    val isCustomProfile = targetProfile != null

    ConfigureAppsScreen(
        availableApps = settingsUiState.availableApps,
        initialAssignments = initialAssignments,
        defaultFriction = settingsUiState.baseProfile.defaultFriction,
        onSave = { savedAssignments ->
            if (targetProfile != null) {
                settingsViewModel.saveCustomProfileAppAssignments(targetProfile.id, savedAssignments)
            } else {
                settingsViewModel.saveAppAssignments(savedAssignments)
            }
        },
        onBack = onBack,
        hapticEngine = hapticEngine,
        isCustomProfile = isCustomProfile,
        customProfileName = targetProfile?.name,
        profileDefaultRule = targetProfile?.defaultRule ?: ProfileDefaultRule.FALLTHROUGH,
        onUpdateProfileDefaultRule = { rule ->
            targetProfile?.let { profile ->
                settingsViewModel.updateCustomProfileDefaultRule(profile.id, rule)
            }
        },
        onUpdateAppAssignmentWithCleanup = { component, assignment, superseded ->
            if (targetProfile != null) {
                settingsViewModel.updateCustomProfileAppAssignment(
                    profileId = targetProfile.id,
                    component = component,
                    assignment = assignment,
                    supersededComponents = superseded,
                )
            } else {
                settingsViewModel.updateAppAssignment(
                    component = component,
                    assignment = assignment,
                    supersededComponents = superseded,
                )
            }
        },
        selectedFilterOverride = if (isCustomProfile) null else baseConfigureAppsFilter,
        onSelectedFilterChange = if (isCustomProfile) null else onBaseConfigureAppsFilterChange,
        expandedAppIdOverride = if (isCustomProfile) null else baseConfigureAppsExpandedAppId,
        onExpandedAppIdChange = if (isCustomProfile) null else onBaseConfigureAppsExpandedAppIdChange,
        isLoading = settingsUiState.isLoading && settingsUiState.availableApps.isEmpty(),
        defaultDialerPackage = settingsUiState.defaultDialerPackage,
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
fun ConfigureAppsScreen(
    availableApps: ImmutableList<InstalledApp>,
    initialAssignments: Map<ComponentKey, AppAssignment>,
    defaultFriction: FrictionChoice,
    onSave: (Map<ComponentKey, AppAssignment>) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    hapticEngine: HapticEngine = NoOpHapticEngine,
    isCustomProfile: Boolean = false,
    customProfileName: String? = null,
    profileDefaultRule: ProfileDefaultRule = ProfileDefaultRule.FALLTHROUGH,
    onUpdateProfileDefaultRule: (ProfileDefaultRule) -> Unit = {},
    onUpdateAppAssignment: ((ComponentKey, AppAssignment?) -> Unit)? = null,
    onUpdateAppAssignmentWithCleanup: ((ComponentKey, AppAssignment?, Set<ComponentKey>) -> Unit)? = null,
    selectedFilterOverride: AppListFilter? = null,
    onSelectedFilterChange: ((AppListFilter) -> Unit)? = null,
    expandedAppIdOverride: String? = null,
    onExpandedAppIdChange: ((String?) -> Unit)? = null,
    isLoading: Boolean = false,
    defaultDialerPackage: String = "",
) {
    val hideBackArrow = LocalHideSettingsDetailBackArrow.current
    val isDefaultSettingsDetail = LocalIsDefaultSettingsDetail.current
    BackHandler(enabled = !isDefaultSettingsDetail, onBack = onBack)

    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()

    val currentAssignments by rememberUpdatedState(initialAssignments)
    val currentAvailableApps by rememberUpdatedState(availableApps)
    val currentIsLoading by rememberUpdatedState(isLoading)
    val currentDefaultDialerPackage by rememberUpdatedState(defaultDialerPackage)

    fun dispatchAssignmentDelta(
        component: ComponentKey,
        assignment: AppAssignment?,
        supersededComponents: Set<ComponentKey> = emptySet(),
    ) {
        val atomicCallback = onUpdateAppAssignmentWithCleanup
        val perAppCallback = onUpdateAppAssignment
        if (atomicCallback != null) {
            atomicCallback(component, assignment, supersededComponents)
        } else if (perAppCallback != null) {
            for (stale in supersededComponents) {
                if (stale != component) {
                    perAppCallback(stale, null)
                }
            }
            perAppCallback(component, assignment)
        } else {
            val cleaned = if (supersededComponents.isEmpty()) {
                currentAssignments
            } else {
                currentAssignments - supersededComponents
            }
            val updated = if (assignment == null) {
                cleaned - component
            } else {
                cleaned + (component to assignment)
            }
            onSave(updated)
        }
    }

    var internalSelectedFilter by rememberSaveable { mutableStateOf(AppListFilter.ALL) }
    var internalExpandedAppId by rememberSaveable { mutableStateOf<String?>(null) }
    val selectedFilter = selectedFilterOverride ?: internalSelectedFilter
    val currentSelectedFilter by rememberUpdatedState(selectedFilter)
    val setSelectedFilter: (AppListFilter) -> Unit = { next ->
        internalSelectedFilter = next
        onSelectedFilterChange?.invoke(next)
    }
    val expandedAppId = if (onExpandedAppIdChange != null) expandedAppIdOverride else internalExpandedAppId
    val setExpandedAppId: (String?) -> Unit = { next ->
        internalExpandedAppId = next
        onExpandedAppIdChange?.invoke(next)
    }

    val displayItems by remember(isCustomProfile) {
        derivedStateOf {
            if (currentIsLoading) {
                emptyList()
            } else {
                buildConfigureAppDisplayItems(
                    availableApps = currentAvailableApps,
                    assignments = currentAssignments,
                    isCustomProfile = isCustomProfile,
                    defaultDialerPackage = currentDefaultDialerPackage,
                )
            }
        }
    }

    // Efficient derived counts for filter chip bar driven from unified installed + uninstalled items
    val blockedCount by remember {
        derivedStateOf {
            displayItems.count { it.effectiveAssignment is AppAssignment.Blocked }
        }
    }
    val guardedCount by remember {
        derivedStateOf {
            displayItems.count { it.effectiveAssignment is AppAssignment.Guarded }
        }
    }
    val allowCount by remember(isCustomProfile) {
        derivedStateOf {
            displayItems.count {
                val current = it.effectiveAssignment
                if (isCustomProfile) {
                    current is AppAssignment.Standard
                } else {
                    current == null || current is AppAssignment.Standard
                }
            }
        }
    }
    val defaultCount by remember(isCustomProfile) {
        derivedStateOf {
            if (isCustomProfile) {
                displayItems.count { it.effectiveAssignment == null }
            } else {
                null
            }
        }
    }
    val allCount by remember {
        derivedStateOf { displayItems.size }
    }

    // Filtered unified alphabetical list
    val filteredItems by remember(isCustomProfile) {
        derivedStateOf {
            if (currentSelectedFilter == AppListFilter.ALL) {
                displayItems
            } else {
                displayItems.filter { item ->
                    val assignment = item.effectiveAssignment
                    when (currentSelectedFilter) {
                        AppListFilter.ALL -> true
                        AppListFilter.BLOCKED -> assignment is AppAssignment.Blocked
                        AppListFilter.GUARDED -> assignment is AppAssignment.Guarded
                        AppListFilter.ALLOW -> if (isCustomProfile) {
                            assignment is AppAssignment.Standard
                        } else {
                            assignment == null || assignment is AppAssignment.Standard
                        }
                        AppListFilter.DEFAULT -> assignment == null
                    }
                }
            }
        }
    }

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
                            Text(
                                text = if (isCustomProfile) {
                                    customProfileName ?: stringResource(R.string.action_configure_default_apps)
                                } else {
                                    stringResource(R.string.action_configure_default_apps)
                                },
                                style = MaterialTheme.typography.titleLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        navigationIcon = {
                            if (!hideBackArrow) {
                                IconButton(onClick = onBack) {
                                    Icon(
                                        imageVector = DryToastIcons.ArrowBack,
                                        contentDescription = stringResource(R.string.action_go_back),
                                    )
                                }
                            }
                        },
                        scrollBehavior = scrollBehavior,
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = MaterialTheme.colorScheme.surface,
                            scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        ),
                    )

                    FilterCounterHeaderBar(
                        selectedFilter = selectedFilter,
                        onSelectFilter = { filter ->
                            if (filter != selectedFilter) {
                                hapticEngine.rotaryDetent()
                                setSelectedFilter(filter)
                            }
                        },
                        allCount = allCount,
                        blockedCount = blockedCount,
                        guardedCount = guardedCount,
                        allowCount = allowCount,
                        defaultCount = defaultCount,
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
                    .testTag("configure_apps_list"),
                contentPadding = innerPadding,
            ) {
                if (isCustomProfile) {
                    item(key = "profile_default_rule_selector") {
                        ProfileDefaultRuleHeader(
                            selectedRule = profileDefaultRule,
                            onSelectRule = { rule ->
                                if (rule != profileDefaultRule) {
                                    hapticEngine.rotaryDetent()
                                    onUpdateProfileDefaultRule(rule)
                                }
                            },
                        )
                    }
                }

                if (isLoading) {
                    item(key = "loading_state") {
                        Spacer(
                            modifier = Modifier
                                .fillParentMaxWidth()
                                .height(1.dp)
                                .testTag("configure_apps_loading_state"),
                        )
                    }
                } else if (filteredItems.isEmpty()) {
                    item(key = "empty_state") {
                        Box(
                            modifier = Modifier
                                .fillParentMaxWidth()
                                .padding(vertical = 64.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = when (selectedFilter) {
                                    AppListFilter.BLOCKED -> "NO BLOCKED APPS"
                                    AppListFilter.GUARDED -> "NO GUARDED APPS"
                                    AppListFilter.ALLOW -> "NO ALLOWED APPS"
                                    AppListFilter.DEFAULT -> "NO DEFAULT APPS"
                                    AppListFilter.ALL -> "NO APPS INSTALLED"
                                },
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                } else {
                    items(filteredItems, key = { it.app.component.id }) { displayItem ->
                        val app = displayItem.app
                        val assignment = displayItem.effectiveAssignment
                        val superseded = displayItem.supersededComponents
                        val isExpanded = expandedAppId == app.component.id

                        UnifiedAppRow(
                            app = app,
                            assignment = assignment,
                            defaultFriction = defaultFriction,
                            isExpanded = isExpanded,
                            onToggleExpand = {
                                setExpandedAppId(if (isExpanded) null else app.component.id)
                            },
                            onSelectToggle = { toggleState ->
                                when (toggleState) {
                                    BaseToggleState.ALLOW -> {
                                        dispatchAssignmentDelta(app.component, null, superseded)
                                        if (isExpanded) setExpandedAppId(null)
                                    }
                                    BaseToggleState.GUARD -> {
                                        val existing = assignment as? AppAssignment.Guarded
                                        dispatchAssignmentDelta(
                                            app.component,
                                            existing ?: AppAssignment.Guarded(null),
                                            superseded,
                                        )
                                        setExpandedAppId(app.component.id)
                                    }
                                    BaseToggleState.BLOCK -> {
                                        dispatchAssignmentDelta(app.component, AppAssignment.Blocked, superseded)
                                        if (isExpanded) setExpandedAppId(null)
                                    }
                                }
                            },
                            onSelectOverrideToggle = { override ->
                                when (override) {
                                    null -> {
                                        dispatchAssignmentDelta(app.component, null, superseded)
                                        if (isExpanded) setExpandedAppId(null)
                                    }
                                    BaseToggleState.ALLOW -> {
                                        dispatchAssignmentDelta(app.component, AppAssignment.Standard, superseded)
                                        if (isExpanded) setExpandedAppId(null)
                                    }
                                    BaseToggleState.GUARD -> {
                                        val existing = assignment as? AppAssignment.Guarded
                                        dispatchAssignmentDelta(
                                            app.component,
                                            existing ?: AppAssignment.Guarded(null),
                                            superseded,
                                        )
                                        setExpandedAppId(app.component.id)
                                    }
                                    BaseToggleState.BLOCK -> {
                                        dispatchAssignmentDelta(app.component, AppAssignment.Blocked, superseded)
                                        if (isExpanded) setExpandedAppId(null)
                                    }
                                }
                            },
                            onUpdateGuardedAssignment = { updated ->
                                dispatchAssignmentDelta(app.component, updated, superseded)
                            },
                            hapticEngine = hapticEngine,
                            isInstalled = displayItem.isInstalled,
                            isCustomProfile = isCustomProfile,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ProfileDefaultRuleHeader(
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

/**
 * Horizontal Material 3 FilterChip bar.
 */
@Composable
private fun FilterCounterHeaderBar(
    selectedFilter: AppListFilter,
    onSelectFilter: (AppListFilter) -> Unit,
    allCount: Int,
    blockedCount: Int,
    guardedCount: Int,
    allowCount: Int,
    defaultCount: Int? = null,
    modifier: Modifier = Modifier,
) {
    val chips = buildList {
        add(AppListFilter.ALL to "ALL ($allCount)")
        if (defaultCount != null) {
            add(AppListFilter.DEFAULT to "DEFAULT ($defaultCount)")
        }
        add(AppListFilter.BLOCKED to "BLOCKED ($blockedCount)")
        add(AppListFilter.GUARDED to "GUARDED ($guardedCount)")
        add(AppListFilter.ALLOW to "ALLOW ($allowCount)")
    }

    LazyRow(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items(chips, key = { it.first.name }) { (filter, label) ->
            val isSelected = selectedFilter == filter
            FilterChip(
                selected = isSelected,
                onClick = { onSelectFilter(filter) },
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
            )
        }
    }
}
