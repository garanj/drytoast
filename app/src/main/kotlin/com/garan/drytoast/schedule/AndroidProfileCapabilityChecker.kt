package com.garan.drytoast.schedule

import android.Manifest
import android.app.AlarmManager
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.nfc.NfcAdapter
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import com.garan.drytoast.core.model.ProfileCapability
import com.garan.drytoast.core.port.ProfileCapabilityChecker

/**
 * Android implementation of [ProfileCapabilityChecker] that inspects OS permissions
 * and hardware state using fast in-memory/Binder-cached system checks.
 */
class AndroidProfileCapabilityChecker(
    private val context: Context,
    private val exactAlarmOverride: (() -> Boolean?)? = null,
    private val locationCapabilityOverride: (() -> Boolean?)? = null,
    private val nfcCapabilityOverride: (() -> Boolean?)? = null,
    private val cameraCapabilityOverride: (() -> Boolean?)? = null,
) : ProfileCapabilityChecker {

    override fun isCapabilityGranted(capability: ProfileCapability): Boolean = when (capability) {
        ProfileCapability.EXACT_ALARM -> {
            val overrideValue = exactAlarmOverride?.invoke()
            if (overrideValue != null) {
                overrideValue
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                runCatching {
                    val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
                    alarmManager?.canScheduleExactAlarms() ?: true
                }.getOrDefault(true)
            } else {
                true
            }
        }
        ProfileCapability.BACKGROUND_LOCATION -> {
            val overrideValue = locationCapabilityOverride?.invoke()
            if (overrideValue != null) {
                overrideValue
            } else {
                runCatching {
                    val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
                        ?: return@runCatching false
                    val pm = context.packageManager
                    val hasDeclaredFeature = pm != null &&
                        (
                            pm.hasSystemFeature(PackageManager.FEATURE_LOCATION) ||
                                pm.hasSystemFeature(PackageManager.FEATURE_LOCATION_GPS) ||
                                pm.hasSystemFeature(PackageManager.FEATURE_LOCATION_NETWORK)
                            )
                    val hasUsableProvider = hasDeclaredFeature ||
                        locationManager.allProviders.any { it != LocationManager.PASSIVE_PROVIDER }
                    if (!hasUsableProvider) {
                        return@runCatching false
                    }
                    val fineGranted = ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.ACCESS_FINE_LOCATION,
                    ) == PackageManager.PERMISSION_GRANTED
                    val coarseGranted = ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.ACCESS_COARSE_LOCATION,
                    ) == PackageManager.PERMISSION_GRANTED
                    val servicesEnabled = LocationManagerCompat.isLocationEnabled(locationManager)
                    (fineGranted || coarseGranted) && servicesEnabled
                }.getOrDefault(false)
            }
        }
        ProfileCapability.NFC_HARDWARE_ENABLED -> {
            val overrideValue = nfcCapabilityOverride?.invoke()
            if (overrideValue != null) {
                overrideValue
            } else {
                runCatching {
                    val adapter = NfcAdapter.getDefaultAdapter(context)
                    adapter != null && adapter.isEnabled
                }.getOrDefault(false)
            }
        }
        ProfileCapability.CAMERA_ACCESS -> {
            val overrideValue = cameraCapabilityOverride?.invoke()
            if (overrideValue != null) {
                overrideValue
            } else {
                runCatching {
                    hasAnyCameraHardware(context) &&
                        !isCameraDisabledByDevicePolicy(context) &&
                        ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.CAMERA,
                        ) == PackageManager.PERMISSION_GRANTED
                }.getOrDefault(false)
            }
        }
    }

    companion object {
        fun hasAnyCameraHardware(context: Context): Boolean = runCatching {
            val pm = context.packageManager ?: return false
            pm.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY) ||
                pm.hasSystemFeature(PackageManager.FEATURE_CAMERA) ||
                pm.hasSystemFeature(PackageManager.FEATURE_CAMERA_FRONT)
        }.getOrDefault(false)

        fun isCameraDisabledByDevicePolicy(context: Context): Boolean = runCatching {
            val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
            dpm?.getCameraDisabled(null) == true
        }.getOrDefault(false)
    }
}
