package com.garan.drytoast.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.garan.drytoast.core.cascading.CascadingResolutionEngine
import com.garan.drytoast.core.gatekeeper.IntentGatekeeper
import com.garan.drytoast.core.model.AppAccessState
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.CustomProfile
import com.garan.drytoast.core.model.DryToastSettings
import com.garan.drytoast.core.model.FrictionPolicy
import com.garan.drytoast.core.model.GeneralSettings
import com.garan.drytoast.core.model.Profile
import com.garan.drytoast.core.model.ProfileCapabilityIssue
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
import com.garan.drytoast.core.search.ActionCandidate
import com.garan.drytoast.core.search.AppSearchCandidate
import com.garan.drytoast.core.search.FuzzyMatcher
import com.garan.drytoast.core.search.SearchEngine
import com.garan.drytoast.core.search.SearchItem
import com.garan.drytoast.core.search.SearchResult
import com.garan.drytoast.core.search.ShortcutSearchCandidate
import com.garan.drytoast.schedule.ScheduleTransitionNotifier
import com.garan.drytoast.ui.launcher.DialerPackageResolver
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.random.Random

data class ActiveFrictionGate(val app: SearchItem.App, val policy: FrictionPolicy, val shortcutId: String? = null)

data class QuickActionUiItem(
    val slotNumber: Int,
    val component: ComponentKey,
    val label: String,
    val accessState: AppAccessState,
    val shortcutId: String? = null,
    val parentAppLabel: String? = null,
)

data class SearchUiState(
    val query: String = "",
    val results: ImmutableList<SearchResult> = persistentListOf(),
    val isSearching: Boolean = false,
    val autoLaunchCandidate: SearchItem? = null,
    val activeFriction: ActiveFrictionGate? = null,
    val quickActions: ImmutableList<QuickActionUiItem> = persistentListOf(),
    val generalSettings: GeneralSettings = GeneralSettings(),
    val activeProfiles: ImmutableList<CustomProfile> = persistentListOf(),
    val capabilityIssues: ImmutableList<ProfileCapabilityIssue> = persistentListOf(),
    val breakGlassRemainingMinutes: Int = 0,
) {
    val isBreakGlassActive: Boolean get() = breakGlassRemainingMinutes > 0
}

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
) : ViewModel() {

    @Volatile
    private var cachedDialerPackage: String? = null

    private val currentDialerPackage: String
        get() = cachedDialerPackage ?: refreshDialerPackage()

    private fun refreshDialerPackage(): String = dialerPackageResolver().also { cachedDialerPackage = it }

    private val _uiState = MutableStateFlow(SearchUiState())
    val uiState: StateFlow<SearchUiState> = _uiState.asStateFlow()

    fun isHardenedModeActive(): Boolean = appAccessController.isDeviceOwner()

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
    private var lastDecisiveCandidateKey: String? = null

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
                    locationSource.currentLocation.collect {
                        coordinator.reconcile(
                            loadedCandidateComponents = loadedCandidateComponents(),
                        )?.let(::applySnapshotToUi)
                    }
                }
            }
        }
        viewModelScope.launch(ioDispatcher) {
            nfcReaderSource.tagScans.collect { rawUid ->
                processScannedNfcTag(rawUid)
            }
        }
    }

    private fun loadedCandidateComponents(): List<ComponentKey> = candidates.map { it.component }

    /**
     * Lazily loads the installed package index on first search interaction.
     * Must NOT be invoked eagerly during ambient home startup because [LauncherApps] label resolution
     * mmaps foreign APK resource tables into the process via Android's `ResourcesManager`.
     */
    fun ensureIndexLoaded() {
        if (!isIndexInitialized.compareAndSet(false, true)) return

        viewModelScope.launch(ioDispatcher) {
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

            packageIndexSource.observePackageChanges().collect { event ->
                when (event) {
                    is PackageChangeEvent.Removed -> {
                        appAccessController.invalidatePackageCache(
                            removedPackageName = if (event.isTemporaryUnavailable) {
                                null
                            } else {
                                event.component.packageName
                            },
                        )
                        if (!event.isTemporaryUnavailable) {
                            settingsRepository?.removeApps(setOf(event.component))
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
                    candidates = when (event) {
                        is PackageChangeEvent.Added -> {
                            candidates.filterNot { it.component == event.component } +
                                AppSearchCandidate(event.app.component, event.app.label)
                        }
                        is PackageChangeEvent.Removed -> {
                            val isPkgLevel =
                                event.component.activityName == PackageChangeEvent.Removed.PACKAGE_LEVEL_ACTIVITY
                            candidates.filterNot { candidate ->
                                candidate.component == event.component ||
                                    (
                                        isPkgLevel &&
                                            candidate.component.packageName == event.component.packageName &&
                                            candidate.component.userSerial == event.component.userSerial
                                        )
                            }
                        }
                        is PackageChangeEvent.Changed -> {
                            candidates.filterNot { it.component == event.component } +
                                AppSearchCandidate(event.app.component, event.app.label)
                        }
                    }
                    shortcutCandidates = if (refreshedShortcuts != null) {
                        refreshedShortcuts.map { ShortcutSearchCandidate(it) }
                    } else {
                        val remainingPkgUsers = candidates.mapTo(hashSetOf()) {
                            it.component.packageName to it.component.userSerial
                        }
                        val removedComp = (event as PackageChangeEvent.Removed).component
                        shortcutCandidates.filter { candidate ->
                            val parent = candidate.shortcut.parentComponent
                            parent != removedComp &&
                                (parent.packageName to parent.userSerial) in remainingPkgUsers
                        }
                    }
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
        val snapshot = coordinator.processNfcTagScan(
            rawUid = rawUid,
            loadedCandidateComponents = loadedCandidateComponents(),
        ) ?: return
        applySnapshotToUi(snapshot)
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
                        component = shortcut.parentComponent,
                        label = shortcut.parentAppLabel,
                        accessState = AppAccessState.Guarded(policy),
                    ),
                    policy = policy,
                    shortcutId = shortcut.shortcutId,
                ),
            )
        }
    }

    private fun matchesFullShortcutTyping(rawQuery: String, item: SearchItem.Shortcut): Boolean {
        val query = rawQuery.trim()
        val label = item.shortcut.label.trim()
        val composite = "${item.shortcut.parentAppLabel.trim()} $label"
        return query.equals(label, ignoreCase = true) || query.equals(composite, ignoreCase = true)
    }

    fun dismissFriction() {
        _uiState.update { it.copy(activeFriction = null) }
    }

    /**
     * Temporarily unsuspends a Guarded [component] in Hardened Mode for the configured
     * [com.garan.drytoast.core.model.GeneralSettings.guardedSessionGraceMinutes] duration.
     */
    suspend fun authorizeGuardedLaunch(component: ComponentKey): Boolean {
        val graceMinutes = _uiState.value.generalSettings.guardedSessionGraceMinutes
        return appAccessController.grantGuardedSession(
            component = component,
            graceDurationMillis = graceMinutes * 60_000L,
            defaultDialerPackage = refreshDialerPackage(),
        )
    }

    /**
     * Unsuspends [component] when Hardened Mode is active before invoking [onAuthorizedLaunch].
     */
    fun confirmFrictionAndLaunch(component: ComponentKey, onAuthorizedLaunch: () -> Unit) {
        if (!appAccessController.isDeviceOwnerFlow.value) {
            onAuthorizedLaunch()
            return
        }
        viewModelScope.launch {
            withContext(ioDispatcher) {
                authorizeGuardedLaunch(component)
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
        cachedDialerPackage = snapshot.defaultDialerPackage
        activeProfile = snapshot.workingSet.effectiveProfile

        val effectiveSettings = snapshot.settings
        val workingSet = snapshot.workingSet
        val dialerPkg = snapshot.defaultDialerPackage
        val now = clockSource.now()
        val nowMillis = nowEpochMillisProvider()

        val quickApps = effectiveSettings.baseProfile.quickActions
        val quickItems = quickApps.mapIndexed { index, quickApp ->
            val comp = quickApp.component
            val access = if (snapshot.breakGlassActive) {
                AppAccessState.Direct
            } else {
                workingSet.effectiveProfile.appRules[comp]
                    ?: cascadingEngine.resolveAppAccess(
                        component = comp,
                        baseProfile = effectiveSettings.baseProfile,
                        customProfiles = effectiveSettings.customProfiles,
                        currentDay = now.dayOfWeek,
                        currentTime = now.timeOfDay,
                        isDefaultDialer = comp.packageName.equals(dialerPkg, ignoreCase = true),
                        currentLocation = snapshot.currentLocation,
                        previouslyActiveProfileIds = snapshot.previouslyActiveProfileIds,
                        savedTriggers = effectiveSettings.savedTriggers,
                        previouslyActiveTriggerIds = snapshot.previouslyActiveTriggerIds,
                        nfcLatchStates = snapshot.activeNfcLatches,
                        nowEpochMillis = nowMillis,
                        random = random,
                        isBreakGlassActive = snapshot.breakGlassActive,
                    )
            }
            QuickActionUiItem(
                slotNumber = index + 1,
                component = comp,
                label = quickApp.label,
                accessState = access,
                shortcutId = quickApp.shortcutId,
                parentAppLabel = quickApp.parentAppLabel,
            )
        }.toImmutableList()

        val capabilityIssues = capabilityChecker
            .findCapabilityIssues(effectiveSettings.customProfiles, effectiveSettings.savedTriggers)
            .toImmutableList()

        val snapshotCandidates = candidates
        val snapshotShortcuts = activeShortcutCandidates(effectiveSettings.general)
        _uiState.update { current ->
            val currentQuery = current.query
            if (currentQuery.isNotBlank()) {
                val response = searchEngine.searchWithAutoLaunch(
                    query = currentQuery,
                    candidates = snapshotCandidates,
                    actions = currentActions,
                    profile = workingSet.effectiveProfile,
                    defaultDialerPackage = dialerPkg,
                    shortcuts = snapshotShortcuts,
                )
                current.copy(
                    generalSettings = effectiveSettings.general,
                    quickActions = quickItems,
                    activeProfiles = workingSet.activeProfiles.toImmutableList(),
                    capabilityIssues = capabilityIssues,
                    breakGlassRemainingMinutes = snapshot.breakGlassRemainingMinutes,
                    results = response.results.toImmutableList(),
                    autoLaunchCandidate = response.autoLaunchCandidate,
                )
            } else {
                current.copy(
                    generalSettings = effectiveSettings.general,
                    quickActions = quickItems,
                    activeProfiles = workingSet.activeProfiles.toImmutableList(),
                    capabilityIssues = capabilityIssues,
                    breakGlassRemainingMinutes = snapshot.breakGlassRemainingMinutes,
                    results = persistentListOf(),
                    autoLaunchCandidate = null,
                )
            }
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
        val currentQuery = _uiState.value.query
        if (currentQuery.isNotBlank()) {
            performSearch(currentQuery)
        }
    }

    fun evaluateLaunch(item: SearchItem): LaunchResult = when (item) {
        is SearchItem.App -> {
            val dialerPkg = refreshDialerPackage()
            val isDefaultDialer = item.component.packageName.equals(dialerPkg, ignoreCase = true)
            val effectiveAccess = coordinator.resolveAppAccess(item.component, isDefaultDialer)
                ?: gatekeeper.resolveAccess(item.component, activeProfile, dialerPkg)

            val result = when (effectiveAccess) {
                is AppAccessState.Direct -> LaunchResult.Launched
                is AppAccessState.Guarded -> LaunchResult.FrictionRequired(effectiveAccess.policy)
                is AppAccessState.Blocked -> LaunchResult.Blocked
            }
            if (result is LaunchResult.FrictionRequired &&
                _uiState.value.generalSettings.requireFullTypingOfGuardedApps
            ) {
                val query = _uiState.value.query.trim()
                if (!query.equals(item.label.trim(), ignoreCase = true)) {
                    hapticEngine.resistanceDetent()
                    LaunchResult.Blocked
                } else {
                    result
                }
            } else {
                result
            }
        }
        is SearchItem.Action -> LaunchResult.Launched
        is SearchItem.Shortcut -> {
            val parentComp = item.shortcut.parentComponent
            val dialerPkg = refreshDialerPackage()
            val isDefaultDialer = parentComp.packageName.equals(dialerPkg, ignoreCase = true)
            val effectiveAccess = coordinator.resolveAppAccess(parentComp, isDefaultDialer)
                ?: gatekeeper.resolveAccess(parentComp, activeProfile, dialerPkg)

            val result = when (effectiveAccess) {
                is AppAccessState.Direct -> LaunchResult.Launched
                is AppAccessState.Guarded -> LaunchResult.FrictionRequired(effectiveAccess.policy)
                is AppAccessState.Blocked -> LaunchResult.Blocked
            }
            if (result is LaunchResult.FrictionRequired &&
                _uiState.value.generalSettings.requireFullTypingOfGuardedApps &&
                !matchesFullShortcutTyping(_uiState.value.query, item)
            ) {
                hapticEngine.resistanceDetent()
                LaunchResult.Blocked
            } else {
                result
            }
        }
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
}
