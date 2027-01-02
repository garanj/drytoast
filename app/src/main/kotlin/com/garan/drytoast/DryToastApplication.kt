package com.garan.drytoast

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.location.LocationManager
import android.nfc.NfcAdapter
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.UserHandle
import android.os.UserManager
import androidx.core.content.ContextCompat
import com.garan.drytoast.barcode.BarcodeScanShortcutManager
import com.garan.drytoast.core.cascading.CascadingResolutionEngine
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.ThemeMode
import com.garan.drytoast.core.onboarding.StarterProfileLabels
import com.garan.drytoast.core.port.ClockSource
import com.garan.drytoast.core.port.PackageChangeEvent
import com.garan.drytoast.core.port.PackageIndexSource
import com.garan.drytoast.core.port.ScheduleAlarmScheduler
import com.garan.drytoast.core.port.SystemClockSource
import com.garan.drytoast.core.runtime.ProfileRuntimeCoordinator
import com.garan.drytoast.data.antimetrics.AndroidAntiMetricsRepository
import com.garan.drytoast.data.haptics.AndroidHapticEngine
import com.garan.drytoast.data.location.AndroidLocationSource
import com.garan.drytoast.data.packageindex.AndroidPackageIndexSource
import com.garan.drytoast.data.settings.AndroidSettingsRepository
import com.garan.drytoast.data.wallpaper.AndroidWallpaperController
import com.garan.drytoast.dpc.AndroidAppAccessController
import com.garan.drytoast.dpc.AndroidAppRestrictionSchemaSource
import com.garan.drytoast.nfc.AndroidNfcReaderSource
import com.garan.drytoast.schedule.AndroidProfileCapabilityChecker
import com.garan.drytoast.schedule.AndroidScheduleAlarmScheduler
import com.garan.drytoast.schedule.ScheduleAlarmReceiver
import com.garan.drytoast.schedule.ScheduleTransitionNotifier
import com.garan.drytoast.ui.home.RatingPromptController
import com.garan.drytoast.ui.launcher.AndroidLauncherRoleController
import com.garan.drytoast.ui.launcher.DialerPackageResolver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

class DryToastApplication : Application() {
    val container: DryToastAppContainer by lazy { DryToastAppContainer(applicationContext) }

    override fun onCreate() {
        super.onCreate()
        container.startScreenLifecycleMonitor()
        container.startPackageLifecycleMonitor()
        container.startHardwareCapabilityMonitor()
        container.startLocationLifecycleMonitor()
    }
}

/**
 * Process-scoped dependency container holding Activity-independent services and test hooks.
 * Ensures ViewModels never capture a [MainActivity] instance across configuration/recreation
 * changes and that both UI and ViewModels observe the same shared state.
 */
class DryToastAppContainer(context: Context) {
    private val appContext: Context = context.applicationContext ?: context
    internal val backgroundScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val defaultPackageIndexSource by lazy { AndroidPackageIndexSource(appContext) }

    @Volatile
    var packageIndexSourceOverrideForTesting: PackageIndexSource? = null

    val packageIndexSource: PackageIndexSource
        get() = packageIndexSourceOverrideForTesting ?: defaultPackageIndexSource
    val hapticEngine by lazy { AndroidHapticEngine(appContext) }
    val settingsRepository by lazy {
        AndroidSettingsRepository(
            context = appContext,
            clockSource = activeClockSource,
            nowEpochMillisProvider = activeNowEpochMillisProvider,
        )
    }
    val themeModeFlow: StateFlow<ThemeMode> by lazy {
        settingsRepository.observeSettings()
            .map { it.general.themeMode }
            .distinctUntilChanged()
            .stateIn(
                scope = backgroundScope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue = AndroidSettingsRepository.readStartupThemeMode(appContext),
            )
    }
    val locationSource by lazy { AndroidLocationSource(appContext) }
    val antiMetricsRepository by lazy {
        AndroidAntiMetricsRepository(
            context = appContext,
            onScreenOffListener = {
                lastObservedScreenInteractive = false
                settingsRepository.setSettingsSessionGraceActive(false)
                lastBackgroundReconcileJobForTesting = backgroundScope.launch {
                    appAccessController.expireImmediateGuardedLeases()
                    reconcileDpcFromSettings(syncAlarms = true)
                    ScheduleTransitionNotifier.notifyTransition()
                }
            },
            onUnlockListener = {
                lastObservedScreenInteractive = null
                lastBackgroundReconcileJobForTesting = backgroundScope.launch {
                    reconcileDpcFromSettings(syncAlarms = true)
                    ScheduleTransitionNotifier.notifyTransition()
                }
            },
            onScreenOnListener = {
                val keyguardLocked =
                    (appContext.getSystemService(Context.KEYGUARD_SERVICE) as? android.app.KeyguardManager)
                        ?.isKeyguardLocked == true
                if (!keyguardLocked) {
                    lastObservedScreenInteractive = null
                    lastBackgroundReconcileJobForTesting = backgroundScope.launch {
                        reconcileDpcFromSettings(syncAlarms = true)
                        ScheduleTransitionNotifier.notifyTransition()
                    }
                }
            },
        )
    }
    val nfcReaderSource by lazy { AndroidNfcReaderSource(appContext, hapticEngine) }
    val wallpaperController by lazy { AndroidWallpaperController(appContext) }

    @Volatile
    var clockOverrideForTesting: ClockSource? = null

    @Volatile
    var exactAlarmOverrideForTesting: Boolean? = null

    @Volatile
    var nfcCapabilityOverrideForTesting: Boolean? = null

    @Volatile
    var cameraCapabilityOverrideForTesting: Boolean? = null

    @Volatile
    var nowEpochMillisOverrideForTesting: Long? = null

    @Volatile
    var scheduleAlarmSchedulerOverrideForTesting: ScheduleAlarmScheduler? = null
    var hasNfcHardwareOverrideForTesting: (() -> Boolean)? = null
    var hasCameraHardwareOverrideForTesting: (() -> Boolean)? = null

    @Volatile
    var screenInteractiveOverrideForTesting: Boolean? = null

    @Volatile
    private var lastObservedScreenInteractive: Boolean? = null

    @Volatile
    var pendingOnboardingRoleRequest: Boolean = false

    fun resolveStarterProfileLabels(): StarterProfileLabels {
        val res = appContext.resources
        return StarterProfileLabels(
            workdayProfileName = res.getString(R.string.starter_profile_workday_name),
            workdayTriggerName = res.getString(R.string.starter_trigger_workday_name),
            bedtimeProfileName = res.getString(R.string.starter_profile_bedtime_name),
            bedtimeTriggerName = res.getString(R.string.starter_trigger_bedtime_name),
            nfcDeskProfileName = res.getString(R.string.starter_profile_nfc_name),
            nfcDeskTriggerName = res.getString(R.string.starter_trigger_nfc_name),
        )
    }

    @Volatile
    internal var lastBackgroundReconcileJobForTesting: Job? = null

    @Volatile
    internal var lastBackgroundNfcScanJobForTesting: Job? = null

    private val registeredPackageCallbackLock = Any()
    private var registeredPackageCallback: LauncherApps.Callback? = null

    private val registeredHardwareReceiverLock = Any()
    private var registeredHardwareReceiver: BroadcastReceiver? = null

    private val locationObserverLock = Any()
    private var locationObserverJob: Job? = null

    @Volatile
    var defaultLauncherOverrideForTesting: Boolean? = null
        set(value) {
            field = value
            launcherRoleController.refresh()
        }

    @Volatile
    var deviceOwnerOverrideForTesting: Boolean? = null
        set(value) {
            field = value
            appAccessController.isDeviceOwner()
        }

    val launcherRoleController by lazy {
        AndroidLauncherRoleController(
            context = appContext,
            overrideProvider = { defaultLauncherOverrideForTesting },
        )
    }

    val ratingPromptController by lazy {
        RatingPromptController(
            settingsRepository = settingsRepository,
            isDefaultLauncherProvider = { launcherRoleController.isDefaultLauncherFlow.value },
            isHardenedModeProvider = { appAccessController.isDeviceOwnerFlow.value },
            installMetadataProvider = { RatingPromptController.readInstallMetadata(appContext) },
            scope = backgroundScope,
            nowEpochMillisProvider = activeNowEpochMillisProvider,
        )
    }

    val activeClockSource: ClockSource = ClockSource {
        clockOverrideForTesting?.now() ?: SystemClockSource.now()
    }

    val activeNowEpochMillisProvider: () -> Long = {
        nowEpochMillisOverrideForTesting ?: System.currentTimeMillis()
    }

    val dialerPackageResolver: () -> String = {
        DialerPackageResolver.resolveDefaultDialerPackage(appContext)
    }

    val appAccessController by lazy {
        AndroidAppAccessController(
            context = appContext,
            settingsRepository = settingsRepository,
            deviceOwnerOverrideProvider = { deviceOwnerOverrideForTesting },
            nowEpochMillisProvider = activeNowEpochMillisProvider,
            defaultDialerPackageProvider = dialerPackageResolver,
        )
    }

    val appRestrictionSchemaSource by lazy {
        AndroidAppRestrictionSchemaSource(
            context = appContext,
            dialerPackageProvider = dialerPackageResolver,
        )
    }

    private val defaultScheduleAlarmScheduler by lazy {
        AndroidScheduleAlarmScheduler(
            context = appContext,
            clockSource = activeClockSource,
            nowEpochMillisProvider = {
                nowEpochMillisOverrideForTesting
                    ?: ZonedDateTime.now().truncatedTo(ChronoUnit.MINUTES).toInstant().toEpochMilli()
            },
            exactNowEpochMillisProvider = activeNowEpochMillisProvider,
            zonedNowProvider = {
                if (clockOverrideForTesting != null) {
                    null
                } else {
                    val overrideMillis = nowEpochMillisOverrideForTesting
                    if (overrideMillis != null) {
                        Instant.ofEpochMilli(overrideMillis).atZone(ZoneId.systemDefault())
                    } else {
                        ZonedDateTime.now()
                    }
                }
            },
        )
    }

    val scheduleAlarmScheduler: AndroidScheduleAlarmScheduler
        get() = defaultScheduleAlarmScheduler

    private val activeScheduleAlarmScheduler: ScheduleAlarmScheduler = object : ScheduleAlarmScheduler {
        override fun canScheduleExactAlarms(): Boolean =
            (scheduleAlarmSchedulerOverrideForTesting ?: defaultScheduleAlarmScheduler).canScheduleExactAlarms()

        override fun syncNextScheduleAlarm(profiles: List<com.garan.drytoast.core.model.CustomProfile>) {
            (scheduleAlarmSchedulerOverrideForTesting ?: defaultScheduleAlarmScheduler)
                .syncNextScheduleAlarm(profiles)
        }

        override fun syncNextScheduleAlarm(
            profiles: List<com.garan.drytoast.core.model.CustomProfile>,
            savedTriggers: List<com.garan.drytoast.core.model.SavedTrigger>,
            nfcLatches: Map<String, com.garan.drytoast.core.model.NfcLatchState>,
            extraExpiryEpochMillis: Long?,
        ) {
            (scheduleAlarmSchedulerOverrideForTesting ?: defaultScheduleAlarmScheduler)
                .syncNextScheduleAlarm(
                    profiles = profiles,
                    savedTriggers = savedTriggers,
                    nfcLatches = nfcLatches,
                    extraExpiryEpochMillis = extraExpiryEpochMillis,
                )
        }
    }

    val capabilityChecker by lazy {
        AndroidProfileCapabilityChecker(
            context = appContext,
            exactAlarmOverride = { exactAlarmOverrideForTesting },
            nfcCapabilityOverride = { nfcCapabilityOverrideForTesting },
            cameraCapabilityOverride = { cameraCapabilityOverrideForTesting },
        )
    }

    fun hasAnyCameraHardware(): Boolean = hasCameraHardwareOverrideForTesting?.invoke()
        ?: AndroidProfileCapabilityChecker.hasAnyCameraHardware(appContext)

    fun hasUsableCameraForAutoLock(): Boolean = hasCameraHardwareOverrideForTesting?.invoke()
        ?: (
            AndroidProfileCapabilityChecker.hasAnyCameraHardware(appContext) &&
                !AndroidProfileCapabilityChecker.isCameraDisabledByDevicePolicy(appContext)
            )

    fun hasAnyNfcHardware(): Boolean = hasNfcHardwareOverrideForTesting?.invoke()
        ?: (appContext.packageManager?.hasSystemFeature(android.content.pm.PackageManager.FEATURE_NFC) == true)

    val isScreenInteractiveProvider: () -> Boolean = {
        screenInteractiveOverrideForTesting
            ?: lastObservedScreenInteractive
            ?: ((appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isInteractive != false)
    }

    val profileRuntimeCoordinator by lazy {
        ProfileRuntimeCoordinator(
            settingsRepository = settingsRepository,
            packageIndexSourceProvider = { packageIndexSource },
            dialerPackageResolver = dialerPackageResolver,
            locationSource = locationSource,
            hapticEngine = hapticEngine,
            scheduleAlarmScheduler = activeScheduleAlarmScheduler,
            appAccessController = appAccessController,
            clockSource = activeClockSource,
            nowEpochMillisProvider = activeNowEpochMillisProvider,
            cascadingEngine = CascadingResolutionEngine(),
            isScreenInteractiveProvider = isScreenInteractiveProvider,
            hasNfcHardwareProvider = ::hasAnyNfcHardware,
            hasCameraHardwareProvider = ::hasUsableCameraForAutoLock,
            sameBarcodeCooldownMillis = 1_500L,
            monotonicMillisProvider = { System.nanoTime() / 1_000_000L },
        )
    }

    /**
     * Evaluates the current effective working set through the shared [profileRuntimeCoordinator],
     * preserving 25m Geo exit hysteresis and companion Geo+NFC latches across foreground and
     * background reconciliations (`ACTION_SCREEN_OFF`, [com.garan.drytoast.schedule.ScheduleAlarmReceiver],
     * [com.garan.drytoast.dpc.DryToastDeviceAdminReceiver], [com.garan.drytoast.settings.SettingsLockReceiver]).
     */
    suspend fun reconcileDpcFromSettings(syncAlarms: Boolean = false, refreshLocationOnGeo: Boolean = true) {
        profileRuntimeCoordinator.reconcile(
            refreshLocationOnGeo = refreshLocationOnGeo,
            syncAlarms = syncAlarms,
        )
    }

    /**
     * Dispatches a bounded DPC reconciliation job onto the process-scoped [backgroundScope]
     * (used by headless provisioning callbacks that must not block the main thread or rely on an
     * ephemeral Activity coroutine scope).
     */
    fun launchBackgroundDpcReconcile(syncAlarms: Boolean = false, refreshLocationOnGeo: Boolean = true): Job =
        backgroundScope.launch {
            withTimeoutOrNull(RECEIVER_GO_ASYNC_TIMEOUT_MS) {
                reconcileDpcFromSettings(
                    syncAlarms = syncAlarms,
                    refreshLocationOnGeo = refreshLocationOnGeo,
                )
                ScheduleTransitionNotifier.notifyTransition()
            }
        }.also { lastBackgroundReconcileJobForTesting = it }

    /**
     * Fallback handler when an NFC tag is tapped via [com.garan.drytoast.nfc.NfcTagDispatchActivity]
     * while no active [com.garan.drytoast.ui.search.SearchViewModel] is currently subscribed to
     * [nfcReaderSource].
     */
    fun processBackgroundNfcTagScan(rawUid: String): Job = backgroundScope.launch {
        withTimeoutOrNull(RECEIVER_GO_ASYNC_TIMEOUT_MS) {
            profileRuntimeCoordinator.processNfcTagScan(rawUid)
            ScheduleTransitionNotifier.notifyTransition()
        }
    }.also { lastBackgroundNfcScanJobForTesting = it }

    /**
     * Ensures the process-scoped `ACTION_SCREEN_OFF` / `ACTION_USER_PRESENT` broadcast receiver
     * is active immediately on cold or headless process start (`BOOT_COMPLETED`, alarms, DPC callbacks)
     * even before [MainActivity] has been created.
     */
    fun startScreenLifecycleMonitor() {
        antiMetricsRepository
    }

    /**
     * Registers a zero-allocation, process-scoped [LauncherApps.Callback] so OS package installs,
     * reinstalls, updates, and uninstalls reconcile headlessly (pruning Quick Actions on genuine
     * uninstall while preserving access rules, and immediately re-suspending reinstalled Blocked or
     * resting Guarded apps in Hardened Mode) without loading the full package/label index.
     */
    fun startPackageLifecycleMonitor() {
        val launcherApps = appContext.getSystemService(Context.LAUNCHER_APPS_SERVICE) as? LauncherApps ?: return
        val userManager = appContext.getSystemService(Context.USER_SERVICE) as? UserManager ?: return
        val selfPkg = appContext.packageName
        synchronized(registeredPackageCallbackLock) {
            if (registeredPackageCallback != null) return
            val callback = object : LauncherApps.Callback() {
                override fun onPackageAdded(packageName: String, user: UserHandle) {
                    if (packageName == selfPkg) return
                    appAccessController.invalidatePackageCache()
                    appRestrictionSchemaSource.invalidateCache(packageName)
                    launchBackgroundDpcReconcile(refreshLocationOnGeo = false)
                }

                override fun onPackageChanged(packageName: String, user: UserHandle) {
                    if (packageName == selfPkg) return
                    appAccessController.invalidatePackageCache()
                    appRestrictionSchemaSource.invalidateCache(packageName)
                    launchBackgroundDpcReconcile(refreshLocationOnGeo = false)
                }

                override fun onPackageRemoved(packageName: String, user: UserHandle) {
                    if (packageName == selfPkg) return
                    val serial = userManager.getSerialNumberForUser(user)
                    appAccessController.invalidatePackageCache(removedPackageName = packageName)
                    appRestrictionSchemaSource.invalidateCache(packageName)
                    lastBackgroundReconcileJobForTesting = backgroundScope.launch {
                        withTimeoutOrNull(RECEIVER_GO_ASYNC_TIMEOUT_MS) {
                            settingsRepository.removeApps(
                                setOf(
                                    ComponentKey(
                                        packageName = packageName,
                                        activityName = PackageChangeEvent.Removed.PACKAGE_LEVEL_ACTIVITY,
                                        userSerial = serial,
                                    ),
                                ),
                            )
                            reconcileDpcFromSettings(refreshLocationOnGeo = false)
                            ScheduleTransitionNotifier.notifyTransition()
                        }
                    }
                }

                override fun onPackagesAvailable(
                    packageNames: Array<out String>,
                    user: UserHandle,
                    replacing: Boolean,
                ) {
                    if (packageNames.isEmpty()) return
                    appAccessController.invalidatePackageCache()
                    launchBackgroundDpcReconcile(refreshLocationOnGeo = false)
                }

                override fun onPackagesUnavailable(
                    packageNames: Array<out String>,
                    user: UserHandle,
                    replacing: Boolean,
                ) {
                    if (replacing || packageNames.isEmpty()) return
                    // Temporary storage unavailability (e.g. SD card unmount) preserves both
                    // Quick Actions and access rules while refreshing runtime DPC state.
                    appAccessController.invalidatePackageCache()
                    launchBackgroundDpcReconcile(refreshLocationOnGeo = false)
                }

                override fun onPackagesSuspended(packageNames: Array<out String>, user: UserHandle) = Unit
                override fun onPackagesUnsuspended(packageNames: Array<out String>, user: UserHandle) = Unit
                override fun onShortcutsChanged(packageName: String, shortcuts: List<ShortcutInfo>, user: UserHandle) =
                    Unit
            }
            runCatching {
                launcherApps.registerCallback(callback, Handler(Looper.getMainLooper()))
                registeredPackageCallback = callback
            }
        }
    }

    fun stopPackageLifecycleMonitor() {
        val launcherApps = appContext.getSystemService(Context.LAUNCHER_APPS_SERVICE) as? LauncherApps
        synchronized(registeredPackageCallbackLock) {
            val existing = registeredPackageCallback ?: return
            registeredPackageCallback = null
            runCatching { launcherApps?.unregisterCallback(existing) }
        }
    }

    /**
     * Dynamically registers a process-scoped exported broadcast receiver for implicit OS hardware
     * toggle broadcasts (`LocationManager.MODE_CHANGED_ACTION`, `LocationManager.PROVIDERS_CHANGED_ACTION`,
     * and `NfcAdapter.ACTION_ADAPTER_STATE_CHANGED`), which Android does not deliver to unexported
     * static manifest receivers.
     */
    fun startHardwareCapabilityMonitor() {
        synchronized(registeredHardwareReceiverLock) {
            if (registeredHardwareReceiver != null) return
            val receiver = ScheduleAlarmReceiver(containerOverride = this)
            val filter = IntentFilter().apply {
                addAction(LocationManager.MODE_CHANGED_ACTION)
                addAction(LocationManager.PROVIDERS_CHANGED_ACTION)
                addAction(NfcAdapter.ACTION_ADAPTER_STATE_CHANGED)
            }
            runCatching {
                ContextCompat.registerReceiver(
                    appContext,
                    receiver,
                    filter,
                    ContextCompat.RECEIVER_EXPORTED,
                )
                registeredHardwareReceiver = receiver
            }
        }
    }

    fun stopHardwareCapabilityMonitor() {
        synchronized(registeredHardwareReceiverLock) {
            val existing = registeredHardwareReceiver ?: return
            registeredHardwareReceiver = null
            runCatching { appContext.unregisterReceiver(existing) }
        }
    }

    /**
     * Observes [AndroidLocationSource.currentLocation] transitions on [backgroundScope] so an
     * asynchronous GPS/network fix arriving after a stale cached fix immediately reconciles
     * Hardened Mode DPC package suspension even when zero `Activity` or `ViewModel` is alive.
     * Passes `refreshLocationOnGeo = false` to guarantee zero re-entrant location refresh loops.
     */
    fun syncDynamicScanShortcutAsync(activityOrAppContext: Context, hasCameraHardware: Boolean): Job {
        val shortLabel = activityOrAppContext.getString(R.string.action_scan_tag)
        val longLabel = activityOrAppContext.getString(R.string.cd_scan_tag)
        return backgroundScope.launch {
            BarcodeScanShortcutManager.syncDynamicShortcut(
                context = appContext,
                hasCameraHardware = hasCameraHardware,
                shortLabelOverride = shortLabel,
                longLabelOverride = longLabel,
            )
        }
    }

    fun startLocationLifecycleMonitor() {
        synchronized(locationObserverLock) {
            if (locationObserverJob?.isActive == true) return
            var lastHandledFix = locationSource.currentLocation.value
            locationObserverJob = backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) {
                locationSource.currentLocation.collectLatest { fix ->
                    if (fix == lastHandledFix) return@collectLatest
                    lastHandledFix = fix
                    val job = backgroundScope.launch {
                        withTimeoutOrNull(RECEIVER_GO_ASYNC_TIMEOUT_MS) {
                            reconcileDpcFromSettings(
                                syncAlarms = true,
                                refreshLocationOnGeo = false,
                            )
                        }
                    }
                    lastBackgroundReconcileJobForTesting = job
                    job.join()
                }
            }
        }
    }

    fun stopLocationLifecycleMonitor() {
        synchronized(locationObserverLock) {
            locationObserverJob?.cancel()
            locationObserverJob = null
        }
    }

    companion object {
        const val RECEIVER_GO_ASYNC_TIMEOUT_MS = 8_000L

        @Volatile
        private var fallbackInstance: DryToastAppContainer? = null

        fun from(context: Context): DryToastAppContainer {
            val app = context.applicationContext as? DryToastApplication
            if (app != null) {
                return app.container
            }
            return fallbackInstance ?: synchronized(this) {
                fallbackInstance ?: DryToastAppContainer(context.applicationContext ?: context).also {
                    fallbackInstance = it
                }
            }
        }
    }
}
