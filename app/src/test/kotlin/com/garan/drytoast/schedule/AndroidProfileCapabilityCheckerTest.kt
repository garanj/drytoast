package com.garan.drytoast.schedule

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.location.LocationManager
import androidx.test.core.app.ApplicationProvider
import com.garan.drytoast.core.model.ProfileCapability
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowLocationManager

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AndroidProfileCapabilityCheckerTest {

    private val context: Application = ApplicationProvider.getApplicationContext()
    private val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager

    @Before
    fun setUp() {
        PassiveOnlyLocationManagerShadow.passiveOnly = false
        shadowOf(context.packageManager).setSystemFeature(PackageManager.FEATURE_LOCATION, true)
        shadowOf(context.packageManager).setSystemFeature(PackageManager.FEATURE_LOCATION_GPS, true)
        shadowOf(context.packageManager).setSystemFeature(PackageManager.FEATURE_LOCATION_NETWORK, true)
        shadowOf(context).grantPermissions(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        )
        shadowOf(locationManager).setLocationEnabled(true)
    }

    @After
    fun tearDown() {
        PassiveOnlyLocationManagerShadow.passiveOnly = false
        shadowOf(context.packageManager).setSystemFeature(PackageManager.FEATURE_LOCATION, true)
        shadowOf(context.packageManager).setSystemFeature(PackageManager.FEATURE_LOCATION_GPS, true)
        shadowOf(context.packageManager).setSystemFeature(PackageManager.FEATURE_LOCATION_NETWORK, true)
    }

    @Test
    fun backgroundLocation_returnsTrueWhenHardwarePresentPermittedAndEnabled() {
        val checker = AndroidProfileCapabilityChecker(context)
        assertThat(checker.isCapabilityGranted(ProfileCapability.BACKGROUND_LOCATION)).isTrue()
    }

    @Test
    @Config(sdk = [34], shadows = [PassiveOnlyLocationManagerShadow::class])
    fun backgroundLocation_returnsFalseWithoutCrashingWhenLocationHardwareFeaturesAndProvidersMissing() {
        shadowOf(context.packageManager).setSystemFeature(PackageManager.FEATURE_LOCATION, false)
        shadowOf(context.packageManager).setSystemFeature(PackageManager.FEATURE_LOCATION_GPS, false)
        shadowOf(context.packageManager).setSystemFeature(PackageManager.FEATURE_LOCATION_NETWORK, false)
        PassiveOnlyLocationManagerShadow.passiveOnly = true

        val checker = AndroidProfileCapabilityChecker(context)
        assertThat(checker.isCapabilityGranted(ProfileCapability.BACKGROUND_LOCATION)).isFalse()
    }

    @Test
    fun backgroundLocation_returnsFalseWithoutCrashingWhenLocationManagerServiceIsNull() {
        val nullLocationContext = object : ContextWrapper(context) {
            override fun getSystemService(name: String): Any? =
                if (name == Context.LOCATION_SERVICE) null else super.getSystemService(name)
        }

        val checker = AndroidProfileCapabilityChecker(nullLocationContext)
        assertThat(checker.isCapabilityGranted(ProfileCapability.BACKGROUND_LOCATION)).isFalse()
    }

    @Implements(LocationManager::class)
    class PassiveOnlyLocationManagerShadow : ShadowLocationManager() {
        @Implementation
        override fun getAllProviders(): MutableList<String> = if (passiveOnly) {
            mutableListOf(LocationManager.PASSIVE_PROVIDER)
        } else {
            super.getAllProviders()
        }

        companion object {
            @Volatile
            var passiveOnly: Boolean = false
        }
    }
}
