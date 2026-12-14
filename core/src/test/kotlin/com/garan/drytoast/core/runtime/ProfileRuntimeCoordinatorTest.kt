package com.garan.drytoast.core.runtime

import com.garan.drytoast.core.model.AppAccessState
import com.garan.drytoast.core.model.AppAssignment
import com.garan.drytoast.core.model.BaseProfileSettings
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.CustomProfile
import com.garan.drytoast.core.model.DayOfWeek
import com.garan.drytoast.core.model.DryToastSettings
import com.garan.drytoast.core.model.GeneralSettings
import com.garan.drytoast.core.model.GeoTrigger
import com.garan.drytoast.core.model.GeoTriggerMode
import com.garan.drytoast.core.model.InstalledApp
import com.garan.drytoast.core.model.LocationFix
import com.garan.drytoast.core.model.NfcDailyUsage
import com.garan.drytoast.core.model.NfcLatchState
import com.garan.drytoast.core.model.NfcTagEntry
import com.garan.drytoast.core.model.NfcTrigger
import com.garan.drytoast.core.model.NfcTriggerMode
import com.garan.drytoast.core.model.ProfileTrigger
import com.garan.drytoast.core.model.SavedTrigger
import com.garan.drytoast.core.model.TimeOfDay
import com.garan.drytoast.core.model.TriggerRule
import com.garan.drytoast.core.port.LocalDayTime
import com.garan.drytoast.core.port.LocationSource
import com.garan.drytoast.core.port.LocationTelemetry
import com.garan.drytoast.core.port.PackageChangeEvent
import com.garan.drytoast.core.port.PackageIndexSource
import com.garan.drytoast.core.port.SettingsRepository
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runTest
import org.junit.Test

class ProfileRuntimeCoordinatorTest {

    @Test
    fun concurrentReconciles_inside25mGeoExitHysteresisBuffer_preserveCompanionGeoNfcLatch() = runTest {
        val socialApp = ComponentKey("com.social.app", "com.social.app.MainActivity")
        val geoTrigger = SavedTrigger(
            id = "geo-office",
            name = "Office",
            trigger = ProfileTrigger.Geo(
                GeoTrigger(latitude = 0.0, longitude = 0.0, radiusMeters = 100, mode = GeoTriggerMode.INSIDE),
            ),
        )
        val nfcTrigger = SavedTrigger(
            id = "nfc-desk",
            name = "Desk",
            trigger = ProfileTrigger.Nfc(
                NfcTrigger(
                    tags = listOf(NfcTagEntry(uid = "04:DE:AD:BE:EF", label = "Desk")),
                    mode = NfcTriggerMode.TOGGLE_ON_TAP,
                ),
            ),
        )
        val profile = CustomProfile(
            id = "deep-work",
            name = "Deep Work",
            enabled = true,
            trigger = null,
            activationRules = listOf(TriggerRule(listOf("geo-office", "nfc-desk"))),
            appAssignments = mapOf(socialApp to AppAssignment.Blocked),
        )

        val settingsState = MutableStateFlow(
            DryToastSettings(
                customProfiles = listOf(profile),
                savedTriggers = listOf(geoTrigger, nfcTrigger),
            ),
        )
        val fakeRepo = InMemoryCoordinatorSettingsRepository(settingsState)
        val locationFlow = MutableStateFlow<LocationFix?>(LocationFix(0.00045, 0.0)) // ~50m
        val fakeLocationSource = object : LocationSource {
            override val currentLocation: StateFlow<LocationFix?> = locationFlow
            override val telemetry: StateFlow<LocationTelemetry> = MutableStateFlow(LocationTelemetry())
            override suspend fun refreshLocation(): LocationFix? = locationFlow.value
        }
        val fakePackageIndex = object : PackageIndexSource {
            override suspend fun getInstalledApps(): List<InstalledApp> = emptyList()
            override fun observePackageChanges(): Flow<PackageChangeEvent> = emptyFlow()
        }

        val coordinator = ProfileRuntimeCoordinator(
            settingsRepository = fakeRepo,
            packageIndexSourceProvider = { fakePackageIndex },
            dialerPackageResolver = { "com.android.dialer" },
            locationSource = fakeLocationSource,
            clockSource = { LocalDayTime(DayOfWeek.MONDAY, TimeOfDay(10, 0), "2026-03-02") },
            nowEpochMillisProvider = { 1_750_000_000_000L },
        )

        // 1. Activate inside 100m entry radius via NFC tap
        coordinator.reconcile()
        coordinator.processNfcTagScan("04:DE:AD:BE:EF")
        assertThat(settingsState.value.nfcLatches).containsKey("nfc-desk")
        assertThat(coordinator.resolveAppAccess(socialApp, isDefaultDialer = false))
            .isEqualTo(AppAccessState.Blocked)

        // 2. Drift to ~114.5m (inside 100m + 25m = 125m hysteresis) and fire 8 concurrent reconciles
        locationFlow.value = LocationFix(0.00103, 0.0)
        val snapshots = (1..8).map {
            async { coordinator.reconcile(refreshLocationOnGeo = true, syncAlarms = true) }
        }.awaitAll()

        assertThat(snapshots.all { it?.activeNfcLatches?.containsKey("nfc-desk") == true }).isTrue()
        assertThat(settingsState.value.nfcLatches).containsKey("nfc-desk")
        assertThat(coordinator.resolveAppAccess(socialApp, isDefaultDialer = false))
            .isEqualTo(AppAccessState.Blocked)
    }

    @Test
    fun warmProcessCompanionGeoNfcTap_refreshesStaleLocationBeforeEvaluatingAndActivatesOnArrival() = runTest {
        val socialApp = ComponentKey("com.social.app", "com.social.app.MainActivity")
        val geoTrigger = SavedTrigger(
            id = "geo-office",
            name = "Office",
            trigger = ProfileTrigger.Geo(
                GeoTrigger(latitude = 0.0, longitude = 0.0, radiusMeters = 100, mode = GeoTriggerMode.INSIDE),
            ),
        )
        val nfcTrigger = SavedTrigger(
            id = "nfc-desk",
            name = "Desk",
            trigger = ProfileTrigger.Nfc(
                NfcTrigger(
                    tags = listOf(NfcTagEntry(uid = "04:DE:AD:BE:EF", label = "Desk")),
                    mode = NfcTriggerMode.TOGGLE_ON_TAP,
                ),
            ),
        )
        val profile = CustomProfile(
            id = "deep-work",
            name = "Deep Work",
            enabled = true,
            trigger = null,
            activationRules = listOf(TriggerRule(listOf("geo-office", "nfc-desk"))),
            appAssignments = mapOf(socialApp to AppAssignment.Blocked),
        )

        val settingsState = MutableStateFlow(
            DryToastSettings(
                customProfiles = listOf(profile),
                savedTriggers = listOf(geoTrigger, nfcTrigger),
            ),
        )
        var getSettingsCalls = 0
        val fakeRepo = object : InMemoryCoordinatorSettingsRepository(settingsState) {
            override suspend fun getSettings(): DryToastSettings {
                getSettingsCalls++
                return super.getSettings()
            }
        }
        // Warm process previously cached a far-away Home coordinate (1.0, 1.0) hours ago
        val locationFlow = MutableStateFlow<LocationFix?>(LocationFix(1.0, 1.0))
        var refreshCalls = 0
        val fakeLocationSource = object : LocationSource {
            override val currentLocation: StateFlow<LocationFix?> = locationFlow
            override val telemetry: StateFlow<LocationTelemetry> = MutableStateFlow(LocationTelemetry())
            override suspend fun refreshLocation(): LocationFix? {
                refreshCalls++
                // User has physically arrived at the Office (0.0, 0.0)
                val officeFix = LocationFix(0.0, 0.0)
                locationFlow.value = officeFix
                return officeFix
            }
        }
        val fakePackageIndex = object : PackageIndexSource {
            override suspend fun getInstalledApps(): List<InstalledApp> = emptyList()
            override fun observePackageChanges(): Flow<PackageChangeEvent> = emptyFlow()
        }

        val observedSnapshots = mutableListOf<DryToastSettings?>()
        val spyAccessController = object : com.garan.drytoast.core.port.AppAccessController {
            override val isDeviceOwnerFlow: StateFlow<Boolean> = MutableStateFlow(false)
            override fun isDeviceOwner(): Boolean = false
            override suspend fun reconcileBlockedPackages(
                blockedComponents: Set<ComponentKey>,
                defaultDialerPackage: String,
                guardedComponents: Set<ComponentKey>,
                settingsSnapshot: DryToastSettings?,
            ): Set<String> {
                observedSnapshots.add(settingsSnapshot)
                return emptySet()
            }
        }

        val coordinator = ProfileRuntimeCoordinator(
            settingsRepository = fakeRepo,
            packageIndexSourceProvider = { fakePackageIndex },
            dialerPackageResolver = { "com.android.dialer" },
            locationSource = fakeLocationSource,
            appAccessController = spyAccessController,
            clockSource = { LocalDayTime(DayOfWeek.MONDAY, TimeOfDay(10, 0), "2026-03-02") },
            nowEpochMillisProvider = { 1_750_000_000_000L },
        )

        getSettingsCalls = 0
        coordinator.reconcile(refreshLocationOnGeo = false)
        // Single SettingsRepository read per reconcile (no duplicate pre-lock + in-lock read)
        assertThat(getSettingsCalls).isEqualTo(1)
        assertThat(observedSnapshots).hasSize(1)
        assertThat(observedSnapshots.single()).isNotNull()

        // Tapping the Office NFC card in a warm process MUST refresh location before evaluating Geo AND NFC
        val snapshot = coordinator.processNfcTagScan("04:DE:AD:BE:EF")
        assertThat(refreshCalls).isEqualTo(1)
        assertThat(snapshot?.activeNfcLatches).containsKey("nfc-desk")
        assertThat(observedSnapshots.last()?.nfcLatches).containsKey("nfc-desk")
        assertThat(coordinator.resolveAppAccess(socialApp, isDefaultDialer = false))
            .isEqualTo(AppAccessState.Blocked)
    }

    @Test
    fun `processNfcTagScan preserves screen-off guarded lease expiry alarm across regular and break-glass taps`() =
        runTest {
            val nowMs = 1_750_000_000_000L
            val guardedLeaseExpiryMs = nowMs + 120_000L
            val settingsState = MutableStateFlow(
                DryToastSettings(
                    general = GeneralSettings(
                        breakGlassTagUid = "04:AA:BB:CC:DD",
                        breakGlassDurationMinutes = 30,
                    ),
                ),
            )
            val fakeRepo = InMemoryCoordinatorSettingsRepository(settingsState)
            val fakePackageIndex = object : PackageIndexSource {
                override suspend fun getInstalledApps(): List<InstalledApp> = emptyList()
                override fun observePackageChanges(): Flow<PackageChangeEvent> = emptyFlow()
            }
            var screenInteractive = false
            val leaseAccessController = object : com.garan.drytoast.core.port.AppAccessController {
                override val isDeviceOwnerFlow: StateFlow<Boolean> = MutableStateFlow(true)
                override fun isDeviceOwner(): Boolean = true
                override fun earliestActiveGuardedLeaseExpiryMillis(): Long = guardedLeaseExpiryMs
                override suspend fun reconcileBlockedPackages(
                    blockedComponents: Set<ComponentKey>,
                    defaultDialerPackage: String,
                    guardedComponents: Set<ComponentKey>,
                    settingsSnapshot: DryToastSettings?,
                ): Set<String> = emptySet()
            }
            val recordedExtraExpiries = mutableListOf<Long?>()
            val spyScheduler = object : com.garan.drytoast.core.port.ScheduleAlarmScheduler {
                override fun canScheduleExactAlarms(): Boolean = true
                override fun syncNextScheduleAlarm(profiles: List<CustomProfile>) = Unit
                override fun syncNextScheduleAlarm(
                    profiles: List<CustomProfile>,
                    savedTriggers: List<SavedTrigger>,
                    nfcLatches: Map<String, NfcLatchState>,
                    extraExpiryEpochMillis: Long?,
                ) {
                    recordedExtraExpiries.add(extraExpiryEpochMillis)
                }
            }

            val coordinator = ProfileRuntimeCoordinator(
                settingsRepository = fakeRepo,
                packageIndexSourceProvider = { fakePackageIndex },
                dialerPackageResolver = { "com.android.dialer" },
                appAccessController = leaseAccessController,
                scheduleAlarmScheduler = spyScheduler,
                clockSource = { LocalDayTime(DayOfWeek.MONDAY, TimeOfDay(10, 0), "2026-03-02") },
                nowEpochMillisProvider = { nowMs },
                isScreenInteractiveProvider = { screenInteractive },
            )

            // 1. Regular/unrecognized NFC scan while screen is non-interactive must keep guardedLeaseExpiryMs
            coordinator.processNfcTagScan("04:11:22:33:44")
            assertThat(recordedExtraExpiries.last()).isEqualTo(guardedLeaseExpiryMs)

            // 2. Break-Glass activation while non-interactive picks min(breakGlassExpiry, guardedLeaseExpiryMs)
            coordinator.processNfcTagScan("04:AA:BB:CC:DD")
            assertThat(recordedExtraExpiries.last()).isEqualTo(guardedLeaseExpiryMs)

            // 3. Tapping Break-Glass again to deactivate Break-Glass must fall back to guardedLeaseExpiryMs (not null)
            coordinator.processNfcTagScan("04:AA:BB:CC:DD")
            assertThat(recordedExtraExpiries.last()).isEqualTo(guardedLeaseExpiryMs)

            // 4. Subsequent reconcile after screen becomes interactive clears the pocket-expiry alarm
            screenInteractive = true
            coordinator.reconcile(syncAlarms = false)
            assertThat(recordedExtraExpiries.last()).isNull()
        }

    private open class InMemoryCoordinatorSettingsRepository(private val state: MutableStateFlow<DryToastSettings>) :
        SettingsRepository {
        override fun observeSettings(): Flow<DryToastSettings> = state
        override suspend fun getSettings(): DryToastSettings = state.value
        override suspend fun updateGeneralSettings(general: GeneralSettings) {
            state.value = state.value.copy(general = general)
        }
        override suspend fun updateBaseProfile(baseProfile: BaseProfileSettings) {
            state.value = state.value.copy(baseProfile = baseProfile)
        }
        override suspend fun setHasSeenFirstRunHint(hasSeen: Boolean) = Unit
        override suspend fun removeApps(keys: Set<ComponentKey>) = Unit
        override suspend fun updateCustomProfiles(profiles: List<CustomProfile>) {
            state.value = state.value.copy(customProfiles = profiles)
        }
        override suspend fun saveCustomProfile(profile: CustomProfile) = Unit
        override suspend fun deleteCustomProfile(profileId: String) = Unit
        override suspend fun updateNfcLatches(
            latches: Map<String, NfcLatchState>,
            dailyUsage: Map<String, NfcDailyUsage>?,
        ) {
            state.value = state.value.copy(
                nfcLatches = latches,
                nfcDailyUsage = dailyUsage ?: state.value.nfcDailyUsage,
            )
        }
        override suspend fun updateBreakGlassUntil(untilEpochMillis: Long?) {
            state.value = state.value.copy(breakGlassUntilEpochMillis = untilEpochMillis)
        }
    }
}
