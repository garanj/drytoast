package com.garan.drytoast.dpc

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.os.Process
import android.os.UserManager
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import com.garan.drytoast.DryToastAppContainer
import com.garan.drytoast.core.model.BaseProfileSettings
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.GeneralSettings
import com.garan.drytoast.core.model.StagedSettingsSnapshot
import com.garan.drytoast.ui.pollFresh
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import kotlinx.coroutines.runBlocking

/**
 * Shared real-OS Device Owner test fixture for Hardened Mode emulator integration suites.
 *
 * Provisions Dry Toast as a genuine Android OS Device Owner via `dpm set-device-owner`,
 * installs the bundled `com.garan.drytoast.fixtures.dummy` target APK from `androidTest` assets,
 * and guarantees complete Device Owner + Active Admin + DataStore cleanup in `tearDown()` so
 * downstream test classes and `test-emulator-smoke.sh` (`adb uninstall`) always start clean.
 */
internal class HardenedModeEmulatorTestSupport {

    val dummyPackage: String = "com.garan.drytoast.fixtures.dummy"
    val dummyActivity: String = "com.garan.drytoast.fixtures.dummy.DummyActivity"

    val instrumentation = InstrumentationRegistry.getInstrumentation()
    val device: UiDevice = UiDevice.getInstance(instrumentation)
    val targetContext: Context = instrumentation.targetContext
    val container: DryToastAppContainer = DryToastAppContainer.from(targetContext)
    val dpm: DevicePolicyManager =
        targetContext.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
    val userManager: UserManager =
        targetContext.getSystemService(Context.USER_SERVICE) as UserManager
    val powerManager: PowerManager =
        targetContext.getSystemService(Context.POWER_SERVICE) as PowerManager
    val adminComponent: ComponentName = DryToastDeviceAdminReceiver.getComponentName(targetContext)
    val ownerUserSerial: Long = userManager.getSerialNumberForUser(Process.myUserHandle())
    val dummyComponent: ComponentKey = ComponentKey(
        packageName = dummyPackage,
        activityName = dummyActivity,
        userSerial = ownerUserSerial,
    )

    fun setUpDeviceOwnerAndDummyApp() {
        wakeAndUnlockDevice()

        device.executeShellCommand("settings put global package_verifier_enable 0")
        device.executeShellCommand("settings put global verifier_verify_adb_installs 0")
        device.executeShellCommand("settings put global package_verifier_user_consent -1")

        val installOutput = installBundledDummyApk()
        assertThat(installOutput).contains("Success")

        resetContainerOverrides()
        container.defaultLauncherOverrideForTesting = true

        runBlocking {
            if (dpm.isDeviceOwnerApp(targetContext.packageName) || dpm.isAdminActive(adminComponent)) {
                container.appAccessController.deactivateHardenedMode()
            }
            resetRepositoryState()
        }
        waitForDeviceOwnerAndAdminCleared()

        val adminFlat = "${targetContext.packageName}/${DryToastDeviceAdminReceiver::class.java.name}"
        val dpmOut = device.executeShellCommand("dpm set-device-owner $adminFlat")
        assertWithMessage("Device Owner active after `dpm set-device-owner` ($dpmOut)")
            .that(dpm.isDeviceOwnerApp(targetContext.packageName))
            .isTrue()
        assertThat(container.appAccessController.isDeviceOwner()).isTrue()
    }

    fun tearDownDeviceOwnerAndDummyApp() {
        runCatching { wakeAndUnlockDevice() }
        runBlocking {
            runCatching { container.appAccessController.deactivateHardenedMode() }
            runCatching { resetRepositoryState() }
        }
        resetContainerOverrides()
        waitForDeviceOwnerAndAdminCleared()

        assertThat(dpm.isDeviceOwnerApp(targetContext.packageName)).isFalse()
        assertThat(dpm.isAdminActive(adminComponent)).isFalse()

        device.executeShellCommand("pm uninstall $dummyPackage")
        device.executeShellCommand("am wait-for-broadcast-idle")
        device.pressHome()
    }

    fun wakeAndUnlockDevice() {
        device.wakeUp()
        device.executeShellCommand("wm dismiss-keyguard")
        pollFresh(3_000L) { powerManager.isInteractive }
    }

    fun installBundledDummyApk(): String {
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

    private fun waitForDeviceOwnerAndAdminCleared() {
        val cleared = pollFresh(5_000L) {
            !dpm.isDeviceOwnerApp(targetContext.packageName) && !dpm.isAdminActive(adminComponent)
        }
        if (!cleared && dpm.isAdminActive(adminComponent)) {
            val adminFlat = "${targetContext.packageName}/${DryToastDeviceAdminReceiver::class.java.name}"
            device.executeShellCommand("dpm remove-active-admin $adminFlat")
            pollFresh(5_000L) { !dpm.isAdminActive(adminComponent) }
        }
    }

    private fun resetContainerOverrides() {
        container.deviceOwnerOverrideForTesting = null
        container.nowEpochMillisOverrideForTesting = null
        container.clockOverrideForTesting = null
        container.screenInteractiveOverrideForTesting = null
        container.exactAlarmOverrideForTesting = null
        container.nfcCapabilityOverrideForTesting = null
    }

    private suspend fun resetRepositoryState() {
        val cleanGeneral = GeneralSettings(
            hasCompletedOnboarding = true,
            hasSeenFirstRunHint = true,
        )
        container.settingsRepository.setSettingsLocked(false)
        container.settingsRepository.discardPendingChanges()
        container.settingsRepository.updateBreakGlassUntil(null)
        container.settingsRepository.updateNfcLatches(emptyMap(), emptyMap())
        container.settingsRepository.updateDpcSuspendedPackages(emptySet())
        container.settingsRepository.setHasCompletedOnboarding(true)
        container.settingsRepository.setHasSeenFirstRunHint(true)
        // Ensure requireRebootForSettingsChange is cleared directly before importConfiguration
        if (container.settingsRepository.getSettings().general.requireRebootForSettingsChange) {
            container.settingsRepository.updateGeneralSettings(cleanGeneral)
            container.settingsRepository.promotePendingSettingsOnBoot()
        }
        container.settingsRepository.importConfiguration(
            StagedSettingsSnapshot(
                general = cleanGeneral,
                baseProfile = BaseProfileSettings(),
            ),
        )
    }
}
