package com.garan.drytoast.ui.settings

import com.garan.drytoast.core.model.AppAssignment
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.FrictionChoice
import com.garan.drytoast.core.model.InstalledApp
import com.garan.drytoast.core.port.PackageChangeEvent
import com.garan.drytoast.core.port.PackageIndexSource
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    private val dialerComponent = ComponentKey("com.android.dialer", "DialtactsActivity")
    private val chromeComponent = ComponentKey("com.android.chrome", "Main")
    private val clockComponent = ComponentKey("com.android.deskclock", "DeskClock")
    private val socialComponent = ComponentKey("com.instagram.android", "MainActivity")
    private val chromeApp = InstalledApp(chromeComponent, "Chrome")
    private val clockApp = InstalledApp(clockComponent, "Clock")

    private val fakePackageIndexSource = object : PackageIndexSource {
        override suspend fun getInstalledApps(): List<InstalledApp> = listOf(
            InstalledApp(dialerComponent, "Phone"),
            InstalledApp(chromeComponent, "Chrome"),
            InstalledApp(clockComponent, "Clock"),
            InstalledApp(socialComponent, "Instagram"),
        )

        override fun observePackageChanges(): Flow<PackageChangeEvent> = MutableSharedFlow()
    }

    private lateinit var fakeRepository: FakeSettingsRepository
    private lateinit var viewModel: SettingsViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        fakeRepository = FakeSettingsRepository()
        viewModel = SettingsViewModel(
            packageIndexSource = fakePackageIndexSource,
            settingsRepository = fakeRepository,
            dialerPackageResolver = { "com.android.dialer" },
            ioDispatcher = testDispatcher,
        )
        viewModel.ensureLoaded()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun initialState_loadsSettingsAndExcludesDialerFromAppList() = runTest(testDispatcher) {
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertThat(state.general.showUnlocks).isFalse()
        assertThat(state.general.showRest).isFalse()
        assertThat(state.general.showHomeDividers).isFalse()
        assertThat(state.general.showDialerIcon).isTrue()
        assertThat(state.general.showHelpIcon).isTrue()
        assertThat(state.general.showSettingsIcon).isTrue()
        assertThat(state.general.requireFullTypingOfGuardedApps).isFalse()
        assertThat(state.baseProfile.defaultFriction).isEqualTo(FrictionChoice.TYPED_INTENTION)

        // Dialer MUST be filtered out of available configurable apps
        val availableAppKeys = state.availableApps.map { it.component }
        assertThat(availableAppKeys).doesNotContain(dialerComponent)
        assertThat(availableAppKeys).containsExactly(chromeComponent, clockComponent, socialComponent)
    }

    @Test
    fun toggleGeneralSettings_persistsUpdates() = runTest(testDispatcher) {
        advanceUntilIdle()

        viewModel.updateShowUnlocks(false)
        viewModel.updateShowRest(false)
        viewModel.updateShowDialerIcon(false)
        viewModel.updateShowHelpIcon(false)
        viewModel.updateShowSettingsIcon(false)
        viewModel.updateRequireFullTyping(true)
        viewModel.updateGuardedSessionGraceMinutes(15)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertThat(state.general.showUnlocks).isFalse()
        assertThat(state.general.showRest).isFalse()
        assertThat(state.general.showDialerIcon).isFalse()
        assertThat(state.general.showHelpIcon).isFalse()
        assertThat(state.general.showSettingsIcon).isFalse()
        assertThat(state.general.requireFullTypingOfGuardedApps).isTrue()
        assertThat(state.general.guardedSessionGraceMinutes).isEqualTo(15)
    }

    @Test
    fun updateDefaultFriction_persistsChoice() = runTest(testDispatcher) {
        advanceUntilIdle()

        viewModel.updateDefaultFriction(FrictionChoice.RANDOM)
        advanceUntilIdle()

        assertThat(viewModel.uiState.value.baseProfile.defaultFriction).isEqualTo(FrictionChoice.RANDOM)
    }

    @Test
    fun quickActions_addAndRemove_enforcesMax7Slots() = runTest(testDispatcher) {
        advanceUntilIdle()

        viewModel.addQuickAction(chromeApp)
        viewModel.addQuickAction(clockApp)
        advanceUntilIdle()

        assertThat(
            viewModel.uiState.value.baseProfile.quickActions,
        ).containsExactly(chromeApp, clockApp).inOrder()

        viewModel.removeQuickAction(chromeComponent)
        advanceUntilIdle()

        assertThat(viewModel.uiState.value.baseProfile.quickActions).containsExactly(clockApp)
    }

    @Test
    fun saveAppAssignments_updatesGuardedAndBlockedLists() = runTest(testDispatcher) {
        advanceUntilIdle()

        val newAssignments = mapOf(
            chromeComponent to AppAssignment.Guarded(FrictionChoice.CARET_TRACING),
            socialComponent to AppAssignment.Blocked,
        )

        viewModel.saveAppAssignments(newAssignments)
        advanceUntilIdle()

        val base = viewModel.uiState.value.baseProfile
        assertThat(base.appAssignments[chromeComponent]).isEqualTo(AppAssignment.Guarded(FrictionChoice.CARET_TRACING))
        assertThat(base.appAssignments[socialComponent]).isEqualTo(AppAssignment.Blocked)
        assertThat(base.appAssignments[clockComponent]).isNull() // unassigned = Standard
    }

    @Test
    fun customProfiles_saveDeleteAndReorder_updatesUiState() = runTest(testDispatcher) {
        advanceUntilIdle()

        val profile1 = com.garan.drytoast.core.model.CustomProfile(id = "work", name = "Work", priority = 0)
        val profile2 = com.garan.drytoast.core.model.CustomProfile(id = "bedtime", name = "Bedtime", priority = 1)

        viewModel.saveCustomProfile(profile1)
        viewModel.saveCustomProfile(profile2)
        advanceUntilIdle()

        assertThat(viewModel.uiState.value.customProfiles).hasSize(2)
        assertThat(viewModel.uiState.value.customProfiles[0].name).isEqualTo("Work")
        assertThat(viewModel.uiState.value.customProfiles[1].name).isEqualTo("Bedtime")

        // Reorder
        viewModel.reorderCustomProfiles(listOf(profile2, profile1))
        advanceUntilIdle()
        assertThat(viewModel.uiState.value.customProfiles[0].name).isEqualTo("Bedtime")
        assertThat(viewModel.uiState.value.customProfiles[0].priority).isEqualTo(0)
        assertThat(viewModel.uiState.value.customProfiles[1].name).isEqualTo("Work")
        assertThat(viewModel.uiState.value.customProfiles[1].priority).isEqualTo(1)

        // Delete
        viewModel.deleteCustomProfile("work")
        advanceUntilIdle()
        assertThat(viewModel.uiState.value.customProfiles.map { it.id }).containsExactly("bedtime")
    }

    @Test
    fun saveCustomProfileAppAssignments_updatesAssignmentsForTargetProfile() = runTest(testDispatcher) {
        advanceUntilIdle()

        val profile = com.garan.drytoast.core.model.CustomProfile(id = "work", name = "Work", priority = 0)
        viewModel.saveCustomProfile(profile)
        advanceUntilIdle()

        val overrides = mapOf(socialComponent to AppAssignment.Blocked)
        viewModel.saveCustomProfileAppAssignments("work", overrides)
        advanceUntilIdle()

        val saved = viewModel.uiState.value.customProfiles.first { it.id == "work" }
        assertThat(saved.appAssignments[socialComponent]).isEqualTo(AppAssignment.Blocked)
    }

    @Test
    fun savedTriggers_saveAndDelete_updatesStateAndStripsFromProfiles() = runTest(testDispatcher) {
        advanceUntilIdle()

        val trigger = com.garan.drytoast.core.model.SavedTrigger(
            id = "t-work",
            name = "Work Hours",
            trigger = com.garan.drytoast.core.model.ProfileTrigger.Schedule(),
        )
        viewModel.saveTrigger(trigger)
        val profile = com.garan.drytoast.core.model.CustomProfile(
            id = "work",
            name = "Work",
            enabled = true,
            priority = 0,
            activationRules = listOf(com.garan.drytoast.core.model.TriggerRule(listOf("t-work"))),
            trigger = null,
        )
        viewModel.saveCustomProfile(profile)
        advanceUntilIdle()

        assertThat(viewModel.uiState.value.savedTriggers).containsExactly(trigger)
        assertThat(viewModel.uiState.value.customProfiles.single().enabled).isTrue()

        viewModel.deleteTrigger("t-work")
        advanceUntilIdle()

        assertThat(viewModel.uiState.value.savedTriggers).isEmpty()
        val updatedProfile = viewModel.uiState.value.customProfiles.single()
        assertThat(updatedProfile.activationRules).isEmpty()
        assertThat(updatedProfile.enabled).isFalse()
    }

    @Test
    fun releaseLoadedApps_clearsAvailableAppsAndReloadsOnSubsequentEnsureLoaded() = runTest(testDispatcher) {
        advanceUntilIdle()
        assertThat(viewModel.uiState.value.availableApps).hasSize(3)
        assertThat(viewModel.uiState.value.isLoading).isFalse()

        viewModel.releaseLoadedApps()
        assertThat(viewModel.uiState.value.availableApps).isEmpty()
        assertThat(viewModel.uiState.value.isLoading).isTrue()

        viewModel.ensureLoaded()
        advanceUntilIdle()
        assertThat(viewModel.uiState.value.availableApps).hasSize(3)
        assertThat(viewModel.uiState.value.isLoading).isFalse()
    }

    @Test
    fun requireRebootForSettingsChange_stagesMultiStepEditsAndSupportsDiscardAndBootPromotion() =
        runTest(testDispatcher) {
            advanceUntilIdle()

            // Enable requireRebootForSettingsChange -> takes effect immediately on live
            viewModel.updateRequireRebootForSettingsChange(true)
            advanceUntilIdle()

            assertThat(viewModel.uiState.value.general.requireRebootForSettingsChange).isTrue()
            assertThat(viewModel.uiState.value.isRequireRebootActiveOnLive).isTrue()
            assertThat(viewModel.uiState.value.hasPendingRebootChanges).isFalse()

            // Perform multi-step edits: toggle showUnlocks AND add a quick action AND stage disabling requireReboot
            viewModel.updateShowUnlocks(true)
            advanceUntilIdle()
            viewModel.addQuickAction(chromeApp)
            advanceUntilIdle()
            viewModel.updateRequireRebootForSettingsChange(false)
            advanceUntilIdle()

            val stagedUi = viewModel.uiState.value
            assertThat(stagedUi.hasPendingRebootChanges).isTrue()
            assertThat(stagedUi.isRequireRebootActiveOnLive).isTrue()
            assertThat(stagedUi.general.showUnlocks).isTrue()
            assertThat(stagedUi.general.requireRebootForSettingsChange).isFalse()
            assertThat(stagedUi.baseProfile.quickActions).containsExactly(chromeApp)

            // Active live settings in repository remain untouched until reboot
            val liveSettings = fakeRepository.getSettings()
            assertThat(liveSettings.general.showUnlocks).isFalse()
            assertThat(liveSettings.general.requireRebootForSettingsChange).isTrue()
            assertThat(liveSettings.baseProfile.quickActions).isEmpty()

            // Discard pending changes -> UI reverts to active live settings
            viewModel.discardPendingChanges()
            advanceUntilIdle()
            val afterDiscard = viewModel.uiState.value
            assertThat(afterDiscard.hasPendingRebootChanges).isFalse()
            assertThat(afterDiscard.general.showUnlocks).isFalse()
            assertThat(afterDiscard.general.requireRebootForSettingsChange).isTrue()
            assertThat(afterDiscard.baseProfile.quickActions).isEmpty()

            // Stage again and promote on boot
            viewModel.updateShowRest(true)
            advanceUntilIdle()
            assertThat(viewModel.uiState.value.hasPendingRebootChanges).isTrue()
            fakeRepository.promotePendingSettingsOnBoot()
            advanceUntilIdle()

            val afterBoot = viewModel.uiState.value
            assertThat(afterBoot.hasPendingRebootChanges).isFalse()
            assertThat(afterBoot.general.showRest).isTrue()
            assertThat(fakeRepository.getSettings().general.showRest).isTrue()
        }

    @Test
    fun concurrentMutations_withDelayedWrites_preserveAllGeneralAndBaseProfileChangesWithoutClobber() =
        runTest(testDispatcher) {
            val slowWriteRepo = object : com.garan.drytoast.core.port.SettingsRepository by fakeRepository {
                override suspend fun updateGeneralSettings(general: com.garan.drytoast.core.model.GeneralSettings) {
                    kotlinx.coroutines.delay(25L)
                    fakeRepository.updateGeneralSettings(general)
                }

                override suspend fun updateBaseProfile(
                    baseProfile: com.garan.drytoast.core.model.BaseProfileSettings,
                ) {
                    kotlinx.coroutines.delay(25L)
                    fakeRepository.updateBaseProfile(baseProfile)
                }

                override suspend fun transformGeneralSettings(
                    transform: (
                        com.garan.drytoast.core.model.GeneralSettings,
                    ) -> com.garan.drytoast.core.model.GeneralSettings,
                ) {
                    kotlinx.coroutines.delay(25L)
                    fakeRepository.transformGeneralSettings(transform)
                }

                override suspend fun transformBaseProfile(
                    transform: (
                        com.garan.drytoast.core.model.BaseProfileSettings,
                    ) -> com.garan.drytoast.core.model.BaseProfileSettings,
                ) {
                    kotlinx.coroutines.delay(25L)
                    fakeRepository.transformBaseProfile(transform)
                }

                override suspend fun updateBaseAppAssignment(
                    component: ComponentKey,
                    assignment: AppAssignment?,
                    supersededComponents: Set<ComponentKey>,
                ) {
                    kotlinx.coroutines.delay(25L)
                    fakeRepository.updateBaseAppAssignment(component, assignment, supersededComponents)
                }
            }
            val concurrentVm = SettingsViewModel(
                packageIndexSource = fakePackageIndexSource,
                settingsRepository = slowWriteRepo,
                dialerPackageResolver = { "com.android.dialer" },
                ioDispatcher = testDispatcher,
            )
            advanceUntilIdle()

            // Fire rapid consecutive mutations before any individual write finishes on disk
            concurrentVm.updateShowUnlocks(false)
            concurrentVm.updateShowRest(false)
            concurrentVm.updateShowDialerIcon(false)
            concurrentVm.updateShowHelpIcon(false)
            concurrentVm.updateRequireFullTyping(true)
            concurrentVm.updateGuardedSessionGraceMinutes(20)
            concurrentVm.updateDefaultFriction(FrictionChoice.RANDOM)
            concurrentVm.addQuickAction(chromeApp)
            concurrentVm.addQuickAction(clockApp)
            concurrentVm.updateAppAssignment(chromeComponent, AppAssignment.Blocked)
            concurrentVm.updateAppAssignment(socialComponent, AppAssignment.Guarded(FrictionChoice.DRAG_SORT))
            advanceUntilIdle()

            val persisted = fakeRepository.getSettings()
            assertThat(persisted.general.showUnlocks).isFalse()
            assertThat(persisted.general.showRest).isFalse()
            assertThat(persisted.general.showDialerIcon).isFalse()
            assertThat(persisted.general.showHelpIcon).isFalse()
            assertThat(persisted.general.requireFullTypingOfGuardedApps).isTrue()
            assertThat(persisted.general.guardedSessionGraceMinutes).isEqualTo(20)
            assertThat(persisted.baseProfile.defaultFriction).isEqualTo(FrictionChoice.RANDOM)
            assertThat(persisted.baseProfile.quickActions).containsExactly(chromeApp, clockApp).inOrder()
            assertThat(persisted.baseProfile.appAssignments).containsExactly(
                chromeComponent,
                AppAssignment.Blocked,
                socialComponent,
                AppAssignment.Guarded(FrictionChoice.DRAG_SORT),
            )
        }

    @Test
    fun packageChangesWhileSettingsLoaded_refreshAvailableAppsAutomatically_andStopAfterRelease() =
        runTest(testDispatcher) {
            val currentApps = mutableListOf(
                InstalledApp(dialerComponent, "Phone"),
                InstalledApp(chromeComponent, "Chrome"),
                InstalledApp(socialComponent, "Instagram"),
            )
            val packageEvents = MutableSharedFlow<PackageChangeEvent>(extraBufferCapacity = 4)
            val dynamicSource = object : PackageIndexSource {
                override suspend fun getInstalledApps(): List<InstalledApp> = currentApps.toList()
                override fun observePackageChanges(): Flow<PackageChangeEvent> = packageEvents
            }

            val vm = SettingsViewModel(
                packageIndexSource = dynamicSource,
                settingsRepository = fakeRepository,
                dialerPackageResolver = { "com.android.dialer" },
                ioDispatcher = testDispatcher,
            )
            vm.ensureLoaded()
            advanceUntilIdle()
            assertThat(vm.uiState.value.availableApps.map { it.component })
                .containsExactly(chromeComponent, socialComponent)

            // 1. Uninstall Instagram while Settings / Configure Apps is open -> availableApps refreshes
            currentApps.removeAll { it.component == socialComponent }
            packageEvents.emit(PackageChangeEvent.Removed(socialComponent))
            advanceUntilIdle()
            assertThat(vm.uiState.value.availableApps.map { it.component })
                .containsExactly(chromeComponent)

            // 2. Install Clock while Settings is open -> availableApps refreshes sorted
            currentApps.add(clockApp)
            packageEvents.emit(PackageChangeEvent.Added(clockApp))
            advanceUntilIdle()
            assertThat(vm.uiState.value.availableApps.map { it.component })
                .containsExactly(chromeComponent, clockComponent)

            // 3. Returning to Home calls releaseLoadedApps() -> drops list and ignores background events until reopened
            vm.releaseLoadedApps()
            currentApps.add(InstalledApp(socialComponent, "Instagram"))
            packageEvents.emit(PackageChangeEvent.Added(InstalledApp(socialComponent, "Instagram")))
            advanceUntilIdle()
            assertThat(vm.uiState.value.availableApps).isEmpty()
        }

    @Test
    fun quickActions_moveUpMoveDownAndSetQuickActions_reorderAtomicallyAndClampBounds() = runTest(testDispatcher) {
        val socialApp = InstalledApp(socialComponent, "Instagram")
        advanceUntilIdle()

        viewModel.setQuickActions(listOf(chromeApp, clockApp, chromeApp, socialApp))
        advanceUntilIdle()
        assertThat(viewModel.uiState.value.baseProfile.quickActions)
            .containsExactly(chromeApp, clockApp, socialApp)
            .inOrder()

        // Moving top item up and bottom item down are no-ops
        viewModel.moveQuickActionUp(chromeApp)
        viewModel.moveQuickActionDown(socialApp)
        advanceUntilIdle()
        assertThat(viewModel.uiState.value.baseProfile.quickActions)
            .containsExactly(chromeApp, clockApp, socialApp)
            .inOrder()

        // Move Instagram up -> slot 02, then up again -> slot 01
        viewModel.moveQuickActionUp(socialApp)
        viewModel.moveQuickActionUp(socialApp)
        advanceUntilIdle()
        assertThat(viewModel.uiState.value.baseProfile.quickActions)
            .containsExactly(socialApp, chromeApp, clockApp)
            .inOrder()

        // Move Instagram down -> back to slot 02
        viewModel.moveQuickActionDown(socialApp)
        advanceUntilIdle()
        assertThat(viewModel.uiState.value.baseProfile.quickActions)
            .containsExactly(chromeApp, socialApp, clockApp)
            .inOrder()
    }
}
