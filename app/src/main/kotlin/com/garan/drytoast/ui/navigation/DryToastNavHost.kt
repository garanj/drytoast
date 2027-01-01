package com.garan.drytoast.ui.navigation

import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.scene.SinglePaneSceneStrategy
import androidx.navigation3.ui.NavDisplay
import com.garan.drytoast.DEEP_LINK_DISABLE_HARDENED
import com.garan.drytoast.DEEP_LINK_SETTINGS_LOCK
import com.garan.drytoast.DryToastRoute
import com.garan.drytoast.buildLauncherActions
import com.garan.drytoast.core.model.HomeSetupPromptKind
import com.garan.drytoast.core.model.LocationFix
import com.garan.drytoast.core.model.NfcTagRegistrationResult
import com.garan.drytoast.core.model.ProfileCapability
import com.garan.drytoast.core.port.AntiMetricsRepository
import com.garan.drytoast.core.port.HapticEngine
import com.garan.drytoast.core.port.LocationSource
import com.garan.drytoast.core.port.NoOpHapticEngine
import com.garan.drytoast.ui.home.DryToastHomeScreen
import com.garan.drytoast.ui.home.RatingPromptController
import com.garan.drytoast.ui.launcher.AppLauncher
import com.garan.drytoast.ui.motion.DryToastMotion
import com.garan.drytoast.ui.onboarding.OnboardingScreen
import com.garan.drytoast.ui.search.SearchViewModel
import com.garan.drytoast.ui.settings.AppListFilter
import com.garan.drytoast.ui.settings.AppearanceEditorRoute
import com.garan.drytoast.ui.settings.BreakGlassScreen
import com.garan.drytoast.ui.settings.ConfigureAppsRoute
import com.garan.drytoast.ui.settings.DisableHardenedModeScreen
import com.garan.drytoast.ui.settings.HardenedModeScreen
import com.garan.drytoast.ui.settings.ProfilesScreen
import com.garan.drytoast.ui.settings.SETTINGS_EXPANDED_BREAKPOINT
import com.garan.drytoast.ui.settings.SettingsDetailSection
import com.garan.drytoast.ui.settings.SettingsLockScreen
import com.garan.drytoast.ui.settings.SettingsRoute
import com.garan.drytoast.ui.settings.SettingsTwoPaneSceneStrategy
import com.garan.drytoast.ui.settings.SettingsViewModel
import com.garan.drytoast.ui.settings.exitSettingsFromMaster
import com.garan.drytoast.ui.settings.navigateFromSettingsMaster
import com.garan.drytoast.ui.settings.rememberSettingsTwoPaneSceneStrategy
import com.garan.drytoast.ui.settings.rememberSyncedExpandedSettingsState
import kotlinx.coroutines.flow.StateFlow

/**
 * Narrow Activity-hosted platform callbacks passed into [DryToastNavHost] without exposing an
 * `Activity` reference to Compose navigation entries or ViewModels (`AGENTS.md` Prime Invariant #6).
 */
@Stable
internal class MainActivityHostActions(
    val onRequestDefaultLauncher: () -> Unit = {},
    val canScheduleExactAlarms: () -> Boolean = { true },
    val onRequestExactAlarmPermission: () -> Unit = {},
    val onResolveBackgroundLocationCapability: () -> Unit = {},
    val onOpenNfcSettings: () -> Boolean = { false },
    val onRequestLocation: (((LocationFix) -> Unit)?) -> Unit = {},
    val onOpenExternalMap: (LocationFix?) -> Unit = {},
    val onDismissIme: () -> Unit = {},
    val onShowSettingsLockedToast: () -> Unit = {},
    val onApplyPureBlackWallpaper: () -> Unit = {},
    val onApplyPureBlackWallpaperAsync: suspend () -> Boolean = { false },
    val onSendFeedback: () -> Unit = {},
    val onBindNfcScanListener: (((String) -> Unit)?) -> Unit = {},
    val onBindNfcRegistrationListener: (((NfcTagRegistrationResult) -> Unit)?) -> Unit = {},
    val onConfirmDisableHardenedMode: (onCompletePopBackStack: () -> Unit) -> Unit = { it() },
    val onConfirmSetSettingsLocked: (locked: Boolean, onCompletePopBackStack: () -> Unit) -> Unit = { _, pop ->
        pop()
    },
)

/**
 * Root Jetpack Navigation 3 host for Dry Toast (`NavDisplay` + `SettingsTwoPaneSceneStrategy`).
 *
 * Scopes [SettingsViewModel] lazily to the Settings route graph so cold Home, Onboarding, and
 * deep-link launches allocate zero Settings ViewModel state (`DEBT-2` / #315).
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun DryToastNavHost(
    searchViewModel: SearchViewModel,
    appLauncher: AppLauncher,
    locationSource: LocationSource,
    isDefaultLauncherInitial: Boolean,
    isDefaultLauncherFlow: StateFlow<Boolean>,
    isPendingOnboardingRoleRequest: () -> Boolean,
    hostActions: MainActivityHostActions,
    modifier: Modifier = Modifier,
    hasCompletedOnboardingInitial: Boolean = false,
    settingsViewModel: SettingsViewModel? = null,
    settingsViewModelFactory: ViewModelProvider.Factory? = null,
    hapticEngine: HapticEngine = NoOpHapticEngine,
    antiMetricsRepository: AntiMetricsRepository? = null,
    ratingPromptController: RatingPromptController? = null,
    nowEpochMillisProvider: () -> Long = System::currentTimeMillis,
    resetTrigger: Int = 0,
    pendingDeepLink: String? = null,
    onConsumeDeepLink: () -> Unit = {},
    onboardingInitialPage: Int = 0,
    onResetOnboardingInitialPage: () -> Unit = {},
) {
    val currentConfiguration = LocalConfiguration.current
    val composeContext = LocalContext.current
    LaunchedEffect(currentConfiguration) {
        searchViewModel.updateActions(buildLauncherActions(composeContext))
    }

    val hostViewModelStoreOwner = checkNotNull(LocalViewModelStoreOwner.current) {
        "DryToastNavHost requires a LocalViewModelStoreOwner"
    }
    val navScopeHolder = remember(hostViewModelStoreOwner) {
        ViewModelProvider(hostViewModelStoreOwner)[NavScopeViewModelStoreHolder::class.java]
    }

    @Composable
    fun resolveSettingsGraphViewModel(): SettingsViewModel {
        if (settingsViewModel != null) return settingsViewModel
        val factory = checkNotNull(settingsViewModelFactory) {
            "Either settingsViewModel or settingsViewModelFactory must be provided to DryToastNavHost"
        }
        val memberKey = LocalNavEntryContentKey.current
        val store = remember(navScopeHolder, memberKey) {
            navScopeHolder.retainSharedScope(
                sharedScopeKey = SETTINGS_GRAPH_VIEW_MODEL_SCOPE_KEY,
                memberContentKey = memberKey,
            )
        }
        return remember(store, factory) {
            ViewModelProvider(store, factory)[SettingsViewModel::class.java]
        }
    }

    val searchUiState by searchViewModel.uiState.collectAsStateWithLifecycle()
    val isDefaultLauncher by isDefaultLauncherFlow.collectAsStateWithLifecycle()
    val requiresOnboarding = !searchUiState.generalSettings.hasCompletedOnboarding
    val initialRoute = if (
        isDefaultLauncherInitial ||
        hasCompletedOnboardingInitial ||
        isPendingOnboardingRoleRequest() ||
        (searchUiState.isSettingsLoaded && !requiresOnboarding)
    ) {
        DryToastRoute.Home
    } else {
        DryToastRoute.Onboarding
    }
    val backStack = rememberNavBackStack(initialRoute)

    LaunchedEffect(searchUiState.isSettingsLoaded, requiresOnboarding) {
        if (!searchUiState.isSettingsLoaded) return@LaunchedEffect
        if (requiresOnboarding) {
            if (backStack.firstOrNull() != DryToastRoute.Onboarding) {
                backStack.clear()
                backStack.add(DryToastRoute.Onboarding)
            } else {
                while (backStack.size > 1) {
                    backStack.removeLastOrNull()
                }
            }
        } else if (backStack.firstOrNull() == DryToastRoute.Onboarding) {
            backStack.clear()
            backStack.add(DryToastRoute.Home)
        }
    }

    LaunchedEffect(resetTrigger) {
        if (resetTrigger > 0) {
            searchViewModel.setShowRoleRequiredWarning(false)
            settingsViewModel?.setShowRoleRequiredWarning(false)
            while (backStack.size > 1) {
                backStack.removeLastOrNull()
            }
        }
    }

    LaunchedEffect(pendingDeepLink, searchUiState.isSettingsLoaded, requiresOnboarding) {
        val target = pendingDeepLink ?: return@LaunchedEffect
        if (!searchUiState.isSettingsLoaded) return@LaunchedEffect
        if (requiresOnboarding) {
            onConsumeDeepLink()
            return@LaunchedEffect
        }
        when (target) {
            DEEP_LINK_DISABLE_HARDENED -> {
                searchViewModel.refreshHardenedModeStatus()
                settingsViewModel?.refreshHardenedModeStatus()
                while (backStack.size > 1) {
                    backStack.removeLastOrNull()
                }
                if (backStack.lastOrNull() != DryToastRoute.DisableHardenedMode) {
                    backStack.add(DryToastRoute.DisableHardenedMode)
                }
            }
            DEEP_LINK_SETTINGS_LOCK -> {
                while (backStack.size > 1) {
                    backStack.removeLastOrNull()
                }
                if (backStack.lastOrNull() != DryToastRoute.SettingsLock) {
                    backStack.add(DryToastRoute.SettingsLock)
                }
            }
        }
        onConsumeDeepLink()
    }

    val topRoute = backStack.lastOrNull()
    LaunchedEffect(topRoute) {
        if (topRoute == DryToastRoute.Home) {
            settingsViewModel?.releaseLoadedApps()
        }
    }

    LaunchedEffect(searchUiState.isSettingsLocked, topRoute) {
        val liveTopRoute = backStack.lastOrNull()
        if (searchUiState.isSettingsLocked &&
            backStack.size > 1 &&
            liveTopRoute != DryToastRoute.DisableHardenedMode &&
            liveTopRoute != DryToastRoute.SettingsLock
        ) {
            while (backStack.size > 1) {
                backStack.removeLastOrNull()
            }
            hostActions.onShowSettingsLockedToast()
        }
    }

    val popBackIfNotRoot: () -> Unit = {
        if (backStack.size > 1) {
            backStack.removeLastOrNull()
        }
    }

    val saveableDecorator = rememberSaveableStateHolderNavEntryDecorator<NavKey>()
    val viewModelDecorator = rememberViewModelStoreNavEntryDecorator<NavKey>(
        viewModelStoreOwner = hostViewModelStoreOwner,
        isSharedScopeActiveInBackStack = { sharedKey ->
            sharedKey == SETTINGS_GRAPH_VIEW_MODEL_SCOPE_KEY &&
                backStack.any { it.isSettingsGraphRoute() }
        },
    )
    val entryDecorators = remember(saveableDecorator, viewModelDecorator) {
        listOf(saveableDecorator, viewModelDecorator)
    }

    BoxWithConstraints(
        modifier = modifier.fillMaxSize(),
    ) {
        val rawIsExpandedSettings = maxWidth >= SETTINGS_EXPANDED_BREAKPOINT
        var baseConfigureAppsFilter by rememberSaveable { mutableStateOf(AppListFilter.ALL) }
        var baseConfigureAppsExpandedAppId by rememberSaveable { mutableStateOf<String?>(null) }
        val inSettingsHierarchy = backStack.any { it.isSettingsGraphRoute() }
        LaunchedEffect(inSettingsHierarchy) {
            if (!inSettingsHierarchy) {
                baseConfigureAppsFilter = AppListFilter.ALL
                baseConfigureAppsExpandedAppId = null
            }
        }
        val isExpandedSettings = rememberSyncedExpandedSettingsState(
            backStack = backStack,
            rawIsExpanded = rawIsExpandedSettings,
            defaultConfigureAppsRoute = DryToastRoute.ConfigureApps(profileId = null),
        )
        val settingsTwoPaneStrategy = rememberSettingsTwoPaneSceneStrategy<NavKey>(
            isExpanded = isExpandedSettings,
        ) {
            val activeSettingsVm = resolveSettingsGraphViewModel()
            val settingsUiState by activeSettingsVm.uiState.collectAsStateWithLifecycle()
            ConfigureAppsRoute(
                profileId = null,
                settingsUiState = settingsUiState,
                settingsViewModel = activeSettingsVm,
                hapticEngine = hapticEngine,
                baseConfigureAppsFilter = baseConfigureAppsFilter,
                onBaseConfigureAppsFilterChange = { baseConfigureAppsFilter = it },
                baseConfigureAppsExpandedAppId = baseConfigureAppsExpandedAppId,
                onBaseConfigureAppsExpandedAppIdChange = { baseConfigureAppsExpandedAppId = it },
                onBack = popBackIfNotRoot,
                ensureLoadedOnMount = true,
            )
        }
        val sceneStrategies = remember(settingsTwoPaneStrategy) {
            listOf(settingsTwoPaneStrategy, SinglePaneSceneStrategy())
        }

        NavDisplay(
            backStack = backStack,
            modifier = Modifier.semantics { testTagsAsResourceId = true },
            entryDecorators = entryDecorators,
            sceneStrategies = sceneStrategies,
            onBack = popBackIfNotRoot,
            transitionSpec = {
                fadeIn(
                    animationSpec = DryToastMotion.opticalTween(DryToastMotion.SHUTTER_OPEN_DURATION_MS),
                ) togetherWith fadeOut(
                    animationSpec = DryToastMotion.opticalTween(DryToastMotion.SHUTTER_CLOSE_DURATION_MS),
                )
            },
            popTransitionSpec = {
                fadeIn(
                    animationSpec = DryToastMotion.opticalTween(DryToastMotion.SHUTTER_OPEN_DURATION_MS),
                ) togetherWith fadeOut(
                    animationSpec = DryToastMotion.opticalTween(DryToastMotion.SHUTTER_CLOSE_DURATION_MS),
                )
            },
            predictivePopTransitionSpec = {
                fadeIn(
                    animationSpec = DryToastMotion.opticalTween(DryToastMotion.SHUTTER_OPEN_DURATION_MS),
                ) togetherWith fadeOut(
                    animationSpec = DryToastMotion.opticalTween(DryToastMotion.SHUTTER_CLOSE_DURATION_MS),
                )
            },
            entryProvider = entryProvider {
                entry<DryToastRoute.Onboarding> {
                    OnboardingScreen(
                        isDefaultLauncher = isDefaultLauncher,
                        onRequestDefaultLauncher = hostActions.onRequestDefaultLauncher,
                        onCompleteOnboarding = {
                            onResetOnboardingInitialPage()
                            searchViewModel.completeOnboarding()
                            settingsViewModel?.completeOnboarding()
                        },
                        showRoleRequiredWarning = searchUiState.showRoleRequiredWarning,
                        hapticEngine = hapticEngine,
                        initialPage = onboardingInitialPage,
                        availableApps = searchUiState.onboardingAvailableApps,
                        gamePackageNames = searchUiState.onboardingGamePackages,
                        selectedQuickActions = searchUiState.onboardingSelectedQuickActions,
                        selectedGuardedComponents = searchUiState.onboardingSelectedGuardedComponents,
                        dialerPackageName = searchUiState.onboardingDialerPackage,
                        onRequestLoadApps = searchViewModel::loadOnboardingAppsIfNeeded,
                        onEnterQuickActionsStep = searchViewModel::initializeOnboardingQuickActionsDefaultsIfNeeded,
                        onQuickActionsChanged = searchViewModel::setOnboardingQuickActions,
                        onEnterGuardDistractionsStep = searchViewModel::initializeOnboardingGuardedDefaultsIfNeeded,
                        onGuardedComponentsChanged = searchViewModel::setOnboardingGuardedComponents,
                        onSkipFromPhilosophyPage = searchViewModel::skipOnboardingToActivationWithDefaults,
                    )
                }

                entry<DryToastRoute.Home> {
                    DryToastHomeScreen(
                        viewModel = searchViewModel,
                        appLauncher = appLauncher,
                        hapticEngine = hapticEngine,
                        onDismissIme = hostActions.onDismissIme,
                        antiMetricsRepository = antiMetricsRepository,
                        ratingPromptController = ratingPromptController,
                        isDefaultLauncher = isDefaultLauncher,
                        onRequestDefaultLauncher = hostActions.onRequestDefaultLauncher,
                        onOpenSettings = {
                            if (searchUiState.isSettingsLocked) {
                                hostActions.onShowSettingsLockedToast()
                            } else if (backStack.lastOrNull() != DryToastRoute.Settings) {
                                backStack.add(DryToastRoute.Settings)
                            }
                        },
                        onActivateHomeSetupPrompt = { promptKind ->
                            if (searchUiState.isSettingsLocked) {
                                hostActions.onShowSettingsLockedToast()
                            } else {
                                if (!backStack.contains(DryToastRoute.Settings)) {
                                    backStack.add(DryToastRoute.Settings)
                                }
                                if (promptKind == HomeSetupPromptKind.SET_UP_FOCUS_PROFILE) {
                                    navigateFromSettingsMaster(
                                        backStack = backStack,
                                        target = DryToastRoute.Profiles,
                                        isExpanded = isExpandedSettings,
                                    )
                                }
                            }
                        },
                        onResolveCapabilityIssue = { capability ->
                            when (capability) {
                                ProfileCapability.EXACT_ALARM -> {
                                    hostActions.onRequestExactAlarmPermission()
                                }
                                ProfileCapability.BACKGROUND_LOCATION -> {
                                    hostActions.onResolveBackgroundLocationCapability()
                                }
                                ProfileCapability.NFC_HARDWARE_ENABLED -> {
                                    val opened = hostActions.onOpenNfcSettings()
                                    if (!opened) {
                                        if (searchUiState.isSettingsLocked) {
                                            hostActions.onShowSettingsLockedToast()
                                        } else if (backStack.lastOrNull() != DryToastRoute.Profiles) {
                                            backStack.add(DryToastRoute.Profiles)
                                        }
                                    }
                                }
                            }
                        },
                        onApplyPureBlackWallpaper = hostActions.onApplyPureBlackWallpaper,
                        onSendFeedback = hostActions.onSendFeedback,
                    )
                }

                entry<DryToastRoute.Settings>(
                    metadata = SettingsTwoPaneSceneStrategy.masterMetadata(),
                ) {
                    val activeSettingsVm = resolveSettingsGraphViewModel()
                    val settingsUiState by activeSettingsVm.uiState.collectAsStateWithLifecycle()
                    SettingsRoute(
                        settingsUiState = settingsUiState,
                        settingsViewModel = activeSettingsVm,
                        onBack = { exitSettingsFromMaster(backStack) },
                        onNavigateToConfigureApps = {
                            navigateFromSettingsMaster(
                                backStack = backStack,
                                target = DryToastRoute.ConfigureApps(profileId = null),
                                isExpanded = isExpandedSettings,
                            )
                        },
                        onNavigateToProfiles = {
                            navigateFromSettingsMaster(backStack, DryToastRoute.Profiles, isExpandedSettings)
                        },
                        onNavigateToAppearance = {
                            navigateFromSettingsMaster(backStack, DryToastRoute.Appearance, isExpandedSettings)
                        },
                        onNavigateToHardenedMode = {
                            navigateFromSettingsMaster(backStack, DryToastRoute.HardenedMode, isExpandedSettings)
                        },
                        onNavigateToBreakGlass = {
                            navigateFromSettingsMaster(backStack, DryToastRoute.BreakGlass, isExpandedSettings)
                        },
                        onNavigateToManagedApps = {
                            navigateFromSettingsMaster(
                                backStack,
                                DryToastRoute.ManagedApps(profileId = null),
                                isExpandedSettings,
                            )
                        },
                        onNavigateToUrlLists = {
                            navigateFromSettingsMaster(backStack, DryToastRoute.UrlLists, isExpandedSettings)
                        },
                        onApplyPureBlackWallpaperAsync = hostActions.onApplyPureBlackWallpaperAsync,
                        onSendFeedback = hostActions.onSendFeedback,
                        hapticEngine = hapticEngine,
                    )
                }

                entry<DryToastRoute.Appearance>(
                    metadata = SettingsTwoPaneSceneStrategy.detailMetadata(
                        section = SettingsDetailSection.APPEARANCE,
                    ),
                ) {
                    val activeSettingsVm = resolveSettingsGraphViewModel()
                    AppearanceEditorRoute(
                        viewModel = activeSettingsVm,
                        activeProfiles = searchUiState.activeProfiles,
                        onBack = popBackIfNotRoot,
                        hapticEngine = hapticEngine,
                    )
                }

                entry<DryToastRoute.HardenedMode>(
                    metadata = SettingsTwoPaneSceneStrategy.detailMetadata(
                        section = SettingsDetailSection.HARDENED_MODE,
                    ),
                ) {
                    val activeSettingsVm = resolveSettingsGraphViewModel()
                    val settingsUiState by activeSettingsVm.uiState.collectAsStateWithLifecycle()
                    LaunchedEffect(activeSettingsVm) {
                        activeSettingsVm.refreshHardenedModeStatus()
                    }
                    HardenedModeScreen(
                        isHardenedModeActive = settingsUiState.isHardenedModeActive,
                        blockNewAppInstalls = settingsUiState.general.blockNewAppInstalls,
                        hardenedOwnerName = settingsUiState.general.effectiveHardenedOwnerName(),
                        hardenedLockScreenInfo = settingsUiState.general.hardenedLockScreenInfo,
                        isSettingsLocked = settingsUiState.isSettingsLocked,
                        onToggleBlockNewAppInstalls = activeSettingsVm::updateBlockNewAppInstalls,
                        onSaveLockScreenText = activeSettingsVm::updateHardenedLockScreenText,
                        onBack = popBackIfNotRoot,
                    )
                }

                entry<DryToastRoute.BreakGlass>(
                    metadata = SettingsTwoPaneSceneStrategy.detailMetadata(
                        section = SettingsDetailSection.BREAK_GLASS,
                    ),
                ) {
                    val activeSettingsVm = resolveSettingsGraphViewModel()
                    val settingsUiState by activeSettingsVm.uiState.collectAsStateWithLifecycle()
                    BreakGlassScreen(
                        breakGlassTagUid = settingsUiState.general.normalizedBreakGlassTagUid(),
                        breakGlassDurationMinutes = settingsUiState.general.breakGlassDurationMinutes,
                        breakGlassUntilEpochMillis = settingsUiState.breakGlassUntilEpochMillis,
                        savedTriggers = settingsUiState.savedTriggers,
                        isSettingsLocked = settingsUiState.isSettingsLocked,
                        onSaveBreakGlassTagUid = activeSettingsVm::updateBreakGlassTagUid,
                        onUpdateDurationMinutes = activeSettingsVm::updateBreakGlassDurationMinutes,
                        onEndBreakGlassEarly = activeSettingsVm::endBreakGlassEarly,
                        onSetNfcRegistrationListener = hostActions.onBindNfcRegistrationListener,
                        nowEpochMillisProvider = nowEpochMillisProvider,
                        onBack = popBackIfNotRoot,
                    )
                }

                entry<DryToastRoute.DisableHardenedMode> {
                    val isHardenedModeActive by searchViewModel.isHardenedModeActiveFlow.collectAsStateWithLifecycle()
                    LaunchedEffect(Unit) {
                        searchViewModel.refreshHardenedModeStatus()
                    }
                    DisableHardenedModeScreen(
                        isHardenedModeActive = isHardenedModeActive,
                        nowEpochMillisProvider = nowEpochMillisProvider,
                        onConfirmDisable = {
                            hostActions.onConfirmDisableHardenedMode(popBackIfNotRoot)
                        },
                        onCancel = popBackIfNotRoot,
                    )
                }

                entry<DryToastRoute.SettingsLock> {
                    SettingsLockScreen(
                        isSettingsLocked = searchUiState.isSettingsLocked,
                        nowEpochMillisProvider = nowEpochMillisProvider,
                        onConfirmSetSettingsLocked = { locked ->
                            hostActions.onConfirmSetSettingsLocked(locked, popBackIfNotRoot)
                        },
                        onCancel = popBackIfNotRoot,
                    )
                }

                entry<DryToastRoute.Profiles>(
                    metadata = SettingsTwoPaneSceneStrategy.detailMetadata(
                        section = SettingsDetailSection.PROFILES,
                    ),
                ) {
                    val activeSettingsVm = resolveSettingsGraphViewModel()
                    val settingsUiState by activeSettingsVm.uiState.collectAsStateWithLifecycle()
                    // Collect GPS & location telemetry strictly inside Profiles so location ticks
                    // never invalidate the root NavDisplay or Home/Settings destinations.
                    val currentLocation by locationSource.currentLocation.collectAsStateWithLifecycle()
                    val locationTelemetry by locationSource.telemetry.collectAsStateWithLifecycle()

                    ProfilesScreen(
                        profiles = settingsUiState.customProfiles,
                        onSaveProfile = activeSettingsVm::saveCustomProfile,
                        onDeleteProfile = activeSettingsVm::deleteCustomProfile,
                        onReorderProfiles = activeSettingsVm::reorderCustomProfiles,
                        onConfigureProfileApps = { profileId ->
                            backStack.add(DryToastRoute.ConfigureApps(profileId = profileId))
                        },
                        onBack = popBackIfNotRoot,
                        hapticEngine = hapticEngine,
                        canScheduleExactAlarms = hostActions.canScheduleExactAlarms,
                        onRequestExactAlarmPermission = hostActions.onRequestExactAlarmPermission,
                        currentLocation = currentLocation,
                        locationTelemetry = locationTelemetry,
                        onUseCurrentLocation = { onResolved ->
                            hostActions.onRequestLocation(onResolved)
                        },
                        onOpenMapApp = hostActions.onOpenExternalMap,
                        onEnsureLocationPermissionForProfile = {
                            hostActions.onRequestLocation(null)
                        },
                        savedTriggers = settingsUiState.savedTriggers,
                        onSaveTrigger = activeSettingsVm::saveTrigger,
                        onDeleteTrigger = activeSettingsVm::deleteTrigger,
                        onRegisterNfcScanListener = hostActions.onBindNfcScanListener,
                        onRegisterNfcRegistrationListener = hostActions.onBindNfcRegistrationListener,
                        reservedBreakGlassTagUid = settingsUiState.general.normalizedBreakGlassTagUid(),
                    )
                }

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
                        onBaseConfigureAppsFilterChange = { baseConfigureAppsFilter = it },
                        baseConfigureAppsExpandedAppId = baseConfigureAppsExpandedAppId,
                        onBaseConfigureAppsExpandedAppIdChange = { baseConfigureAppsExpandedAppId = it },
                        onBack = popBackIfNotRoot,
                        ensureLoadedOnMount = true,
                        onNavigateToManagedApps = route.profileId?.let { targetProfileId ->
                            {
                                backStack.add(DryToastRoute.ManagedApps(profileId = targetProfileId))
                            }
                        },
                    )
                }

                registerAppRestrictionsEntries(
                    backStack = backStack,
                    resolveSettingsGraphViewModel = { resolveSettingsGraphViewModel() },
                    onBack = popBackIfNotRoot,
                )
            },
        )
    }
}
