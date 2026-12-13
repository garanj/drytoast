package com.garan.drytoast.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import com.garan.drytoast.core.model.AppAccessState
import com.garan.drytoast.core.model.AppAssignment
import com.garan.drytoast.core.model.AppShortcut
import com.garan.drytoast.core.model.BaseProfileSettings
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.CustomProfile
import com.garan.drytoast.core.model.DayOfWeek
import com.garan.drytoast.core.model.DryToastSettings
import com.garan.drytoast.core.model.FrictionPolicy
import com.garan.drytoast.core.model.InstalledApp
import com.garan.drytoast.core.model.NfcTagEntry
import com.garan.drytoast.core.model.NfcTrigger
import com.garan.drytoast.core.model.NfcTriggerMode
import com.garan.drytoast.core.model.ProfileTrigger
import com.garan.drytoast.core.model.SavedTrigger
import com.garan.drytoast.core.model.ScheduleTrigger
import com.garan.drytoast.core.model.TimeOfDay
import com.garan.drytoast.core.model.TriggerRule
import com.garan.drytoast.core.port.AppAccessController
import com.garan.drytoast.core.port.ClockSource
import com.garan.drytoast.core.port.HapticEngine
import com.garan.drytoast.core.port.LocalDayTime
import com.garan.drytoast.core.port.PackageChangeEvent
import com.garan.drytoast.core.port.PackageIndexSource
import com.garan.drytoast.core.search.SearchItem
import com.garan.drytoast.ui.settings.FakeSettingsRepository
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SearchViewModelMidCheckpointBlockedTest {

    private val testDispatcher = StandardTestDispatcher()

    private val dialerComponent = ComponentKey("com.android.dialer", "com.android.dialer.DialerActivity", 0L)
    private val socialComponent = ComponentKey("com.example.social", "com.example.social.MainActivity", 0L)
    private val socialShortcut = AppShortcut(
        parentComponent = socialComponent,
        shortcutId = "dm_inbox",
        label = "Direct Messages",
        parentAppLabel = "Social",
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun reactiveScheduleTransition_midCheckpointGuardedToBlocked_dismissesFrictionAndFiresResistanceDetent() =
        runTest(testDispatcher) {
            var currentClock = LocalDayTime(DayOfWeek.WEDNESDAY, TimeOfDay(21, 59))
            val haptics = RecordingHapticEngine()
            val repo = FakeSettingsRepository(
                DryToastSettings(
                    baseProfile = BaseProfileSettings(
                        appAssignments = mapOf(socialComponent to AppAssignment.Guarded()),
                    ),
                    customProfiles = listOf(
                        bedtimeBlockingProfile(),
                    ),
                ),
            )
            val source = MutablePackageIndexSource(
                initialApps = listOf(InstalledApp(socialComponent, "Social")),
            )

            withViewModel(
                source = source,
                repo = repo,
                haptics = haptics,
                clock = ClockSource { currentClock },
            ) { vm ->
                vm.ensureIndexLoaded()
                advanceUntilIdle()

                val policy = FrictionPolicy.TimedDelay(15)
                vm.openFriction(
                    app = SearchItem.App(socialComponent, "Social", AppAccessState.Guarded(policy)),
                    policy = policy,
                )
                assertThat(vm.uiState.value.activeFriction).isNotNull()
                val detentsBefore = haptics.resistanceDetentCount

                // 22:00 Bedtime transition arrives while friction surface is open
                currentClock = LocalDayTime(DayOfWeek.WEDNESDAY, TimeOfDay(22, 0))
                vm.refreshScheduleEvaluation()
                advanceUntilIdle()

                assertThat(vm.uiState.value.activeFriction).isNull()
                assertThat(haptics.resistanceDetentCount).isEqualTo(detentsBefore + 1)
            }
        }

    @Test
    fun reactiveNfcLatchTransition_midShortcutCheckpointGuardedToBlocked_dismissesFrictionAndFiresResistanceDetent() =
        runTest(testDispatcher) {
            val haptics = RecordingHapticEngine()
            val focusTagUid = "04:AA:BB:CC:DD"
            val focusTrigger = SavedTrigger(
                id = "trig-focus-nfc",
                name = "Focus Tag",
                trigger = ProfileTrigger.Nfc(
                    NfcTrigger(
                        tags = listOf(NfcTagEntry(focusTagUid, "Desk")),
                        mode = NfcTriggerMode.TOGGLE_ON_TAP,
                    ),
                ),
            )
            val focusProfile = CustomProfile(
                id = "prof-focus",
                name = "Deep Focus",
                enabled = true,
                priority = 0,
                activationRules = listOf(TriggerRule(listOf(focusTrigger.id))),
                appAssignments = mapOf(socialComponent to AppAssignment.Blocked),
            )
            val repo = FakeSettingsRepository(
                DryToastSettings(
                    baseProfile = BaseProfileSettings(
                        appAssignments = mapOf(socialComponent to AppAssignment.Guarded()),
                    ),
                    customProfiles = listOf(focusProfile),
                    savedTriggers = listOf(focusTrigger),
                ),
            )
            val source = MutablePackageIndexSource(
                initialApps = listOf(InstalledApp(socialComponent, "Social")),
                initialShortcuts = listOf(socialShortcut),
            )

            withViewModel(
                source = source,
                repo = repo,
                haptics = haptics,
            ) { vm ->
                vm.ensureIndexLoaded()
                advanceUntilIdle()

                val policy = FrictionPolicy.TimedDelay(10)
                vm.openShortcutFriction(
                    shortcutItem = SearchItem.Shortcut(socialShortcut, AppAccessState.Guarded(policy)),
                    policy = policy,
                )
                assertThat(vm.uiState.value.activeFriction?.shortcutId).isEqualTo("dm_inbox")
                val detentsBefore = haptics.resistanceDetentCount

                // Tap NFC tag mid-checkpoint -> Social becomes Blocked -> shortcut checkpoint dismissed
                vm.processScannedNfcTag(focusTagUid)
                advanceUntilIdle()

                assertThat(vm.uiState.value.activeFriction).isNull()
                assertThat(haptics.resistanceDetentCount).isGreaterThan(detentsBefore)
            }
        }

    @Test
    fun delayedAlarmClockRace_standardModeConfirmFrictionAfter2200_rejectsLaunchDismissesFrictionAndReconciles() =
        runTest(testDispatcher) {
            var currentClock = LocalDayTime(DayOfWeek.WEDNESDAY, TimeOfDay(21, 59))
            val haptics = RecordingHapticEngine()
            val repo = FakeSettingsRepository(
                DryToastSettings(
                    baseProfile = BaseProfileSettings(
                        appAssignments = mapOf(socialComponent to AppAssignment.Guarded()),
                    ),
                    customProfiles = listOf(bedtimeBlockingProfile()),
                ),
            )
            val source = MutablePackageIndexSource(
                initialApps = listOf(InstalledApp(socialComponent, "Social")),
            )

            withViewModel(
                source = source,
                repo = repo,
                haptics = haptics,
                clock = ClockSource { currentClock },
            ) { vm ->
                vm.ensureIndexLoaded()
                advanceUntilIdle()

                val policy = FrictionPolicy.TimedDelay(15)
                vm.openFriction(
                    app = SearchItem.App(socialComponent, "Social", AppAccessState.Guarded(policy)),
                    policy = policy,
                )
                assertThat(vm.uiState.value.activeFriction).isNotNull()

                // Clock crosses 22:00 WITHOUT firing ScheduleTransitionNotifier (simulating Doze-delayed alarm)
                currentClock = LocalDayTime(DayOfWeek.WEDNESDAY, TimeOfDay(22, 1))
                val detentsBefore = haptics.resistanceDetentCount
                var launchedCount = 0

                vm.confirmFrictionAndLaunch(socialComponent) {
                    launchedCount++
                }
                advanceUntilIdle()

                assertThat(launchedCount).isEqualTo(0)
                assertThat(vm.uiState.value.activeFriction).isNull()
                assertThat(haptics.resistanceDetentCount).isEqualTo(detentsBefore + 1)
                assertThat(vm.uiState.value.activeProfiles.map { it.id }).contains("prof-bedtime")
            }
        }

    @Test
    fun delayedAlarmClockRace_hardenedModeConfirmFrictionAfter2200_neverGrantsGuardedSessionOrLaunches() =
        runTest(testDispatcher) {
            var currentClock = LocalDayTime(DayOfWeek.WEDNESDAY, TimeOfDay(21, 59))
            val haptics = RecordingHapticEngine()
            val dpc = RecordingAppAccessController(deviceOwner = true)
            val repo = FakeSettingsRepository(
                DryToastSettings(
                    baseProfile = BaseProfileSettings(
                        appAssignments = mapOf(socialComponent to AppAssignment.Guarded()),
                    ),
                    customProfiles = listOf(bedtimeBlockingProfile()),
                ),
            )
            val source = MutablePackageIndexSource(
                initialApps = listOf(InstalledApp(socialComponent, "Social")),
            )

            withViewModel(
                source = source,
                repo = repo,
                haptics = haptics,
                clock = ClockSource { currentClock },
                appAccessController = dpc,
            ) { vm ->
                vm.ensureIndexLoaded()
                advanceUntilIdle()

                val policy = FrictionPolicy.TimedDelay(15)
                vm.openFriction(
                    app = SearchItem.App(socialComponent, "Social", AppAccessState.Guarded(policy)),
                    policy = policy,
                )
                assertThat(vm.uiState.value.activeFriction).isNotNull()

                // Clock crosses 22:00 WITHOUT any alarm firing yet
                currentClock = LocalDayTime(DayOfWeek.WEDNESDAY, TimeOfDay(22, 0))
                val detentsBefore = haptics.resistanceDetentCount
                var launchedCount = 0

                assertThat(vm.authorizeGuardedLaunch(socialComponent)).isFalse()
                vm.confirmFrictionAndLaunch(socialComponent) {
                    launchedCount++
                }
                advanceUntilIdle()

                assertThat(dpc.grantedComponents).isEmpty()
                assertThat(launchedCount).isEqualTo(0)
                assertThat(vm.uiState.value.activeFriction).isNull()
                assertThat(haptics.resistanceDetentCount).isEqualTo(detentsBefore + 1)
                assertThat(dpc.lastReconciledBlocked).contains(socialComponent)
            }
        }

    @Test
    fun timedNfcOverrideExpiryMidCheckpoint_withoutAlarm_rejectsHardenedLaunchAndKeepsBlocked() =
        runTest(testDispatcher) {
            var nowMillis = 1_700_000_000_000L
            val haptics = RecordingHapticEngine()
            val dpc = RecordingAppAccessController(deviceOwner = true)
            val breakTagUid = "04:11:22:33:44"
            val timedBreakTrigger = SavedTrigger(
                id = "trig-timed-break",
                name = "15m Social Pass",
                trigger = ProfileTrigger.Nfc(
                    NfcTrigger(
                        tags = listOf(NfcTagEntry(breakTagUid, "Pass")),
                        mode = NfcTriggerMode.TIMED_SESSION,
                        durationMinutes = 15,
                    ),
                ),
            )
            val passProfile = CustomProfile(
                id = "prof-pass",
                name = "Social Pass",
                enabled = true,
                priority = 0,
                activationRules = listOf(TriggerRule(listOf(timedBreakTrigger.id))),
                appAssignments = mapOf(socialComponent to AppAssignment.Guarded()),
            )
            val repo = FakeSettingsRepository(
                DryToastSettings(
                    baseProfile = BaseProfileSettings(
                        appAssignments = mapOf(socialComponent to AppAssignment.Blocked),
                    ),
                    customProfiles = listOf(passProfile),
                    savedTriggers = listOf(timedBreakTrigger),
                ),
            )
            val source = MutablePackageIndexSource(
                initialApps = listOf(InstalledApp(socialComponent, "Social")),
            )

            withViewModel(
                source = source,
                repo = repo,
                haptics = haptics,
                appAccessController = dpc,
                nowEpochMillisProvider = { nowMillis },
            ) { vm ->
                vm.ensureIndexLoaded()
                advanceUntilIdle()

                // Tap timed NFC pass -> Social becomes Guarded for 15 minutes
                vm.processScannedNfcTag(breakTagUid)
                advanceUntilIdle()

                val policy = FrictionPolicy.TimedDelay(15)
                vm.openFriction(
                    app = SearchItem.App(socialComponent, "Social", AppAccessState.Guarded(policy)),
                    policy = policy,
                )
                assertThat(vm.uiState.value.activeFriction).isNotNull()

                // 16 minutes elapse while screen/friction stayed open before OS expiry alarm arrived
                nowMillis += 16 * 60_000L
                var launchedCount = 0
                vm.confirmFrictionAndLaunch(socialComponent) {
                    launchedCount++
                }
                advanceUntilIdle()

                assertThat(dpc.grantedComponents).isEmpty()
                assertThat(launchedCount).isEqualTo(0)
                assertThat(vm.uiState.value.activeFriction).isNull()
                assertThat(dpc.lastReconciledBlocked).contains(socialComponent)
            }
        }

    @Test
    fun packageUninstalledMidCheckpoint_dismissesOpenFrictionGate() = runTest(testDispatcher) {
        val repo = FakeSettingsRepository(
            DryToastSettings(
                baseProfile = BaseProfileSettings(
                    appAssignments = mapOf(socialComponent to AppAssignment.Guarded()),
                ),
            ),
        )
        val source = MutablePackageIndexSource(
            initialApps = listOf(InstalledApp(socialComponent, "Social")),
        )

        withViewModel(source = source, repo = repo) { vm ->
            vm.ensureIndexLoaded()
            advanceUntilIdle()

            val policy = FrictionPolicy.TimedDelay(10)
            vm.openFriction(
                app = SearchItem.App(socialComponent, "Social", AppAccessState.Guarded(policy)),
                policy = policy,
            )
            assertThat(vm.uiState.value.activeFriction).isNotNull()

            source.emitChange(PackageChangeEvent.Removed(socialComponent, isTemporaryUnavailable = false))
            advanceUntilIdle()

            assertThat(vm.uiState.value.activeFriction).isNull()
        }
    }

    @Test
    fun universalDialerSafetyInvariant_dialerNeverBlockedMidCheckpointEvenIfProfileAssignsBlocked() =
        runTest(testDispatcher) {
            var currentClock = LocalDayTime(DayOfWeek.WEDNESDAY, TimeOfDay(21, 59))
            val dpc = RecordingAppAccessController(deviceOwner = true)
            val maliciousDialerBlockProfile = CustomProfile(
                id = "prof-block-dialer",
                name = "Attempt Block Dialer",
                enabled = true,
                priority = 0,
                trigger = ProfileTrigger.Schedule(
                    ScheduleTrigger(
                        days = setOf(DayOfWeek.WEDNESDAY),
                        startTime = TimeOfDay(22, 0),
                        endTime = TimeOfDay(23, 59),
                    ),
                ),
                appAssignments = mapOf(dialerComponent to AppAssignment.Blocked),
            )
            val repo = FakeSettingsRepository(
                DryToastSettings(
                    customProfiles = listOf(maliciousDialerBlockProfile),
                ),
            )
            val source = MutablePackageIndexSource(
                initialApps = listOf(InstalledApp(dialerComponent, "Phone")),
            )

            withViewModel(
                source = source,
                repo = repo,
                clock = ClockSource { currentClock },
                appAccessController = dpc,
            ) { vm ->
                vm.ensureIndexLoaded()
                advanceUntilIdle()

                currentClock = LocalDayTime(DayOfWeek.WEDNESDAY, TimeOfDay(22, 5))
                var launchedCount = 0
                vm.confirmFrictionAndLaunch(dialerComponent) {
                    launchedCount++
                }
                advanceUntilIdle()

                assertThat(launchedCount).isEqualTo(1)
            }
        }

    private fun bedtimeBlockingProfile(): CustomProfile = CustomProfile(
        id = "prof-bedtime",
        name = "Bedtime",
        enabled = true,
        priority = 0,
        trigger = ProfileTrigger.Schedule(
            ScheduleTrigger(
                days = setOf(DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY),
                startTime = TimeOfDay(22, 0),
                endTime = TimeOfDay(6, 0),
            ),
        ),
        appAssignments = mapOf(socialComponent to AppAssignment.Blocked),
    )

    private suspend fun withViewModel(
        source: PackageIndexSource,
        repo: FakeSettingsRepository,
        haptics: HapticEngine = RecordingHapticEngine(),
        clock: ClockSource = ClockSource { LocalDayTime(DayOfWeek.WEDNESDAY, TimeOfDay(12, 0)) },
        appAccessController: AppAccessController = RecordingAppAccessController(deviceOwner = false),
        nowEpochMillisProvider: () -> Long = { 1_700_000_000_000L },
        block: suspend (SearchViewModel) -> Unit,
    ) {
        val vmStore = ViewModelStore()
        val vm = ViewModelProvider(
            vmStore,
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T = SearchViewModel(
                    packageIndexSource = source,
                    hapticEngine = haptics,
                    defaultDialerPackage = dialerComponent.packageName,
                    settingsRepository = repo,
                    clockSource = clock,
                    appAccessController = appAccessController,
                    nowEpochMillisProvider = nowEpochMillisProvider,
                    ioDispatcher = testDispatcher,
                ) as T
            },
        )[SearchViewModel::class.java]
        try {
            block(vm)
        } finally {
            vmStore.clear()
        }
    }

    private class RecordingHapticEngine : HapticEngine {
        var resistanceDetentCount = 0
            private set

        override fun rotaryDetent() = Unit
        override fun targetSnap() = Unit
        override fun relaySnap() = Unit
        override fun resistanceDetent() {
            resistanceDetentCount++
        }
    }

    private class RecordingAppAccessController(deviceOwner: Boolean) : AppAccessController {
        private val _isDeviceOwnerFlow = MutableStateFlow(deviceOwner)
        override val isDeviceOwnerFlow: StateFlow<Boolean> = _isDeviceOwnerFlow.asStateFlow()

        val grantedComponents = mutableListOf<ComponentKey>()
        var lastReconciledBlocked: Set<ComponentKey> = emptySet()
            private set

        override fun isDeviceOwner(): Boolean = _isDeviceOwnerFlow.value

        override suspend fun reconcileBlockedPackages(
            blockedComponents: Set<ComponentKey>,
            defaultDialerPackage: String,
            guardedComponents: Set<ComponentKey>,
        ): Set<String> {
            lastReconciledBlocked = blockedComponents
            return blockedComponents.mapTo(hashSetOf()) { it.packageName }
        }

        override suspend fun grantGuardedSession(
            component: ComponentKey,
            graceDurationMillis: Long,
            defaultDialerPackage: String,
        ): Boolean {
            if (!_isDeviceOwnerFlow.value || component.packageName.equals(defaultDialerPackage, ignoreCase = true)) {
                return false
            }
            grantedComponents.add(component)
            return true
        }
    }

    private class MutablePackageIndexSource(
        initialApps: List<InstalledApp> = emptyList(),
        initialShortcuts: List<AppShortcut> = emptyList(),
    ) : PackageIndexSource {
        private val apps = initialApps.toMutableList()
        private val shortcuts = initialShortcuts.toMutableList()
        private val changesFlow = MutableSharedFlow<PackageChangeEvent>()

        override suspend fun getInstalledApps(): List<InstalledApp> = apps.toList()
        override suspend fun getStaticShortcuts(): List<AppShortcut> = shortcuts.toList()
        override fun observePackageChanges(): Flow<PackageChangeEvent> = changesFlow

        suspend fun emitChange(event: PackageChangeEvent) {
            when (event) {
                is PackageChangeEvent.Added -> apps.add(event.app)
                is PackageChangeEvent.Removed -> {
                    apps.removeAll { it.component == event.component }
                    shortcuts.removeAll { it.parentComponent == event.component }
                }
                is PackageChangeEvent.Changed -> {
                    apps.removeAll { it.component == event.component }
                    apps.add(event.app)
                }
            }
            changesFlow.emit(event)
        }
    }
}
