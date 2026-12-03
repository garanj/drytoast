package com.garan.drytoast

import android.app.Application
import android.content.Context
import com.garan.drytoast.core.cascading.CascadingResolutionEngine
import com.garan.drytoast.core.model.ThemeMode
import com.garan.drytoast.core.port.ClockSource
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
import com.garan.drytoast.nfc.AndroidNfcReaderSource
import com.garan.drytoast.schedule.AndroidProfileCapabilityChecker
import com.garan.drytoast.schedule.AndroidScheduleAlarmScheduler
import com.garan.drytoast.schedule.ScheduleTransitionNotifier
import com.garan.drytoast.ui.launcher.AndroidLauncherRoleController
import com.garan.drytoast.ui.launcher.DialerPackageResolver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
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
    val settingsRepository by lazy { AndroidSettingsRepository(appContext) }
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
                backgroundScope.launch {
                    reconcileDpcFromSettings()
                    ScheduleTransitionNotifier.notifyTransition()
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
    var nowEpochMillisOverrideForTesting: Long? = null

    @Volatile
    var scheduleAlarmSchedulerOverrideForTesting: ScheduleAlarmScheduler? = null

    @Volatile
    var pendingOnboardingRoleRequest: Boolean = false

    @Volatile
    internal var lastBackgroundReconcileJobForTesting: Job? = null

    @Volatile
    internal var lastBackgroundNfcScanJobForTesting: Job? = null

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
        )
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
        )
    }

    /**
     * Evaluates the current effective working set through the shared [profileRuntimeCoordinator],
     * preserving 25m Geo exit hysteresis and companion Geo+NFC latches across foreground and
     * background reconciliations (`ACTION_SCREEN_OFF`, [com.garan.drytoast.schedule.ScheduleAlarmReceiver],
     * [com.garan.drytoast.dpc.DryToastDeviceAdminReceiver], [com.garan.drytoast.settings.SettingsLockReceiver]).
     */
    suspend fun reconcileDpcFromSettings(syncAlarms: Boolean = false) {
        profileRuntimeCoordinator.reconcile(syncAlarms = syncAlarms)
    }

    /**
     * Dispatches a bounded DPC reconciliation job onto the process-scoped [backgroundScope]
     * (used by headless provisioning callbacks that must not block the main thread or rely on an
     * ephemeral Activity coroutine scope).
     */
    fun launchBackgroundDpcReconcile(syncAlarms: Boolean = false): Job = backgroundScope.launch {
        withTimeoutOrNull(RECEIVER_GO_ASYNC_TIMEOUT_MS) {
            reconcileDpcFromSettings(syncAlarms = syncAlarms)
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
