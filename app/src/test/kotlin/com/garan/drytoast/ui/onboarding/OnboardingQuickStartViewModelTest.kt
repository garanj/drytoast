package com.garan.drytoast.ui.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import com.garan.drytoast.core.model.AppAssignment
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.InstalledApp
import com.garan.drytoast.core.onboarding.StarterProfilesFactory
import com.garan.drytoast.core.port.PackageChangeEvent
import com.garan.drytoast.core.port.PackageIndexSource
import com.garan.drytoast.ui.search.SearchViewModel
import com.garan.drytoast.ui.settings.FakeSettingsRepository
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class OnboardingQuickStartViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private val vmStore = ViewModelStore()

    private val dialer = InstalledApp(ComponentKey("com.android.dialer", "DialerActivity"), "Phone")
    private val messages = InstalledApp(ComponentKey("com.google.android.apps.messaging", "Main"), "Messages")
    private val camera = InstalledApp(ComponentKey("com.android.camera2", "CameraActivity"), "Camera")
    private val instagram = InstalledApp(ComponentKey("com.instagram.android", "MainActivity"), "Instagram")
    private val youtube = InstalledApp(ComponentKey("com.google.android.youtube", "HomeActivity"), "YouTube")
    private val chess = InstalledApp(ComponentKey("com.chess", "MainActivity"), "Chess")
    private val notes = InstalledApp(ComponentKey("com.example.notes", "MainActivity"), "Notes")

    private lateinit var settingsRepository: FakeSettingsRepository
    private lateinit var viewModel: SearchViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        settingsRepository = FakeSettingsRepository()
        val packageIndex = object : PackageIndexSource {
            override suspend fun getInstalledApps(): List<InstalledApp> =
                listOf(dialer, messages, camera, instagram, youtube, chess, notes)

            override suspend fun getGamePackageNames(): Set<String> = setOf("com.chess")

            override fun observePackageChanges(): Flow<PackageChangeEvent> = emptyFlow()
        }
        viewModel = ViewModelProvider(
            vmStore,
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T = SearchViewModel(
                    packageIndexSource = packageIndex,
                    settingsRepository = settingsRepository,
                    defaultDialerPackage = dialer.component.packageName,
                    ioDispatcher = testDispatcher,
                ) as T
            },
        )[SearchViewModel::class.java]
    }

    @After
    fun tearDown() {
        vmStore.clear()
        Dispatchers.resetMain()
    }

    @Test
    fun quickActions_allSomeNoneAndSkip_persistsExactQuickActionsToRepository() = runTest(testDispatcher) {
        viewModel.loadOnboardingAppsIfNeeded()
        advanceUntilIdle()

        // ALL chosen
        val allChosen = listOf(messages, camera, notes)
        viewModel.setOnboardingQuickActions(allChosen)
        advanceUntilIdle()
        assertThat(settingsRepository.getSettings().baseProfile.quickActions)
            .containsExactly(messages, camera, notes)
            .inOrder()

        // SOME chosen
        viewModel.setOnboardingQuickActions(listOf(messages))
        advanceUntilIdle()
        assertThat(settingsRepository.getSettings().baseProfile.quickActions).containsExactly(messages)

        // NONE / Skip chosen
        viewModel.setOnboardingQuickActions(emptyList())
        advanceUntilIdle()
        assertThat(settingsRepository.getSettings().baseProfile.quickActions).isEmpty()
    }

    @Test
    fun guardDistractions_keepingAllPreCheckedSuggestions_persistsAllAsGuarded() = runTest(testDispatcher) {
        viewModel.loadOnboardingAppsIfNeeded()
        advanceUntilIdle()

        viewModel.initializeOnboardingGuardedDefaultsIfNeeded()
        advanceUntilIdle()

        val expected = setOf(instagram.component, youtube.component, chess.component)
        assertThat(viewModel.uiState.value.onboardingSelectedGuardedComponents).containsExactlyElementsIn(expected)

        val assignments = settingsRepository.getSettings().baseProfile.appAssignments
        assertThat(assignments.keys).containsExactlyElementsIn(expected)
        expected.forEach { key ->
            assertThat(assignments[key]).isInstanceOf(AppAssignment.Guarded::class.java)
        }
    }

    @Test
    fun guardDistractions_selectingSomeAndAddingNonSuggested_persistsOnlyFinalSet() = runTest(testDispatcher) {
        viewModel.loadOnboardingAppsIfNeeded()
        advanceUntilIdle()

        // Initialize with Instagram, YouTube, Chess
        viewModel.initializeOnboardingGuardedDefaultsIfNeeded()
        advanceUntilIdle()

        // Untick YouTube, add Notes
        viewModel.setOnboardingGuardedComponents(setOf(instagram.component, chess.component, notes.component))
        advanceUntilIdle()

        val assignments = settingsRepository.getSettings().baseProfile.appAssignments
        assertThat(assignments.keys).containsExactly(instagram.component, chess.component, notes.component)
        assertThat(assignments[youtube.component]).isNull()
        assertThat(assignments[notes.component]).isInstanceOf(AppAssignment.Guarded::class.java)
    }

    @Test
    fun guardDistractions_selectingNoneOrSkip_leavesZeroGuardedAppsPersisted() = runTest(testDispatcher) {
        viewModel.loadOnboardingAppsIfNeeded()
        advanceUntilIdle()

        viewModel.initializeOnboardingGuardedDefaultsIfNeeded()
        advanceUntilIdle()
        assertThat(settingsRepository.getSettings().baseProfile.appAssignments).isNotEmpty()

        // Untick all / Skip
        viewModel.setOnboardingGuardedComponents(emptySet())
        advanceUntilIdle()

        assertThat(viewModel.uiState.value.onboardingSelectedGuardedComponents).isEmpty()
        assertThat(settingsRepository.getSettings().baseProfile.appAssignments).isEmpty()
    }

    @Test
    fun guardDistractions_pinningAppInStep2_excludesItFromStep3PreCheckedDefaults() = runTest(testDispatcher) {
        viewModel.loadOnboardingAppsIfNeeded()
        advanceUntilIdle()

        // User pins YouTube as a Quick Action in Step 2
        viewModel.setOnboardingQuickActions(listOf(messages, youtube))
        advanceUntilIdle()

        // Entering Step 3 pre-checks Instagram + Chess, NOT YouTube
        viewModel.initializeOnboardingGuardedDefaultsIfNeeded()
        advanceUntilIdle()

        assertThat(viewModel.uiState.value.onboardingSelectedGuardedComponents)
            .containsExactly(instagram.component, chess.component)
        assertThat(settingsRepository.getSettings().baseProfile.appAssignments.keys)
            .containsExactly(instagram.component, chess.component)
    }

    @Test
    fun guardDistractions_revisitingStep3AfterBackForward_preservesExplicitUserUnticks() = runTest(testDispatcher) {
        viewModel.loadOnboardingAppsIfNeeded()
        advanceUntilIdle()

        viewModel.initializeOnboardingGuardedDefaultsIfNeeded()
        advanceUntilIdle()

        // User explicitly unticks all distractions
        viewModel.setOnboardingGuardedComponents(emptySet())
        advanceUntilIdle()

        // User taps Back to Step 2 and Next back to Step 3 -> must NOT re-check suggestions
        viewModel.initializeOnboardingGuardedDefaultsIfNeeded()
        advanceUntilIdle()

        assertThat(viewModel.uiState.value.onboardingSelectedGuardedComponents).isEmpty()
        assertThat(settingsRepository.getSettings().baseProfile.appAssignments).isEmpty()
    }

    @Test
    fun guardDistractions_dialerIsNeverPersistedAsGuarded() = runTest(testDispatcher) {
        viewModel.loadOnboardingAppsIfNeeded()
        advanceUntilIdle()

        viewModel.setOnboardingGuardedComponents(setOf(dialer.component, instagram.component))
        advanceUntilIdle()

        assertThat(viewModel.uiState.value.onboardingSelectedGuardedComponents)
            .containsExactly(instagram.component)
        assertThat(settingsRepository.getSettings().baseProfile.appAssignments.keys)
            .containsExactly(instagram.component)
    }

    @Test
    fun quickActions_enteringStep2PreselectsSuggestedEssentialsOnceAndPreservesUserClearing() =
        runTest(testDispatcher) {
            viewModel.loadOnboardingAppsIfNeeded()
            advanceUntilIdle()

            viewModel.initializeOnboardingQuickActionsDefaultsIfNeeded()
            advanceUntilIdle()

            // Messages, Camera, and Notes are suggested essentials (Dialer excluded)
            assertThat(viewModel.uiState.value.onboardingSelectedQuickActions)
                .containsExactly(messages, camera, notes)
                .inOrder()
            assertThat(settingsRepository.getSettings().baseProfile.quickActions)
                .containsExactly(messages, camera, notes)
                .inOrder()

            // User explicitly clears Quick Actions -> revisiting Step 2 must NOT re-populate them
            viewModel.setOnboardingQuickActions(emptyList())
            advanceUntilIdle()
            viewModel.initializeOnboardingQuickActionsDefaultsIfNeeded()
            advanceUntilIdle()

            assertThat(viewModel.uiState.value.onboardingSelectedQuickActions).isEmpty()
            assertThat(settingsRepository.getSettings().baseProfile.quickActions).isEmpty()
        }

    @Test
    fun skipFromPageOne_andCompleteOnboarding_seedsQuickActionsGuardsAndThreeDisabledStarterProfiles() =
        runTest(testDispatcher) {
            viewModel.skipOnboardingToActivationWithDefaults()
            advanceUntilIdle()

            assertThat(settingsRepository.getSettings().baseProfile.quickActions)
                .containsExactly(messages, camera, notes)
                .inOrder()
            assertThat(settingsRepository.getSettings().baseProfile.appAssignments.keys)
                .containsExactly(instagram.component, youtube.component, chess.component)

            viewModel.completeOnboarding()
            advanceUntilIdle()

            val finalSettings = settingsRepository.getSettings()
            assertThat(finalSettings.general.hasCompletedOnboarding).isTrue()
            assertThat(finalSettings.customProfiles.map { it.id }).containsExactly(
                StarterProfilesFactory.WORKDAY_PROFILE_ID,
                StarterProfilesFactory.BEDTIME_PROFILE_ID,
                StarterProfilesFactory.NFC_DESK_PROFILE_ID,
            ).inOrder()
            assertThat(finalSettings.customProfiles.all { !it.enabled }).isTrue()
            assertThat(finalSettings.customProfiles.first().appAssignments[youtube.component])
                .isEqualTo(AppAssignment.Blocked)
        }

    @Test
    fun rapidSkipThenCompleteOnboarding_withoutIntermediateIdle_stillBlocksGuardedAppsInStarterProfiles() =
        runTest(testDispatcher) {
            // Fire Skip and Complete back-to-back BEFORE advancing dispatcher to verify FIFO serialization
            viewModel.skipOnboardingToActivationWithDefaults()
            viewModel.completeOnboarding()
            advanceUntilIdle()

            val finalSettings = settingsRepository.getSettings()
            assertThat(finalSettings.general.hasCompletedOnboarding).isTrue()
            assertThat(finalSettings.baseProfile.quickActions)
                .containsExactly(messages, camera, notes)
                .inOrder()
            assertThat(finalSettings.customProfiles).hasSize(3)
            val workday = finalSettings.customProfiles.first()
            assertThat(workday.appAssignments.keys)
                .containsExactly(instagram.component, youtube.component, chess.component)
            assertThat(workday.appAssignments[instagram.component]).isEqualTo(AppAssignment.Blocked)
        }
}
