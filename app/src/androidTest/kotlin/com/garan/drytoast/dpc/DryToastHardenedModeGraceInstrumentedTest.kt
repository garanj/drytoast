package com.garan.drytoast.dpc

import android.app.AlarmManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.garan.drytoast.core.model.AppAssignment
import com.garan.drytoast.core.model.BaseProfileSettings
import com.garan.drytoast.schedule.AndroidScheduleAlarmScheduler
import com.garan.drytoast.ui.pollFresh
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Group 4 real-OS Hardened Mode (Device Owner) integration tests verifying Guarded session grace
 * leases across real `DevicePolicyManagerService` suspension, real `PowerManager` display sleep
 * (`ACTION_SCREEN_OFF`), real `AlarmManager` pocket expiry wakeups, and real keyguard unlock
 * (`ACTION_USER_PRESENT`).
 */
@RunWith(AndroidJUnit4::class)
class DryToastHardenedModeGraceInstrumentedTest {

    private lateinit var env: HardenedModeEmulatorTestSupport

    @Before
    fun setUp() {
        env = HardenedModeEmulatorTestSupport()
        env.setUpDeviceOwnerAndDummyApp()
    }

    @After
    fun tearDown() {
        env.tearDownDeviceOwnerAndDummyApp()
    }

    @Test
    fun realDeviceOwner_zeroMinuteImmediateGrace_launchesThenResuspendsImmediatelyOnRealScreenOff() {
        runBlocking {
            env.container.settingsRepository.updateBaseProfile(
                BaseProfileSettings(appAssignments = mapOf(env.dummyComponent to AppAssignment.Guarded())),
            )
            env.container.reconcileDpcFromSettings(syncAlarms = true)
        }
        assertThat(env.dpm.isPackageSuspended(env.adminComponent, env.dummyPackage)).isTrue()

        val granted = runBlocking {
            env.container.appAccessController.grantGuardedSession(
                component = env.dummyComponent,
                graceDurationMillis = 0L,
            )
        }
        assertThat(granted).isTrue()
        assertThat(env.dpm.isPackageSuspended(env.adminComponent, env.dummyPackage)).isFalse()

        val launchIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
            component = ComponentName(env.dummyPackage, env.dummyActivity)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        env.targetContext.startActivity(launchIntent)
        val dummyVisible = pollFresh(5_000L) {
            env.device.currentPackageName == env.dummyPackage
        }
        assertThat(dummyVisible).isTrue()

        // Put display to sleep well within the 5-second launch handover window ->
        // real OS ACTION_SCREEN_OFF expires the 0-min handover buffer and re-suspends immediately!
        env.device.sleep()
        val resuspendedOnSleep = pollFresh(5_000L) {
            !env.powerManager.isInteractive &&
                env.dpm.isPackageSuspended(env.adminComponent, env.dummyPackage)
        }
        assertThat(resuspendedOnSleep).isTrue()
    }

    @Test
    fun realDeviceOwner_timedGraceAcrossScreenSleep_resuspendsViaPocketAlarmAndUserPresentUnlock() {
        runBlocking {
            env.container.settingsRepository.updateBaseProfile(
                BaseProfileSettings(appAssignments = mapOf(env.dummyComponent to AppAssignment.Guarded())),
            )
            env.container.reconcileDpcFromSettings(syncAlarms = true)
        }
        assertThat(env.dpm.isPackageSuspended(env.adminComponent, env.dummyPackage)).isTrue()

        // --- Phase A: Real AlarmManager pocket expiry while screen stays OFF ---
        val grantedPhaseA = runBlocking {
            env.container.appAccessController.grantGuardedSession(
                component = env.dummyComponent,
                graceDurationMillis = 3_500L,
            )
        }
        assertThat(grantedPhaseA).isTrue()
        assertThat(env.dpm.isPackageSuspended(env.adminComponent, env.dummyPackage)).isFalse()

        env.container.lastBackgroundReconcileJobForTesting = null
        env.device.sleep()
        assertThat(pollFresh(3_000L) { !env.powerManager.isInteractive }).isTrue()
        runBlocking {
            pollFresh(2_000L) { env.container.lastBackgroundReconcileJobForTesting != null }
            env.container.lastBackgroundReconcileJobForTesting?.join()
        }

        // Mid-grace while screen is off: package MUST still be unsuspended
        assertThat(env.dpm.isPackageSuspended(env.adminComponent, env.dummyPackage)).isFalse()

        // Keep screen asleep past the deadline -> real AlarmManager wakes ScheduleAlarmReceiver
        // and re-suspends dummyPackage in the OS while the screen is still OFF!
        val resuspendedInPocket = pollFresh(10_000L) {
            env.dpm.isPackageSuspended(env.adminComponent, env.dummyPackage)
        }
        assertThat(resuspendedInPocket).isTrue()
        assertThat(env.powerManager.isInteractive).isFalse()

        // --- Phase B: Real ACTION_USER_PRESENT unlock safety net when alarm is deferred by Doze ---
        env.wakeAndUnlockDevice()
        val grantedPhaseB = runBlocking {
            env.container.appAccessController.grantGuardedSession(
                component = env.dummyComponent,
                graceDurationMillis = 30_000L,
            )
        }
        assertThat(grantedPhaseB).isTrue()
        assertThat(env.dpm.isPackageSuspended(env.adminComponent, env.dummyPackage)).isFalse()

        env.container.lastBackgroundReconcileJobForTesting = null
        env.device.sleep()
        assertThat(pollFresh(3_000L) { !env.powerManager.isInteractive }).isTrue()
        runBlocking {
            pollFresh(5_000L) { env.container.lastBackgroundReconcileJobForTesting != null }
            env.container.lastBackgroundReconcileJobForTesting?.join()
        }

        // Simulate Android Doze deferring an inexact alarm by cancelling the pending alarm intent
        // and advancing the clock past the 30-second lease deadline before unlocking
        cancelPendingScheduleAlarm()
        assertThat(env.dpm.isPackageSuspended(env.adminComponent, env.dummyPackage)).isFalse()
        env.container.nowEpochMillisOverrideForTesting = System.currentTimeMillis() + 60_000L

        env.wakeAndUnlockDevice()
        val resuspendedOnUnlock = pollFresh(5_000L) {
            env.dpm.isPackageSuspended(env.adminComponent, env.dummyPackage)
        }
        assertThat(resuspendedOnUnlock).isTrue()
    }

    private fun cancelPendingScheduleAlarm() {
        val alarmManager = env.targetContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        alarmManager.cancel(AndroidScheduleAlarmScheduler.createAlarmPendingIntent(env.targetContext))
    }
}
