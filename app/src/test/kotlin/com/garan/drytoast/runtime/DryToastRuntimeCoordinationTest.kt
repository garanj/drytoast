package com.garan.drytoast.runtime

import android.Manifest
import android.app.Application
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.Intent
import android.location.Location
import android.location.LocationManager
import android.nfc.NfcAdapter
import android.os.Looper
import android.os.SystemClock
import androidx.test.core.app.ApplicationProvider
import com.garan.drytoast.DryToastAppContainer
import com.garan.drytoast.core.model.AppAssignment
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.CustomProfile
import com.garan.drytoast.core.model.DayOfWeek
import com.garan.drytoast.core.model.GeoTrigger
import com.garan.drytoast.core.model.GeoTriggerMode
import com.garan.drytoast.core.model.NfcLatchState
import com.garan.drytoast.core.model.NfcTagEntry
import com.garan.drytoast.core.model.NfcTrigger
import com.garan.drytoast.core.model.NfcTriggerMode
import com.garan.drytoast.core.model.ProfileTrigger
import com.garan.drytoast.core.model.SavedTrigger
import com.garan.drytoast.core.model.ScheduleTrigger
import com.garan.drytoast.core.model.TimeOfDay
import com.garan.drytoast.core.model.TriggerRule
import com.garan.drytoast.core.port.ScheduleAlarmScheduler
import com.garan.drytoast.dpc.DryToastProvisioningActivity
import com.garan.drytoast.schedule.AndroidScheduleAlarmScheduler
import com.garan.drytoast.schedule.ScheduleAlarmReceiver
import com.garan.drytoast.schedule.ScheduleTransitionNotifier
import com.garan.drytoast.ui.search.SearchViewModel
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DryToastRuntimeCoordinationTest {

    private val context: Application = ApplicationProvider.getApplicationContext()
    private val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager

    @Before
    fun setUp() {
        shadowOf(context).grantPermissions(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        )
        shadowOf(locationManager).setLocationEnabled(true)
        shadowOf(locationManager).setProviderEnabled(LocationManager.GPS_PROVIDER, true)
        DryToastAppContainer.from(context).scheduleAlarmSchedulerOverrideForTesting = null
    }

    @After
    fun tearDown() {
        DryToastAppContainer.from(context).scheduleAlarmSchedulerOverrideForTesting = null
    }

    private fun awaitCondition(timeoutMs: Long = 3_000L, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!predicate() && System.currentTimeMillis() < deadline) {
            Thread.sleep(15L)
            shadowOf(Looper.getMainLooper()).idle()
        }
    }

    @Suppress("DEPRECATION")
    private fun setGpsLocation(lat: Double, lon: Double) {
        val loc = Location(LocationManager.GPS_PROVIDER).apply {
            latitude = lat
            longitude = lon
            accuracy = 5f
            time = System.currentTimeMillis()
            elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos().coerceAtLeast(1_000L)
        }
        shadowOf(locationManager).setLastKnownLocation(LocationManager.GPS_PROVIDER, loc)
    }

    @Test
    fun screenOffReconcile_inside25mGeoExitHysteresisBuffer_preservesActiveCompanionGeoNfcLatch() = runTest {
        val container = DryToastAppContainer(context)
        val blockedApp = ComponentKey("com.social.feed", "com.social.feed.MainActivity")
        val officeGeo = SavedTrigger(
            id = "t-office-geo",
            name = "Office Zone",
            trigger = ProfileTrigger.Geo(
                GeoTrigger(
                    latitude = 0.0,
                    longitude = 0.0,
                    radiusMeters = 100,
                    mode = GeoTriggerMode.INSIDE,
                ),
            ),
        )
        val deskNfc = SavedTrigger(
            id = "t-desk-nfc",
            name = "Desk Tag",
            trigger = ProfileTrigger.Nfc(
                NfcTrigger(
                    tags = listOf(NfcTagEntry(uid = "04:AA:BB:CC", label = "Desk")),
                    mode = NfcTriggerMode.TOGGLE_ON_TAP,
                ),
            ),
        )
        val focusProfile = CustomProfile(
            id = "office-deep-work",
            name = "Office Deep Work",
            enabled = true,
            trigger = null,
            activationRules = listOf(TriggerRule(listOf("t-office-geo", "t-desk-nfc"))),
            appAssignments = mapOf(blockedApp to AppAssignment.Blocked),
        )

        container.settingsRepository.saveTrigger(officeGeo)
        container.settingsRepository.saveTrigger(deskNfc)
        container.settingsRepository.updateCustomProfiles(listOf(focusProfile))

        val testDispatcher = UnconfinedTestDispatcher(testScheduler)
        val vmStore = androidx.lifecycle.ViewModelStore()
        val searchViewModel = androidx.lifecycle.ViewModelProvider(
            vmStore,
            object : androidx.lifecycle.ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T = SearchViewModel(
                    packageIndexSource = container.packageIndexSource,
                    hapticEngine = container.hapticEngine,
                    dialerPackageResolver = container.dialerPackageResolver,
                    settingsRepository = container.settingsRepository,
                    clockSource = container.activeClockSource,
                    scheduleAlarmScheduler = container.scheduleAlarmScheduler,
                    capabilityChecker = container.capabilityChecker,
                    locationSource = container.locationSource,
                    nfcReaderSource = container.nfcReaderSource,
                    appAccessController = container.appAccessController,
                    nowEpochMillisProvider = container.activeNowEpochMillisProvider,
                    ioDispatcher = testDispatcher,
                    runtimeCoordinator = container.profileRuntimeCoordinator,
                ) as T
            },
        )[SearchViewModel::class.java]

        try {
            // 1. User is ~50m inside the 100m geofence and taps the Desk NFC tag -> profile & latch activate
            setGpsLocation(lat = 0.00045, lon = 0.0)
            container.locationSource.refreshLocation()
            searchViewModel.reconcileForTesting()
            searchViewModel.processScannedNfcTag("04:AA:BB:CC")

            assertThat(container.settingsRepository.getSettings().nfcLatches).containsKey("t-desk-nfc")
            assertThat(searchViewModel.uiState.value.activeProfiles.map { it.id })
                .containsExactly("office-deep-work")

            // 2. GPS drifts to ~114.5m (outside 100m entry radius, INSIDE 100m + 25m = 125m exit hysteresis buffer)
            setGpsLocation(lat = 0.00103, lon = 0.0)
            container.locationSource.refreshLocation()

            // 3. ACTION_SCREEN_OFF triggers container.reconcileDpcFromSettings() -> MUST preserve hysteresis & NFC latch!
            container.reconcileDpcFromSettings()
            searchViewModel.reconcileForTesting()

            assertThat(container.settingsRepository.getSettings().nfcLatches).containsKey("t-desk-nfc")
            assertThat(searchViewModel.uiState.value.activeProfiles.map { it.id })
                .containsExactly("office-deep-work")

            // 4. Background NFC tap while inside hysteresis buffer unlatches cleanly and updates SearchViewModel
            container.processBackgroundNfcTagScan("04:AA:BB:CC").join()
            assertThat(container.settingsRepository.getSettings().nfcLatches).isEmpty()
            assertThat(searchViewModel.uiState.value.activeProfiles).isEmpty()

            // 5. Re-enter at 50m, tap ON, then walk to ~144.5m (beyond 125m hysteresis) -> exits and prunes latch
            setGpsLocation(lat = 0.00045, lon = 0.0)
            container.locationSource.refreshLocation()
            container.reconcileDpcFromSettings()
            searchViewModel.processScannedNfcTag("04:AA:BB:CC")
            assertThat(container.settingsRepository.getSettings().nfcLatches).containsKey("t-desk-nfc")

            setGpsLocation(lat = 0.00130, lon = 0.0)
            container.locationSource.refreshLocation()
            container.reconcileDpcFromSettings()
            searchViewModel.reconcileForTesting()

            assertThat(container.settingsRepository.getSettings().nfcLatches).isEmpty()
            assertThat(searchViewModel.uiState.value.activeProfiles).isEmpty()
        } finally {
            vmStore.clear()
        }
    }

    @Test
    fun scheduleAlarmReceiver_syncsAlarmOnceAfterPruningExpiredLatch_withoutRedundantPreReconcileCall() = runTest {
        val container = DryToastAppContainer.from(context)
        val nowMillis = 1_750_000_000_000L
        container.nowEpochMillisOverrideForTesting = nowMillis

        val deskNfc = SavedTrigger(
            id = "t-timed-nfc",
            name = "Timed Desk",
            trigger = ProfileTrigger.Nfc(
                NfcTrigger(
                    tags = listOf(NfcTagEntry(uid = "04:11:22:33", label = "Desk")),
                    mode = NfcTriggerMode.TIMED_SESSION,
                    durationMinutes = 15,
                ),
            ),
        )
        val scheduleProfile = CustomProfile(
            id = "work-schedule",
            name = "Work Schedule",
            enabled = true,
            trigger = ProfileTrigger.Schedule(
                ScheduleTrigger(
                    days = setOf(DayOfWeek.MONDAY),
                    startTime = TimeOfDay(9, 0),
                    endTime = TimeOfDay(17, 0),
                ),
            ),
        )
        val nfcProfile = CustomProfile(
            id = "timed-focus",
            name = "Timed Focus",
            enabled = true,
            trigger = null,
            activationRules = listOf(TriggerRule(listOf("t-timed-nfc"))),
        )
        container.settingsRepository.saveTrigger(deskNfc)
        container.settingsRepository.updateCustomProfiles(listOf(scheduleProfile, nfcProfile))
        // Seed an ALREADY-expired NFC latch so pruning occurs during reconcile
        container.settingsRepository.updateNfcLatches(
            mapOf(
                "t-timed-nfc" to NfcLatchState(
                    triggerId = "t-timed-nfc",
                    latchedAtEpochMillis = nowMillis - 20 * 60_000L,
                    expiresAtEpochMillis = nowMillis - 5 * 60_000L,
                ),
            ),
        )

        val recordedLatchSnapshots = CopyOnWriteArrayList<Map<String, NfcLatchState>>()
        container.scheduleAlarmSchedulerOverrideForTesting = object : ScheduleAlarmScheduler {
            override fun canScheduleExactAlarms(): Boolean = true
            override fun syncNextScheduleAlarm(profiles: List<CustomProfile>) {
                recordedLatchSnapshots.add(emptyMap())
            }
            override fun syncNextScheduleAlarm(
                profiles: List<CustomProfile>,
                savedTriggers: List<SavedTrigger>,
                nfcLatches: Map<String, NfcLatchState>,
                extraExpiryEpochMillis: Long?,
            ) {
                recordedLatchSnapshots.add(nfcLatches)
            }
        }

        try {
            val receiver = ScheduleAlarmReceiver()
            receiver.onReceive(
                context,
                Intent(AndroidScheduleAlarmScheduler.ACTION_SCHEDULE_TRANSITION_ALARM),
            )
            // Wait briefly for the container.backgroundScope receiver job to finish
            val deadline = System.currentTimeMillis() + 3_000L
            while (container.settingsRepository.getSettings().nfcLatches.isNotEmpty() &&
                System.currentTimeMillis() < deadline
            ) {
                Thread.sleep(20L)
            }
            Thread.sleep(50L)

            // Every alarm sync call must see ONLY the post-prune empty latch map (never the stale pre-reconcile map)
            assertThat(recordedLatchSnapshots).isNotEmpty()
            assertThat(recordedLatchSnapshots.all { it.isEmpty() }).isTrue()
        } finally {
            container.nowEpochMillisOverrideForTesting = null
            container.scheduleAlarmSchedulerOverrideForTesting = null
        }
    }

    @Test
    fun dryToastProvisioningActivity_adminPolicyCompliance_completesInitialReconcileOnContainerBackgroundScope() =
        runTest {
            val container = DryToastAppContainer.from(context)
            var alarmSyncedOnBackgroundScope = false
            container.scheduleAlarmSchedulerOverrideForTesting = object : ScheduleAlarmScheduler {
                override fun canScheduleExactAlarms(): Boolean = true
                override fun syncNextScheduleAlarm(profiles: List<CustomProfile>) {
                    alarmSyncedOnBackgroundScope = true
                }
                override fun syncNextScheduleAlarm(
                    profiles: List<CustomProfile>,
                    savedTriggers: List<SavedTrigger>,
                    nfcLatches: Map<String, NfcLatchState>,
                    extraExpiryEpochMillis: Long?,
                ) {
                    alarmSyncedOnBackgroundScope = true
                }
            }

            try {
                val complianceIntent = Intent(DevicePolicyManager.ACTION_ADMIN_POLICY_COMPLIANCE)
                Robolectric.buildActivity(DryToastProvisioningActivity::class.java, complianceIntent)
                    .use { controller ->
                        controller.setup()
                        assertThat(controller.get().isFinishing).isTrue()
                    }
                val job = container.lastBackgroundReconcileJobForTesting
                assertThat(job).isNotNull()
                job!!.join()
                assertThat(alarmSyncedOnBackgroundScope).isTrue()
            } finally {
                container.scheduleAlarmSchedulerOverrideForTesting = null
            }
        }

    @Test
    fun headlessPackageUninstallAndReinstall_preservesRulesPrunesQuickActionAndResuspends() = runTest {
        val dpm = context.getSystemService(DevicePolicyManager::class.java)
        val launcherApps = context.getSystemService(android.content.pm.LauncherApps::class.java)
        val pm = context.packageManager
        val socialPkg = "com.social.feed"
        val videoPkg = "com.video.short"
        val clockPkg = "com.example.clock"
        val socialComp = ComponentKey(socialPkg, "$socialPkg.MainActivity", 0L)
        val videoComp = ComponentKey(videoPkg, "$videoPkg.MainActivity", 0L)
        val clockComp = ComponentKey(clockPkg, "$clockPkg.MainActivity", 0L)

        fun installShadowPkg(pkg: String) {
            shadowOf(pm).installPackage(
                android.content.pm.PackageInfo().apply {
                    packageName = pkg
                    applicationInfo = android.content.pm.ApplicationInfo().apply {
                        packageName = pkg
                    }
                },
            )
        }
        installShadowPkg(socialPkg)
        installShadowPkg(videoPkg)
        installShadowPkg(clockPkg)

        val getInstalledAppsCalls = java.util.concurrent.atomic.AtomicInteger(0)
        val installedInFakeIndex = mutableSetOf(socialComp, videoComp, clockComp)
        val container = DryToastAppContainer.from(context)
        container.packageIndexSourceOverrideForTesting = object : com.garan.drytoast.core.port.PackageIndexSource {
            override suspend fun getInstalledApps(): List<com.garan.drytoast.core.model.InstalledApp> {
                getInstalledAppsCalls.incrementAndGet()
                return installedInFakeIndex.map {
                    com.garan.drytoast.core.model.InstalledApp(it, it.packageName)
                }
            }
            override suspend fun getInstalledComponents(): List<ComponentKey> = installedInFakeIndex.toList()
            override fun observePackageChanges() =
                kotlinx.coroutines.flow.emptyFlow<com.garan.drytoast.core.port.PackageChangeEvent>()
        }

        try {
            // Enable headless package monitor on container (as DryToastApplication.onCreate does)
            container.startPackageLifecycleMonitor()

            // Configure Base Blocked + Quick Action for socialPkg, and single-app FALLTHROUGH profile for videoPkg
            container.settingsRepository.updateBaseProfile(
                com.garan.drytoast.core.model.BaseProfileSettings(
                    quickActions = listOf(
                        com.garan.drytoast.core.model.InstalledApp(socialComp, "Social"),
                        com.garan.drytoast.core.model.InstalledApp(clockComp, "Clock"),
                    ),
                    appAssignments = mapOf(socialComp to AppAssignment.Blocked),
                ),
            )
            container.settingsRepository.updateCustomProfiles(
                listOf(
                    CustomProfile(
                        id = "work-video",
                        name = "No Video",
                        priority = 0,
                        enabled = true,
                        defaultRule = com.garan.drytoast.core.model.ProfileDefaultRule.FALLTHROUGH,
                        trigger = ProfileTrigger.Schedule(
                            ScheduleTrigger(
                                days = DayOfWeek.entries.toSet(),
                                startTime = TimeOfDay(0, 0),
                                endTime = TimeOfDay(23, 59),
                            ),
                        ),
                        appAssignments = mapOf(videoComp to AppAssignment.Blocked),
                    ),
                ),
            )

            val adminComponent = com.garan.drytoast.dpc.DryToastDeviceAdminReceiver.getComponentName(context)
            shadowOf(dpm).setDeviceOwner(adminComponent)
            container.deviceOwnerOverrideForTesting = true

            // 1. Initial headless reconcile suspends both socialPkg & videoPkg
            container.reconcileDpcFromSettings()
            assertThat(container.settingsRepository.getSettings().dpcSuspendedPackages)
                .containsAtLeast(socialPkg, videoPkg)

            // 2. Uninstall both socialPkg & videoPkg with ZERO Activity or ViewModel alive!
            //    (Clear ShadowDevicePolicyManager's static suspended set before removing from ShadowPackageManager
            //    so reinstalling later starts unsuspended in the OS just like a real APK reinstall.)
            dpm.setPackagesSuspended(adminComponent, arrayOf(socialPkg, videoPkg), false)
            @Suppress("DEPRECATION")
            shadowOf(pm).removePackage(socialPkg)
            @Suppress("DEPRECATION")
            shadowOf(pm).removePackage(videoPkg)
            installedInFakeIndex.remove(socialComp)
            installedInFakeIndex.remove(videoComp)
            shadowOf(launcherApps).notifyPackageRemoved(socialPkg)
            shadowOf(android.os.Looper.getMainLooper()).idle()
            container.lastBackgroundReconcileJobForTesting?.join()
            shadowOf(launcherApps).notifyPackageRemoved(videoPkg)
            shadowOf(android.os.Looper.getMainLooper()).idle()
            container.lastBackgroundReconcileJobForTesting?.join()

            val afterUninstall = container.settingsRepository.getSettings()
            // Quick Action for socialPkg pruned; Clock quick action kept
            assertThat(afterUninstall.baseProfile.quickActions.map { it.component })
                .containsExactly(clockComp)
            // Both Blocked rules AND single-app FALLTHROUGH profile (enabled = true) preserved!
            assertThat(afterUninstall.baseProfile.appAssignments)
                .containsEntry(socialComp, AppAssignment.Blocked)
            val survivedProfile = afterUninstall.customProfiles.single { it.id == "work-video" }
            assertThat(survivedProfile.enabled).isTrue()
            assertThat(survivedProfile.appAssignments)
                .containsEntry(videoComp, AppAssignment.Blocked)
            // Uninstalled packages removed from active dpcSuspendedPackages
            assertThat(afterUninstall.dpcSuspendedPackages).doesNotContain(socialPkg)
            assertThat(afterUninstall.dpcSuspendedPackages).doesNotContain(videoPkg)
            // Zero getInstalledApps() label-loading calls (preserving < 25 MB memory invariant!)
            assertThat(getInstalledAppsCalls.get()).isEqualTo(0)

            // 3. Reinstall both socialPkg & videoPkg headlessly -> immediately re-suspended in DPM!
            installShadowPkg(socialPkg)
            installShadowPkg(videoPkg)
            installedInFakeIndex.add(socialComp)
            installedInFakeIndex.add(videoComp)
            shadowOf(launcherApps).notifyPackageAdded(socialPkg)
            shadowOf(android.os.Looper.getMainLooper()).idle()
            container.lastBackgroundReconcileJobForTesting?.join()
            shadowOf(launcherApps).notifyPackageAdded(videoPkg)
            shadowOf(android.os.Looper.getMainLooper()).idle()
            container.lastBackgroundReconcileJobForTesting?.join()

            val afterReinstall = container.settingsRepository.getSettings()
            assertThat(afterReinstall.dpcSuspendedPackages).containsAtLeast(socialPkg, videoPkg)
            assertThat(dpm.isPackageSuspended(adminComponent, socialPkg)).isTrue()
            assertThat(dpm.isPackageSuspended(adminComponent, videoPkg)).isTrue()
            assertThat(getInstalledAppsCalls.get()).isEqualTo(0)
        } finally {
            container.packageIndexSourceOverrideForTesting = null
            container.deviceOwnerOverrideForTesting = null
            container.settingsRepository.updateDpcSuspendedPackages(emptySet())
            container.settingsRepository.updateCustomProfiles(emptyList())
            container.settingsRepository.updateBaseProfile(com.garan.drytoast.core.model.BaseProfileSettings())
        }
    }

    @Test
    fun headlessGeoReconcile_refreshesWarmAndAsyncLocationAndHandlesDynamicModeChangedBroadcast() = runTest {
        val dpm = context.getSystemService(DevicePolicyManager::class.java)
        val pm = context.packageManager
        val socialPkg = "com.social.geo"
        val socialComp = ComponentKey(socialPkg, "$socialPkg.MainActivity", 0L)
        shadowOf(pm).installPackage(
            android.content.pm.PackageInfo().apply {
                packageName = socialPkg
                applicationInfo = android.content.pm.ApplicationInfo().apply { packageName = socialPkg }
            },
        )
        shadowOf(locationManager).setProviderEnabled(LocationManager.FUSED_PROVIDER, false)
        shadowOf(locationManager).setProviderEnabled(LocationManager.NETWORK_PROVIDER, false)
        shadowOf(locationManager).setProviderEnabled(LocationManager.GPS_PROVIDER, true)

        val container = DryToastAppContainer(context)
        container.packageIndexSourceOverrideForTesting = object : com.garan.drytoast.core.port.PackageIndexSource {
            override suspend fun getInstalledApps() = emptyList<com.garan.drytoast.core.model.InstalledApp>()
            override suspend fun getInstalledComponents() = listOf(socialComp)
            override fun observePackageChanges() =
                kotlinx.coroutines.flow.emptyFlow<com.garan.drytoast.core.port.PackageChangeEvent>()
        }

        val officeProfile = CustomProfile(
            id = "office-geo-dpc",
            name = "Office Geo DPC",
            enabled = true,
            trigger = ProfileTrigger.Geo(
                GeoTrigger(latitude = 0.0, longitude = 0.0, radiusMeters = 100, mode = GeoTriggerMode.INSIDE),
            ),
            appAssignments = mapOf(socialComp to AppAssignment.Blocked),
        )
        val adminComponent = com.garan.drytoast.dpc.DryToastDeviceAdminReceiver.getComponentName(context)
        shadowOf(dpm).setDeviceOwner(adminComponent)
        container.deviceOwnerOverrideForTesting = true
        container.settingsRepository.updateCustomProfiles(listOf(officeProfile))
        container.startLocationLifecycleMonitor()
        container.startHardwareCapabilityMonitor()

        try {
            // 1. Seed fresh Home coordinate (1.0, 1.0) -> headless reconcile populates currentLocation (not suspended)
            setGpsLocation(lat = 1.0, lon = 1.0)
            container.reconcileDpcFromSettings()
            assertThat(dpm.isPackageSuspended(adminComponent, socialPkg)).isFalse()

            // 2. Warm headless process: OS lastKnownLocation updates to Office (0.0, 0.0) while currentLocation != null
            setGpsLocation(lat = 0.0, lon = 0.0)
            container.reconcileDpcFromSettings()
            assertThat(dpm.isPackageSuspended(adminComponent, socialPkg)).isTrue()

            // 3. Seed stale (> 2 min) Home fix so reconcileDpcFromSettings unsuspends initially & starts 1-shot GPS fix
            val staleHomeLoc = Location(LocationManager.GPS_PROVIDER).apply {
                latitude = 1.0
                longitude = 1.0
                accuracy = 5f
                time = System.currentTimeMillis() - 150_000L
                elapsedRealtimeNanos = (SystemClock.elapsedRealtimeNanos() - 150_000_000_000L).coerceAtLeast(1L)
            }
            @Suppress("DEPRECATION")
            shadowOf(locationManager).setLastKnownLocation(LocationManager.GPS_PROVIDER, staleHomeLoc)
            container.reconcileDpcFromSettings()
            assertThat(dpm.isPackageSuspended(adminComponent, socialPkg)).isFalse()

            // Async fresh GPS fix arrives at Office with ZERO Activity or ViewModel alive -> headlessly suspends!
            val freshOfficeLoc = Location(LocationManager.GPS_PROVIDER).apply {
                latitude = 0.0
                longitude = 0.0
                accuracy = 5f
                time = System.currentTimeMillis()
                elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos().coerceAtLeast(1_000L)
            }
            shadowOf(locationManager).simulateLocation(freshOfficeLoc)
            shadowOf(Looper.getMainLooper()).idle()
            awaitCondition { dpm.isPackageSuspended(adminComponent, socialPkg) }
            container.lastBackgroundReconcileJobForTesting?.join()
            assertThat(dpm.isPackageSuspended(adminComponent, socialPkg)).isTrue()

            // 4. User turns off Location Services -> dynamic MODE_CHANGED broadcast unsuspends headlessly!
            shadowOf(locationManager).setLocationEnabled(false)
            context.sendBroadcast(Intent(LocationManager.MODE_CHANGED_ACTION))
            shadowOf(Looper.getMainLooper()).idle()
            awaitCondition { !dpm.isPackageSuspended(adminComponent, socialPkg) }
            container.lastBackgroundReconcileJobForTesting?.join()
            assertThat(container.locationSource.currentLocation.value).isNull()
            assertThat(dpm.isPackageSuspended(adminComponent, socialPkg)).isFalse()
        } finally {
            container.stopHardwareCapabilityMonitor()
            container.stopLocationLifecycleMonitor()
            container.packageIndexSourceOverrideForTesting = null
            container.deviceOwnerOverrideForTesting = null
            container.settingsRepository.updateDpcSuspendedPackages(emptySet())
            container.settingsRepository.updateCustomProfiles(emptyList())
        }
    }

    @Test
    fun dynamicHardwareCapabilityReceiver_receivesImplicitBroadcastsAndManifestOmitsDeadActions() = runTest {
        val manifestFile = sequenceOf(
            File("src/main/AndroidManifest.xml"),
            File("app/src/main/AndroidManifest.xml"),
        ).first { it.isFile }
        val manifestXml = manifestFile.readText()
        assertThat(manifestXml).contains("com.garan.drytoast.action.SCHEDULE_TRANSITION_ALARM")
        assertThat(manifestXml).contains("android.intent.action.BOOT_COMPLETED")
        assertThat(manifestXml).doesNotContain("android.location.PROVIDERS_CHANGED")
        assertThat(manifestXml).doesNotContain("android.location.MODE_CHANGED")
        assertThat(manifestXml).doesNotContain("android.nfc.action.ADAPTER_STATE_CHANGED")

        val container = DryToastAppContainer.from(context)
        container.startHardwareCapabilityMonitor()
        val transitionCount = AtomicInteger(0)
        val collector = launch(UnconfinedTestDispatcher(testScheduler)) {
            ScheduleTransitionNotifier.events.collect { transitionCount.incrementAndGet() }
        }
        try {
            val beforeProviders = transitionCount.get()
            context.sendBroadcast(Intent(LocationManager.PROVIDERS_CHANGED_ACTION))
            shadowOf(Looper.getMainLooper()).idle()
            container.lastBackgroundReconcileJobForTesting?.join()
            assertThat(transitionCount.get()).isGreaterThan(beforeProviders)

            val beforeNfc = transitionCount.get()
            context.sendBroadcast(Intent(NfcAdapter.ACTION_ADAPTER_STATE_CHANGED))
            shadowOf(Looper.getMainLooper()).idle()
            container.lastBackgroundReconcileJobForTesting?.join()
            assertThat(transitionCount.get()).isGreaterThan(beforeNfc)
        } finally {
            collector.cancel()
        }
    }

    @Test
    fun startLocationLifecycleMonitor_reconcilesOnLocationChangeWithoutEmittingReentrantScheduleTransition() = runTest {
        val container = DryToastAppContainer.from(context)
        val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        shadowOf(context).grantPermissions(
            android.Manifest.permission.ACCESS_FINE_LOCATION,
            android.Manifest.permission.ACCESS_COARSE_LOCATION,
        )
        shadowOf(locationManager).setLocationEnabled(true)
        shadowOf(locationManager).setProviderEnabled(LocationManager.GPS_PROVIDER, true)

        val transitionCount = AtomicInteger(0)
        val collector = launch(UnconfinedTestDispatcher(testScheduler)) {
            ScheduleTransitionNotifier.events.collect { transitionCount.incrementAndGet() }
        }
        container.startLocationLifecycleMonitor()
        try {
            val loc = android.location.Location(LocationManager.GPS_PROVIDER).apply {
                latitude = 51.9876
                longitude = -0.5432
                accuracy = 8f
                time = System.currentTimeMillis()
                elapsedRealtimeNanos = android.os.SystemClock.elapsedRealtimeNanos() + 10_000_000_000L
            }
            @Suppress("DEPRECATION")
            shadowOf(locationManager).setLastKnownLocation(LocationManager.GPS_PROVIDER, loc)

            container.lastBackgroundReconcileJobForTesting = null
            container.locationSource.refreshLocation()
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                kotlinx.coroutines.withTimeout(2_000L) {
                    while (container.lastBackgroundReconcileJobForTesting == null) {
                        kotlinx.coroutines.delay(5L)
                    }
                    container.lastBackgroundReconcileJobForTesting?.join()
                }
            }

            assertThat(container.locationSource.currentLocation.value)
                .isEqualTo(com.garan.drytoast.core.model.LocationFix(51.9876, -0.5432))
            assertThat(transitionCount.get()).isEqualTo(0)
        } finally {
            container.stopLocationLifecycleMonitor()
            collector.cancel()
        }
    }
}
