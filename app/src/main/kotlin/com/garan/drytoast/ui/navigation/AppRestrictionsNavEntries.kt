package com.garan.drytoast.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import com.garan.drytoast.DryToastRoute
import com.garan.drytoast.core.port.HapticEngine
import com.garan.drytoast.ui.settings.AppListFilter
import com.garan.drytoast.ui.settings.AppRestrictionEditorRoute
import com.garan.drytoast.ui.settings.ConfigureAppsRoute
import com.garan.drytoast.ui.settings.ManagedAppsRoute
import com.garan.drytoast.ui.settings.SettingsDetailSection
import com.garan.drytoast.ui.settings.SettingsTwoPaneSceneStrategy
import com.garan.drytoast.ui.settings.SettingsViewModel
import com.garan.drytoast.ui.settings.UrlListsRoute

internal fun EntryProviderScope<NavKey>.registerAppRestrictionsEntries(
    backStack: MutableList<NavKey>,
    resolveSettingsGraphViewModel: @Composable () -> SettingsViewModel,
    hapticEngine: HapticEngine,
    baseConfigureAppsFilter: AppListFilter,
    onBaseConfigureAppsFilterChange: (AppListFilter) -> Unit,
    baseConfigureAppsExpandedAppId: String?,
    onBaseConfigureAppsExpandedAppIdChange: (String?) -> Unit,
    onBack: () -> Unit,
) {
    entry<DryToastRoute.ConfigureApps>(
        metadata = { route ->
            SettingsTwoPaneSceneStrategy.detailMetadata(
                section = SettingsDetailSection.CONFIGURE_APPS,
                isSubDetail = route.profileId != null,
            )
        },
    ) { route ->
        val activeSettingsVm = resolveSettingsGraphViewModel()
        val settingsUiState by activeSettingsVm.uiState.collectAsStateWithLifecycle()
        ConfigureAppsRoute(
            profileId = route.profileId,
            settingsUiState = settingsUiState,
            settingsViewModel = activeSettingsVm,
            hapticEngine = hapticEngine,
            baseConfigureAppsFilter = baseConfigureAppsFilter,
            onBaseConfigureAppsFilterChange = onBaseConfigureAppsFilterChange,
            baseConfigureAppsExpandedAppId = baseConfigureAppsExpandedAppId,
            onBaseConfigureAppsExpandedAppIdChange = onBaseConfigureAppsExpandedAppIdChange,
            onBack = onBack,
            ensureLoadedOnMount = true,
            onNavigateToManagedApps = route.profileId?.let { targetProfileId ->
                {
                    backStack.add(DryToastRoute.ManagedApps(profileId = targetProfileId))
                }
            },
        )
    }

    entry<DryToastRoute.ManagedApps>(
        metadata = { route ->
            SettingsTwoPaneSceneStrategy.detailMetadata(
                section = if (route.profileId != null) {
                    SettingsDetailSection.PROFILES
                } else {
                    SettingsDetailSection.MANAGED_APPS
                },
                isSubDetail = route.profileId != null,
            )
        },
    ) { route ->
        val activeSettingsVm = resolveSettingsGraphViewModel()
        val settingsUiState by activeSettingsVm.uiState.collectAsStateWithLifecycle()
        ManagedAppsRoute(
            profileId = route.profileId,
            settingsUiState = settingsUiState,
            settingsViewModel = activeSettingsVm,
            onSelectApp = { pkg, label ->
                backStack.add(
                    DryToastRoute.AppRestrictionEditor(
                        profileId = route.profileId,
                        packageName = pkg,
                        appLabel = label,
                    ),
                )
            },
            onNavigateToUrlLists = {
                if (backStack.lastOrNull() != DryToastRoute.UrlLists) {
                    backStack.add(DryToastRoute.UrlLists)
                }
            },
            onBack = onBack,
        )
    }

    entry<DryToastRoute.AppRestrictionEditor>(
        metadata = { route ->
            SettingsTwoPaneSceneStrategy.detailMetadata(
                section = if (route.profileId != null) {
                    SettingsDetailSection.PROFILES
                } else {
                    SettingsDetailSection.MANAGED_APPS
                },
                isSubDetail = true,
            )
        },
    ) { route ->
        val activeSettingsVm = resolveSettingsGraphViewModel()
        val settingsUiState by activeSettingsVm.uiState.collectAsStateWithLifecycle()
        AppRestrictionEditorRoute(
            profileId = route.profileId,
            packageName = route.packageName,
            appLabel = route.appLabel,
            settingsUiState = settingsUiState,
            settingsViewModel = activeSettingsVm,
            onNavigateToUrlLists = {
                if (backStack.lastOrNull() != DryToastRoute.UrlLists) {
                    backStack.add(DryToastRoute.UrlLists)
                }
            },
            onBack = onBack,
        )
    }

    entry<DryToastRoute.UrlLists>(
        metadata = SettingsTwoPaneSceneStrategy.detailMetadata(
            section = SettingsDetailSection.URL_LISTS,
            isSubDetail = false,
        ),
    ) {
        val activeSettingsVm = resolveSettingsGraphViewModel()
        val settingsUiState by activeSettingsVm.uiState.collectAsStateWithLifecycle()
        UrlListsRoute(
            settingsUiState = settingsUiState,
            settingsViewModel = activeSettingsVm,
            onBack = onBack,
        )
    }
}
