package com.garan.drytoast

import android.content.Context
import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import com.garan.drytoast.core.model.AppAccessState
import com.garan.drytoast.core.model.AppAssignment
import com.garan.drytoast.core.model.BaseProfileSettings
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.CustomProfile
import com.garan.drytoast.core.model.DayOfWeek
import com.garan.drytoast.core.model.DryToastSettings
import com.garan.drytoast.core.model.FrictionChoice
import com.garan.drytoast.core.model.InstalledApp
import com.garan.drytoast.core.model.ProfileDefaultRule
import com.garan.drytoast.core.model.ProfileTrigger
import com.garan.drytoast.core.model.ScheduleTrigger
import com.garan.drytoast.core.model.TimeOfDay
import com.garan.drytoast.core.port.AppAccessController
import com.garan.drytoast.core.port.ClockSource
import com.garan.drytoast.core.port.LocalDayTime
import com.garan.drytoast.core.port.PackageChangeEvent
import com.garan.drytoast.core.port.PackageIndexSource
import com.garan.drytoast.core.search.SearchItem
import com.garan.drytoast.schedule.ScheduleTransitionNotifier
import com.garan.drytoast.ui.search.SearchViewModel
import com.garan.drytoast.ui.settings.FakeSettingsRepository
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LazyPackageIndexMemoryInvariantTest {

    private val testDispatcher = StandardTestDispatcher()

    private val dialerComponent =
        ComponentKey("com.google.android.dialer", "com.google.android.dialer.MainActivity", 0L)
    private val cameraComponent = ComponentKey("com.example.camera", "com.example.camera.MainActivity", 0L)
    private val socialComponent = ComponentKey("com.example.social", "com.example.social.MainActivity", 0L)
    private val calcComponent = ComponentKey("com.example.calc", "com.example.calc.MainActivity", 0L)
    private val newlyInstalledComponent = ComponentKey("com.example.notes", "com.example.notes.MainActivity", 0L)

    private val installedApps = mutableListOf(
        InstalledApp(dialerComponent, "Phone"),
        InstalledApp(cameraComponent, "Camera"),
        InstalledApp(socialComponent, "Social Feed"),
        InstalledApp(calcComponent, "Calculator"),
    )

    private class CountingPackageIndexSource(private val appsProvider: () -> List<InstalledApp>) : PackageIndexSource {
        val getInstalledAppsCount = AtomicInteger(0)
        val getInstalledComponentsCount = AtomicInteger(0)
        val packageChanges = MutableSharedFlow<PackageChangeEvent>(extraBufferCapacity = 8)

        override suspend fun getInstalledApps(): List<InstalledApp> {
            getInstalledAppsCount.incrementAndGet()
            return appsProvider()
        }

        override suspend fun getInstalledComponents(): List<ComponentKey> {
            getInstalledComponentsCount.incrementAndGet()
            return appsProvider().map { it.component }
        }

        override fun observePackageChanges(): Flow<PackageChangeEvent> = packageChanges
    }

    private lateinit var appContext: Context
    private lateinit var container: DryToastAppContainer
    private lateinit var viewModelStore: ViewModelStore

    @Before
    fun setUp() {
        appContext = ApplicationProvider.getApplicationContext()
        container = DryToastAppContainer.from(appContext)
        viewModelStore = ViewModelStore()
        container.packageIndexSourceOverrideForTesting = null
        container.clockOverrideForTesting = null
        container.deviceOwnerOverrideForTesting = null
    }

    @After
    fun tearDown() {
        viewModelStore.clear()
        container.packageIndexSourceOverrideForTesting = null
        container.clockOverrideForTesting = null
        container.deviceOwnerOverrideForTesting = null
        runBlocking {
            container.settingsRepository.updateCustomProfiles(emptyList())
        }
    }

    private fun createManagedViewModel(
        key: String,
        packageIndexSource: PackageIndexSource,
        settingsRepository: FakeSettingsRepository,
        clockSource: ClockSource,
        appAccessController: AppAccessController,
    ): SearchViewModel = ViewModelProvider(
        viewModelStore,
        object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = SearchViewModel(
                packageIndexSource = packageIndexSource,
                defaultDialerPackage = dialerComponent.packageName,
                settingsRepository = settingsRepository,
                clockSource = clockSource,
                appAccessController = appAccessController,
                ioDispatcher = testDispatcher,
            ) as T
        },
    )[key, SearchViewModel::class.java]

    private fun bedtimeBlockAllProfile(): CustomProfile = CustomProfile(
        id = "bedtime",
        name = "Bedtime",
        priority = 0,
        enabled = true,
        trigger = ProfileTrigger.Schedule(
            ScheduleTrigger(
                days = DayOfWeek.entries.toSet(),
                startTime = TimeOfDay(23, 0),
                endTime = TimeOfDay(7, 0),
            ),
        ),
        appAssignments = mapOf(
            calcComponent to AppAssignment.Standard,
        ),
        defaultRule = ProfileDefaultRule.BLOCK_ALL,
    )

    private fun focusGuardAllProfile(): CustomProfile = CustomProfile(
        id = "focus",
        name = "Deep Focus",
        priority = 0,
        enabled = true,
        trigger = ProfileTrigger.Schedule(
            ScheduleTrigger(
                days = DayOfWeek.entries.toSet(),
                startTime = TimeOfDay(9, 0),
                endTime = TimeOfDay(17, 0),
            ),
        ),
        frictionOverride = FrictionChoice.TYPED_INTENTION,
        defaultRule = ProfileDefaultRule.GUARD_ALL,
    )

    @Test
    fun searchViewModel_whenBlockAllProfileIsInactive_neverLoadsInstalledAppsOrComponents_evenWithDpcActive() =
        runTest(testDispatcher) {
            val countingSource = CountingPackageIndexSource { installedApps }
            val dpcController = object : AppAccessController {
                override val isDeviceOwnerFlow = MutableStateFlow(true)
                override fun isDeviceOwner(): Boolean = true
                override suspend fun reconcileBlockedPackages(
                    blockedComponents: Set<ComponentKey>,
                    defaultDialerPackage: String,
                    guardedComponents: Set<ComponentKey>,
                ): Set<String> = blockedComponents.map { it.packageName }.toSet()
            }
            val fakeRepo = FakeSettingsRepository(
                DryToastSettings(
                    baseProfile = BaseProfileSettings(
                        quickActions = listOf(InstalledApp(socialComponent, "Social Feed")),
                    ),
                    customProfiles = listOf(bedtimeBlockAllProfile()),
                ),
            )

            // Noon (12:00): Bedtime (23:00–07:00) is INACTIVE
            val vm = createManagedViewModel(
                key = "inactive-block-all",
                packageIndexSource = countingSource,
                settingsRepository = fakeRepo,
                clockSource = ClockSource { LocalDayTime(DayOfWeek.MONDAY, TimeOfDay(12, 0)) },
                appAccessController = dpcController,
            )
            vm.reconcileForTesting()
            advanceUntilIdle()

            // Simulate ACTION_SCREEN_OFF / minute tick transition
            ScheduleTransitionNotifier.notifyTransition()
            advanceUntilIdle()

            assertThat(countingSource.getInstalledAppsCount.get()).isEqualTo(0)
            assertThat(countingSource.getInstalledComponentsCount.get()).isEqualTo(0)
            assertThat(vm.uiState.value.quickActions.single().accessState).isEqualTo(AppAccessState.Direct)
        }

    @Test
    fun searchViewModel_whenBlockAllActiveWithoutDpc_neverEagerlyLoads_andPreservesLazySearch() =
        runTest(testDispatcher) {
            val countingSource = CountingPackageIndexSource { installedApps }
            val nonDpcController = object : AppAccessController {
                override val isDeviceOwnerFlow = MutableStateFlow(false)
                override fun isDeviceOwner(): Boolean = false
            }
            val fakeRepo = FakeSettingsRepository(
                DryToastSettings(
                    baseProfile = BaseProfileSettings(
                        quickActions = listOf(
                            InstalledApp(socialComponent, "Social Feed"),
                            InstalledApp(calcComponent, "Calculator"),
                        ),
                    ),
                    customProfiles = listOf(bedtimeBlockAllProfile(), focusGuardAllProfile()),
                ),
            )

            // 23:30: Bedtime BLOCK_ALL is ACTIVE, but DPC is OFF
            val vm = createManagedViewModel(
                key = "non-dpc-block-all",
                packageIndexSource = countingSource,
                settingsRepository = fakeRepo,
                clockSource = ClockSource { LocalDayTime(DayOfWeek.MONDAY, TimeOfDay(23, 30)) },
                appAccessController = nonDpcController,
            )
            vm.reconcileForTesting()
            advanceUntilIdle()

            ScheduleTransitionNotifier.notifyTransition()
            advanceUntilIdle()

            // Zero eager package enumeration on cold start or screen-off!
            assertThat(countingSource.getInstalledAppsCount.get()).isEqualTo(0)
            assertThat(countingSource.getInstalledComponentsCount.get()).isEqualTo(0)

            // Home Quick Actions still accurately resolve unlisted Social Feed as Blocked and Calculator as Direct!
            val quickByComp = vm.uiState.value.quickActions.associateBy { it.component }
            assertThat(quickByComp.getValue(socialComponent).accessState).isEqualTo(AppAccessState.Blocked)
            assertThat(quickByComp.getValue(calcComponent).accessState).isEqualTo(AppAccessState.Direct)

            // User explicitly activates Search -> lazily loads getInstalledApps() once AND subscribes to packageChanges!
            vm.onQueryChanged("Calc")
            advanceUntilIdle()
            assertThat(countingSource.getInstalledAppsCount.get()).isEqualTo(1)
            assertThat(vm.uiState.value.results).hasSize(1)
            assertThat((vm.uiState.value.results.single().item as SearchItem.App).component).isEqualTo(calcComponent)

            // Verify observePackageChanges() subscription is intact (not broken by premature isIndexInitialized=true)
            val addedApp = InstalledApp(newlyInstalledComponent, "Notes")
            installedApps.add(addedApp)
            try {
                fakeRepo.updateCustomProfiles(listOf(focusGuardAllProfile()))
                advanceUntilIdle()
                countingSource.packageChanges.tryEmit(PackageChangeEvent.Added(addedApp))
                advanceUntilIdle()

                vm.onQueryChanged("Notes")
                advanceUntilIdle()
                assertThat(vm.uiState.value.results).hasSize(1)
                assertThat((vm.uiState.value.results.single().item as SearchItem.App).component)
                    .isEqualTo(newlyInstalledComponent)
            } finally {
                installedApps.remove(addedApp)
            }
        }

    @Test
    fun dpcActiveWithBlockAllAndGuardAll_usesGetInstalledComponentsOnlyWhenActive_andNeverCallsGetInstalledApps() =
        runTest(testDispatcher) {
            val countingSource = CountingPackageIndexSource { installedApps }
            val reconciledBlocked = mutableListOf<Set<ComponentKey>>()
            val reconciledGuarded = mutableListOf<Set<ComponentKey>>()
            val dpcController = object : AppAccessController {
                override val isDeviceOwnerFlow = MutableStateFlow(true)
                override fun isDeviceOwner(): Boolean = true
                override suspend fun reconcileBlockedPackages(
                    blockedComponents: Set<ComponentKey>,
                    defaultDialerPackage: String,
                    guardedComponents: Set<ComponentKey>,
                ): Set<String> {
                    reconciledBlocked.add(blockedComponents)
                    reconciledGuarded.add(guardedComponents)
                    return (blockedComponents + guardedComponents).map { it.packageName }.toSet()
                }
            }
            var nowTime = TimeOfDay(23, 30)
            val fakeRepo = FakeSettingsRepository(
                DryToastSettings(
                    customProfiles = listOf(bedtimeBlockAllProfile(), focusGuardAllProfile()),
                ),
            )

            // 1. SearchViewModel with DPC active + Bedtime BLOCK_ALL active (23:30)
            val vm = createManagedViewModel(
                key = "dpc-active",
                packageIndexSource = countingSource,
                settingsRepository = fakeRepo,
                clockSource = ClockSource { LocalDayTime(DayOfWeek.MONDAY, nowTime) },
                appAccessController = dpcController,
            )
            vm.reconcileForTesting()
            advanceUntilIdle()

            assertThat(countingSource.getInstalledAppsCount.get()).isEqualTo(0)
            assertThat(countingSource.getInstalledComponentsCount.get()).isAtLeast(1)
            assertThat(reconciledBlocked.last()).containsExactly(cameraComponent, socialComponent)

            // 2. Switch to 10:00 (Focus GUARD_ALL active, DPC active) -> uses getInstalledComponents, never getInstalledApps
            nowTime = TimeOfDay(10, 0)
            vm.reconcileForTesting()
            advanceUntilIdle()
            assertThat(countingSource.getInstalledAppsCount.get()).isEqualTo(0)
            assertThat(reconciledGuarded.last()).containsExactly(cameraComponent, socialComponent, calcComponent)

            // 3. DryToastAppContainer.reconcileDpcFromSettings() on cold start / ACTION_SCREEN_OFF:
            val containerCountingSource = CountingPackageIndexSource { installedApps }
            container.packageIndexSourceOverrideForTesting = containerCountingSource
            runBlocking {
                container.settingsRepository.updateCustomProfiles(listOf(bedtimeBlockAllProfile()))

                // 3a. Inactive schedule (12:00) + DPC ON -> zero calls to getInstalledApps or getInstalledComponents
                container.clockOverrideForTesting = ClockSource { LocalDayTime(DayOfWeek.MONDAY, TimeOfDay(12, 0)) }
                container.deviceOwnerOverrideForTesting = true
                container.reconcileDpcFromSettings()
                assertThat(containerCountingSource.getInstalledAppsCount.get()).isEqualTo(0)
                assertThat(containerCountingSource.getInstalledComponentsCount.get()).isEqualTo(0)

                // 3b. Active schedule (23:30) + DPC OFF -> zero calls to getInstalledApps or getInstalledComponents
                container.clockOverrideForTesting = ClockSource { LocalDayTime(DayOfWeek.MONDAY, TimeOfDay(23, 30)) }
                container.deviceOwnerOverrideForTesting = false
                container.reconcileDpcFromSettings()
                assertThat(containerCountingSource.getInstalledAppsCount.get()).isEqualTo(0)
                assertThat(containerCountingSource.getInstalledComponentsCount.get()).isEqualTo(0)

                // 3c. Active schedule (23:30) + DPC ON + ACTION_SCREEN_OFF broadcast ->
                //     calls getInstalledComponents ONLY, NEVER getInstalledApps!
                container.deviceOwnerOverrideForTesting = true
                container.antiMetricsRepository // Ensure screen-off receiver is registered
                appContext.sendBroadcast(Intent(Intent.ACTION_SCREEN_OFF))
                container.reconcileDpcFromSettings()
                assertThat(containerCountingSource.getInstalledAppsCount.get()).isEqualTo(0)
                assertThat(containerCountingSource.getInstalledComponentsCount.get()).isAtLeast(1)
            }
        }
}
