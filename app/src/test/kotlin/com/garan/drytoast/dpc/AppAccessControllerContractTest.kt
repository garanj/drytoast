package com.garan.drytoast.dpc

import androidx.test.core.app.ApplicationProvider
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.ResolvedRestrictionValue
import com.garan.drytoast.core.port.AppAccessController
import com.garan.drytoast.ui.settings.FakeSettingsRepository
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Shared contract test executed against both [FakeAppAccessController] and
 * [AndroidAppAccessController] to guarantee parity on Device Owner gating, Universal Dialer
 * protection, Guarded session lease lifecycles, package cache invalidation, and deactivation.
 */
@OptIn(ExperimentalCoroutinesApi::class)
abstract class AppAccessControllerContractTest {

    protected var nowEpochMillis: Long = 10_000_000L

    protected val dialerKey = ComponentKey("com.google.android.dialer", "DialtactsActivity")
    protected val selfKey = ComponentKey("com.garan.drytoast", "com.garan.drytoast.MainActivity")
    protected val instagramKey = ComponentKey("com.instagram.android", "MainActivity")
    protected val redditKey = ComponentKey("com.reddit.frontpage", "MainActivity")
    protected val systemSettingsKey = ComponentKey("com.android.settings", "Settings")

    protected abstract fun createController(initialDeviceOwner: Boolean): AppAccessController

    @Test
    fun nonDeviceOwner_isNoOpForReconcileGrantAndDeactivate() = runTest {
        val controller = createController(initialDeviceOwner = false)

        assertThat(controller.isDeviceOwner()).isFalse()
        assertThat(controller.isDeviceOwnerFlow.value).isFalse()
        assertThat(controller.enforceHardenedSelfProtection()).isFalse()
        assertThat(
            controller.reconcileBlockedPackages(
                blockedComponents = setOf(instagramKey),
                defaultDialerPackage = dialerKey.packageName,
                guardedComponents = setOf(redditKey),
            ),
        ).isEmpty()
        assertThat(controller.grantGuardedSession(redditKey, 60_000L, dialerKey.packageName)).isFalse()
        assertThat(controller.earliestActiveGuardedLeaseExpiryMillis()).isNull()
        assertThat(controller.deactivateHardenedMode()).isFalse()
    }

    @Test
    fun deviceOwner_reconcileProtectsDialerSelfAndSystemPackages_andSuspendsBlockedAndRestingGuarded() = runTest {
        val controller = createController(initialDeviceOwner = true)

        assertThat(controller.isDeviceOwner()).isTrue()
        assertThat(controller.isDeviceOwnerFlow.value).isTrue()

        val suspended = controller.reconcileBlockedPackages(
            blockedComponents = setOf(instagramKey, dialerKey, selfKey, systemSettingsKey),
            defaultDialerPackage = dialerKey.packageName,
            guardedComponents = setOf(redditKey),
        )

        assertThat(suspended).containsExactly(instagramKey.packageName, redditKey.packageName)
        assertThat(suspended).doesNotContain(dialerKey.packageName)
        assertThat(suspended).doesNotContain(selfKey.packageName)
        assertThat(suspended).doesNotContain(systemSettingsKey.packageName)
    }

    @Test
    fun deviceOwner_guardedLeaseExemptsFromSuspensionUntilExpiryOrImmediateHandoverExpire() = runTest {
        val controller = createController(initialDeviceOwner = true)

        // Initially guarded app is suspended at rest
        val initial = controller.reconcileBlockedPackages(
            blockedComponents = emptySet(),
            defaultDialerPackage = dialerKey.packageName,
            guardedComponents = setOf(redditKey),
        )
        assertThat(initial).containsExactly(redditKey.packageName)

        // Grant a 5-minute lease -> unsuspended and excluded from reconcile while active
        assertThat(controller.grantGuardedSession(redditKey, 300_000L, dialerKey.packageName)).isTrue()
        assertThat(controller.earliestActiveGuardedLeaseExpiryMillis()).isEqualTo(nowEpochMillis + 300_000L)

        val duringLease = controller.reconcileBlockedPackages(
            blockedComponents = emptySet(),
            defaultDialerPackage = dialerKey.packageName,
            guardedComponents = setOf(redditKey),
        )
        assertThat(duringLease).isEmpty()

        // Explicit > 0 min grace lease survives expireImmediateGuardedLeases()
        assertThat(controller.expireImmediateGuardedLeases()).isFalse()

        // Advance past expiry -> re-suspended on next reconcile
        nowEpochMillis += 300_001L
        val afterExpiry = controller.reconcileBlockedPackages(
            blockedComponents = emptySet(),
            defaultDialerPackage = dialerKey.packageName,
            guardedComponents = setOf(redditKey),
        )
        assertThat(afterExpiry).containsExactly(redditKey.packageName)
        assertThat(controller.earliestActiveGuardedLeaseExpiryMillis()).isNull()

        // Immediate (0 min) handover lease IS expired by expireImmediateGuardedLeases()
        assertThat(controller.grantGuardedSession(redditKey, 0L, dialerKey.packageName)).isTrue()
        assertThat(controller.expireImmediateGuardedLeases()).isTrue()
        val afterImmediateExpire = controller.reconcileBlockedPackages(
            blockedComponents = emptySet(),
            defaultDialerPackage = dialerKey.packageName,
            guardedComponents = setOf(redditKey),
        )
        assertThat(afterImmediateExpire).containsExactly(redditKey.packageName)
    }

    @Test
    fun deviceOwner_invalidatePackageCacheWithRemovedPackageRevokesGuardedLease() = runTest {
        val controller = createController(initialDeviceOwner = true)

        assertThat(controller.grantGuardedSession(redditKey, 300_000L, dialerKey.packageName)).isTrue()
        assertThat(controller.earliestActiveGuardedLeaseExpiryMillis()).isNotNull()

        controller.invalidatePackageCache(removedPackageName = redditKey.packageName)
        val afterReconcile = controller.reconcileBlockedPackages(
            blockedComponents = emptySet(),
            defaultDialerPackage = dialerKey.packageName,
            guardedComponents = setOf(redditKey),
        )
        assertThat(afterReconcile).containsExactly(redditKey.packageName)
        assertThat(controller.earliestActiveGuardedLeaseExpiryMillis()).isNull()
    }

    @Test
    fun deviceOwner_deactivateHardenedModeClearsStateAndReleasesDeviceOwner() = runTest {
        val controller = createController(initialDeviceOwner = true)

        controller.reconcileBlockedPackages(
            blockedComponents = setOf(instagramKey),
            defaultDialerPackage = dialerKey.packageName,
            guardedComponents = setOf(redditKey),
        )
        assertThat(controller.deactivateHardenedMode()).isTrue()
        assertThat(controller.isDeviceOwner()).isFalse()
        assertThat(controller.isDeviceOwnerFlow.value).isFalse()
    }

    @Test
    fun reconcileAppRestrictions_enforcesDeviceOwnerGuard_denylistAndDialerSafety_andDeactivationClear() = runTest {
        val dialerPkg = "com.google.android.dialer"
        val nonDo = createController(initialDeviceOwner = false)
        assertThat(
            nonDo.reconcileAppRestrictions(
                effectiveRestrictions = mapOf(
                    "com.android.chrome" to mapOf("ForceGoogleSafeSearch" to ResolvedRestrictionValue.Bool(true)),
                ),
                defaultDialerPackage = dialerPkg,
            ),
        ).isEmpty()

        val controller = createController(initialDeviceOwner = true)
        val managed = controller.reconcileAppRestrictions(
            effectiveRestrictions = mapOf(
                "com.android.chrome" to mapOf(
                    "ForceGoogleSafeSearch" to ResolvedRestrictionValue.Bool(true),
                    "CloudManagementEnrollmentToken" to ResolvedRestrictionValue.Str("blocked-key"),
                ),
                dialerPkg to mapOf("safe" to ResolvedRestrictionValue.Bool(true)),
                "com.android.settings" to mapOf("safe" to ResolvedRestrictionValue.Bool(true)),
                "com.garan.drytoast" to mapOf("safe" to ResolvedRestrictionValue.Bool(true)),
            ),
            defaultDialerPackage = dialerPkg,
        )
        assertThat(managed).containsExactly("com.android.chrome")

        // Empty effectiveRestrictions clears all managed packages
        val afterClear = controller.reconcileAppRestrictions(
            effectiveRestrictions = emptyMap(),
            defaultDialerPackage = dialerPkg,
        )
        assertThat(afterClear).isEmpty()

        // Re-apply and verify deactivateHardenedMode clears Device Owner state cleanly
        assertThat(
            controller.reconcileAppRestrictions(
                effectiveRestrictions = mapOf(
                    "com.android.chrome" to mapOf("ForceGoogleSafeSearch" to ResolvedRestrictionValue.Bool(true)),
                ),
                defaultDialerPackage = dialerPkg,
            ),
        ).containsExactly("com.android.chrome")
        assertThat(controller.deactivateHardenedMode()).isTrue()
        assertThat(controller.isDeviceOwner()).isFalse()
    }
}

class FakeAppAccessControllerContractTest : AppAccessControllerContractTest() {
    override fun createController(initialDeviceOwner: Boolean): AppAccessController = FakeAppAccessController(
        initialDeviceOwner = initialDeviceOwner,
        nowEpochMillisProvider = { nowEpochMillis },
    )
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AndroidAppAccessControllerContractTest : AppAccessControllerContractTest() {
    override fun createController(initialDeviceOwner: Boolean): AppAccessController = AndroidAppAccessController(
        context = ApplicationProvider.getApplicationContext(),
        settingsRepository = FakeSettingsRepository(),
        bridge = RecordingDpcPolicyBridge(isDeviceOwner = initialDeviceOwner),
        nowEpochMillisProvider = { nowEpochMillis },
    )
}
