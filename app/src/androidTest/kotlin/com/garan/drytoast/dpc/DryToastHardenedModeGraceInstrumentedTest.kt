package com.garan.drytoast.dpc

import android.app.AlarmManager
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.os.Process
import android.os.UserManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import com.garan.drytoast.DryToastAppContainer
import com.garan.drytoast.core.model.AppAssignment
import com.garan.drytoast.core.model.BaseProfileSettings
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.schedule.AndroidScheduleAlarmScheduler
import com.garan.drytoast.ui.pollFresh
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * End-to-end Hardened Mode (real Android OS Device Owner) integration tests verifying Guarded
 * session grace leases across real `DevicePolicyManagerService` suspension, real `PowerManager`
 * display sleep (`ACTION_SCREEN_OFF`), real `AlarmManager` pocket expiry wakeups, and real
 * keyguard unlock (`ACTION_USER_PRESENT`).
 */
@RunWith(AndroidJUnit4::class)
class DryToastHardenedModeGraceInstrumentedTest {

    private val dummyPackage = "com.garan.drytoast.fixtures.dummy"
    private val dummyActivity = "com.garan.drytoast.fixtures.dummy.DummyActivity"

    private lateinit var device: UiDevice
    private lateinit var targetContext: Context
    private lateinit var container: DryToastAppContainer
    private lateinit var dpm: DevicePolicyManager
    private lateinit var powerManager: PowerManager
    private lateinit var adminComponent: ComponentName
    private lateinit var dummyComponent: ComponentKey

    @Before
    fun setUp() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        device = UiDevice.getInstance(instrumentation)
        targetContext = instrumentation.targetContext
        container = DryToastAppContainer.from(targetContext)
        dpm = targetContext.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        powerManager = targetContext.getSystemService(Context.POWER_SERVICE) as PowerManager
        adminComponent = DryToastDeviceAdminReceiver.getComponentName(targetContext)

        val userManager = targetContext.getSystemService(Context.USER_SERVICE) as UserManager
        val userSerial = userManager.getSerialNumberForUser(Process.myUserHandle())
        dummyComponent = ComponentKey(
            packageName = dummyPackage,
            activityName = dummyActivity,
            userSerial = userSerial,
        )

        wakeAndUnlockDevice()

        device.executeShellCommand("settings put global package_verifier_enable 0")
        device.executeShellCommand("settings put global verifier_verify_adb_installs 0")
        device.executeShellCommand("settings put global package_verifier_user_consent -1")

        val installOutput = installBundledDummyApk()
        assertThat(installOutput).contains("Success")

        container.deviceOwnerOverrideForTesting = null
        container.nowEpochMillisOverrideForTesting = null
        container.clockOverrideForTesting = null
        container.screenInteractiveOverrideForTesting = null
        container.defaultLauncherOverrideForTesting = true

        runBlocking {
            if (dpm.isDeviceOwnerApp(targetContext.packageName)) {
                container.appAccessController.deactivateHardenedMode()
            }
            container.settingsRepository.setHasCompletedOnboarding(true)
            container.settingsRepository.updateBaseProfile(BaseProfileSettings())
            container.settingsRepository.updateCustomProfiles(emptyList())
        }

        val adminFlat = "${targetContext.packageName}/${DryToastDeviceAdminReceiver::class.java.name}"
        val dpmOut = device.executeShellCommand("dpm set-device-owner $adminFlat")
        assertWithMessage("Device Owner active after `dpm set-device-owner` ($dpmOut)")
            .that(dpm.isDeviceOwnerApp(targetContext.packageName))
            .isTrue()
        assertThat(container.appAccessController.isDeviceOwner()).isTrue()
    }

    @After
    fun tearDown() {
        runCatching { wakeAndUnlockDevice() }
        runBlocking {
            runCatching { container.appAccessController.deactivateHardenedMode() }
            runCatching {
                container.settingsRepository.updateBaseProfile(BaseProfileSettings())
                container.settingsRepository.updateCustomProfiles(emptyList())
                container.settingsRepository.updateDpcSuspendedPackages(emptySet())
            }
        }
        container.deviceOwnerOverrideForTesting = null
        container.nowEpochMillisOverrideForTesting = null
        container.clockOverrideForTesting = null
        container.screenInteractiveOverrideForTesting = null

        val adminCleared = pollFresh(5_000L) {
            !dpm.isDeviceOwnerApp(targetContext.packageName) && !dpm.isAdminActive(adminComponent)
        }
        if (!adminCleared && dpm.isAdminActive(adminComponent)) {
            val adminFlat = "${targetContext.packageName}/${DryToastDeviceAdminReceiver::class.java.name}"
            device.executeShellCommand("dpm remove-active-admin $adminFlat")
            pollFresh(5_000L) { !dpm.isAdminActive(adminComponent) }
        }
        assertThat(dpm.isDeviceOwnerApp(targetContext.packageName)).isFalse()
        assertThat(dpm.isAdminActive(adminComponent)).isFalse()

        device.executeShellCommand("pm uninstall $dummyPackage")
        device.pressHome()
    }

    @Test
    fun realDeviceOwner_zeroMinuteImmediateGrace_launchesThenResuspendsImmediatelyOnRealScreenOff() {
        // 1. Configure dummy fixture app as Guarded -> real OS suspends it at rest
        runBlocking {
            container.settingsRepository.updateBaseProfile(
                BaseProfileSettings(appAssignments = mapOf(dummyComponent to AppAssignment.Guarded())),
            )
            container.reconcileDpcFromSettings(syncAlarms = true)
        }
        assertThat(dpm.isPackageSuspended(adminComponent, dummyPackage)).isTrue()

        // 2. Grant 0-minute ("Immediate") Guarded session -> real OS unsuspends it and allows launch
        val granted = runBlocking {
            container.appAccessController.grantGuardedSession(
                component = dummyComponent,
                graceDurationMillis = 0L,
            )
        }
        assertThat(granted).isTrue()
        assertThat(dpm.isPackageSuspended(adminComponent, dummyPackage)).isFalse()

        val launchIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
            component = ComponentName(dummyPackage, dummyActivity)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        targetContext.startActivity(launchIntent)
        val dummyVisible = pollFresh(5_000L) {
            device.currentPackageName == dummyPackage
        }
        assertThat(dummyVisible).isTrue()

        // 3. Put display to sleep well within the 5-second launch handover window ->
        //    real OS ACTION_SCREEN_OFF expires the 0-min handover buffer and re-suspends immediately!
        device.sleep()
        val resuspendedOnSleep = pollFresh(5_000L) {
            !powerManager.isInteractive && dpm.isPackageSuspended(adminComponent, dummyPackage)
        }
        assertThat(resuspendedOnSleep).isTrue()
    }

    @Test
    fun realDeviceOwner_timedGraceAcrossScreenSleep_resuspendsViaPocketAlarmAndUserPresentUnlock() {
        runBlocking {
            container.settingsRepository.updateBaseProfile(
                BaseProfileSettings(appAssignments = mapOf(dummyComponent to AppAssignment.Guarded())),
            )
            container.reconcileDpcFromSettings(syncAlarms = true)
        }
        assertThat(dpm.isPackageSuspended(adminComponent, dummyPackage)).isTrue()

        // --- Phase A: Real AlarmManager pocket expiry while screen stays OFF ---
        val grantedPhaseA = runBlocking {
            container.appAccessController.grantGuardedSession(
                component = dummyComponent,
                graceDurationMillis = 3_500L,
            )
        }
        assertThat(grantedPhaseA).isTrue()
        assertThat(dpm.isPackageSuspended(adminComponent, dummyPackage)).isFalse()

        // Lock screen ~0.5s into the 3.5s grace window
        container.lastBackgroundReconcileJobForTesting = null
        device.sleep()
        assertThat(pollFresh(3_000L) { !powerManager.isInteractive }).isTrue()
        runBlocking {
            pollFresh(2_000L) { container.lastBackgroundReconcileJobForTesting != null }
            container.lastBackgroundReconcileJobForTesting?.join()
        }

        // Mid-grace while screen is off: package MUST still be unsuspended
        assertThat(dpm.isPackageSuspended(adminComponent, dummyPackage)).isFalse()

        // Keep screen asleep past the 3.5s deadline -> real AlarmManager wakes ScheduleAlarmReceiver
        // and re-suspends dummyPackage in the OS while the screen is still OFF!
        val resuspendedInPocket = pollFresh(10_000L) {
            dpm.isPackageSuspended(adminComponent, dummyPackage)
        }
        assertThat(resuspendedInPocket).isTrue()
        assertThat(powerManager.isInteractive).isFalse()

        // --- Phase B: Real ACTION_USER_PRESENT unlock safety net when alarm is deferred by Doze ---
        wakeAndUnlockDevice()
        val grantedPhaseB = runBlocking {
            container.appAccessController.grantGuardedSession(
                component = dummyComponent,
                graceDurationMillis = 30_000L,
            )
        }
        assertThat(grantedPhaseB).isTrue()
        assertThat(dpm.isPackageSuspended(adminComponent, dummyPackage)).isFalse()

        container.lastBackgroundReconcileJobForTesting = null
        device.sleep()
        assertThat(pollFresh(3_000L) { !powerManager.isInteractive }).isTrue()
        runBlocking {
            pollFresh(5_000L) { container.lastBackgroundReconcileJobForTesting != null }
            container.lastBackgroundReconcileJobForTesting?.join()
        }

        // Simulate Android Doze deferring an inexact alarm by cancelling the pending alarm intent
        // and advancing the clock past the 30-second lease deadline before unlocking
        cancelPendingScheduleAlarm()
        assertThat(dpm.isPackageSuspended(adminComponent, dummyPackage)).isFalse()
        container.nowEpochMillisOverrideForTesting = System.currentTimeMillis() + 60_000L

        // Wake & dismiss keyguard -> real OS broadcasts ACTION_USER_PRESENT -> immediately re-suspends!
        wakeAndUnlockDevice()
        val resuspendedOnUnlock = pollFresh(5_000L) {
            dpm.isPackageSuspended(adminComponent, dummyPackage)
        }
        assertThat(resuspendedOnUnlock).isTrue()
    }

    private fun wakeAndUnlockDevice() {
        device.wakeUp()
        device.executeShellCommand("wm dismiss-keyguard")
        pollFresh(3_000L) { powerManager.isInteractive }
    }

    private fun cancelPendingScheduleAlarm() {
        val alarmManager = targetContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        alarmManager.cancel(AndroidScheduleAlarmScheduler.createAlarmPendingIntent(targetContext))
    }

    private fun installBundledDummyApk(): String {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val apkBytes = instrumentation.context.assets.open("dummy-app.apk").use { it.readBytes() }
        val uiAutomation = instrumentation.uiAutomation
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pfd = uiAutomation.executeShellCommandRwe("pm install -t -r -d -g -S ${apkBytes.size}")
            val stdout = ParcelFileDescriptor.AutoCloseInputStream(pfd[0])
            val stdin = ParcelFileDescriptor.AutoCloseOutputStream(pfd[1])
            val stderr = ParcelFileDescriptor.AutoCloseInputStream(pfd[2])
            val writer = Thread {
                stdin.use { it.write(apkBytes) }
            }
            writer.start()
            val outText = stdout.bufferedReader().use { it.readText() }
            val errText = stderr.bufferedReader().use { it.readText() }
            writer.join()
            return if (outText.isNotBlank()) outText else errText
        }
        return device.executeShellCommand("pm install -t -r -d -g /data/local/tmp/dummy-app.apk")
    }
}
