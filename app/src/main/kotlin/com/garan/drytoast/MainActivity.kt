package com.garan.drytoast

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.garan.drytoast.barcode.BarcodeScanShortcutManager
import com.garan.drytoast.core.model.BaseProfileSettings
import com.garan.drytoast.core.model.CustomProfile
import com.garan.drytoast.core.model.DayOfWeek
import com.garan.drytoast.core.model.LocationFix
import com.garan.drytoast.core.model.SavedTrigger
import com.garan.drytoast.core.model.TimeOfDay
import com.garan.drytoast.core.model.resolveEffectiveThemeTint
import com.garan.drytoast.core.port.ClockSource
import com.garan.drytoast.core.port.LocalDayTime
import com.garan.drytoast.data.antimetrics.AndroidAntiMetricsRepository
import com.garan.drytoast.data.location.AndroidLocationSource
import com.garan.drytoast.data.settings.AndroidSettingsRepository
import com.garan.drytoast.schedule.ScheduleTransitionNotifier
import com.garan.drytoast.ui.launcher.AndroidAppLauncher
import com.garan.drytoast.ui.navigation.DryToastNavHost
import com.garan.drytoast.ui.navigation.MainActivityHostActions
import com.garan.drytoast.ui.navigation.NavScopeViewModelStoreHolder
import com.garan.drytoast.ui.navigation.SETTINGS_GRAPH_VIEW_MODEL_SCOPE_KEY
import com.garan.drytoast.ui.navigation.createSettingsViewModelFactory
import com.garan.drytoast.ui.search.SearchViewModel
import com.garan.drytoast.ui.settings.FeedbackEmailIntentFactory
import com.garan.drytoast.ui.settings.HardenedModeDeepLink
import com.garan.drytoast.ui.settings.SettingsViewModel
import com.garan.drytoast.ui.theme.DryToastTheme
import com.garan.drytoast.ui.theme.applyEdgeToEdgeSystemBars
import com.garan.drytoast.ui.theme.applyWindowDecorBackground
import com.garan.drytoast.ui.theme.resolveUseDarkTheme
import com.garan.drytoast.ui.theme.shouldUseDarkTheme
import com.garan.drytoast.ui.util.ImeUtils
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val appContainer by lazy { DryToastAppContainer.from(this) }
    private val appLauncher by lazy { AndroidAppLauncher(this) }

    internal val locationSource: AndroidLocationSource
        get() = appContainer.locationSource

    internal val antiMetricsRepository: AndroidAntiMetricsRepository
        get() = appContainer.antiMetricsRepository

    @Volatile
    private var pendingLocationResolvedCallback: ((LocationFix) -> Unit)? = null

    private val locationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        val granted = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) {
            lifecycleScope.launch {
                val fix = locationSource.refreshLocation()
                if (fix != null) {
                    pendingLocationResolvedCallback?.invoke(fix)
                }
                pendingLocationResolvedCallback = null
                ScheduleTransitionNotifier.notifyTransition()
            }
        } else {
            pendingLocationResolvedCallback = null
            ScheduleTransitionNotifier.notifyTransition()
        }
    }

    internal lateinit var searchViewModel: SearchViewModel
        private set
    private lateinit var settingsViewModelFactory: ViewModelProvider.Factory

    internal val activeSettingsViewModelOrNull: SettingsViewModel?
        get() {
            if (!::settingsViewModelFactory.isInitialized) return null
            val holder = ViewModelProvider(this)[NavScopeViewModelStoreHolder::class.java]
            val existingStore = holder.peek(SETTINGS_GRAPH_VIEW_MODEL_SCOPE_KEY) ?: return null
            return ViewModelProvider(existingStore, settingsViewModelFactory)[SettingsViewModel::class.java]
        }

    private val homeIntentResetCounter = mutableIntStateOf(0)
    private val pendingDeepLinkTarget = mutableStateOf<String?>(null)
    private val debugOnboardingInitialPage = mutableIntStateOf(0)
    private var initialIntentHandled: Boolean = false
    private var promotedToHomeTask: Boolean = false
    private var pendingSystemSettingsReturn: Boolean = false
    private var rootHomeBackCallback: OnBackPressedCallback? = null

    private fun syncRootHomeBackCallback() {
        rootHomeBackCallback?.isEnabled =
            appContainer.launcherRoleController.isDefaultLauncher() ||
            !isLaunchedAsStandardAppTask()
    }

    private val defaultLauncherRoleLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        handleDefaultLauncherRoleResult()
    }

    internal fun isLaunchedAsStandardAppTask(): Boolean = !promotedToHomeTask &&
        intent?.hasCategory(Intent.CATEGORY_LAUNCHER) == true &&
        intent?.hasCategory(Intent.CATEGORY_HOME) != true

    private fun setRoleWarningOnViewModels(show: Boolean) {
        if (::searchViewModel.isInitialized) searchViewModel.setShowRoleRequiredWarning(show)
        activeSettingsViewModelOrNull?.setShowRoleRequiredWarning(show)
    }

    private fun syncOnboardingCompletion(completed: Boolean, seedStarterProfiles: Boolean = completed) {
        if (::searchViewModel.isInitialized) {
            if (completed) {
                searchViewModel.completeOnboarding(seedStarterProfiles = seedStarterProfiles)
            } else {
                searchViewModel.resetOnboarding()
            }
        } else {
            val labels = if (completed && seedStarterProfiles) appContainer.resolveStarterProfileLabels() else null
            lifecycleScope.launch {
                appContainer.settingsRepository.setHasCompletedOnboarding(completed)
                if (labels != null) {
                    appContainer.settingsRepository.seedStarterProfilesIfEmpty(labels)
                }
            }
        }
        activeSettingsViewModelOrNull?.let { if (completed) it.completeOnboarding() else it.resetOnboarding() }
    }

    internal fun handleDefaultLauncherRoleResult() {
        val granted = appContainer.launcherRoleController.refresh()
        if (!granted) promotedToHomeTask = false
        syncRootHomeBackCallback()
        consumePendingRoleOutcome(granted = granted, forceEvaluate = true)
    }

    private fun consumePendingRoleOutcome(granted: Boolean, forceEvaluate: Boolean = false) {
        val wasPending = appContainer.pendingOnboardingRoleRequest
        if (!wasPending && !forceEvaluate) return
        appContainer.pendingOnboardingRoleRequest = false
        val alreadyCompleted = ::searchViewModel.isInitialized &&
            searchViewModel.uiState.value.generalSettings.hasCompletedOnboarding
        if (granted) {
            if (wasPending || !alreadyCompleted) {
                appContainer.hapticEngine.targetSnap()
            }
            setRoleWarningOnViewModels(false)
            syncOnboardingCompletion(completed = true, seedStarterProfiles = true)
        } else if (wasPending || !alreadyCompleted) {
            appContainer.hapticEngine.resistanceDetent()
            if (!alreadyCompleted) {
                setRoleWarningOnViewModels(true)
            }
        }
    }

    internal fun requestDefaultLauncherRole() {
        appContainer.pendingOnboardingRoleRequest = true
        val intent = appContainer.launcherRoleController.createRequestRoleIntent()
        if (!runCatching { defaultLauncherRoleLauncher.launch(intent) }.isSuccess) {
            handleDefaultLauncherRoleResult()
        }
    }

    public override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.hasCategory(Intent.CATEGORY_HOME)) {
            promotedToHomeTask = true
            setIntent(intent)
        } else if (!promotedToHomeTask && intent.action == Intent.ACTION_MAIN) {
            setIntent(intent)
        }
        syncRootHomeBackCallback()
        if (::searchViewModel.isInitialized) {
            searchViewModel.dismissSearch()
        }
        ImeUtils.dismissIme(this)
        if (!dispatchIncomingDeepLink(intent)) {
            appContainer.settingsRepository.setSettingsSessionGraceActive(false)
            // Pressing Home while already on Dry Toast collapses transient search/friction/settings state and hides IME
            homeIntentResetCounter.intValue++
        }
    }

    private fun dispatchIncomingDeepLink(incoming: Intent?): Boolean {
        if (HardenedModeDeepLink.isValidDisableIntent(incoming)) {
            HardenedModeDeepLink.markConsumed(incoming)
            pendingDeepLinkTarget.value = DEEP_LINK_DISABLE_HARDENED
            return true
        }
        if (HardenedModeDeepLink.isValidSettingsLockIntent(incoming)) {
            HardenedModeDeepLink.markConsumed(incoming)
            pendingDeepLinkTarget.value = DEEP_LINK_SETTINGS_LOCK
            return true
        }
        if (BarcodeScanShortcutManager.isValidScanIntent(incoming)) {
            BarcodeScanShortcutManager.markConsumed(incoming)
            pendingDeepLinkTarget.value = DEEP_LINK_SCAN_TAG
            return true
        }
        val debugOnboarding = DebugOnboardingDeepLink.parseAndConsume(this, incoming) ?: return false
        debugOnboardingInitialPage.intValue = debugOnboarding.initialPage
        if (::searchViewModel.isInitialized) {
            searchViewModel.reenterOnboardingForDebug(resetPrompt = debugOnboarding.resetPrompt)
        }
        activeSettingsViewModelOrNull?.resetOnboarding()
        return true
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_INITIAL_INTENT_HANDLED, initialIntentHandled)
        outState.putBoolean(KEY_PROMOTED_TO_HOME_TASK, promotedToHomeTask)
        outState.putString(KEY_PENDING_DEEP_LINK, pendingDeepLinkTarget.value)
        outState.putInt(KEY_DEBUG_ONBOARDING_PAGE, debugOnboardingInitialPage.intValue)
    }

    override fun onResume() {
        super.onResume()
        pendingSystemSettingsReturn = false
        appContainer.nfcReaderSource.onActivityResumed(this)
        appContainer.appAccessController.isDeviceOwner()
        activeSettingsViewModelOrNull?.refreshHardenedModeStatus()
        val isDefault = appContainer.launcherRoleController.refresh()
        if (!isDefault) promotedToHomeTask = false
        appContainer.ratingPromptController.onHomeResumed()
        syncRootHomeBackCallback()
        if (isDefault) {
            setRoleWarningOnViewModels(false)
            if (appContainer.pendingOnboardingRoleRequest) {
                consumePendingRoleOutcome(granted = true)
            }
        } else if (appContainer.pendingOnboardingRoleRequest) {
            consumePendingRoleOutcome(granted = false)
        }
    }

    override fun onPause() {
        appContainer.nfcReaderSource.onActivityPaused(this)
        super.onPause()
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations && !pendingSystemSettingsReturn) {
            appContainer.settingsRepository.setSettingsSessionGraceActive(false)
        }
        if (!isChangingConfigurations &&
            appContainer.launcherRoleController.isDefaultLauncher() &&
            isLaunchedAsStandardAppTask()
        ) {
            finishAndRemoveTask()
        }
    }

    @androidx.annotation.VisibleForTesting
    suspend fun configureScheduleProfilesForTesting(
        baseProfile: BaseProfileSettings = BaseProfileSettings(),
        customProfiles: List<CustomProfile>,
        savedTriggers: List<SavedTrigger> = emptyList(),
    ) {
        val repository = appContainer.settingsRepository
        val keepTriggerIds = savedTriggers.map { it.id }.toSet()
        repository.getSettings().savedTriggers
            .map { it.id }
            .filter { it !in keepTriggerIds }
            .forEach { repository.deleteTrigger(it) }
        repository.updateBaseProfile(baseProfile)
        savedTriggers.forEach { repository.saveTrigger(it) }
        repository.updateCustomProfiles(customProfiles)
        if (::searchViewModel.isInitialized) {
            searchViewModel.reconcileForTesting(repository.getSettings())
        }
    }

    private fun notifyAndReconcileForTesting() {
        ScheduleTransitionNotifier.notifyTransition()
        if (::searchViewModel.isInitialized) {
            kotlinx.coroutines.runBlocking { searchViewModel.reconcileForTesting() }
        }
    }

    @androidx.annotation.VisibleForTesting
    fun setClockAndTriggerAlarmForTesting(dayOfWeek: DayOfWeek, timeOfDay: TimeOfDay) {
        appContainer.clockOverrideForTesting = ClockSource { LocalDayTime(dayOfWeek, timeOfDay) }
        notifyAndReconcileForTesting()
    }

    @androidx.annotation.VisibleForTesting
    fun setExactAlarmPermissionForTesting(granted: Boolean?) {
        appContainer.exactAlarmOverrideForTesting = granted
        notifyAndReconcileForTesting()
    }

    @androidx.annotation.VisibleForTesting
    fun setNfcCapabilityForTesting(enabled: Boolean?) {
        appContainer.nfcCapabilityOverrideForTesting = enabled
        notifyAndReconcileForTesting()
    }

    @androidx.annotation.VisibleForTesting
    fun setNowEpochMillisForTesting(millis: Long?) {
        appContainer.nowEpochMillisOverrideForTesting = millis
        notifyAndReconcileForTesting()
    }

    @androidx.annotation.VisibleForTesting
    fun setDefaultLauncherForTesting(isDefault: Boolean?) {
        appContainer.defaultLauncherOverrideForTesting = isDefault
    }

    @androidx.annotation.VisibleForTesting
    fun setDeviceOwnerForTesting(isDeviceOwner: Boolean?) {
        appContainer.deviceOwnerOverrideForTesting = isDeviceOwner
    }

    @androidx.annotation.VisibleForTesting
    fun simulateNfcTapForTesting(rawUid: String) {
        val registrationListener = appContainer.nfcReaderSource.activeRegistrationListener
        val registrationResultListener = appContainer.nfcReaderSource.activeRegistrationResultListener
        if (registrationListener != null || registrationResultListener != null) {
            appContainer.nfcReaderSource.dispatchScannedUid(rawUid)
        } else if (::searchViewModel.isInitialized) {
            kotlinx.coroutines.runBlocking {
                searchViewModel.processScannedNfcTag(rawUid)
            }
        }
    }

    @androidx.annotation.VisibleForTesting
    fun refreshLocationAndReconcileForTesting() {
        kotlinx.coroutines.runBlocking {
            locationSource.refreshLocation()
            if (::searchViewModel.isInitialized) {
                searchViewModel.reconcileForTesting()
            }
        }
    }

    private fun requestLocationOrRefresh(onLocationResolved: ((LocationFix) -> Unit)? = null) {
        if (!locationSource.hasLocationHardware()) return
        if (locationSource.hasLocationPermission()) {
            lifecycleScope.launch {
                locationSource.refreshLocation()?.let { onLocationResolved?.invoke(it) }
            }
        } else {
            pendingLocationResolvedCallback = onLocationResolved
            val permissions = arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION,
            )
            runCatching { locationPermissionLauncher.launch(permissions) }
                .onFailure { pendingLocationResolvedCallback = null }
        }
    }

    private fun launchExternalPreservingGrace(intent: Intent): Boolean {
        pendingSystemSettingsReturn = true
        return runCatching { startActivity(intent) }.isSuccess.also { if (!it) pendingSystemSettingsReturn = false }
    }

    private fun resolveBackgroundLocationCapability() {
        if (!locationSource.hasLocationHardware()) return
        if (!locationSource.hasLocationPermission()) {
            requestLocationOrRefresh()
        } else if (!locationSource.isLocationServicesEnabled()) {
            launchExternalPreservingGrace(
                Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    private fun openNfcSettings(): Boolean = launchExternalPreservingGrace(
        Intent(Settings.ACTION_NFC_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )

    private fun openExternalMapApp(center: LocationFix?) {
        val uriString = if (center != null) {
            "geo:${center.latitude},${center.longitude}?q=${center.latitude},${center.longitude}"
        } else {
            "geo:0,0"
        }
        launchExternalPreservingGrace(
            Intent(Intent.ACTION_VIEW, Uri.parse(uriString)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    private fun showSettingsLockedToast() {
        Toast.makeText(this, getString(R.string.toast_settings_locked), Toast.LENGTH_SHORT).show()
    }

    private suspend fun applyPureBlackWallpaperAsync(): Boolean {
        val applied = appContainer.wallpaperController.applyPureBlackWallpaper()
        if (applied) {
            appContainer.hapticEngine.targetSnap()
        }
        return applied
    }

    private fun applyPureBlackWallpaper() {
        lifecycleScope.launch {
            if (applyPureBlackWallpaperAsync()) {
                val msg = getString(R.string.toast_black_wallpaper_applied)
                Toast.makeText(this@MainActivity, msg, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun launchFeedbackEmail() {
        appContainer.hapticEngine.rotaryDetent()
        val intent = FeedbackEmailIntentFactory.createFeedbackEmailIntent(this)
        val launched = runCatching { startActivity(intent) }.isSuccess
        if (!launched) {
            Toast.makeText(this, getString(R.string.toast_no_email_app), Toast.LENGTH_SHORT).show()
        }
    }

    private fun confirmDisableHardenedMode(onCompletePopBackStack: () -> Unit) {
        lifecycleScope.launch {
            appContainer.appAccessController.deactivateHardenedMode()
            appContainer.appAccessController.isDeviceOwner()
            activeSettingsViewModelOrNull?.refreshHardenedModeStatus()
            ScheduleTransitionNotifier.notifyTransition()
            appContainer.hapticEngine.targetSnap()
            val msg = getString(R.string.toast_hardened_mode_disabled)
            Toast.makeText(this@MainActivity, msg, Toast.LENGTH_SHORT).show()
            onCompletePopBackStack()
        }
    }

    private fun confirmSetSettingsLocked(locked: Boolean, onCompletePopBackStack: () -> Unit) {
        lifecycleScope.launch {
            appContainer.settingsRepository.setSettingsLocked(locked)
            appContainer.hapticEngine.targetSnap()
            val toastRes = if (locked) R.string.toast_settings_lock_enabled else R.string.toast_settings_lock_disabled
            Toast.makeText(this@MainActivity, getString(toastRes), Toast.LENGTH_SHORT).show()
            onCompletePopBackStack()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val initialUseDark = resolveUseDarkTheme(
            AndroidSettingsRepository.readStartupThemeMode(this),
            resources.configuration,
        )
        applyEdgeToEdgeSystemBars(initialUseDark)
        super.onCreate(savedInstanceState)
        applyWindowDecorBackground(initialUseDark)

        // Root Home launcher fallback at the bottom of the LIFO OnBackPressedDispatcher stack so
        // MainActivity never falls through to finishAfterTransition() even on Frame 0.
        val rootCallback = object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = Unit
        }
        rootHomeBackCallback = rootCallback
        onBackPressedDispatcher.addCallback(rootCallback)

        val container = appContainer
        val appCtx = applicationContext

        val hasCamera = container.hasAnyCameraHardware()
        BarcodeScanShortcutManager.syncDynamicShortcut(appCtx, hasCamera)

        searchViewModel = ViewModelProvider(
            this,
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T = SearchViewModel(
                    packageIndexSource = container.packageIndexSource,
                    hapticEngine = container.hapticEngine,
                    dialerPackageResolver = container.dialerPackageResolver,
                    actions = buildLauncherActions(appCtx, hasCamera),
                    settingsRepository = container.settingsRepository,
                    clockSource = container.activeClockSource,
                    scheduleAlarmScheduler = container.scheduleAlarmScheduler,
                    capabilityChecker = container.capabilityChecker,
                    locationSource = container.locationSource,
                    nfcReaderSource = container.nfcReaderSource,
                    appAccessController = container.appAccessController,
                    nowEpochMillisProvider = container.activeNowEpochMillisProvider,
                    runtimeCoordinator = container.profileRuntimeCoordinator,
                    starterProfileLabelsProvider = container::resolveStarterProfileLabels,
                ) as T
            },
        )[SearchViewModel::class.java]
        val localeTags = resources.configuration.locales.toLanguageTags()
        searchViewModel.updateActions(buildLauncherActions(this, hasCamera))
        searchViewModel.onLocaleChanged(localeTags)
        settingsViewModelFactory = createSettingsViewModelFactory(container)
        activeSettingsViewModelOrNull?.onLocaleChanged(localeTags)

        if (container.launcherRoleController.isDefaultLauncher() && container.pendingOnboardingRoleRequest) {
            container.pendingOnboardingRoleRequest = false
            container.hapticEngine.targetSnap()
            searchViewModel.completeOnboarding(seedStarterProfiles = true)
        }

        if (savedInstanceState != null) {
            initialIntentHandled = savedInstanceState.getBoolean(KEY_INITIAL_INTENT_HANDLED, false)
            promotedToHomeTask = savedInstanceState.getBoolean(KEY_PROMOTED_TO_HOME_TASK, false)
            pendingDeepLinkTarget.value = savedInstanceState.getString(KEY_PENDING_DEEP_LINK)
            debugOnboardingInitialPage.intValue = savedInstanceState.getInt(KEY_DEBUG_ONBOARDING_PAGE, 0)
        }
        if (intent?.hasCategory(Intent.CATEGORY_HOME) == true) {
            promotedToHomeTask = true
        }
        syncRootHomeBackCallback()
        if (!initialIntentHandled) {
            initialIntentHandled = true
            dispatchIncomingDeepLink(intent)
        }

        // IMPORTANT MEMORY INVARIANT (< 25 MB Typographic Mode / < 35 MB CI PSS Ceiling):
        // Never call searchViewModel.ensureIndexLoaded() eagerly in onCreate().
        // Resolving LauncherActivityInfo.getLabel() across all installed apps causes Android's
        // ResourcesManager to mmap foreign APK resources.arsc tables (+25 MB .apk mmap PSS).
        // Index loading must remain strictly lazy upon user search activation (activateSearch / onQueryChanged).

        setContent {
            val themeMode by container.themeModeFlow.collectAsStateWithLifecycle()
            val searchUiState by searchViewModel.uiState.collectAsStateWithLifecycle()
            val general = searchUiState.generalSettings
            val effectiveThemeTint = remember(general.themeTint, searchUiState.activeProfiles) {
                resolveEffectiveThemeTint(general.themeTint, searchUiState.activeProfiles)
            }
            val useDarkTheme = shouldUseDarkTheme(themeMode)
            LaunchedEffect(useDarkTheme, effectiveThemeTint) {
                applyEdgeToEdgeSystemBars(useDarkTheme)
                applyWindowDecorBackground(useDarkTheme, effectiveThemeTint)
            }
            DryToastTheme(darkTheme = useDarkTheme, themeTint = effectiveThemeTint, typeface = general.homeTypeface) {
                val resetTrigger by homeIntentResetCounter
                val pendingDeepLink by pendingDeepLinkTarget
                val onboardingInitialPage by debugOnboardingInitialPage
                val hostActions = remember(container) {
                    MainActivityHostActions(
                        onRequestDefaultLauncher = ::requestDefaultLauncherRole,
                        canScheduleExactAlarms = container.scheduleAlarmScheduler::canScheduleExactAlarms,
                        onRequestExactAlarmPermission = {
                            pendingSystemSettingsReturn = true
                            container.scheduleAlarmScheduler.requestExactAlarmPermission()
                        },
                        onResolveBackgroundLocationCapability = ::resolveBackgroundLocationCapability,
                        onOpenNfcSettings = ::openNfcSettings,
                        onRequestLocation = ::requestLocationOrRefresh,
                        onOpenExternalMap = ::openExternalMapApp,
                        onDismissIme = { ImeUtils.dismissIme(this@MainActivity) },
                        onShowSettingsLockedToast = ::showSettingsLockedToast,
                        onApplyPureBlackWallpaper = ::applyPureBlackWallpaper,
                        onApplyPureBlackWallpaperAsync = ::applyPureBlackWallpaperAsync,
                        onSendFeedback = ::launchFeedbackEmail,
                        onBindNfcScanListener = { listener ->
                            container.nfcReaderSource.setRegistrationListener(this@MainActivity, listener)
                        },
                        onBindNfcRegistrationListener = { listener ->
                            container.nfcReaderSource.setRegistrationResultListener(this@MainActivity, listener)
                        },
                        onConfirmDisableHardenedMode = ::confirmDisableHardenedMode,
                        onConfirmSetSettingsLocked = ::confirmSetSettingsLocked,
                        hasNfcHardware = container::hasAnyNfcHardware,
                        hasCameraHardware = container::hasAnyCameraHardware,
                    )
                }

                DryToastNavHost(
                    searchViewModel = searchViewModel,
                    settingsViewModelFactory = settingsViewModelFactory,
                    appLauncher = appLauncher,
                    locationSource = locationSource,
                    isDefaultLauncherInitial = container.launcherRoleController.isDefaultLauncher(),
                    hasCompletedOnboardingInitial = AndroidSettingsRepository.readStartupOnboardingCompleted(
                        this@MainActivity,
                    ),
                    isDefaultLauncherFlow = container.launcherRoleController.isDefaultLauncherFlow,
                    isPendingOnboardingRoleRequest = { container.pendingOnboardingRoleRequest },
                    hostActions = hostActions,
                    hapticEngine = container.hapticEngine,
                    antiMetricsRepository = antiMetricsRepository,
                    ratingPromptController = container.ratingPromptController,
                    nowEpochMillisProvider = container.activeNowEpochMillisProvider,
                    resetTrigger = resetTrigger,
                    pendingDeepLink = pendingDeepLink,
                    onConsumeDeepLink = { pendingDeepLinkTarget.value = null },
                    onboardingInitialPage = onboardingInitialPage,
                    onResetOnboardingInitialPage = { debugOnboardingInitialPage.intValue = 0 },
                )
            }
        }
    }

    private companion object {
        private const val KEY_INITIAL_INTENT_HANDLED = "drytoast.initial_intent_handled"
        private const val KEY_PROMOTED_TO_HOME_TASK = "drytoast.promoted_to_home_task"
        private const val KEY_PENDING_DEEP_LINK = "drytoast.pending_deep_link"
        private const val KEY_DEBUG_ONBOARDING_PAGE = "drytoast.debug_onboarding_page"
    }
}
