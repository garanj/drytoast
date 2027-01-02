package com.garan.drytoast.core.runtime

import com.garan.drytoast.core.model.AppAccessState
import com.garan.drytoast.core.model.AppAssignment
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.CustomProfile
import com.garan.drytoast.core.model.DayOfWeek
import com.garan.drytoast.core.model.DryToastSettings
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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runTest
import org.junit.Test

class ProfileRuntimeCoordinatorAutoLockTest {

    private val socialApp = ComponentKey("com.social.app", "com.social.app.MainActivity")
    private val dialerApp = ComponentKey("com.android.dialer", "com.android.dialer.DialtactsActivity")
    private val fridgeTag = NfcTagEntry(uid = "04:A2:3F:8B", label = "Fridge")

    private val emptyPackageIndex = object : PackageIndexSource {
        override suspend fun getInstalledApps(): List<InstalledApp> = emptyList()
        override fun observePackageChanges(): Flow<PackageChangeEvent> = emptyFlow()
    }

    @Test
    fun powerOffAcross2200_catchesUpOnLateBootAnchorsExpiryTo2200AndStaysUnlockedAfterMorningTapAndReboot() = runTest {
        val autoLockTrigger = SavedTrigger(
            id = "nfc-fridge",
            name = "Fridge",
            trigger = ProfileTrigger.Nfc(
                NfcTrigger(
                    tags = listOf(fridgeTag),
                    mode = NfcTriggerMode.AUTO_LOCK,
                    autoLockTime = TimeOfDay(22, 0),
                    autoLockEndTime = TimeOfDay(10, 0), // 10:00 next morning
                ),
            ),
        )
        val nightProfile = CustomProfile(
            id = "night-lock",
            name = "Night Lock",
            enabled = true,
            trigger = null,
            activationRules = listOf(TriggerRule(listOf("nfc-fridge"))),
            appAssignments = mapOf(
                socialApp to AppAssignment.Blocked,
                dialerApp to AppAssignment.Blocked,
            ),
        )

        val stateFlow = MutableStateFlow(
            DryToastSettings(
                customProfiles = listOf(nightProfile),
                savedTriggers = listOf(autoLockTrigger),
            ),
        )
        val repo = SimpleAutoLockSettingsRepository(stateFlow)

        var currentClock = LocalDayTime(DayOfWeek.FRIDAY, TimeOfDay(22, 15), "2027-01-01")
        val t2200 = 1_000_000_000L
        var currentMillis = t2200 + 15 * 60_000L // Booted 15m late at 22:15

        val coordinator = ProfileRuntimeCoordinator(
            settingsRepository = repo,
            packageIndexSourceProvider = { emptyPackageIndex },
            dialerPackageResolver = { "com.android.dialer" },
            clockSource = { currentClock },
            nowEpochMillisProvider = { currentMillis },
        )

        // 1. Cold boot at 22:15 catches up missed 22:00 auto-lock and anchors 12h expiry to 22:00 (10:00 tomorrow)
        val bootSnap = coordinator.reconcile(syncAlarms = true)!!
        assertThat(bootSnap.workingSet.activeProfiles.map { it.id }).containsExactly("night-lock")
        assertThat(bootSnap.activeNfcLatches["nfc-fridge"]?.expiresAtEpochMillis)
            .isEqualTo(t2200 + 720 * 60_000L)
        assertThat(coordinator.resolveAppAccess(socialApp, isDefaultDialer = false))
            .isEqualTo(AppAccessState.Blocked)
        // Universal Dialer Safety Invariant #2 always holds
        assertThat(coordinator.resolveAppAccess(dialerApp, isDefaultDialer = true))
            .isEqualTo(AppAccessState.Direct)

        // 2. Morning 06:30 fridge tag tap unlatches OFF
        currentClock = LocalDayTime(DayOfWeek.SATURDAY, TimeOfDay(6, 30), "2027-01-02")
        currentMillis = t2200 + (8 * 60 + 30) * 60_000L
        val afterTap = coordinator.processNfcTagScan("04:A2:3F:8B")!!
        assertThat(afterTap.activeNfcLatches).isEmpty()
        assertThat(afterTap.workingSet.activeProfiles).isEmpty()

        // 3. Phone restarted at 07:15 (fresh coordinator instance reading persisted DataStore state) -> STAYS UNLOCKED!
        currentClock = LocalDayTime(DayOfWeek.SATURDAY, TimeOfDay(7, 15), "2027-01-02")
        currentMillis = t2200 + (9 * 60 + 15) * 60_000L
        val postRebootCoordinator = ProfileRuntimeCoordinator(
            settingsRepository = repo,
            packageIndexSourceProvider = { emptyPackageIndex },
            dialerPackageResolver = { "com.android.dialer" },
            clockSource = { currentClock },
            nowEpochMillisProvider = { currentMillis },
        )
        val postRebootSnap = postRebootCoordinator.reconcile(syncAlarms = true)!!
        assertThat(postRebootSnap.activeNfcLatches).isEmpty()
        assertThat(postRebootSnap.workingSet.activeProfiles).isEmpty()
    }

    @Test
    fun hardwarePresenceVsLocationToggle_resists2SecondLocationToggleAndSkipsOnlyWhenHardwareAbsent() = runTest {
        val homeGeo = SavedTrigger(
            id = "geo-home",
            name = "Home",
            trigger = ProfileTrigger.Geo(
                GeoTrigger(latitude = 51.5, longitude = -0.1, radiusMeters = 100, mode = GeoTriggerMode.INSIDE),
            ),
        )
        val autoLockTrigger = SavedTrigger(
            id = "nfc-fridge",
            name = "Fridge",
            trigger = ProfileTrigger.Nfc(
                NfcTrigger(
                    tags = listOf(fridgeTag),
                    mode = NfcTriggerMode.AUTO_LOCK,
                    autoLockTime = TimeOfDay(22, 0),
                ),
            ),
        )
        val profile = CustomProfile(
            id = "home-night",
            name = "Home Night",
            enabled = true,
            trigger = null,
            activationRules = listOf(TriggerRule(listOf("geo-home", "nfc-fridge"))),
            appAssignments = mapOf(socialApp to AppAssignment.Blocked),
        )

        val stateFlow = MutableStateFlow(
            DryToastSettings(
                customProfiles = listOf(profile),
                savedTriggers = listOf(homeGeo, autoLockTrigger),
            ),
        )
        val repo = SimpleAutoLockSettingsRepository(stateFlow)
        val locationFlow = MutableStateFlow<LocationFix?>(LocationFix(51.5, -0.1))
        val locationSource = object : LocationSource {
            override val currentLocation: StateFlow<LocationFix?> = locationFlow
            override val telemetry: StateFlow<LocationTelemetry> = MutableStateFlow(LocationTelemetry())
            override suspend fun refreshLocation(): LocationFix? = locationFlow.value
        }

        val now = LocalDayTime(DayOfWeek.FRIDAY, TimeOfDay(22, 5), "2027-01-01")
        val nowMillis = 2_000_000_000L

        // A. Device physically lacking NFC hardware (imported backup) refuses to self-lock into deadlock
        val noNfcCoordinator = ProfileRuntimeCoordinator(
            settingsRepository = repo,
            packageIndexSourceProvider = { emptyPackageIndex },
            dialerPackageResolver = { "com.android.dialer" },
            locationSource = locationSource,
            clockSource = { now },
            nowEpochMillisProvider = { nowMillis },
            hasNfcHardwareProvider = { false },
        )
        val noNfcSnap = noNfcCoordinator.reconcile()!!
        assertThat(noNfcSnap.activeNfcLatches).isEmpty()

        // B. Device WITH NFC hardware auto-locks at 22:05
        val coordinator = ProfileRuntimeCoordinator(
            settingsRepository = repo,
            packageIndexSourceProvider = { emptyPackageIndex },
            dialerPackageResolver = { "com.android.dialer" },
            locationSource = locationSource,
            clockSource = { now },
            nowEpochMillisProvider = { nowMillis },
            hasNfcHardwareProvider = { true },
        )
        val lockedSnap = coordinator.reconcile()!!
        assertThat(lockedSnap.workingSet.activeProfiles.map { it.id }).containsExactly("home-night")
        assertThat(stateFlow.value.isEffectivelySettingsLocked(nowMillis)).isTrue()

        // C1. User toggles Location OFF on the couch (location becomes null / unknown) ->
        //     profile pauses fail-safe, underlying AUTO_LOCK latch is preserved, AND Settings Lock STAYS ON
        //     so toggling Location OFF in Quick Settings can NEVER unlock Dry Toast Settings to delete the lock!
        locationFlow.value = null
        val whileLocationOff = coordinator.reconcile()!!
        assertThat(whileLocationOff.workingSet.activeProfiles).isEmpty()
        assertThat(whileLocationOff.activeNfcLatches["nfc-fridge"]?.isEnforcingProfile).isTrue()
        assertThat(stateFlow.value.isEffectivelySettingsLocked(nowMillis)).isTrue()

        // C2. User genuinely leaves Home with Location ON (confirmed fix outside 100m geofence) ->
        //     Settings unlocks while genuinely away from Home, preserving the latch for when they return!
        locationFlow.value = LocationFix(51.6000, -0.1000)
        val whileGenuinelyAway = coordinator.reconcile()!!
        assertThat(whileGenuinelyAway.workingSet.activeProfiles).isEmpty()
        assertThat(whileGenuinelyAway.activeNfcLatches["nfc-fridge"]?.isEnforcingProfile).isFalse()
        assertThat(stateFlow.value.isEffectivelySettingsLocked(nowMillis)).isFalse()

        // D. User returns Home -> Night Lock and Settings Lock immediately snap back ON!
        locationFlow.value = LocationFix(51.5, -0.1)
        val restored = coordinator.reconcile()!!
        assertThat(restored.workingSet.activeProfiles.map { it.id }).containsExactly("home-night")
        assertThat(restored.activeNfcLatches["nfc-fridge"]?.isEnforcingProfile).isTrue()
        assertThat(stateFlow.value.isEffectivelySettingsLocked(nowMillis)).isTrue()
    }

    @Test
    fun sameTagCooldownMillis_suppressesRapidDuplicateToggleAcrossBarcodeAndBreakGlassScans() = runTest {
        val breakGlassQr = com.garan.drytoast.core.model.BarcodeTagHasher.createRegisteredBarcode(
            rawPayload = "https://example.org/emergency-card",
            symbology = com.garan.drytoast.core.model.BarcodeSymbology.QR_CODE,
            id = "bg-card",
            iterations = 1_000,
        )
        val stateFlow = MutableStateFlow(
            DryToastSettings(
                general = com.garan.drytoast.core.model.GeneralSettings(
                    breakGlassBarcodeTag = breakGlassQr,
                    breakGlassDurationMinutes = 30,
                ),
            ),
        )
        var monoMs = 10_000L
        val repo = SimpleAutoLockSettingsRepository(stateFlow)
        val coordinator = ProfileRuntimeCoordinator(
            settingsRepository = repo,
            packageIndexSourceProvider = { emptyPackageIndex },
            dialerPackageResolver = { "com.android.dialer" },
            clockSource = { LocalDayTime(DayOfWeek.FRIDAY, TimeOfDay(22, 10), "2027-01-01") },
            nowEpochMillisProvider = { 3_000_000_000L },
            sameTagCooldownMillis = 1_500L,
            monotonicMillisProvider = { monoMs },
        )
        val scanned = com.garan.drytoast.core.model.ScannedTag.Barcode(
            rawPayload = "https://example.org/emergency-card",
            symbology = com.garan.drytoast.core.model.BarcodeSymbology.QR_CODE,
        )

        // Frame 1 activates Break-Glass
        val first = coordinator.processTagScan(scanned)!!
        assertThat(first.wasBreakGlass).isTrue()
        assertThat(first.breakGlassActivated).isTrue()
        assertThat(stateFlow.value.isBreakGlassActive(3_000_000_000L)).isTrue()

        // Frame 2 arriving 40ms later while barcode is still in camera view is suppressed (does NOT undo Break-Glass!)
        monoMs += 40L
        val duplicate = coordinator.processTagScan(scanned)
        assertThat(duplicate).isNull()
        assertThat(stateFlow.value.isBreakGlassActive(3_000_000_000L)).isTrue()

        // Deliberate second scan 1,600ms later deactivates Break-Glass cleanly
        monoMs += 1_600L
        val second = coordinator.processTagScan(scanned)!!
        assertThat(second.wasBreakGlass).isTrue()
        assertThat(second.breakGlassActivated).isFalse()
        assertThat(stateFlow.value.isBreakGlassActive(3_000_000_000L)).isFalse()
    }

    @Test
    fun staleOnSettingsObservedSnapshot_afterTagUnlatch_doesNotRelockUser() = runTest {
        val autoLockTrigger = SavedTrigger(
            id = "nfc-fridge",
            name = "Fridge",
            trigger = ProfileTrigger.Nfc(
                NfcTrigger(
                    tags = listOf(fridgeTag),
                    mode = NfcTriggerMode.AUTO_LOCK,
                    autoLockTime = TimeOfDay(22, 0),
                ),
            ),
        )
        val profile = CustomProfile(
            id = "night",
            name = "Night",
            enabled = true,
            trigger = null,
            activationRules = listOf(TriggerRule(listOf("nfc-fridge"))),
        )
        val stalePreLatchSnapshot = DryToastSettings(
            customProfiles = listOf(profile),
            savedTriggers = listOf(autoLockTrigger),
        )
        val stateFlow = MutableStateFlow(stalePreLatchSnapshot)
        val repo = SimpleAutoLockSettingsRepository(stateFlow)

        val coordinator = ProfileRuntimeCoordinator(
            settingsRepository = repo,
            packageIndexSourceProvider = { emptyPackageIndex },
            dialerPackageResolver = { "com.android.dialer" },
            clockSource = { LocalDayTime(DayOfWeek.FRIDAY, TimeOfDay(22, 10), "2027-01-01") },
            nowEpochMillisProvider = { 3_000_000_000L },
        )

        // Auto-locks at 22:10, then user taps tag to unlatch
        assertThat(coordinator.reconcile()!!.activeNfcLatches).containsKey("nfc-fridge")
        assertThat(coordinator.processNfcTagScan("04:A2:3F:8B")!!.activeNfcLatches).isEmpty()

        // Even if SearchViewModel's collector delivers the latest post-unlatch repo snapshot (or re-reads),
        // handled cycle "2027-01-01T22:00" prevents re-locking!
        val observed = coordinator.onSettingsObserved(repo.getSettings())
        assertThat(observed.activeNfcLatches).isEmpty()
    }
}

private class SimpleAutoLockSettingsRepository(private val state: MutableStateFlow<DryToastSettings>) :
    SettingsRepository {
    override fun observeSettings(): Flow<DryToastSettings> = state
    override suspend fun getSettings(): DryToastSettings = state.value
    override suspend fun updateGeneralSettings(general: com.garan.drytoast.core.model.GeneralSettings) {}
    override suspend fun updateBaseProfile(baseProfile: com.garan.drytoast.core.model.BaseProfileSettings) {}
    override suspend fun setHasSeenFirstRunHint(hasSeen: Boolean) {}
    override suspend fun setHasCompletedOnboarding(completed: Boolean) {}
    override suspend fun removeApps(keys: Set<ComponentKey>) {}
    override suspend fun updateCustomProfiles(profiles: List<CustomProfile>) {}
    override suspend fun saveCustomProfile(profile: CustomProfile) {}
    override suspend fun deleteCustomProfile(profileId: String) {}

    override suspend fun updateBreakGlassUntil(untilEpochMillis: Long?) {
        state.value = state.value.copy(breakGlassUntilEpochMillis = untilEpochMillis)
    }

    override suspend fun updateNfcLatches(
        latches: Map<String, NfcLatchState>,
        dailyUsage: Map<String, NfcDailyUsage>?,
        autoLockHandledCycles: Map<String, String>?,
    ) {
        val current = state.value
        state.value = current.copy(
            nfcLatches = latches,
            nfcDailyUsage = dailyUsage ?: current.nfcDailyUsage,
            nfcAutoLockHandledCycles = autoLockHandledCycles ?: current.nfcAutoLockHandledCycles,
        )
    }
}
