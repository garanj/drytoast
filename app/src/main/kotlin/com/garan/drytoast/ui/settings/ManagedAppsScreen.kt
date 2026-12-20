package com.garan.drytoast.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.garan.drytoast.core.port.ManagedAppSchemaSummary
import kotlinx.collections.immutable.ImmutableList

@Composable
internal fun ManagedAppsRoute(
    profileId: String?,
    settingsUiState: SettingsUiState,
    settingsViewModel: SettingsViewModel,
    onSelectApp: (packageName: String, appLabel: String) -> Unit,
    onNavigateToUrlLists: () -> Unit,
    onBack: () -> Unit,
) {
    LaunchedEffect(Unit) {
        settingsViewModel.loadManagedApps()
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
    val configuredCountByPackage: Map<String, Int> = if (profileId != null) {
        targetProfile?.appRestrictions?.mapValues { it.value.size }.orEmpty()
    } else {
        settingsUiState.baseProfile.appRestrictions.mapValues { it.value.size }
    }

    ManagedAppsScreen(
        managedApps = settingsUiState.managedApps,
        configuredCountByPackage = configuredCountByPackage,
        isLoading = isAwaitingProfile ||
            (settingsUiState.isLoadingManagedApps && settingsUiState.managedApps.isEmpty()),
        customProfileName = targetProfile?.name,
        onSelectApp = onSelectApp,
        onNavigateToUrlLists = onNavigateToUrlLists,
        onBack = onBack,
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
fun ManagedAppsScreen(
    managedApps: ImmutableList<ManagedAppSchemaSummary>,
    configuredCountByPackage: Map<String, Int>,
    onSelectApp: (packageName: String, appLabel: String) -> Unit,
    onNavigateToUrlLists: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    isLoading: Boolean = false,
    customProfileName: String? = null,
) {
    val hideBackArrow = LocalHideSettingsDetailBackArrow.current
    val isDefaultSettingsDetail = LocalIsDefaultSettingsDetail.current
    BackHandler(enabled = !isDefaultSettingsDetail, onBack = onBack)

    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .semantics { testTagsAsResourceId = true }
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = if (customProfileName != null) {
                            stringResource(R.string.managed_apps_profile_title_format, customProfileName)
                        } else {
                            stringResource(R.string.managed_apps_title)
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
                actions = {
                    TextButton(
                        onClick = onNavigateToUrlLists,
                        modifier = Modifier.testTag(RestrictionsTestTags.MANAGED_APPS_MANAGE_URL_LISTS),
                    ) {
                        Text(text = stringResource(R.string.setting_url_lists))
                    }
                },
                scrollBehavior = scrollBehavior,
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                ),
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { innerPadding ->
        SettingsContentFrame {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .consumeWindowInsets(innerPadding)
                    .testTag(RestrictionsTestTags.MANAGED_APPS_LIST),
                contentPadding = innerPadding,
            ) {
                if (isLoading) {
                    item(key = "loading") {
                        Column(
                            modifier = Modifier
                                .fillParentMaxWidth()
                                .testTag(RestrictionsTestTags.MANAGED_APPS_LOADING),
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
                                text = stringResource(R.string.managed_apps_loading),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(horizontal = 24.dp),
                            )
                        }
                    }
                } else if (managedApps.isEmpty()) {
                    item(key = "empty") {
                        Box(
                            modifier = Modifier
                                .fillParentMaxWidth()
                                .padding(horizontal = 24.dp, vertical = 64.dp)
                                .testTag(RestrictionsTestTags.MANAGED_APPS_EMPTY),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.managed_apps_empty_title),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    textAlign = TextAlign.Center,
                                )
                                Text(
                                    text = stringResource(R.string.managed_apps_empty_body),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                    }
                } else {
                    items(managedApps, key = { it.packageName }) { app ->
                        val configuredCount = configuredCountByPackage[app.packageName] ?: 0
                        val summary = if (configuredCount > 0) {
                            stringResource(
                                R.string.managed_apps_keys_set_format,
                                configuredCount,
                                app.restrictionCount,
                            )
                        } else {
                            stringResource(
                                R.string.managed_apps_keys_available_format,
                                app.restrictionCount,
                            )
                        }
                        ListItem(
                            headlineContent = {
                                Text(
                                    text = app.label,
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Medium,
                                )
                            },
                            supportingContent = {
                                Text(
                                    text = "$summary · ${app.packageName}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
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
                                .testTag(RestrictionsTestTags.managedAppRow(app.packageName))
                                .clickable { onSelectApp(app.packageName, app.label) },
                        )
                    }
                }
            }
        }
    }
}

/**
 * Compact Hardened-Mode entry row shown inside [ConfigureAppsScreen] for custom profiles so users
 * can configure profile-scoped Managed App Restrictions alongside app visibility rules.
 */
@Composable
internal fun ProfileManagedRestrictionsRow(
    configuredAppCount: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val summary = when (configuredAppCount) {
        0 -> stringResource(R.string.setting_managed_app_restrictions_empty_summary)
        1 -> stringResource(R.string.setting_managed_app_restrictions_count_one)
        else -> stringResource(R.string.setting_managed_app_restrictions_count_format, configuredAppCount)
    }
    Column(modifier = modifier.fillMaxWidth()) {
        ListItem(
            headlineContent = {
                Text(
                    text = stringResource(R.string.setting_managed_app_restrictions),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                )
            },
            supportingContent = {
                Text(
                    text = summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag(RestrictionsTestTags.PROFILE_MANAGED_RESTRICTIONS_ROW)
                .clickable(onClick = onClick),
        )
        HorizontalDivider(
            color = MaterialTheme.colorScheme.outlineVariant,
            thickness = 1.dp,
        )
    }
}

internal fun LazyListScope.settingsManagedAppRestrictionsItems(
    configuredAppsCount: Int,
    urlListCount: Int,
    isMasterPane: Boolean,
    selectedDetail: SettingsDetailSection?,
    onNavigateToManagedApps: () -> Unit,
    onNavigateToUrlLists: () -> Unit,
) {
    item(key = "nav_managed_apps") {
        val summary = when (configuredAppsCount) {
            0 -> stringResource(R.string.setting_managed_app_restrictions_empty_summary)
            1 -> stringResource(R.string.setting_managed_app_restrictions_count_one)
            else -> stringResource(
                R.string.setting_managed_app_restrictions_count_format,
                configuredAppsCount,
            )
        }
        SettingsMasterNavItem(
            headline = stringResource(R.string.setting_managed_app_restrictions),
            summary = summary,
            isMasterPane = isMasterPane,
            isSelected = isMasterPane && selectedDetail == SettingsDetailSection.MANAGED_APPS,
            testTag = SettingsTestTags.NAV_MANAGED_APPS,
            onClick = onNavigateToManagedApps,
        )
    }

    item(key = "nav_url_lists") {
        val summary = when (urlListCount) {
            0 -> stringResource(R.string.setting_url_lists_empty_summary)
            1 -> stringResource(R.string.setting_url_lists_count_one)
            else -> stringResource(R.string.setting_url_lists_count_format, urlListCount)
        }
        SettingsMasterNavItem(
            headline = stringResource(R.string.setting_url_lists),
            summary = summary,
            isMasterPane = isMasterPane,
            isSelected = isMasterPane && selectedDetail == SettingsDetailSection.URL_LISTS,
            testTag = SettingsTestTags.NAV_URL_LISTS,
            onClick = onNavigateToUrlLists,
        )
    }
}
