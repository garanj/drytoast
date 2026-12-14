package com.garan.drytoast.dpc

import android.app.AlarmManager
import android.app.Application
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import com.garan.drytoast.DryToastAppContainer
import com.garan.drytoast.core.model.AppAssignment
import com.garan.drytoast.core.model.BaseProfileSettings
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.schedule.ScheduleAlarmReceiver
import com.garan.drytoast.ui.search.SearchViewModel
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AndroidAppAccessControllerGraceLifecycleTest {

    private lateinit var context: Application
    private lateinit var container: DryToastAppContainer
    private lateinit var dpm: DevicePolicyManager
    private lateinit var alarmManager: AlarmManager
    private val instagramKey = ComponentKey("com.instagram.android", "com.instagram.android.MainActivity")

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        container = DryToastAppContainer.from(context)
        dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

        val shadowPm = shadowOf(context.packageManager)
        shadowPm.installPackage(
            PackageInfo().apply {
                packageName = instagramKey.packageName
                applicationInfo = ApplicationInfo().apply {
                    packageName = instagramKey.packageName
                }
            },
        )

        val adminComponent = DryToastDeviceAdminReceiver.getComponentName(context)
        shadowOf(dpm).setDeviceOwner(adminComponent)
        container.exactAlarmOverrideForTesting = true
        container.nowEpochMillisOverrideForTesting = 1_000_000L
    }

    @After
    fun tearDown() = runTest {
        container.appAccessController.deactivateHardenedMode()
        shadowOf(dpm).setDeviceOwner(null)
        container.nowEpochMillisOverrideForTesting = null
        container.exactAlarmOverrideForTesting = null
        container.clockOverrideForTesting = null
        container.screenInteractiveOverrideForTesting = null
        container.antiMetricsRepository.onUnlock(2_000_000L)
        container.lastBackgroundReconcileJobForTesting?.join()
        container.settingsRepository.updateBaseProfile(BaseProfileSettings())
        container.settingsRepository.updateCustomProfiles(emptyList())
    }

    @Test
    fun immediateZeroMinuteGrace_screenOffWithinTwoSeconds_immediatelyResuspendsGuardedApp() = runTest {
        val admin = DryToastDeviceAdminReceiver.getComponentName(context)
        container.settingsRepository.updateBaseProfile(
            BaseProfileSettings(appAssignments = mapOf(instagramKey to AppAssignment.Guarded())),
        )
        container.reconcileDpcFromSettings()
        assertThat(dpm.isPackageSuspended(admin, instagramKey.packageName)).isTrue()

        // 1. Grant 0-minute ("Immediate") Guarded session at t = 1_000_000ms
        val granted = container.appAccessController.grantGuardedSession(
            component = instagramKey,
            graceDurationMillis = 0L,
        )
        assertThat(granted).isTrue()
        assertThat(dpm.isPackageSuspended(admin, instagramKey.packageName)).isFalse()

        // 2. Concurrent settings/UI reconcile during launch (t + 50ms) does NOT prematurely re-suspend
        container.nowEpochMillisOverrideForTesting = 1_000_050L
        container.reconcileDpcFromSettings()
        assertThat(dpm.isPackageSuspended(admin, instagramKey.packageName)).isFalse()

        // 3. User locks screen 2 seconds later (t + 2_000ms < 5_000ms handover buffer) -> MUST re-suspend!
        container.nowEpochMillisOverrideForTesting = 1_002_000L
        container.antiMetricsRepository.onScreenOff(1_002_000L)
        container.lastBackgroundReconcileJobForTesting?.join()

        assertThat(dpm.isPackageSuspended(admin, instagramKey.packageName)).isTrue()
    }

    @Test
    fun immediateZeroMinuteGrace_returningHomeWithinTwoSeconds_immediatelyResuspendsGuardedApp() = runTest {
        val admin = DryToastDeviceAdminReceiver.getComponentName(context)
        val vmStore = ViewModelStore()
        try {
            container.settingsRepository.updateBaseProfile(
                BaseProfileSettings(appAssignments = mapOf(instagramKey to AppAssignment.Guarded())),
            )
            val testDispatcher = UnconfinedTestDispatcher(testScheduler)
            val vm = SearchViewModel(
                packageIndexSource = container.packageIndexSource,
                settingsRepository = container.settingsRepository,
                appAccessController = container.appAccessController,
                runtimeCoordinator = container.profileRuntimeCoordinator,
                ioDispatcher = testDispatcher,
            )
            vmStore.put("search", vm)

            container.reconcileDpcFromSettings()
            assertThat(dpm.isPackageSuspended(admin, instagramKey.packageName)).isTrue()

            // Grant 0-minute ("Immediate") Guarded session, then return Home 1.5s later (< 5s handover buffer)
            assertThat(
                container.appAccessController.grantGuardedSession(
                    component = instagramKey,
                    graceDurationMillis = 0L,
                ),
            ).isTrue()
            assertThat(dpm.isPackageSuspended(admin, instagramKey.packageName)).isFalse()

            container.nowEpochMillisOverrideForTesting = 1_001_500L
            vm.onReturnedHomeFromExternalApp().join()

            assertThat(dpm.isPackageSuspended(admin, instagramKey.packageName)).isTrue()
        } finally {
            vmStore.clear()
        }
    }

    @Test
    fun fiveMinuteGrace_whileScreenRemainsOn_neverSchedulesForegroundKillAlarm() = runTest {
        val admin = DryToastDeviceAdminReceiver.getComponentName(context)
        shadowOf(alarmManager).scheduledAlarms.clear()
        container.settingsRepository.updateBaseProfile(
            BaseProfileSettings(appAssignments = mapOf(instagramKey to AppAssignment.Guarded())),
        )
        container.reconcileDpcFromSettings(syncAlarms = true)
        assertThat(shadowOf(alarmManager).scheduledAlarms).isEmpty()

        // Grant 5-minute lease while screen is interactive -> NO alarm scheduled to kill foreground app
        assertThat(
            container.appAccessController.grantGuardedSession(
                component = instagramKey,
                graceDurationMillis = 5 * 60_000L,
            ),
        ).isTrue()
        container.reconcileDpcFromSettings(syncAlarms = true)

        assertThat(dpm.isPackageSuspended(admin, instagramKey.packageName)).isFalse()
        assertThat(shadowOf(alarmManager).scheduledAlarms).isEmpty()
    }

    @Test
    fun fiveMinuteGrace_screenOffMidGrace_schedulesPocketExpiryAlarmAndCancelsIfUnlockedEarly() = runTest {
        val admin = DryToastDeviceAdminReceiver.getComponentName(context)
        shadowOf(alarmManager).scheduledAlarms.clear()
        container.settingsRepository.updateBaseProfile(
            BaseProfileSettings(appAssignments = mapOf(instagramKey to AppAssignment.Guarded())),
        )
        container.reconcileDpcFromSettings(syncAlarms = true)

        // 1. Grant 5-minute lease at t = 1_000_000ms (expires at 1_300_000ms)
        val leaseExpiryMillis = 1_000_000L + 5 * 60_000L
        assertThat(
            container.appAccessController.grantGuardedSession(
                component = instagramKey,
                graceDurationMillis = 5 * 60_000L,
            ),
        ).isTrue()

        // 2. Lock screen at t + 2 min (1_120_000ms) -> stays unsuspended AND schedules alarm for 1_300_000ms
        container.nowEpochMillisOverrideForTesting = 1_120_000L
        container.antiMetricsRepository.onScreenOff(1_120_000L)
        container.lastBackgroundReconcileJobForTesting?.join()

        assertThat(dpm.isPackageSuspended(admin, instagramKey.packageName)).isFalse()
        assertThat(shadowOf(alarmManager).scheduledAlarms).hasSize(1)
        assertThat(shadowOf(alarmManager).scheduledAlarms.single().triggerAtMs).isEqualTo(leaseExpiryMillis)

        // 3. Unlock screen early at t + 2.5 min (1_150_000ms < 1_300_000ms) -> stays unsuspended & cancels alarm!
        container.nowEpochMillisOverrideForTesting = 1_150_000L
        container.antiMetricsRepository.onUnlock(1_150_000L)
        container.lastBackgroundReconcileJobForTesting?.join()

        assertThat(dpm.isPackageSuspended(admin, instagramKey.packageName)).isFalse()
        assertThat(shadowOf(alarmManager).scheduledAlarms).isEmpty()

        // 4. Lock screen again at t + 3 min (1_180_000ms) -> re-arms alarm for 1_300_000ms;
        //    when alarm fires at 1_300_000ms while screen is still off, Instagram is re-suspended in pocket!
        container.nowEpochMillisOverrideForTesting = 1_180_000L
        container.antiMetricsRepository.onScreenOff(1_180_000L)
        container.lastBackgroundReconcileJobForTesting?.join()
        assertThat(shadowOf(alarmManager).scheduledAlarms.single().triggerAtMs).isEqualTo(leaseExpiryMillis)

        container.nowEpochMillisOverrideForTesting = leaseExpiryMillis
        container.lastBackgroundReconcileJobForTesting = null
        ScheduleAlarmReceiver().onReceive(
            context,
            Intent("com.garan.drytoast.action.SCHEDULE_TRANSITION_ALARM"),
        )
        container.lastBackgroundReconcileJobForTesting?.join()

        assertThat(dpm.isPackageSuspended(admin, instagramKey.packageName)).isTrue()
    }

    @Test
    fun fiveMinuteGrace_unlockHoursAfterLeaseExpiredWhileLocked_resuspendsImmediatelyOnUserPresent() = runTest {
        val admin = DryToastDeviceAdminReceiver.getComponentName(context)
        container.settingsRepository.updateBaseProfile(
            BaseProfileSettings(appAssignments = mapOf(instagramKey to AppAssignment.Guarded())),
        )
        container.reconcileDpcFromSettings()

        // 1. Grant 5-minute lease at t = 1_000_000ms, lock screen at t + 2 min (1_120_000ms)
        assertThat(
            container.appAccessController.grantGuardedSession(
                component = instagramKey,
                graceDurationMillis = 5 * 60_000L,
            ),
        ).isTrue()
        container.nowEpochMillisOverrideForTesting = 1_120_000L
        container.lastBackgroundReconcileJobForTesting = null
        container.antiMetricsRepository.onScreenOff(1_120_000L)
        container.lastBackgroundReconcileJobForTesting?.join()
        assertThat(dpm.isPackageSuspended(admin, instagramKey.packageName)).isFalse()

        // 2. Simulate Doze deferring any inexact alarm; 2 hours later user unlocks phone directly into app!
        val twoHoursLater = 1_000_000L + 120 * 60_000L
        container.nowEpochMillisOverrideForTesting = twoHoursLater
        container.lastBackgroundReconcileJobForTesting = null
        container.antiMetricsRepository.onUnlock(twoHoursLater)
        container.lastBackgroundReconcileJobForTesting?.join()

        assertThat(dpm.isPackageSuspended(admin, instagramKey.packageName)).isTrue()
    }

    @Test
    fun deactivateHardenedMode_removesActiveDeviceAdminSoAppCanBeUninstalled() = runTest {
        val admin = DryToastDeviceAdminReceiver.getComponentName(context)
        assertThat(dpm.isAdminActive(admin)).isTrue()

        val deactivated = container.appAccessController.deactivateHardenedMode()

        assertThat(deactivated).isTrue()
        assertThat(dpm.isAdminActive(admin)).isFalse()
    }

    @Test
    fun fiveMinuteGrace_screenOffThenNonKeyguardScreenOnWake_cancelsPocketAlarmAndNeverSchedulesForegroundKillAlarm() =
        runTest {
            val keyguardManager = context.getSystemService(Context.KEYGUARD_SERVICE) as android.app.KeyguardManager
            shadowOf(keyguardManager).setKeyguardLocked(false)
            shadowOf(alarmManager).scheduledAlarms.clear()

            container.settingsRepository.updateBaseProfile(
                BaseProfileSettings(appAssignments = mapOf(instagramKey to AppAssignment.Guarded())),
            )
            container.reconcileDpcFromSettings(syncAlarms = true)

            // 1. Grant 5-minute lease at t = 1_000_000ms, then screen times out (keyguard NOT yet locked!)
            assertThat(
                container.appAccessController.grantGuardedSession(
                    component = instagramKey,
                    graceDurationMillis = 5 * 60_000L,
                ),
            ).isTrue()
            container.nowEpochMillisOverrideForTesting = 1_002_000L
            container.lastBackgroundReconcileJobForTesting = null
            container.antiMetricsRepository.onScreenOff(1_002_000L)
            container.lastBackgroundReconcileJobForTesting?.join()
            assertThat(shadowOf(alarmManager).scheduledAlarms).hasSize(1)

            // 2. Within 3s (before Android's 5s lock-after-timeout), user wakes display -> ACTION_SCREEN_ON
            //    fires WITHOUT ACTION_USER_PRESENT because keyguard was never engaged!
            container.nowEpochMillisOverrideForTesting = 1_005_000L
            container.lastBackgroundReconcileJobForTesting = null
            context.sendBroadcast(Intent(Intent.ACTION_SCREEN_ON))
            shadowOf(android.os.Looper.getMainLooper()).idle()
            container.lastBackgroundReconcileJobForTesting?.join()

            // Pocket-expiry alarm MUST be cancelled immediately and subsequent reconciles must NOT re-arm it!
            assertThat(shadowOf(alarmManager).scheduledAlarms).isEmpty()
            container.reconcileDpcFromSettings(syncAlarms = true)
            assertThat(shadowOf(alarmManager).scheduledAlarms).isEmpty()
        }
}
