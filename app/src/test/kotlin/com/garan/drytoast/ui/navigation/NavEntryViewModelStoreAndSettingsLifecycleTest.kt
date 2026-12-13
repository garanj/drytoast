package com.garan.drytoast.ui.navigation

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import androidx.test.core.app.ApplicationProvider
import com.garan.drytoast.DryToastAppContainer
import com.garan.drytoast.MainActivity
import com.garan.drytoast.core.backup.ConfigBackupCodec
import com.garan.drytoast.core.model.AppShortcut
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.InstalledApp
import com.garan.drytoast.core.model.StagedSettingsSnapshot
import com.garan.drytoast.core.port.PackageChangeEvent
import com.garan.drytoast.core.port.PackageIndexSource
import com.garan.drytoast.ui.settings.BreakGlassTestTags
import com.garan.drytoast.ui.settings.HardenedModeDeepLink
import com.garan.drytoast.ui.settings.HardenedModeTestTags
import com.garan.drytoast.ui.settings.ProfilesTestTags
import com.garan.drytoast.ui.settings.SettingsTestTags
import com.garan.drytoast.ui.theme.DryToastTheme
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Collections
import java.util.IdentityHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.lang.reflect.Modifier as JavaModifier

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NavEntryViewModelStoreAndSettingsLifecycleTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    private val sampleApps = listOf(
        InstalledApp(ComponentKey("com.example.notes", "MainActivity"), "Notes"),
        InstalledApp(ComponentKey("com.example.maps", "MainActivity"), "Maps"),
    )

    @Before
    fun setUp() {
        val container = DryToastAppContainer.from(context)
        container.defaultLauncherOverrideForTesting = true
        container.deviceOwnerOverrideForTesting = null
        container.packageIndexSourceOverrideForTesting = null
        runBlocking {
            container.settingsRepository.setSettingsLocked(false)
            container.settingsRepository.setHasCompletedOnboarding(true)
            container.settingsRepository.setHasSeenFirstRunHint(true)
        }
    }

    @After
    fun tearDown() {
        val container = DryToastAppContainer.from(context)
        container.packageIndexSourceOverrideForTesting = null
        container.deviceOwnerOverrideForTesting = null
        container.defaultLauncherOverrideForTesting = true
        runBlocking {
            container.settingsRepository.setSettingsLocked(false)
            container.settingsRepository.setHasCompletedOnboarding(true)
        }
    }

    private sealed interface TestRoute : NavKey {
        data object Root : TestRoute
        data class Detail(val id: String) : TestRoute
    }

    class EntryTrackingViewModel : ViewModel() {
        var counter: Int = 0
        var clearedCount: Int = 0
            private set

        override fun onCleared() {
            clearedCount++
        }
    }

    @Test
    fun viewModelStoreNavEntryDecorator_preservesEntryViewModelAcrossConfigRestore_andClearsOnPop() {
        val hostVmStore = ViewModelStore()
        val hostOwner = object : ViewModelStoreOwner {
            override val viewModelStore: ViewModelStore = hostVmStore
        }
        try {
            val backStack = mutableStateListOf<TestRoute>(TestRoute.Root)
            var observedDetailVm: EntryTrackingViewModel? = null
            val restorationTester = StateRestorationTester(composeRule)

            restorationTester.setContent {
                androidx.compose.runtime.CompositionLocalProvider(LocalViewModelStoreOwner provides hostOwner) {
                    DryToastTheme {
                        NavDisplay(
                            backStack = backStack,
                            entryDecorators = listOf(
                                rememberSaveableStateHolderNavEntryDecorator(),
                                rememberViewModelStoreNavEntryDecorator(viewModelStoreOwner = hostOwner),
                            ),
                            onBack = { if (backStack.size > 1) backStack.removeLastOrNull() },
                            entryProvider = entryProvider {
                                entry<TestRoute.Root> {
                                    Box(Modifier.testTag("root_screen")) { Text("Root") }
                                }
                                entry<TestRoute.Detail> { route ->
                                    val entryOwner = checkNotNull(LocalViewModelStoreOwner.current)
                                    val vm = ViewModelProvider(entryOwner)[EntryTrackingViewModel::class.java]
                                    observedDetailVm = vm
                                    Box(Modifier.testTag("detail_${route.id}")) { Text("Detail ${route.id}") }
                                }
                            },
                        )
                    }
                }
            }
            composeRule.waitForIdle()

            backStack.add(TestRoute.Detail("alpha"))
            composeRule.waitForIdle()

            val firstVm = checkNotNull(observedDetailVm)
            firstVm.counter = 42
            assertThat(firstVm.clearedCount).isEqualTo(0)

            // Simulate configuration change / saved state restoration: same ViewModel instance must survive
            restorationTester.emulateSavedInstanceStateRestore()
            composeRule.waitForIdle()

            val afterRestoreVm = checkNotNull(observedDetailVm)
            assertThat(afterRestoreVm).isSameInstanceAs(firstVm)
            assertThat(afterRestoreVm.counter).isEqualTo(42)
            assertThat(afterRestoreVm.clearedCount).isEqualTo(0)

            // Pop Detail("alpha") back to Root -> entry ViewModel must be cleared after exit transition
            backStack.removeLastOrNull()
            composeRule.waitForIdle()
            composeRule.mainClock.advanceTimeBy(500L)
            composeRule.waitForIdle()

            assertThat(firstVm.clearedCount).isEqualTo(1)

            // Re-pushing Detail("alpha") allocates a brand-new ViewModel instance
            backStack.add(TestRoute.Detail("alpha"))
            composeRule.waitForIdle()
            val reEnteredVm = checkNotNull(observedDetailVm)
            assertThat(reEnteredVm).isNotSameInstanceAs(firstVm)
            assertThat(reEnteredVm.counter).isEqualTo(0)
        } finally {
            hostVmStore.clear()
        }
    }

    @Test
    fun mainActivity_coldHomeAndDeepLinkLaunches_doNotInstantiateSettingsViewModelOrLoadInstalledApps() {
        val countingIndex = CountingPackageIndexSource(sampleApps)
        val container = DryToastAppContainer.from(context)
        container.packageIndexSourceOverrideForTesting = countingIndex

        Robolectric.buildActivity(MainActivity::class.java).use { controller ->
            controller.setup()
            composeRule.waitForIdle()

            val activity = controller.get()
            assertThat(activity.activeSettingsViewModelOrNull).isNull()
            assertThat(countingIndex.installedAppsCalls.get()).isEqualTo(0)

            // Trigger DisableHardenedMode deep link directly onto Home without entering Settings
            controller.newIntent(
                Intent(Intent.ACTION_VIEW, Uri.parse(HardenedModeDeepLink.FULL_DISABLE_URI)),
            )
            composeRule.waitForIdle()
            composeRule.onNodeWithTag(HardenedModeTestTags.DISABLE_SCREEN_ROOT).assertIsDisplayed()
            assertThat(activity.activeSettingsViewModelOrNull).isNull()
            assertThat(countingIndex.installedAppsCalls.get()).isEqualTo(0)
        }
    }

    @Test
    @Config(sdk = [34], qualifiers = "w411dp-h891dp")
    fun compactSettings_loadsInstalledAppsOnlyOnPickerSurfaces_andClearsSettingsViewModelOnExitToHome() {
        val countingIndex = CountingPackageIndexSource(sampleApps)
        val container = DryToastAppContainer.from(context)
        container.packageIndexSourceOverrideForTesting = countingIndex

        Robolectric.buildActivity(MainActivity::class.java).use { controller ->
            controller.setup()
            composeRule.waitForIdle()
            val activity = controller.get()
            assertThat(activity.activeSettingsViewModelOrNull).isNull()

            // Open Settings via Home search command
            activity.searchViewModel.activateSearch()
            activity.searchViewModel.onQueryChanged("settings")
            composeRule.waitForIdle()
            val searchLoads = countingIndex.installedAppsCalls.get()
            composeRule.onNodeWithText("Dry Toast Settings").performClick()
            composeRule.waitForIdle()

            // SettingsViewModel is now lazily created, WITHOUT resolving installed app labels again!
            val settingsVm = checkNotNull(activity.activeSettingsViewModelOrNull)
            assertThat(settingsVm.isClearedForTesting).isFalse()
            assertThat(countingIndex.installedAppsCalls.get()).isEqualTo(searchLoads)
            assertThat(settingsVm.uiState.value.availableApps).isEmpty()

            // Visiting Profiles, HardenedMode, and BreakGlass on compact phone ALSO keeps app labels unloaded
            composeRule.onNodeWithTag(SettingsTestTags.NAV_PROFILES).performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag(ProfilesTestTags.TAB_PROFILES).assertIsDisplayed()
            assertThat(countingIndex.installedAppsCalls.get()).isEqualTo(searchLoads)
            activity.onBackPressedDispatcher.onBackPressed()
            composeRule.waitForIdle()

            composeRule.onNodeWithTag(SettingsTestTags.SETTINGS_LIST)
                .performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 800f) }
            composeRule.onNodeWithTag(SettingsTestTags.NAV_HARDENED_MODE).performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag(HardenedModeTestTags.SCREEN_LIST).assertIsDisplayed()
            assertThat(countingIndex.installedAppsCalls.get()).isEqualTo(searchLoads)
            activity.onBackPressedDispatcher.onBackPressed()
            composeRule.waitForIdle()

            composeRule.onNodeWithTag(SettingsTestTags.NAV_BREAK_GLASS).performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag(BreakGlassTestTags.SCREEN).assertIsDisplayed()
            assertThat(countingIndex.installedAppsCalls.get()).isEqualTo(searchLoads)
            activity.onBackPressedDispatcher.onBackPressed()
            composeRule.waitForIdle()

            // Opening "Add quick action" picker bottom sheet triggers lazy app + shortcut loading
            composeRule.onNodeWithTag(SettingsTestTags.SETTINGS_LIST)
                .performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, -1200f) }
            composeRule.onNodeWithTag(SettingsTestTags.ADD_QUICK_ACTION).performClick()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                settingsVm.uiState.value.availableApps.isNotEmpty()
            }
            assertThat(countingIndex.installedAppsCalls.get()).isEqualTo(searchLoads + 1)

            // Dismiss sheet, then exit Settings back to Home -> SettingsViewModel is cleared & evicted!
            activity.onBackPressedDispatcher.onBackPressed()
            composeRule.waitForIdle()
            activity.onBackPressedDispatcher.onBackPressed()
            composeRule.waitForIdle()
            composeRule.mainClock.advanceTimeBy(500L)
            composeRule.waitForIdle()

            assertThat(settingsVm.isClearedForTesting).isTrue()
            assertThat(activity.activeSettingsViewModelOrNull).isNull()
        }
    }

    @Test
    fun settingsGraphViewModel_survivesActivityRecreateWithoutLeakingActivity_andClearsEncryptedImportOnExit() {
        val codec = ConfigBackupCodec(pbkdf2Iterations = ConfigBackupCodec.MIN_PBKDF2_ITERATIONS)
        val encryptedJson = codec.encode(StagedSettingsSnapshot(), passphrase = "correct-horse-battery")

        Robolectric.buildActivity(MainActivity::class.java).use { controller ->
            controller.setup()
            composeRule.waitForIdle()

            val firstActivity = controller.get()
            firstActivity.searchViewModel.activateSearch()
            firstActivity.searchViewModel.onQueryChanged("settings")
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Dry Toast Settings").performClick()
            composeRule.waitForIdle()

            val firstSettingsVm = checkNotNull(firstActivity.activeSettingsViewModelOrNull)
            val outcome = runBlocking { firstSettingsVm.handlePickedImportJson(encryptedJson) }
            assertThat(outcome).isEqualTo(com.garan.drytoast.ui.settings.ConfigImportOutcome.PassphraseRequired)
            assertThat(firstSettingsVm.uiState.value.showImportPassphraseSheet).isTrue()

            // Recreate MainActivity while inside Settings with pending encrypted import JSON
            controller.recreate()
            composeRule.waitForIdle()

            val secondActivity = controller.get()
            assertThat(secondActivity).isNotSameInstanceAs(firstActivity)
            val survivingSettingsVm = checkNotNull(secondActivity.activeSettingsViewModelOrNull)
            assertThat(survivingSettingsVm).isSameInstanceAs(firstSettingsVm)
            assertThat(survivingSettingsVm.uiState.value.showImportPassphraseSheet).isTrue()
            assertThat(findReachableActivities(survivingSettingsVm)).isEmpty()

            // Exit Settings back to Home -> onCleared() drops pendingEncryptedImportJson and evicts ViewModel
            secondActivity.onBackPressedDispatcher.onBackPressed() // dismiss passphrase sheet if back-intercepted
            composeRule.waitForIdle()
            if (secondActivity.activeSettingsViewModelOrNull != null) {
                secondActivity.onBackPressedDispatcher.onBackPressed()
                composeRule.waitForIdle()
            }
            composeRule.mainClock.advanceTimeBy(500L)
            composeRule.waitForIdle()

            assertThat(survivingSettingsVm.isClearedForTesting).isTrue()
            assertThat(runBlocking { survivingSettingsVm.submitPendingImportPassphrase("correct-horse-battery") })
                .isNull()
            assertThat(secondActivity.activeSettingsViewModelOrNull).isNull()
        }
    }

    @Test
    @Config(sdk = [34], qualifiers = "w840dp-h891dp")
    fun expandedTwoPaneSettings_autoLoadsDefaultConfigureAppsDetailPane_andClearsOnExitToHome() {
        val countingIndex = CountingPackageIndexSource(sampleApps)
        val container = DryToastAppContainer.from(context)
        container.packageIndexSourceOverrideForTesting = countingIndex

        Robolectric.buildActivity(MainActivity::class.java).use { controller ->
            controller.setup()
            composeRule.waitForIdle()
            val activity = controller.get()
            assertThat(activity.activeSettingsViewModelOrNull).isNull()

            activity.searchViewModel.activateSearch()
            activity.searchViewModel.onQueryChanged("settings")
            composeRule.waitForIdle()
            val searchLoads = countingIndex.installedAppsCalls.get()
            composeRule.onNodeWithText("Dry Toast Settings").performClick()

            val settingsVm = composeRule.runOnIdle {
                checkNotNull(activity.activeSettingsViewModelOrNull)
            }
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                settingsVm.uiState.value.availableApps.isNotEmpty()
            }
            assertThat(countingIndex.installedAppsCalls.get()).isEqualTo(searchLoads + 1)

            // Exit 2-pane Settings back to Home -> shared SettingsViewModel is cleared and evicted
            activity.onBackPressedDispatcher.onBackPressed()
            composeRule.waitForIdle()
            composeRule.mainClock.advanceTimeBy(500L)
            composeRule.waitForIdle()

            assertThat(settingsVm.isClearedForTesting).isTrue()
            assertThat(activity.activeSettingsViewModelOrNull).isNull()
        }
    }

    private class CountingPackageIndexSource(private val apps: List<InstalledApp>) : PackageIndexSource {
        val installedAppsCalls = AtomicInteger(0)

        override suspend fun getInstalledApps(): List<InstalledApp> {
            installedAppsCalls.incrementAndGet()
            return apps
        }

        override suspend fun getStaticShortcuts(): List<AppShortcut> = emptyList()

        override fun observePackageChanges(): Flow<PackageChangeEvent> = MutableSharedFlow()
    }

    private fun findReachableActivities(root: Any): List<MainActivity> {
        val visited = Collections.newSetFromMap(IdentityHashMap<Any, Boolean>())
        val found = mutableListOf<MainActivity>()
        val queue = ArrayDeque<Any>()
        queue.add(root)
        visited.add(root)
        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            if (current is MainActivity) {
                found.add(current)
                continue
            }
            var cursor: Class<*>? = current.javaClass
            while (cursor != null && cursor != Any::class.java) {
                val pkg = cursor.packageName
                if (pkg.startsWith("java.") || pkg.startsWith("jdk.") || pkg.startsWith("android.")) {
                    break
                }
                for (field in cursor.declaredFields) {
                    if (JavaModifier.isStatic(field.modifiers)) continue
                    if (field.type.isPrimitive) continue
                    runCatching {
                        field.isAccessible = true
                        field.get(current)
                    }.getOrNull()?.let { value ->
                        if (visited.add(value)) queue.add(value)
                    }
                }
                cursor = cursor.superclass
            }
        }
        return found
    }
}
