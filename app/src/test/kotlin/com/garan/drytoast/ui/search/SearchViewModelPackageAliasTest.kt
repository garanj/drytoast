package com.garan.drytoast.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import com.garan.drytoast.core.model.AppAccessState
import com.garan.drytoast.core.model.AppAssignment
import com.garan.drytoast.core.model.AppShortcut
import com.garan.drytoast.core.model.BaseProfileSettings
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.DryToastSettings
import com.garan.drytoast.core.model.FrictionPolicy
import com.garan.drytoast.core.model.InstalledApp
import com.garan.drytoast.core.port.AppAccessController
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
class SearchViewModelPackageAliasTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun activityAliasIconSwap_preservesSiblingQuickActionsAndActiveGuardedLease_whileUninstallRevokesBoth() =
        runTest(testDispatcher) {
            val oldAlias = ComponentKey("org.telegram.messenger", "org.telegram.messenger.DefaultIcon", 0L)
            val newAlias = ComponentKey("org.telegram.messenger", "org.telegram.messenger.ClassicIcon", 0L)
            val oldAliasApp = InstalledApp(oldAlias, "Telegram")
            val newAliasApp = InstalledApp(newAlias, "Telegram")

            val source = MutableAliasPackageSource(initialApps = listOf(oldAliasApp, newAliasApp))
            val repo = FakeSettingsRepository(
                DryToastSettings(
                    baseProfile = BaseProfileSettings(
                        quickActions = listOf(oldAliasApp, newAliasApp),
                        appAssignments = mapOf(oldAlias to AppAssignment.Guarded()),
                    ),
                ),
            )
            val dpc = RecordingInvalidationDpcController()

            val vmStore = ViewModelStore()
            val vm = ViewModelProvider(
                vmStore,
                object : ViewModelProvider.Factory {
                    @Suppress("UNCHECKED_CAST")
                    override fun <T : ViewModel> create(modelClass: Class<T>): T = SearchViewModel(
                        packageIndexSource = source,
                        settingsRepository = repo,
                        appAccessController = dpc,
                        ioDispatcher = testDispatcher,
                    ) as T
                },
            )[SearchViewModel::class.java]

            try {
                vm.ensureIndexLoaded()
                advanceUntilIdle()

                // Open friction for `newAlias` while `oldAlias` gets disabled via onPackageChanged icon swap
                val policy = FrictionPolicy.TimedDelay(10)
                vm.openFriction(
                    app = SearchItem.App(newAlias, "Telegram", AppAccessState.Guarded(policy)),
                    policy = policy,
                )
                assertThat(vm.uiState.value.activeFriction?.app?.component).isEqualTo(newAlias)

                // 1. Component-only disable (`isPackageRemoved = false`):
                //    - MUST NOT pass `removedPackageName` (preserving active Guarded session lease!)
                //    - MUST prune only `oldAlias` from Quick Actions while keeping `newAlias` alive!
                //    - MUST keep `newAlias` friction gate open!
                source.emitChange(
                    PackageChangeEvent.Removed(
                        component = oldAlias,
                        isTemporaryUnavailable = false,
                        isPackageRemoved = false,
                    ),
                )
                advanceUntilIdle()

                assertThat(dpc.revokedLeasePackages).isEmpty()
                assertThat(dpc.invalidationCallCount).isEqualTo(1)
                assertThat(repo.getSettings().baseProfile.quickActions).containsExactly(newAliasApp)
                assertThat(vm.uiState.value.activeFriction?.app?.component).isEqualTo(newAlias)

                // 2. Genuine package uninstall (`isPackageRemoved = true`, even with an older/sentinel activity key):
                //    - Revokes active Guarded session lease (`removedPackageName = "org.telegram.messenger"`)
                //    - Wipes remaining Quick Actions of `org.telegram.messenger` on User 0
                //    - Dismisses open `newAlias` friction gate
                //    - Preserves Guarded `appAssignments` rule (#301)!
                source.emitChange(
                    PackageChangeEvent.Removed(
                        component = ComponentKey(
                            packageName = "org.telegram.messenger",
                            activityName = PackageChangeEvent.Removed.PACKAGE_LEVEL_ACTIVITY,
                            userSerial = 0L,
                        ),
                        isTemporaryUnavailable = false,
                        isPackageRemoved = true,
                    ),
                )
                advanceUntilIdle()

                assertThat(dpc.revokedLeasePackages).containsExactly("org.telegram.messenger")
                assertThat(repo.getSettings().baseProfile.quickActions).isEmpty()
                assertThat(vm.uiState.value.activeFriction).isNull()
                assertThat(repo.getSettings().baseProfile.appAssignments)
                    .containsEntry(oldAlias, AppAssignment.Guarded())
            } finally {
                vmStore.clear()
            }
        }

    private class RecordingInvalidationDpcController : AppAccessController {
        private val _isDeviceOwnerFlow = MutableStateFlow(true)
        override val isDeviceOwnerFlow: StateFlow<Boolean> = _isDeviceOwnerFlow.asStateFlow()

        var invalidationCallCount = 0
            private set
        val revokedLeasePackages = mutableListOf<String>()

        override fun isDeviceOwner(): Boolean = true

        override fun invalidatePackageCache(removedPackageName: String?) {
            invalidationCallCount++
            if (removedPackageName != null) {
                revokedLeasePackages.add(removedPackageName)
            }
        }
    }

    private class MutableAliasPackageSource(initialApps: List<InstalledApp>) : PackageIndexSource {
        private val apps = initialApps.toMutableList()
        private val events = MutableSharedFlow<PackageChangeEvent>()

        override suspend fun getInstalledApps(): List<InstalledApp> = apps.toList()
        override suspend fun getStaticShortcuts(): List<AppShortcut> = emptyList()
        override fun observePackageChanges(): Flow<PackageChangeEvent> = events

        suspend fun emitChange(event: PackageChangeEvent) {
            if (event is PackageChangeEvent.Removed) {
                apps.removeAll { app ->
                    app.component == event.component ||
                        (
                            event.isPackageRemoved &&
                                app.component.packageName == event.component.packageName &&
                                app.component.userSerial == event.component.userSerial
                            )
                }
            }
            events.emit(event)
        }
    }
}
