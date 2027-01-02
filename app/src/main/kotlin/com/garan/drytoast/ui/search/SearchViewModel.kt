package com.garan.drytoast.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.garan.drytoast.core.cascading.CascadingResolutionEngine
import com.garan.drytoast.core.gatekeeper.IntentGatekeeper
import com.garan.drytoast.core.model.AppAccessState
import com.garan.drytoast.core.model.AppAssignment
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.DryToastSettings
import com.garan.drytoast.core.model.FrictionPolicy
import com.garan.drytoast.core.model.GeneralSettings
import com.garan.drytoast.core.model.InstalledApp
import com.garan.drytoast.core.model.Profile
import com.garan.drytoast.core.model.ScannedTag
import com.garan.drytoast.core.onboarding.OnboardingDistractionSuggester
import com.garan.drytoast.core.onboarding.OnboardingEssentialSuggester
import com.garan.drytoast.core.onboarding.StarterProfileLabels
import com.garan.drytoast.core.port.AppAccessController
import com.garan.drytoast.core.port.ClockSource
import com.garan.drytoast.core.port.HapticEngine
import com.garan.drytoast.core.port.LaunchResult
import com.garan.drytoast.core.port.LocationSource
import com.garan.drytoast.core.port.NfcReaderSource
import com.garan.drytoast.core.port.NoOpAppAccessController
import com.garan.drytoast.core.port.NoOpHapticEngine
import com.garan.drytoast.core.port.NoOpNfcReaderSource
import com.garan.drytoast.core.port.NoOpScheduleAlarmScheduler
import com.garan.drytoast.core.port.PackageChangeEvent
import com.garan.drytoast.core.port.PackageIndexSource
import com.garan.drytoast.core.port.ProfileCapabilityChecker
import com.garan.drytoast.core.port.ScheduleAlarmScheduler
import com.garan.drytoast.core.port.SettingsRepository
import com.garan.drytoast.core.port.SystemClockSource
import com.garan.drytoast.core.runtime.ProfileRuntimeCoordinator
import com.garan.drytoast.core.runtime.ProfileRuntimeSnapshot
import com.garan.drytoast.core.runtime.TagScanRuntimeResult
import com.garan.drytoast.core.search.ActionCandidate
import com.garan.drytoast.core.search.AppSearchCandidate
import com.garan.drytoast.core.search.FuzzyMatcher
import com.garan.drytoast.core.search.SearchEngine
import com.garan.drytoast.core.search.SearchItem
import com.garan.drytoast.core.search.ShortcutSearchCandidate
import com.garan.drytoast.core.settings.SettingsNormalizer
import com.garan.drytoast.schedule.ScheduleTransitionNotifier
import com.garan.drytoast.ui.launcher.DialerPackageResolver
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toImmutableSet
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.random.Random

class SearchViewModel(
    private val packageIndexSource: PackageIndexSource,
    private val hapticEngine: HapticEngine = NoOpHapticEngine,
    private val gatekeeper: IntentGatekeeper = IntentGatekeeper(),
    private val searchEngine: SearchEngine = SearchEngine(
        gatekeeper = gatekeeper,
        matcher = FuzzyMatcher(),
    ),
    defaultDialerPackage: String = DialerPackageResolver.FALLBACK_DIALER_PACKAGE,
    private val dialerPackageResolver: () -> String = { defaultDialerPackage },
    actions: List<ActionCandidate> = emptyList(),
    initialProfile: Profile = Profile(
        id = "ambient",
        name = "Ambient",
        defaultAccess = AppAccessState.Direct,
        appRules = emptyMap(),
    ),
    private val settingsRepository: SettingsRepository? = null,
    private val cascadingEngine: CascadingResolutionEngine = CascadingResolutionEngine(),
    private val clockSource: ClockSource = SystemClockSource,
    scheduleAlarmScheduler: ScheduleAlarmScheduler = NoOpScheduleAlarmScheduler,
    private val capabilityChecker: ProfileCapabilityChecker = ProfileCapabilityChecker { true },
    locationSource: LocationSource? = null,
    private val nfcReaderSource: NfcReaderSource = NoOpNfcReaderSource,
    private val appAccessController: AppAccessController = NoOpAppAccessController,
    private val nowEpochMillisProvider: () -> Long = { System.currentTimeMillis() },
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val random: Random = Random.Default,
    runtimeCoordinator: ProfileRuntimeCoordinator? = null,
    private val starterProfileLabelsProvider: () -> StarterProfileLabels = { StarterProfileLabels() },
) : ViewModel() {

    @Volatile
    private var cachedDialerPackage: String? = null

    private val currentDialerPackage: String
        get() = cachedDialerPackage ?: refreshDialerPackage()

    private fun refreshDialerPackage(): String = dialerPackageResolver().also { cachedDialerPackage = it }

    private val _uiState = MutableStateFlow(SearchUiState(isSettingsLoaded = settingsRepository == null))
    val uiState: StateFlow<SearchUiState> = _uiState.asStateFlow()

    val isHardenedModeActiveFlow: StateFlow<Boolean>
        get() = appAccessController.isDeviceOwnerFlow

    fun isHardenedModeActive(): Boolean = appAccessController.isDeviceOwner()

    fun refreshHardenedModeStatus() {
        appAccessController.isDeviceOwner()
    }

    fun setSettingsSessionGraceActive(active: Boolean) {
        settingsRepository?.setSettingsSessionGraceActive(active)
    }

    @Volatile
    private var onboardingCompletedOverride: Boolean? = null

    fun setShowRoleRequiredWarning(show: Boolean) {
        _uiState.update { current ->
            if (current.showRoleRequiredWarning == show) current else current.copy(showRoleRequiredWarning = show)
        }
    }

    private val isOnboardingAppsLoaded = AtomicBoolean(false)
    private val onboardingWriteMutex = Mutex()
    private var persistedManagedGuardedKeys: Set<ComponentKey> = emptySet()

    private fun enqueueOnboardingIo(block: suspend () -> Unit) {
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            onboardingWriteMutex.withLock {
                withContext(ioDispatcher) {
                    block()
                }
            }
        }
    }

    fun loadOnboardingAppsIfNeeded() {
        if (!isOnboardingAppsLoaded.compareAndSet(false, true)) return
        viewModelScope.launch(ioDispatcher) {
            val dialerPkg = refreshDialerPackage()
            val apps = packageIndexSource.getInstalledApps()
                .filterNot { it.component.packageName == dialerPkg }
                .sortedBy { it.label.lowercase() }
                .toImmutableList()
            val gamePackages = packageIndexSource.getGamePackageNames().toImmutableSet()
            if (isOnboardingAppsLoaded.get()) {
                _uiState.update { current ->
                    current.copy(
                        onboardingAvailableApps = apps,
                        onboardingGamePackages = gamePackages,
                        onboardingDialerPackage = dialerPkg,
                    )
                }
            }
        }
    }

    fun releaseOnboardingApps() {
        val hadLoadedApps = isOnboardingAppsLoaded.getAndSet(false)
        if (!hadLoadedApps &&
            _uiState.value.onboardingAvailableApps.isEmpty() &&
            !_uiState.value.hasInitializedOnboardingQuickActions &&
            !_uiState.value.hasInitializedOnboardingGuarded
        ) {
            return
        }
        _uiState.update { current ->
            current.copy(
                onboardingAvailableApps = persistentListOf(),
                onboardingGamePackages = persistentSetOf(),
                onboardingSelectedGuardedComponents = persistentSetOf(),
                hasInitializedOnboardingQuickActions = false,
                hasInitializedOnboardingGuarded = false,
            )
        }
    }

    /**
     * Pre-selects up to [DEFAULT_PRECHECKED_QUICK_ACTIONS_COUNT] suggested essential tools once
     * when the user enters Onboarding Step 2 ("Pin Daily Tools") and no Quick Actions are pinned yet.
     * Subsequent visits back/forward preserve the user's explicit selections (including `0 / 7`).
     */
    fun initializeOnboardingQuickActionsDefaultsIfNeeded() {
        val current = _uiState.value
        if (current.hasInitializedOnboardingQuickActions || current.onboardingAvailableApps.isEmpty()) return
        if (current.onboardingSelectedQuickActions.isNotEmpty()) {
            _uiState.update { it.copy(hasInitializedOnboardingQuickActions = true) }
            return
        }
        val suggested = OnboardingEssentialSuggester.suggest(
            installedApps = current.onboardingAvailableApps,
            dialerPackageName = current.onboardingDialerPackage,
        ).suggested.take(DEFAULT_PRECHECKED_QUICK_ACTIONS_COUNT)
        setOnboardingQuickActions(suggested)
    }

    /**
     * Invoked when the user taps `Skip` on Onboarding Step 1 (`01 // PHILOSOPHY`) to jump straight
     * to Activation while still pre-populating sensible Quick Action essentials and Guarded
     * distraction defaults rather than leaving an empty unconfigured home screen.
     *
     * Serialized through [onboardingWriteMutex] with `CoroutineStart.UNDISPATCHED` so a subsequent
     * rapid `completeOnboarding()` call always waits for default Quick Actions and Guarded apps to
     * commit before seeding Starter Profiles.
     */
    fun skipOnboardingToActivationWithDefaults() {
        val repo = settingsRepository
        enqueueOnboardingIo {
            val dialerPkg = refreshDialerPackage()
            val currentState = _uiState.value
            val currentApps = currentState.onboardingAvailableApps.ifEmpty {
                packageIndexSource.getInstalledApps()
                    .filterNot { it.component.packageName == dialerPkg }
                    .sortedBy { it.label.lowercase() }
                    .toImmutableList()
            }
            val currentGames = currentState.onboardingGamePackages.ifEmpty {
                packageIndexSource.getGamePackageNames().toImmutableSet()
            }
            if (!_uiState.value.generalSettings.hasCompletedOnboarding) {
                isOnboardingAppsLoaded.set(true)
                _uiState.update { current ->
                    current.copy(
                        onboardingAvailableApps = currentApps,
                        onboardingGamePackages = currentGames,
                        onboardingDialerPackage = dialerPkg,
                    )
                }
            }
            var effectiveQuick = _uiState.value.onboardingSelectedQuickActions
            if (!_uiState.value.hasInitializedOnboardingQuickActions && effectiveQuick.isEmpty()) {
                val suggestedQuick = OnboardingEssentialSuggester.suggest(
                    installedApps = currentApps,
                    dialerPackageName = dialerPkg,
                ).suggested.take(DEFAULT_PRECHECKED_QUICK_ACTIONS_COUNT)
                val normalizedQuick = SettingsNormalizer.normalizeQuickActions(suggestedQuick).toImmutableList()
                effectiveQuick = normalizedQuick
                _uiState.update { current ->
                    current.copy(
                        onboardingSelectedQuickActions = normalizedQuick,
                        hasInitializedOnboardingQuickActions = true,
                    )
                }
                repo?.setQuickActions(normalizedQuick)
            }
            if (!_uiState.value.hasInitializedOnboardingGuarded) {
                val suggestedGuarded = OnboardingDistractionSuggester.suggest(
                    installedApps = currentApps,
                    gamePackageNames = currentGames,
                    pinnedQuickActions = effectiveQuick,
                    dialerPackageName = dialerPkg,
                ).suggested
                    .asSequence()
                    .map { it.component }
                    .filterNot { it.packageName == dialerPkg }
                    .toImmutableSet()
                val previouslyManaged = persistedManagedGuardedKeys
                persistedManagedGuardedKeys = suggestedGuarded
                if (!_uiState.value.generalSettings.hasCompletedOnboarding) {
                    _uiState.update { current ->
                        current.copy(
                            onboardingSelectedGuardedComponents = suggestedGuarded,
                            hasInitializedOnboardingGuarded = true,
                        )
                    }
                }
                repo?.transformBaseProfile { base ->
                    val updatedAssignments = base.appAssignments.toMutableMap()
                    for (removed in previouslyManaged - suggestedGuarded) {
                        if (updatedAssignments[removed] is AppAssignment.Guarded) {
                            updatedAssignments.remove(removed)
                        }
                    }
                    for (added in suggestedGuarded) {
                        updatedAssignments[added] = AppAssignment.Guarded()
                    }
                    base.copy(appAssignments = updatedAssignments)
                }
            }
        }
    }

    fun setOnboardingQuickActions(quickActions: List<InstalledApp>) {
        val normalized = SettingsNormalizer.normalizeQuickActions(quickActions).toImmutableList()
        _uiState.update { current ->
            current.copy(
                onboardingSelectedQuickActions = normalized,
                hasInitializedOnboardingQuickActions = true,
            )
        }
        val repo = settingsRepository ?: return
        enqueueOnboardingIo {
            repo.setQuickActions(normalized)
        }
    }

    /**
     * Pre-checks high-intent distraction suggestions once when the user reaches Onboarding Step 3
     * ("Guard Distractions"), excluding any app already pinned as a Quick Action in Step 2.
     * Subsequent visits back/forward preserve the user's explicit ticks/unticks.
     */
    fun initializeOnboardingGuardedDefaultsIfNeeded() {
        val current = _uiState.value
        if (current.hasInitializedOnboardingGuarded || current.onboardingAvailableApps.isEmpty()) return
        val suggested = OnboardingDistractionSuggester.suggest(
            installedApps = current.onboardingAvailableApps,
            gamePackageNames = current.onboardingGamePackages,
            pinnedQuickActions = current.onboardingSelectedQuickActions,
            dialerPackageName = current.onboardingDialerPackage,
        ).suggested.mapTo(LinkedHashSet()) { it.component }
        setOnboardingGuardedComponents(suggested)
    }

    fun setOnboardingGuardedComponents(guardedComponents: Set<ComponentKey>) {
        val dialerPkg = _uiState.value.onboardingDialerPackage
        val sanitized = guardedComponents
            .filterNot { dialerPkg != null && it.packageName == dialerPkg }
            .toImmutableSet()

        _uiState.update { current ->
            current.copy(
                onboardingSelectedGuardedComponents = sanitized,
                hasInitializedOnboardingGuarded = true,
            )
        }
        val repo = settingsRepository
        enqueueOnboardingIo {
            val previouslyManaged = persistedManagedGuardedKeys
            persistedManagedGuardedKeys = sanitized
            repo?.transformBaseProfile { base ->
                val updatedAssignments = base.appAssignments.toMutableMap()
                for (removed in previouslyManaged - sanitized) {
                    if (updatedAssignments[removed] is AppAssignment.Guarded) {
                        updatedAssignments.remove(removed)
                    }
                }
                for (added in sanitized) {
                    updatedAssignments[added] = AppAssignment.Guarded()
                }
                base.copy(appAssignments = updatedAssignments)
            }
        }
    }

    fun dismissHomeSetupPrompt() {
        _uiState.update { current ->
            current.copy(
                generalSettings = current.generalSettings.copy(hasDismissedHomeSetupPrompt = true),
                homeSetupPrompt = null,
            )
        }
        val repo = settingsRepository ?: return
        viewModelScope.launch(ioDispatcher) {
            repo.setHasDismissedHomeSetupPrompt(true)
        }
    }

    fun completeOnboarding(seedStarterProfiles: Boolean = true) {
        val currentState = _uiState.value
        val alreadyMarkedComplete =
            (
                currentState.isSettingsLoaded &&
                    currentState.generalSettings.hasCompletedOnboarding &&
                    onboardingCompletedOverride == null
                ) ||
                onboardingCompletedOverride == true
        val nowMillis = nowEpochMillisProvider()
        onboardingCompletedOverride = true
        if (!alreadyMarkedComplete) {
            _uiState.update { current ->
                val nextGeneral = current.generalSettings.copy(
                    hasCompletedOnboarding = true,
                    onboardingCompletedAtEpochMillis =
                    current.generalSettings.onboardingCompletedAtEpochMillis ?: nowMillis,
                )
                current.copy(
                    generalSettings = nextGeneral,
                    showRoleRequiredWarning = false,
                )
            }
        } else {
            setShowRoleRequiredWarning(false)
        }
        val repo = settingsRepository
        val starterLabels = if (seedStarterProfiles && !alreadyMarkedComplete) {
            starterProfileLabelsProvider()
        } else {
            null
        }
        enqueueOnboardingIo {
            persistedManagedGuardedKeys = emptySet()
            releaseOnboardingApps()
            if (repo != null) {
                if (!alreadyMarkedComplete) {
                    repo.setHasCompletedOnboarding(completed = true, completedAtEpochMillis = nowMillis)
                }
                if (starterLabels != null) {
                    repo.seedStarterProfilesIfEmpty(starterLabels)
                }
            }
        }
    }

    fun resetOnboarding() {
        val currentState = _uiState.value
        if (currentState.isSettingsLoaded &&
            !currentState.generalSettings.hasCompletedOnboarding &&
            onboardingCompletedOverride == null
        ) {
            return
        }
        onboardingCompletedOverride = false
        _uiState.update { current ->
            current.copy(
                generalSettings = current.generalSettings.copy(hasCompletedOnboarding = false),
                homeSetupPrompt = null,
            )
        }
        val repo = settingsRepository ?: return
        enqueueOnboardingIo {
            repo.setHasCompletedOnboarding(false)
        }
    }

    fun reenterOnboardingForDebug(resetPrompt: Boolean = false) {
        val nowMillis = nowEpochMillisProvider()
        onboardingCompletedOverride = false
        _uiState.update { current ->
            val updatedGen = if (resetPrompt) {
                current.generalSettings.copy(
                    hasCompletedOnboarding = false,
                    hasDismissedHomeSetupPrompt = false,
                    onboardingCompletedAtEpochMillis = nowMillis,
                )
            } else {
                current.generalSettings.copy(hasCompletedOnboarding = false)
            }
            current.copy(
                generalSettings = updatedGen,
                showRoleRequiredWarning = false,
                homeSetupPrompt = null,
            )
        }
        val repo = settingsRepository ?: return
        enqueueOnboardingIo {
            repo.setHasCompletedOnboarding(false)
            if (resetPrompt) {
                repo.resetHomeSetupPromptWindow(nowMillis)
            }
        }
    }

    private val candidatesMutex = Mutex()

    @Volatile
    private var candidates: List<AppSearchCandidate> = emptyList()

    @Volatile
    private var shortcutCandidates: List<ShortcutSearchCandidate> = emptyList()

    private fun activeShortcutCandidates(
        settings: GeneralSettings = _uiState.value.generalSettings,
    ): List<ShortcutSearchCandidate> = if (settings.showAppShortcutsInSearch) shortcutCandidates else emptyList()

    @Volatile
    private var currentActions: List<ActionCandidate> = actions

    @Volatile
    private var activeProfile: Profile = initialProfile

    fun updateActions(newActions: List<ActionCandidate>) {
        if (currentActions == newActions) return
        currentActions = newActions
        val currentQuery = _uiState.value.query
        if (currentQuery.isNotBlank()) {
            performSearch(currentQuery)
        }
    }

    private val isIndexInitialized = AtomicBoolean(false)

    @Volatile
    private var lastObservedLocaleTags: String? = null

    private var lastDecisiveCandidateKey: String? = null
    private val snapshotApplyLock = Any()
    private var lastAppliedSnapshotGeneration: Long = 0L

    private val coordinator: ProfileRuntimeCoordinator = runtimeCoordinator
        ?: ProfileRuntimeCoordinator(
            settingsRepository = settingsRepository,
            packageIndexSourceProvider = { packageIndexSource },
            dialerPackageResolver = ::refreshDialerPackage,
            locationSource = locationSource,
            hapticEngine = hapticEngine,
            scheduleAlarmScheduler = scheduleAlarmScheduler,
            appAccessController = appAccessController,
            clockSource = clockSource,
            nowEpochMillisProvider = nowEpochMillisProvider,
            cascadingEngine = cascadingEngine,
            random = random,
        )

    internal val isIndexLoaded: Boolean
        get() = isIndexInitialized.get()

    init {
        viewModelScope.launch(ioDispatcher) {
            coordinator.latestSnapshot.filterNotNull().collect { snapshot ->
                applySnapshotToUi(snapshot)
            }
        }
        if (settingsRepository != null) {
            viewModelScope.launch(ioDispatcher) {
                settingsRepository.observeSettings().collect { settings ->
                    val snapshot = coordinator.onSettingsObserved(
                        settings = settings,
                        loadedCandidateComponents = loadedCandidateComponents(),
                    )
                    applySnapshotToUi(snapshot)
                }
            }
            viewModelScope.launch(ioDispatcher) {
                ScheduleTransitionNotifier.events.collect {
                    coordinator.reconcile(
                        loadedCandidateComponents = loadedCandidateComponents(),
                        refreshLocationOnGeo = true,
                    )?.let(::applySnapshotToUi)
                }
            }
            if (locationSource != null) {
                viewModelScope.launch(ioDispatcher) {
                    locationSource.currentLocation.collectLatest {
                        coordinator.reconcile(
                            loadedCandidateComponents = loadedCandidateComponents(),
                        )?.let(::applySnapshotToUi)
                    }
                }
            }
        }
        viewModelScope.launch(ioDispatcher) {
            appAccessController.isDeviceOwnerFlow.collect {
                coordinator.latestSnapshot.value?.let(::applySnapshotToUi)
            }
        }
        viewModelScope.launch(ioDispatcher) {
            nfcReaderSource.tagScans.collect { rawUid ->
                processScannedNfcTag(rawUid)
            }
        }
    }

    private fun loadedCandidateComponents(): List<ComponentKey> = candidates.map { it.component }

    private fun resolveLiveAccess(
        component: ComponentKey,
        dialerPkg: String = refreshDialerPackage(),
    ): AppAccessState {
        val isDefaultDialer = component.packageName.equals(dialerPkg, ignoreCase = true)
        return coordinator.resolveAppAccess(component, isDefaultDialer)
            ?: gatekeeper.resolveAccess(component, activeProfile, dialerPkg)
    }

    /**
     * Gates long-press App Info (`Settings.ACTION_APPLICATION_DETAILS_SETTINGS`) so `Blocked` or
     * `Guarded` apps (and `Blocked` Android System Settings itself) cannot open App Info without
     * Direct access.
     */
    fun canOpenAppInfo(component: ComponentKey): Boolean {
        val dialerPkg = refreshDialerPackage()
        if (resolveLiveAccess(component, dialerPkg) !is AppAccessState.Direct) return false
        val systemSettingsComponent = ComponentKey(
            packageName = SYSTEM_SETTINGS_PACKAGE,
            activityName = SYSTEM_SETTINGS_ACTIVITY,
            userSerial = component.userSerial,
        )
        return resolveLiveAccess(systemSettingsComponent, dialerPkg) !is AppAccessState.Blocked
    }

    /**
     * Returns `true` when [packageName] is currently `Blocked` under the active working set (and
     * has no non-`Blocked` sibling activity), preventing Standard-mode external `ACTION_VIEW` /
     * `ACTION_SENDTO` intents from side-launching a blocked browser, email, or maps app.
     */
    fun isExternalPackageBlocked(packageName: String): Boolean {
        if (packageName.isBlank()) return false
        val dialerPkg = refreshDialerPackage()
        if (packageName.equals(dialerPkg, ignoreCase = true)) return false
        val snapshotRules = coordinator.latestSnapshot.value?.workingSet?.effectiveProfile?.appRules
            ?: activeProfile.appRules
        val hasExplicitNonBlockedActivity = snapshotRules.any { (key, access) ->
            key.packageName == packageName && key.userSerial == 0L && access !is AppAccessState.Blocked
        }
        if (hasExplicitNonBlockedActivity) return false
        return resolveLiveAccess(ComponentKey(packageName, PACKAGE_PROBE_ACTIVITY, 0L), dialerPkg) is
            AppAccessState.Blocked
    }

    private fun rejectBlockedCheckpoint(component: ComponentKey) {
        _uiState.update { current ->
            if (current.activeFriction?.app?.component == component) {
                current.copy(activeFriction = null)
            } else {
                current
            }
        }
        hapticEngine.resistanceDetent()
        refreshScheduleEvaluation()
    }

    /**
     * Refreshes resolved application and static shortcut labels after a warm-process OS or
     * Per-App locale change, strictly skipping any work when the package index has not yet
     * been lazily loaded so ambient Home memory stays below 25 MB PSS.
     */
    fun onLocaleChanged(localeTags: String) {
        if (localeTags.isBlank()) return
        val previous = lastObservedLocaleTags
        lastObservedLocaleTags = localeTags
        if (previous == localeTags || !isIndexInitialized.get()) return
        viewModelScope.launch(ioDispatcher) {
            refreshLoadedCandidates()
        }
    }

    private suspend fun refreshLoadedCandidates() {
        val apps = packageIndexSource.getInstalledApps()
        val shortcuts = packageIndexSource.getStaticShortcuts()
        candidatesMutex.withLock {
            candidates = apps.map { AppSearchCandidate(it.component, it.label) }
            shortcutCandidates = shortcuts.map { ShortcutSearchCandidate(it) }
            val currentQuery = _uiState.value.query
            if (currentQuery.isNotBlank()) {
                performSearch(currentQuery)
            }
        }
    }

    /**
     * Lazily loads the installed package index on first search interaction.
     * Must NOT be invoked eagerly during ambient home startup because [LauncherApps] label resolution
     * mmaps foreign APK resource tables into the process via Android's `ResourcesManager`.
     */
    fun ensureIndexLoaded() {
        if (!isIndexInitialized.compareAndSet(false, true)) return

        viewModelScope.launch(ioDispatcher) {
            refreshLoadedCandidates()

            packageIndexSource.observePackageChanges().collect { event ->
                when (event) {
                    is PackageChangeEvent.Removed -> {
                        appAccessController.invalidatePackageCache(
                            removedPackageName = if (event.isTemporaryUnavailable || !event.isPackageRemoved) {
                                null
                            } else {
                                event.component.packageName
                            },
                        )
                        _uiState.update { current ->
                            val activeGate = current.activeFriction
                            if (activeGate != null && isRemovedByPackageEvent(activeGate.app.component, event)) {
                                current.copy(activeFriction = null)
                            } else {
                                current
                            }
                        }
                        if (!event.isTemporaryUnavailable) {
                            val keyToRemove = if (event.isPackageRemoved) {
                                ComponentKey(
                                    packageName = event.component.packageName,
                                    activityName = PackageChangeEvent.Removed.PACKAGE_LEVEL_ACTIVITY,
                                    userSerial = event.component.userSerial,
                                )
                            } else {
                                event.component
                            }
                            settingsRepository?.removeApps(setOf(keyToRemove))
                        }
                    }
                    is PackageChangeEvent.Added,
                    is PackageChangeEvent.Changed,
                    -> {
                        appAccessController.invalidatePackageCache()
                    }
                }
                val refreshedShortcuts = when (event) {
                    is PackageChangeEvent.Added, is PackageChangeEvent.Changed -> {
                        packageIndexSource.getStaticShortcuts()
                    }
                    is PackageChangeEvent.Removed -> null
                }
                candidatesMutex.withLock {
                    val updatedCandidates = updateCandidatesForPackageEvent(candidates, event)
                    candidates = updatedCandidates
                    shortcutCandidates = updateShortcutsForPackageEvent(
                        shortcutCandidates = shortcutCandidates,
                        updatedCandidates = updatedCandidates,
                        event = event,
                        refreshedShortcuts = refreshedShortcuts,
                    )
                }
                coordinator.reconcile(
                    loadedCandidateComponents = loadedCandidateComponents(),
                )?.let(::applySnapshotToUi)
            }
        }
    }

    /**
     * Re-evaluates the working set of active custom profiles and effective app rules against
     * the current day, time, and location (called on minute ticks, activity resume, or alarm boundaries).
     */
    fun refreshScheduleEvaluation() {
        viewModelScope.launch(ioDispatcher) {
            coordinator.reconcile(
                loadedCandidateComponents = loadedCandidateComponents(),
                refreshLocationOnGeo = true,
            )?.let(::applySnapshotToUi)
        }
    }

    fun onReturnedHomeFromExternalApp(): Job = viewModelScope.launch(ioDispatcher) {
        appAccessController.expireImmediateGuardedLeases()
        coordinator.reconcile(
            loadedCandidateComponents = loadedCandidateComponents(),
            refreshLocationOnGeo = true,
        )?.let(::applySnapshotToUi)
    }

    fun onNfcTagScanned(rawUid: String) {
        viewModelScope.launch(ioDispatcher) {
            processScannedNfcTag(rawUid)
        }
    }

    internal suspend fun processScannedNfcTag(rawUid: String) {
        processScannedTag(ScannedTag.Nfc(rawUid))
    }

    suspend fun processScannedTag(scannedTag: ScannedTag): TagScanRuntimeResult? = withContext(ioDispatcher) {
        val result = coordinator.processTagScan(
            scannedTag = scannedTag,
            loadedCandidateComponents = loadedCandidateComponents(),
        ) ?: return@withContext null
        applySnapshotToUi(result.snapshot)
        result
    }

    internal suspend fun reconcileForTesting(settings: DryToastSettings? = null) {
        val snapshot = coordinator.reconcile(
            settingsOverride = settings,
            loadedCandidateComponents = loadedCandidateComponents(),
            refreshLocationOnGeo = true,
            syncAlarms = true,
            preserveInMemoryLatchesWhenOverrideEmpty = true,
        ) ?: return
        applySnapshotToUi(snapshot)
    }

    fun activateSearch() {
        refreshDialerPackage()
        ensureIndexLoaded()
        _uiState.update { it.copy(isSearching = true) }
    }

    fun dismissSearch() {
        lastDecisiveCandidateKey = null
        _uiState.update { current ->
            current.copy(
                query = "",
                results = persistentListOf(),
                isSearching = false,
                autoLaunchCandidate = null,
                activeFriction = null,
            )
        }
    }

    fun openFriction(app: SearchItem.App, policy: FrictionPolicy) {
        if (resolveLiveAccess(app.component) is AppAccessState.Blocked) {
            rejectBlockedCheckpoint(app.component)
            return
        }
        if (_uiState.value.generalSettings.requireFullTypingOfGuardedApps) {
            val query = _uiState.value.query.trim()
            if (!query.equals(app.label.trim(), ignoreCase = true)) {
                hapticEngine.resistanceDetent()
                return
            }
        }
        _uiState.update { it.copy(activeFriction = ActiveFrictionGate(app, policy)) }
    }

    fun openShortcutFriction(shortcutItem: SearchItem.Shortcut, policy: FrictionPolicy) {
        val parentComponent = shortcutItem.shortcut.parentComponent
        if (resolveLiveAccess(parentComponent) is AppAccessState.Blocked) {
            rejectBlockedCheckpoint(parentComponent)
            return
        }
        if (_uiState.value.generalSettings.requireFullTypingOfGuardedApps &&
            !matchesFullShortcutTyping(_uiState.value.query, shortcutItem)
        ) {
            hapticEngine.resistanceDetent()
            return
        }
        val shortcut = shortcutItem.shortcut
        _uiState.update {
            it.copy(
                activeFriction = ActiveFrictionGate(
                    app = SearchItem.App(
                        component = parentComponent,
                        label = shortcut.parentAppLabel,
                        accessState = AppAccessState.Guarded(policy),
                    ),
                    policy = policy,
                    shortcutId = shortcut.shortcutId,
                ),
            )
        }
    }

    fun dismissFriction() {
        _uiState.update { it.copy(activeFriction = null) }
    }

    /**
     * Temporarily unsuspends a Guarded [component] in Hardened Mode for the configured
     * [com.garan.drytoast.core.model.GeneralSettings.guardedSessionGraceMinutes] duration,
     * refusing if [component] has transitioned to [AppAccessState.Blocked].
     */
    suspend fun authorizeGuardedLaunch(component: ComponentKey): Boolean {
        val dialerPkg = refreshDialerPackage()
        if (resolveLiveAccess(component, dialerPkg) is AppAccessState.Blocked) {
            return false
        }
        val graceMinutes = _uiState.value.generalSettings.guardedSessionGraceMinutes
        return appAccessController.grantGuardedSession(
            component = component,
            graceDurationMillis = graceMinutes * 60_000L,
            defaultDialerPackage = dialerPkg,
        )
    }

    /**
     * Verifies [component] has not transitioned to [AppAccessState.Blocked] while the friction
     * checkpoint was open, unsuspends [component] when Hardened Mode is active, and invokes
     * [onAuthorizedLaunch].
     */
    fun confirmFrictionAndLaunch(component: ComponentKey, onAuthorizedLaunch: () -> Unit) {
        if (resolveLiveAccess(component) is AppAccessState.Blocked) {
            rejectBlockedCheckpoint(component)
            return
        }
        if (!appAccessController.isDeviceOwner()) {
            onAuthorizedLaunch()
            return
        }
        viewModelScope.launch {
            val allowed = withContext(ioDispatcher) {
                val dialerPkg = refreshDialerPackage()
                if (resolveLiveAccess(component, dialerPkg) is AppAccessState.Blocked) {
                    false
                } else {
                    val graceMinutes = _uiState.value.generalSettings.guardedSessionGraceMinutes
                    appAccessController.grantGuardedSession(
                        component = component,
                        graceDurationMillis = graceMinutes * 60_000L,
                        defaultDialerPackage = dialerPkg,
                    )
                    true
                }
            }
            if (!allowed) {
                rejectBlockedCheckpoint(component)
                return@launch
            }
            onAuthorizedLaunch()
        }
    }

    fun markFirstRunHintSeen() {
        viewModelScope.launch(ioDispatcher) {
            settingsRepository?.setHasSeenFirstRunHint(true)
            _uiState.update { it.copy(generalSettings = it.generalSettings.copy(hasSeenFirstRunHint = true)) }
        }
    }

    fun launchQuickAction(item: QuickActionUiItem, onDirectLaunch: () -> Unit) {
        val dialerPkg = refreshDialerPackage()
        val isDefaultDialer = item.component.packageName.equals(dialerPkg, ignoreCase = true)
        val access = coordinator.resolveAppAccess(item.component, isDefaultDialer) ?: item.accessState

        when (access) {
            is AppAccessState.Blocked -> {
                hapticEngine.resistanceDetent()
            }
            is AppAccessState.Guarded -> {
                _uiState.update {
                    it.copy(
                        activeFriction = ActiveFrictionGate(
                            app = SearchItem.App(
                                component = item.component,
                                label = item.parentAppLabel ?: item.label,
                                accessState = access,
                            ),
                            policy = access.policy,
                            shortcutId = item.shortcutId,
                        ),
                    )
                }
            }
            is AppAccessState.Direct -> {
                onDirectLaunch()
            }
        }
    }

    private fun applySnapshotToUi(snapshot: ProfileRuntimeSnapshot) {
        var dismissedBlockedFriction = false
        synchronized(snapshotApplyLock) {
            val newest = coordinator.latestSnapshot.value
            val effectiveSnapshot = if (newest != null && newest.generation > snapshot.generation) {
                newest
            } else {
                snapshot
            }
            if (effectiveSnapshot.generation < lastAppliedSnapshotGeneration) {
                return
            }
            lastAppliedSnapshotGeneration = effectiveSnapshot.generation

            cachedDialerPackage = effectiveSnapshot.defaultDialerPackage
            activeProfile = effectiveSnapshot.workingSet.effectiveProfile

            val now = clockSource.now()
            val nowMillis = nowEpochMillisProvider()
            val quickItems = buildQuickActionUiItems(effectiveSnapshot, cascadingEngine, now, nowMillis, random)
            val capabilityIssues = resolveCapabilityIssues(capabilityChecker, effectiveSnapshot)
            val snapshotCandidates = candidates
            val overrideVal = onboardingCompletedOverride
            if (overrideVal != null && effectiveSnapshot.settings.general.hasCompletedOnboarding == overrideVal) {
                onboardingCompletedOverride = null
            }
            val resolvedGeneral = onboardingCompletedOverride?.let {
                effectiveSnapshot.settings.general.copy(hasCompletedOnboarding = it)
            } ?: effectiveSnapshot.settings.general
            val snapshotShortcuts = activeShortcutCandidates(resolvedGeneral)

            _uiState.update { current ->
                val (nextState, dismissed) = reduceSnapshotToSearchUiState(
                    current = current,
                    snapshot = effectiveSnapshot,
                    quickItems = quickItems,
                    capabilityIssues = capabilityIssues,
                    searchEngine = searchEngine,
                    snapshotCandidates = snapshotCandidates,
                    currentActions = currentActions,
                    snapshotShortcuts = snapshotShortcuts,
                    cascadingEngine = cascadingEngine,
                    now = now,
                    nowMillis = nowMillis,
                    random = random,
                    resolvedGeneral = resolvedGeneral,
                    isHardenedModeActive = appAccessController.isDeviceOwnerFlow.value,
                )
                dismissedBlockedFriction = dismissed
                nextState
            }
        }
        if (dismissedBlockedFriction) {
            hapticEngine.resistanceDetent()
        }
    }

    fun onQueryChanged(newQuery: String) {
        ensureIndexLoaded()
        _uiState.update { state ->
            state.copy(
                query = newQuery,
                isSearching = state.isSearching || newQuery.isNotBlank(),
            )
        }
        performSearch(newQuery)
    }

    fun clearQuery() {
        dismissSearch()
    }

    fun setProfile(profile: Profile) {
        activeProfile = profile
        val dialerPkg = currentDialerPackage
        var dismissedBlockedFriction = false
        _uiState.update { current ->
            val currentGate = current.activeFriction
            val shouldDismiss = currentGate != null &&
                gatekeeper.resolveAccess(currentGate.app.component, profile, dialerPkg) is AppAccessState.Blocked
            dismissedBlockedFriction = shouldDismiss
            if (shouldDismiss) current.copy(activeFriction = null) else current
        }
        if (dismissedBlockedFriction) {
            hapticEngine.resistanceDetent()
        }
        val currentQuery = _uiState.value.query
        if (currentQuery.isNotBlank()) {
            performSearch(currentQuery)
        }
    }

    fun evaluateLaunch(item: SearchItem): LaunchResult {
        val (result, rejectedPartialTyping) = evaluateSearchItemLaunch(
            item = item,
            state = _uiState.value,
            resolveAccess = ::resolveLiveAccess,
        )
        if (rejectedPartialTyping) {
            hapticEngine.resistanceDetent()
        }
        return result
    }

    private fun performSearch(query: String) {
        if (query.isBlank()) {
            lastDecisiveCandidateKey = null
            _uiState.update {
                it.copy(
                    results = persistentListOf(),
                    autoLaunchCandidate = null,
                )
            }
            return
        }

        val snapshotCandidates = candidates
        val snapshotShortcuts = activeShortcutCandidates()
        val response = searchEngine.searchWithAutoLaunch(
            query = query,
            candidates = snapshotCandidates,
            actions = currentActions,
            profile = activeProfile,
            defaultDialerPackage = currentDialerPackage,
            shortcuts = snapshotShortcuts,
        )

        val trimmed = query.trim()
        val decisiveCandidate = response.autoLaunchCandidate
            ?: if (response.results.size == 1 && trimmed.length >= 2) response.results.first().item else null
        val newDecisiveCandidateKey = decisiveCandidate?.key

        if (newDecisiveCandidateKey != null && newDecisiveCandidateKey != lastDecisiveCandidateKey) {
            hapticEngine.targetSnap()
        }
        lastDecisiveCandidateKey = newDecisiveCandidateKey

        _uiState.update {
            it.copy(
                results = response.results.toImmutableList(),
                autoLaunchCandidate = response.autoLaunchCandidate,
            )
        }
    }

    companion object {
        const val DEFAULT_PRECHECKED_QUICK_ACTIONS_COUNT = 4
        private const val SYSTEM_SETTINGS_PACKAGE = "com.android.settings"
        private const val SYSTEM_SETTINGS_ACTIVITY = "com.android.settings.Settings"
        private const val PACKAGE_PROBE_ACTIVITY = "__package_probe__"
    }
}
