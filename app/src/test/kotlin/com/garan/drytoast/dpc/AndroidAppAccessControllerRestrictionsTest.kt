package com.garan.drytoast.dpc

import android.os.Bundle
import androidx.test.core.app.ApplicationProvider
import com.garan.drytoast.core.model.BaseProfileSettings
import com.garan.drytoast.core.model.DryToastSettings
import com.garan.drytoast.core.model.ResolvedRestrictionValue
import com.garan.drytoast.core.model.RestrictionValue
import com.garan.drytoast.ui.settings.FakeSettingsRepository
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AndroidAppAccessControllerRestrictionsTest {

    private lateinit var bridge: RecordingDpcPolicyBridge
    private lateinit var fakeRepo: FakeSettingsRepository
    private lateinit var controller: AndroidAppAccessController

    private val chromePkg = "com.android.chrome"
    private val firefoxPkg = "org.mozilla.firefox"
    private val dialerPkg = "com.google.android.dialer"

    @Before
    fun setUp() {
        bridge = RecordingDpcPolicyBridge(isDeviceOwner = true)
        fakeRepo = FakeSettingsRepository()
        controller = AndroidAppAccessController(
            context = ApplicationProvider.getApplicationContext(),
            settingsRepository = fakeRepo,
            bridge = bridge,
            defaultDialerPackageProvider = { dialerPkg },
        )
    }

    @Test
    fun reconcileAppRestrictions_persistsWriteAheadBeforeCallingSetApplicationRestrictions() = runTest {
        var persistedAtIpcTime: Set<String> = emptySet()
        bridge.onBeforeSetRestrictions = { _, _ ->
            persistedAtIpcTime = kotlinx.coroutines.runBlocking {
                fakeRepo.getSettings().dpcRestrictedPackages
            }
        }

        val managed = controller.reconcileAppRestrictions(
            effectiveRestrictions = mapOf(
                chromePkg to mapOf("ForceGoogleSafeSearch" to ResolvedRestrictionValue.Bool(true)),
            ),
            defaultDialerPackage = dialerPkg,
        )

        assertThat(persistedAtIpcTime).containsExactly(chromePkg)
        assertThat(managed).containsExactly(chromePkg)
        assertThat(fakeRepo.getSettings().dpcRestrictedPackages).containsExactly(chromePkg)
    }

    @Test
    fun reconcileAppRestrictions_skipsRedundantIpcWhenOsReadBackMatchesAllFourTypes() = runTest {
        val restrictions = mapOf(
            chromePkg to mapOf(
                "safe_search" to ResolvedRestrictionValue.Bool(true),
                "max_tabs" to ResolvedRestrictionValue.IntVal(5),
                "homepage" to ResolvedRestrictionValue.Str("https://example.com"),
                "categories" to ResolvedRestrictionValue.StrArray(listOf("social", "video")),
            ),
        )

        controller.reconcileAppRestrictions(restrictions, dialerPkg)
        assertThat(bridge.setRestrictionsCalls).hasSize(1)

        val pushed = bridge.currentRestrictionsInOs[chromePkg]!!
        assertThat(pushed.getBoolean("safe_search")).isTrue()
        assertThat(pushed.getInt("max_tabs")).isEqualTo(5)
        assertThat(pushed.getString("homepage")).isEqualTo("https://example.com")
        assertThat(pushed.getStringArray("categories")).asList().containsExactly("social", "video").inOrder()

        // Second reconcile with identical values performs 0 setApplicationRestrictions IPC calls
        bridge.setRestrictionsCalls.clear()
        val secondManaged = controller.reconcileAppRestrictions(restrictions, dialerPkg)
        assertThat(secondManaged).containsExactly(chromePkg)
        assertThat(bridge.setRestrictionsCalls).isEmpty()

        // Changing array order triggers an update
        val updated = mapOf(
            chromePkg to mapOf(
                "safe_search" to ResolvedRestrictionValue.Bool(true),
                "max_tabs" to ResolvedRestrictionValue.IntVal(5),
                "homepage" to ResolvedRestrictionValue.Str("https://example.com"),
                "categories" to ResolvedRestrictionValue.StrArray(listOf("video", "social")),
            ),
        )
        controller.reconcileAppRestrictions(updated, dialerPkg)
        assertThat(bridge.setRestrictionsCalls).hasSize(1)
    }

    @Test
    fun reconcileAppRestrictions_recoversAndClearsStalePersistedPackageAfterCrash() = runTest {
        // Simulate prior process wrote restrictions + write-ahead dpcRestrictedPackages then died
        bridge.currentRestrictionsInOs[firefoxPkg] = Bundle().apply {
            putBoolean("safe_mode", true)
        }
        fakeRepo.updateDpcRestrictedPackages(setOf(firefoxPkg))

        val managed = controller.reconcileAppRestrictions(
            effectiveRestrictions = emptyMap(),
            defaultDialerPackage = dialerPkg,
        )

        assertThat(managed).isEmpty()
        assertThat(bridge.currentRestrictionsInOs).doesNotContainKey(firefoxPkg)
        assertThat(bridge.setRestrictionsCalls).hasSize(1)
        assertThat(bridge.setRestrictionsCalls.single().packageName).isEqualTo(firefoxPkg)
        assertThat(bridge.setRestrictionsCalls.single().bundle.isEmpty).isTrue()
        assertThat(fakeRepo.getSettings().dpcRestrictedPackages).isEmpty()
    }

    @Test
    fun reconcileAppRestrictions_retainsFailedClearInPersistedSetForRetry() = runTest {
        controller.reconcileAppRestrictions(
            effectiveRestrictions = mapOf(
                chromePkg to mapOf("ForceGoogleSafeSearch" to ResolvedRestrictionValue.Bool(true)),
            ),
            defaultDialerPackage = dialerPkg,
        )
        bridge.packagesRefusedToSetRestrictions = setOf(chromePkg)

        // Attempt to clear while OS temporarily refuses
        controller.reconcileAppRestrictions(emptyMap(), dialerPkg)
        assertThat(fakeRepo.getSettings().dpcRestrictedPackages).containsExactly(chromePkg)

        // Next pass succeeds and prunes persisted set
        bridge.packagesRefusedToSetRestrictions = emptySet()
        controller.reconcileAppRestrictions(emptyMap(), dialerPkg)
        assertThat(fakeRepo.getSettings().dpcRestrictedPackages).isEmpty()
        assertThat(bridge.currentRestrictionsInOs).doesNotContainKey(chromePkg)
    }

    @Test
    fun deactivateHardenedMode_clearsAllAppliedAndConfiguredRestrictionsAndPersistedSet() = runTest {
        fakeRepo.updateBaseProfile(
            BaseProfileSettings(
                appRestrictions = mapOf(
                    chromePkg to mapOf("ForceGoogleSafeSearch" to RestrictionValue.Bool(true)),
                ),
            ),
        )
        controller.reconcileAppRestrictions(
            effectiveRestrictions = mapOf(
                chromePkg to mapOf("ForceGoogleSafeSearch" to ResolvedRestrictionValue.Bool(true)),
            ),
            defaultDialerPackage = dialerPkg,
        )
        assertThat(bridge.currentRestrictionsInOs).containsKey(chromePkg)
        assertThat(fakeRepo.getSettings().dpcRestrictedPackages).containsExactly(chromePkg)

        assertThat(controller.deactivateHardenedMode()).isTrue()

        assertThat(bridge.currentRestrictionsInOs).isEmpty()
        assertThat(fakeRepo.getSettings().dpcRestrictedPackages).isEmpty()
    }

    @Test
    fun reconcileAppRestrictions_skipsUninstalledPackagesAndDenylistedKeys() = runTest {
        bridge.simulateUninstall(firefoxPkg)
        val managed = controller.reconcileAppRestrictions(
            effectiveRestrictions = mapOf(
                firefoxPkg to mapOf("safe" to ResolvedRestrictionValue.Bool(true)),
                chromePkg to mapOf(
                    "CloudManagementEnrollmentToken" to ResolvedRestrictionValue.Str("secret"),
                    "ForceGoogleSafeSearch" to ResolvedRestrictionValue.Bool(true),
                ),
            ),
            defaultDialerPackage = dialerPkg,
            settingsSnapshot = DryToastSettings(),
        )

        assertThat(managed).containsExactly(chromePkg)
        val chromeBundle = bridge.currentRestrictionsInOs[chromePkg]!!
        assertThat(chromeBundle.containsKey("CloudManagementEnrollmentToken")).isFalse()
        assertThat(chromeBundle.getBoolean("ForceGoogleSafeSearch")).isTrue()
    }

    @Test
    fun reconcileAppRestrictions_transientUpdateFailure_retainsTrackingSoSubsequentBreakGlassClearsOs() = runTest {
        // Reconcile 1: push initial restriction
        controller.reconcileAppRestrictions(
            effectiveRestrictions = mapOf(
                chromePkg to mapOf("ForceGoogleSafeSearch" to ResolvedRestrictionValue.Bool(true)),
            ),
            defaultDialerPackage = dialerPkg,
        )
        assertThat(bridge.currentRestrictionsInOs).containsKey(chromePkg)
        assertThat(fakeRepo.getSettings().dpcRestrictedPackages).containsExactly(chromePkg)

        // Reconcile 2: update fails transiently (OS still holds old restriction)
        bridge.packagesRefusedToSetRestrictions = setOf(chromePkg)
        val appliedOnFailure = controller.reconcileAppRestrictions(
            effectiveRestrictions = mapOf(
                chromePkg to mapOf(
                    "ForceGoogleSafeSearch" to ResolvedRestrictionValue.Bool(true),
                    "IncognitoModeAvailability" to ResolvedRestrictionValue.Str("1"),
                ),
            ),
            defaultDialerPackage = dialerPkg,
        )
        assertThat(appliedOnFailure).isEmpty()
        assertThat(fakeRepo.getSettings().dpcRestrictedPackages).containsExactly(chromePkg)

        // Reconcile 3 (Break-Glass / clear): must still clear Chrome's stuck OS restrictions
        bridge.packagesRefusedToSetRestrictions = emptySet()
        controller.reconcileAppRestrictions(
            effectiveRestrictions = emptyMap(),
            defaultDialerPackage = dialerPkg,
        )
        assertThat(bridge.currentRestrictionsInOs).isEmpty()
        assertThat(fakeRepo.getSettings().dpcRestrictedPackages).isEmpty()
    }

    @Test
    fun deactivateHardenedMode_executesBinderIpcOnInjectedIoDispatcher() = runTest {
        val ioThreads = mutableListOf<String>()
        val ioExecutor = java.util.concurrent.Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "drytoast-test-dpc-io")
        }
        try {
            val ioDispatcher = ioExecutor.asCoroutineDispatcher()
            val recordingBridge = RecordingDpcPolicyBridge(isDeviceOwner = true).apply {
                onBeforeSetRestrictions = { _, _ -> ioThreads.add(Thread.currentThread().name) }
            }
            val ioController = AndroidAppAccessController(
                context = androidx.test.core.app.ApplicationProvider.getApplicationContext(),
                settingsRepository = fakeRepo,
                bridge = recordingBridge,
                selfPackageName = "com.garan.drytoast",
                defaultDialerPackageProvider = { dialerPkg },
                ioDispatcher = ioDispatcher,
            )
            ioController.reconcileAppRestrictions(
                effectiveRestrictions = mapOf(
                    chromePkg to mapOf("ForceGoogleSafeSearch" to ResolvedRestrictionValue.Bool(true)),
                ),
                defaultDialerPackage = dialerPkg,
            )
            ioController.deactivateHardenedMode()
            assertThat(ioThreads).isNotEmpty()
            assertThat(ioThreads.all { it == "drytoast-test-dpc-io" }).isTrue()
        } finally {
            ioExecutor.shutdownNow()
        }
    }
}
