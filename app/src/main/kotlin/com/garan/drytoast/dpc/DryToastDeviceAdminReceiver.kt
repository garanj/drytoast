package com.garan.drytoast.dpc

import android.app.Activity
import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import com.garan.drytoast.DryToastAppContainer
import com.garan.drytoast.schedule.ScheduleTransitionNotifier
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Device Policy Controller (DPC) receiver enabling Dry Toast's optional Hardened Mode
 * (Device Owner).
 *
 * Provisioned either via Android's 6-tap Welcome screen QR setup or via ADB:
 * `adb shell dpm set-device-owner com.garan.drytoast/.dpc.DryToastDeviceAdminReceiver`
 */
class DryToastDeviceAdminReceiver : DeviceAdminReceiver() {

    @Volatile
    internal var lastSyncJobForTesting: Job? = null

    override fun onEnabled(context: Context, intent: Intent) {
        super.onEnabled(context, intent)
        syncHardenedModeState(context)
    }

    override fun onProfileProvisioningComplete(context: Context, intent: Intent) {
        super.onProfileProvisioningComplete(context, intent)
        syncHardenedModeState(context)
    }

    override fun onDisabled(context: Context, intent: Intent) {
        super.onDisabled(context, intent)
        val appContext = context.applicationContext ?: context
        DryToastAppContainer.from(appContext).appAccessController.isDeviceOwner()
        ScheduleTransitionNotifier.notifyTransition()
    }

    private fun syncHardenedModeState(context: Context) {
        val pendingResult = goAsync()
        val appContext = context.applicationContext ?: context
        val container = DryToastAppContainer.from(appContext)
        lastSyncJobForTesting = container.backgroundScope.launch {
            try {
                withTimeoutOrNull(DryToastAppContainer.RECEIVER_GO_ASYNC_TIMEOUT_MS) {
                    container.appAccessController.enforceHardenedSelfProtection()
                    container.reconcileDpcFromSettings(syncAlarms = true)
                    ScheduleTransitionNotifier.notifyTransition()
                }
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
            } finally {
                runCatching { pendingResult?.finish() }
            }
        }
    }

    companion object {
        fun getComponentName(context: Context): ComponentName =
            ComponentName(context.applicationContext ?: context, DryToastDeviceAdminReceiver::class.java)
    }
}

/**
 * Headless provisioning callback activity required by Android 12+ (`targetSdk >= 31`) during
 * 6-tap Welcome screen QR code provisioning (`ManagedProvisioning`).
 *
 * Protected by `android.permission.BIND_DEVICE_ADMIN` in `AndroidManifest.xml` so only the
 * Android OS setup wizard can invoke it.
 */
class DryToastProvisioningActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        when (intent?.action) {
            DevicePolicyManager.ACTION_GET_PROVISIONING_MODE -> {
                val result = Intent().apply {
                    putExtra(
                        DevicePolicyManager.EXTRA_PROVISIONING_MODE,
                        DevicePolicyManager.PROVISIONING_MODE_FULLY_MANAGED_DEVICE,
                    )
                }
                setResult(RESULT_OK, result)
            }
            DevicePolicyManager.ACTION_ADMIN_POLICY_COMPLIANCE -> {
                val appContext = applicationContext ?: this
                val container = DryToastAppContainer.from(appContext)
                container.appAccessController.applySelfProtectionImmediate()
                container.launchBackgroundDpcReconcile(syncAlarms = true)
                setResult(RESULT_OK)
            }
            else -> {
                setResult(RESULT_CANCELED)
            }
        }
        finish()
    }
}
