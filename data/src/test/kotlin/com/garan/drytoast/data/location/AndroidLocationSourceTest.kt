package com.garan.drytoast.data.location

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.location.LocationRequest
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import androidx.test.core.app.ApplicationProvider
import com.garan.drytoast.core.model.LocationFix
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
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
import java.time.Duration
import java.util.concurrent.Executor

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29, 30, 31, 34])
class AndroidLocationSourceTest {

    private val context: Application = ApplicationProvider.getApplicationContext()
    private val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager

    @Before
    fun setUp() {
        ThrowingLocationManagerShadow.shouldThrow = false
        ThrowingLocationManagerShadow.passiveOnlyProviders = false
        ThrowingLocationManagerShadow.lastRegisteredListener = null
        context.getSharedPreferences("dry_toast_location_telemetry", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        shadowOf(context).grantPermissions(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        )
        shadowOf(locationManager).setLocationEnabled(true)
        shadowOf(locationManager).setProviderEnabled(LocationManager.FUSED_PROVIDER, false)
        shadowOf(locationManager).setProviderEnabled(LocationManager.NETWORK_PROVIDER, false)
        shadowOf(locationManager).setProviderEnabled(LocationManager.GPS_PROVIDER, false)
    }

    @After
    fun tearDown() {
        ThrowingLocationManagerShadow.shouldThrow = false
        ThrowingLocationManagerShadow.passiveOnlyProviders = false
        ThrowingLocationManagerShadow.lastRegisteredListener = null
    }

    private fun buildLocation(
        provider: String = LocationManager.GPS_PROVIDER,
        lat: Double,
        lon: Double,
        elapsedNanos: Long = SystemClock.elapsedRealtimeNanos(),
        wallClockMs: Long = System.currentTimeMillis(),
    ): Location = Location(provider).apply {
        latitude = lat
        longitude = lon
        accuracy = 10f
        time = wallClockMs
        elapsedRealtimeNanos = elapsedNanos
    }

    @Suppress("DEPRECATION")
    private fun setCachedFix(provider: String, location: Location?) {
        shadowOf(locationManager).setLastKnownLocation(provider, location)
    }

    @Test
    fun refreshLocation_readsMostRecentLastKnownLocationWhenPermittedAndEnabled_andRecordsCacheHit() = runTest {
        val olderGps = buildLocation(LocationManager.GPS_PROVIDER, 51.5000, -0.1200, elapsedNanos = 1_000L)
        val newerNetwork = buildLocation(LocationManager.NETWORK_PROVIDER, 51.5074, -0.1278, elapsedNanos = 5_000L)
        setCachedFix(LocationManager.GPS_PROVIDER, olderGps)
        setCachedFix(LocationManager.NETWORK_PROVIDER, newerNetwork)

        val source = AndroidLocationSource(context)
        val fix = source.refreshLocation()

        assertThat(fix).isEqualTo(LocationFix(51.5074, -0.1278))
        assertThat(source.currentLocation.value).isEqualTo(LocationFix(51.5074, -0.1278))
        assertThat(source.telemetry.value.cacheHitsLastHour).isEqualTo(1)
        assertThat(source.telemetry.value.cacheHitsLast24h).isEqualTo(1)
        assertThat(source.telemetry.value.activeChecksLastHour).isEqualTo(0)
    }

    @Test
    fun refreshLocation_retainsLastFixOnTemporarySignalLoss_andClearsWhenLocationDisabledOrPermissionRevoked() =
        runTest {
            val initialFix = buildLocation(LocationManager.GPS_PROVIDER, 51.5074, -0.1278)
            setCachedFix(LocationManager.GPS_PROVIDER, initialFix)

            val source = AndroidLocationSource(context)
            assertThat(source.refreshLocation()).isEqualTo(LocationFix(51.5074, -0.1278))

            // Simulate temporary underground signal loss (no lastKnownLocation in provider, but Location Services still ON)
            setCachedFix(LocationManager.GPS_PROVIDER, null)
            assertThat(source.refreshLocation()).isEqualTo(LocationFix(51.5074, -0.1278))
            assertThat(source.currentLocation.value).isEqualTo(LocationFix(51.5074, -0.1278))

            // Turn off Location Services -> must fail-safe to null immediately
            shadowOf(locationManager).setLocationEnabled(false)
            assertThat(source.refreshLocation()).isNull()
            assertThat(source.currentLocation.value).isNull()

            // Re-enable Location Services and restore fix, then revoke permission -> must fail-safe to null
            shadowOf(locationManager).setLocationEnabled(true)
            setCachedFix(LocationManager.GPS_PROVIDER, initialFix)
            assertThat(source.refreshLocation()).isEqualTo(LocationFix(51.5074, -0.1278))

            shadowOf(context).denyPermissions(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION,
            )
            assertThat(source.refreshLocation()).isNull()
            assertThat(source.currentLocation.value).isNull()
        }

    @Test
    @Config(sdk = [31, 34])
    fun refreshLocation_whenLastKnownFixIs60SecondsOldOnMinuteTick_returnsCacheHitWithoutActiveRequest() = runTest {
        val nowNanos = SystemClock.elapsedRealtimeNanos()
        val nowWallMs = System.currentTimeMillis()
        val minuteOldFix = buildLocation(
            provider = LocationManager.FUSED_PROVIDER,
            lat = 51.5000,
            lon = -0.1200,
            elapsedNanos = (nowNanos - 60_000_000_000L).coerceAtLeast(1L),
            wallClockMs = nowWallMs - 60_000L,
        )
        setCachedFix(LocationManager.FUSED_PROVIDER, minuteOldFix)
        shadowOf(locationManager).setProviderEnabled(LocationManager.FUSED_PROVIDER, true)

        val source = AndroidLocationSource(context, clockMs = { nowWallMs })
        val result = source.refreshLocation()

        assertThat(result).isEqualTo(LocationFix(51.5000, -0.1200))
        assertThat(source.telemetry.value.cacheHitsLastHour).isEqualTo(1)
        assertThat(source.telemetry.value.activeChecksLastHour).isEqualTo(0)
        assertThat(source.activeListenerCountForTesting).isEqualTo(0)
    }

    @Test
    fun refreshLocation_whenLastKnownFixIsOlderThan2Minutes_triggersFreshCurrentLocationUpdate() = runTest {
        val nowNanos = SystemClock.elapsedRealtimeNanos()
        val staleHomeFix = buildLocation(
            provider = LocationManager.GPS_PROVIDER,
            lat = 51.5000,
            lon = -0.1200,
            elapsedNanos = (nowNanos - 150_000_000_000L).coerceAtLeast(1L),
            wallClockMs = System.currentTimeMillis() - 150_000L,
        )
        setCachedFix(LocationManager.GPS_PROVIDER, staleHomeFix)
        shadowOf(locationManager).setProviderEnabled(LocationManager.GPS_PROVIDER, true)

        val source = AndroidLocationSource(context)

        // 1. Immediately returns the cached fix so UI never blocks, while firing async single-shot update
        val initialResult = source.refreshLocation()
        assertThat(initialResult).isEqualTo(LocationFix(51.5000, -0.1200))
        assertThat(source.telemetry.value.activeChecksLastHour).isEqualTo(1)

        // 2. Simulate OS delivering the fresh location fix for the in-flight request
        val freshAwayFix = buildLocation(
            provider = LocationManager.GPS_PROVIDER,
            lat = 51.5200,
            lon = -0.1400,
            elapsedNanos = SystemClock.elapsedRealtimeNanos(),
        )
        shadowOf(locationManager).simulateLocation(freshAwayFix)
        shadowOf(Looper.getMainLooper()).idle()

        // currentLocation StateFlow automatically updates to the fresh fix and cleans up listeners
        assertThat(source.currentLocation.value).isEqualTo(LocationFix(51.5200, -0.1400))
        assertThat(source.activeListenerCountForTesting).isEqualTo(0)
    }

    @Test
    @Config(sdk = [29], shadows = [ThrowingLocationManagerShadow::class])
    fun api29_activeListenerHandlesLegacyStatusAndProviderCallbacksWithoutAbstractMethodError() = runTest {
        val staleFix = buildLocation(
            provider = LocationManager.NETWORK_PROVIDER,
            lat = 51.5000,
            lon = -0.1200,
            elapsedNanos = 1L,
            wallClockMs = 1_000L,
        )
        setCachedFix(LocationManager.NETWORK_PROVIDER, staleFix)
        shadowOf(locationManager).setProviderEnabled(LocationManager.NETWORK_PROVIDER, true)

        val source = AndroidLocationSource(context, clockMs = { 1_000_000L })
        source.refreshLocation()

        val listener = ThrowingLocationManagerShadow.lastRegisteredListener
        assertThat(listener).isNotNull()

        invokeLegacyStatusCallback(listener!!, LocationManager.NETWORK_PROVIDER)
        listener.onProviderEnabled(LocationManager.NETWORK_PROVIDER)
        listener.onProviderDisabled(LocationManager.NETWORK_PROVIDER)

        val freshFix = buildLocation(
            provider = LocationManager.NETWORK_PROVIDER,
            lat = 51.5300,
            lon = -0.1500,
            elapsedNanos = SystemClock.elapsedRealtimeNanos(),
            wallClockMs = 1_000_000L,
        )
        shadowOf(locationManager).simulateLocation(freshFix)
        shadowOf(Looper.getMainLooper()).idle()

        assertThat(source.currentLocation.value).isEqualTo(LocationFix(51.5300, -0.1500))
        assertThat(source.activeListenerCountForTesting).isEqualTo(0)
    }

    @Suppress("DEPRECATION")
    private fun invokeLegacyStatusCallback(listener: LocationListener, provider: String) {
        listener.onStatusChanged(provider, 2, Bundle())
    }

    @Test
    @Config(sdk = [29, 30, 31, 34], shadows = [ThrowingLocationManagerShadow::class])
    fun whenRequestLocationUpdatesThrows_cleansUpImmediatelyWithoutUnderflowOrInFlightWedge() = runTest {
        var fakeClockMs = 1_000_000L
        val staleFix = buildLocation(
            provider = LocationManager.NETWORK_PROVIDER,
            lat = 51.5000,
            lon = -0.1200,
            elapsedNanos = 1L,
            wallClockMs = fakeClockMs - 150_000L,
        )
        setCachedFix(LocationManager.NETWORK_PROVIDER, staleFix)
        shadowOf(locationManager).setProviderEnabled(LocationManager.NETWORK_PROVIDER, true)
        ThrowingLocationManagerShadow.shouldThrow = true

        val source = AndroidLocationSource(context, clockMs = { fakeClockMs })
        source.refreshLocation()

        assertThat(source.activeListenerCountForTesting).isEqualTo(0)

        // Advancing past the 5s timeout must NOT double-decrement activeListenerCount to -1 or record a timeout
        shadowOf(Looper.getMainLooper()).idleFor(
            Duration.ofMillis(AndroidLocationSource.ACTIVE_REQUEST_TIMEOUT_MS + 100L),
        )
        assertThat(source.activeListenerCountForTesting).isEqualTo(0)
        assertThat(source.telemetry.value.timeoutsLast24h).isEqualTo(0)

        // Subsequent refresh after cooldown succeeds once the transient failure clears
        ThrowingLocationManagerShadow.shouldThrow = false
        fakeClockMs += AndroidLocationSource.MIN_ACTIVE_REQUEST_INTERVAL_MS + 1_000L
        source.refreshLocation()
        assertThat(source.activeListenerCountForTesting).isEqualTo(1)
    }

    @Test
    @Config(sdk = [29, 30, 31, 34], shadows = [ThrowingLocationManagerShadow::class])
    fun whenNoCachedFixAndRequestLocationUpdatesThrows_resolvesNullWithoutSuspendingUntilWaitTimeout() = runTest {
        shadowOf(locationManager).setProviderEnabled(LocationManager.NETWORK_PROVIDER, true)
        ThrowingLocationManagerShadow.shouldThrow = true

        val source = AndroidLocationSource(context)
        val result = source.refreshLocation()

        assertThat(result).isNull()
        assertThat(testScheduler.currentTime).isEqualTo(0L)
        assertThat(source.activeListenerCountForTesting).isEqualTo(0)
    }

    @Test
    @Config(sdk = [31, 34])
    fun api31Plus_whenSingleShotMaxUpdatesFixIsStale_cleansUpImmediatelyWithoutWaiting5Seconds() = runTest {
        var fakeClockMs = 1_000_000L
        val staleFix = buildLocation(
            provider = LocationManager.NETWORK_PROVIDER,
            lat = 51.5000,
            lon = -0.1200,
            elapsedNanos = 1L,
            wallClockMs = fakeClockMs - 150_000L,
        )
        setCachedFix(LocationManager.NETWORK_PROVIDER, staleFix)
        shadowOf(locationManager).setProviderEnabled(LocationManager.NETWORK_PROVIDER, true)

        val source = AndroidLocationSource(context, clockMs = { fakeClockMs })
        source.refreshLocation()
        assertThat(source.activeListenerCountForTesting).isEqualTo(1)

        // Deliver a single-shot fix that is itself stale; since maxUpdates = 1 on API 31+, no second fix will arrive
        shadowOf(locationManager).simulateLocation(staleFix)
        shadowOf(Looper.getMainLooper()).idle()

        assertThat(source.activeListenerCountForTesting).isEqualTo(0)

        // Advancing past 5s must not record a spurious timeout, and a post-cooldown refresh can proceed cleanly
        shadowOf(Looper.getMainLooper()).idleFor(
            Duration.ofMillis(AndroidLocationSource.ACTIVE_REQUEST_TIMEOUT_MS + 100L),
        )
        assertThat(source.telemetry.value.timeoutsLast24h).isEqualTo(0)

        fakeClockMs += AndroidLocationSource.MIN_ACTIVE_REQUEST_INTERVAL_MS + 1_000L
        source.refreshLocation()
        assertThat(source.activeListenerCountForTesting).isEqualTo(1)
    }

    @Test
    @Config(sdk = [31, 34])
    fun selectPreferredProvider_prioritizesFusedThenNetworkAndAvoidsGpsWhenLowPowerAvailable() {
        val source = AndroidLocationSource(context)

        shadowOf(locationManager).setProviderEnabled(LocationManager.FUSED_PROVIDER, true)
        shadowOf(locationManager).setProviderEnabled(LocationManager.NETWORK_PROVIDER, true)
        shadowOf(locationManager).setProviderEnabled(LocationManager.GPS_PROVIDER, true)
        assertThat(source.selectPreferredProvider(locationManager)).isEqualTo(LocationManager.FUSED_PROVIDER)

        shadowOf(locationManager).setProviderEnabled(LocationManager.FUSED_PROVIDER, false)
        assertThat(source.selectPreferredProvider(locationManager)).isEqualTo(LocationManager.NETWORK_PROVIDER)

        shadowOf(locationManager).setProviderEnabled(LocationManager.NETWORK_PROVIDER, false)
        assertThat(source.selectPreferredProvider(locationManager)).isEqualTo(LocationManager.GPS_PROVIDER)
    }

    @Test
    @Config(sdk = [29, 30])
    fun selectPreferredProvider_onApi29And30_prioritizesNetworkOverGpsAndIgnoresFused() {
        val source = AndroidLocationSource(context)

        shadowOf(locationManager).setProviderEnabled(LocationManager.FUSED_PROVIDER, true)
        shadowOf(locationManager).setProviderEnabled(LocationManager.NETWORK_PROVIDER, true)
        shadowOf(locationManager).setProviderEnabled(LocationManager.GPS_PROVIDER, true)
        assertThat(source.selectPreferredProvider(locationManager)).isEqualTo(LocationManager.NETWORK_PROVIDER)

        shadowOf(locationManager).setProviderEnabled(LocationManager.NETWORK_PROVIDER, false)
        assertThat(source.selectPreferredProvider(locationManager)).isEqualTo(LocationManager.GPS_PROVIDER)
    }

    @Test
    fun refreshLocation_throttlesRapidRepeatedCallsWithinCooldownWindow_preventingOverUse() = runTest {
        var fakeClockMs = 1_000_000L
        val staleHomeFix = buildLocation(
            provider = LocationManager.NETWORK_PROVIDER,
            lat = 51.5000,
            lon = -0.1200,
            elapsedNanos = 1L,
            wallClockMs = fakeClockMs - 150_000L, // > 2 minutes old
        )
        setCachedFix(LocationManager.NETWORK_PROVIDER, staleHomeFix)
        shadowOf(locationManager).setProviderEnabled(LocationManager.NETWORK_PROVIDER, true)

        val source = AndroidLocationSource(context, clockMs = { fakeClockMs })

        // Simulate ON_START + ON_RESUME + 8 rapid home screen visits within 15 seconds (10 total calls)
        repeat(10) { step ->
            fakeClockMs += (step * 1_000L)
            source.refreshLocation()
        }

        val telemetry = source.telemetry.value
        assertThat(telemetry.activeChecksLastHour).isEqualTo(1)
        assertThat(telemetry.activeChecksLast24h).isEqualTo(1)
        assertThat(telemetry.throttledSkipsLastHour).isEqualTo(9)
        assertThat(telemetry.lastProviderUsed).isEqualTo(LocationManager.NETWORK_PROVIDER)
    }

    @Test
    fun refreshLocation_cleansUpActiveListenerAndRecordsTimeoutAfter5Seconds() = runTest {
        val fakeClockMs = 1_000_000L
        val staleFix = buildLocation(
            provider = LocationManager.NETWORK_PROVIDER,
            lat = 51.5000,
            lon = -0.1200,
            elapsedNanos = 1L,
            wallClockMs = fakeClockMs - 150_000L,
        )
        setCachedFix(LocationManager.NETWORK_PROVIDER, staleFix)
        shadowOf(locationManager).setProviderEnabled(LocationManager.NETWORK_PROVIDER, true)

        val source = AndroidLocationSource(context, clockMs = { fakeClockMs })
        source.refreshLocation()

        assertThat(source.activeListenerCountForTesting).isEqualTo(1)
        assertThat(source.telemetry.value.timeoutsLast24h).isEqualTo(0)

        // Advance main looper by 5 seconds without delivering a location fix
        shadowOf(Looper.getMainLooper()).idleFor(
            Duration.ofMillis(
                AndroidLocationSource.ACTIVE_REQUEST_TIMEOUT_MS + 100L,
            ),
        )

        assertThat(source.activeListenerCountForTesting).isEqualTo(0)
        assertThat(source.telemetry.value.timeoutsLast24h).isEqualTo(1)
    }

    @Test
    fun telemetry_agesOut1hAnd24hWindowsAndPersistsAcrossRestarts() = runTest {
        var fakeClockMs = 100_000_000L
        val staleFix = buildLocation(
            provider = LocationManager.NETWORK_PROVIDER,
            lat = 51.5000,
            lon = -0.1200,
            elapsedNanos = 1L,
            wallClockMs = 1_000L,
        )
        setCachedFix(LocationManager.NETWORK_PROVIDER, staleFix)
        shadowOf(locationManager).setProviderEnabled(LocationManager.NETWORK_PROVIDER, true)

        val source = AndroidLocationSource(context, clockMs = { fakeClockMs })

        // First active check at T = 0
        source.refreshLocation()
        shadowOf(Looper.getMainLooper()).idleFor(
            Duration.ofMillis(
                AndroidLocationSource.ACTIVE_REQUEST_TIMEOUT_MS + 100L,
            ),
        )
        assertThat(source.telemetry.value.activeChecksLastHour).isEqualTo(1)
        assertThat(source.telemetry.value.activeChecksLast24h).isEqualTo(1)

        // Advance 2 hours -> first check ages out of 1h window, remains in 24h window; trigger second check
        fakeClockMs += 2 * 60 * 60 * 1_000L
        source.refreshLocation()
        shadowOf(Looper.getMainLooper()).idleFor(
            Duration.ofMillis(
                AndroidLocationSource.ACTIVE_REQUEST_TIMEOUT_MS + 100L,
            ),
        )
        assertThat(source.telemetry.value.activeChecksLastHour).isEqualTo(1)
        assertThat(source.telemetry.value.activeChecksLast24h).isEqualTo(2)

        // Recreate AndroidLocationSource (simulating process restart) -> 24h history is preserved
        val restartedSource = AndroidLocationSource(context, clockMs = { fakeClockMs })
        assertThat(restartedSource.telemetry.value.activeChecksLastHour).isEqualTo(1)
        assertThat(restartedSource.telemetry.value.activeChecksLast24h).isEqualTo(2)
    }

    @Test
    @Config(sdk = [29, 30, 31, 34], shadows = [ThrowingLocationManagerShadow::class])
    fun locationLessHardware_missingSystemFeaturesAndProvidersOrNullLocationManager_failsSafeWithoutCrashing() =
        runTest {
            val initialFix = buildLocation(LocationManager.GPS_PROVIDER, 51.5074, -0.1278)
            setCachedFix(LocationManager.GPS_PROVIDER, initialFix)

            val source = AndroidLocationSource(context)
            assertThat(source.hasLocationHardware()).isTrue()
            assertThat(source.refreshLocation()).isEqualTo(LocationFix(51.5074, -0.1278))

            // 1. Device without FEATURE_LOCATION / GPS / NETWORK and no non-passive providers
            shadowOf(context.packageManager).setSystemFeature(PackageManager.FEATURE_LOCATION, false)
            shadowOf(context.packageManager).setSystemFeature(PackageManager.FEATURE_LOCATION_GPS, false)
            shadowOf(context.packageManager).setSystemFeature(PackageManager.FEATURE_LOCATION_NETWORK, false)
            ThrowingLocationManagerShadow.passiveOnlyProviders = true

            assertThat(source.hasLocationHardware()).isFalse()
            assertThat(source.isLocationServicesEnabled()).isFalse()
            assertThat(source.refreshLocation()).isNull()
            assertThat(source.currentLocation.value).isNull()

            // 2. Device where Context.getSystemService(LOCATION_SERVICE) returns null
            ThrowingLocationManagerShadow.passiveOnlyProviders = false
            shadowOf(context.packageManager).setSystemFeature(PackageManager.FEATURE_LOCATION, true)
            val nullServiceContext = object : ContextWrapper(context) {
                override fun getApplicationContext(): Context = this
                override fun getSystemService(name: String): Any? =
                    if (name == Context.LOCATION_SERVICE) null else super.getSystemService(name)
            }
            val nullManagerSource = AndroidLocationSource(nullServiceContext)
            assertThat(nullManagerSource.hasLocationHardware()).isFalse()
            assertThat(nullManagerSource.isLocationServicesEnabled()).isFalse()
            assertThat(nullManagerSource.refreshLocation()).isNull()
            assertThat(nullManagerSource.currentLocation.value).isNull()
        }

    @Test
    @Config(sdk = [34], shadows = [ThrowingLocationManagerShadow::class])
    fun refreshLocation_neverOverwritesNewerActiveListenerFixWithOlderCachedLastKnownLocation() = runTest {
        var fakeClockMs = 1_000_000L
        var fakeElapsedNanos = 1_000_000_000_000L
        // Seed a stale cached lastKnownLocation (> 2 min old) at Home (51.5000, -0.1200)
        val staleHomeFix = buildLocation(
            provider = LocationManager.NETWORK_PROVIDER,
            lat = 51.5000,
            lon = -0.1200,
            elapsedNanos = fakeElapsedNanos - 200_000_000_000L,
            wallClockMs = fakeClockMs - 200_000L,
        )
        setCachedFix(LocationManager.NETWORK_PROVIDER, staleHomeFix)
        shadowOf(locationManager).setProviderEnabled(LocationManager.NETWORK_PROVIDER, true)
        ThrowingLocationManagerShadow.shouldThrow = false
        ThrowingLocationManagerShadow.lastRegisteredListener = null

        val source = AndroidLocationSource(
            context = context,
            clockMs = { fakeClockMs },
        )

        // 1. Initial refresh returns stale Home fix and triggers bounded one-shot listener
        assertThat(source.refreshLocation()).isEqualTo(LocationFix(51.5000, -0.1200))
        val listener = ThrowingLocationManagerShadow.lastRegisteredListener
        assertThat(listener).isNotNull()

        // 2. Active listener delivers a fresh Office fix WITHOUT updating LocationManager.getLastKnownLocation
        fakeClockMs += 500L
        fakeElapsedNanos += 500_000_000L
        val freshOfficeLocation = buildLocation(
            provider = LocationManager.NETWORK_PROVIDER,
            lat = 51.5200,
            lon = -0.0900,
            elapsedNanos = fakeElapsedNanos,
            wallClockMs = fakeClockMs,
        )
        listener!!.onLocationChanged(freshOfficeLocation)
        shadowOf(Looper.getMainLooper()).idle()
        assertThat(source.currentLocation.value).isEqualTo(LocationFix(51.5200, -0.0900))

        // 3. Subsequent refreshLocation() 5 seconds later must NOT revert currentLocation back to staleHomeFix!
        fakeClockMs += 5_000L
        fakeElapsedNanos += 5_000_000_000L
        val afterSecondRefresh = source.refreshLocation()
        assertThat(afterSecondRefresh).isEqualTo(LocationFix(51.5200, -0.0900))
        assertThat(source.currentLocation.value).isEqualTo(LocationFix(51.5200, -0.0900))
    }

    @Implements(LocationManager::class)
    class ThrowingLocationManagerShadow : ShadowLocationManager() {
        @Implementation
        override fun getAllProviders(): MutableList<String> = if (passiveOnlyProviders) {
            mutableListOf(LocationManager.PASSIVE_PROVIDER)
        } else {
            super.getAllProviders()
        }

        @Implementation(minSdk = 31)
        override fun requestLocationUpdates(
            provider: String,
            locationRequest: LocationRequest,
            executor: Executor,
            listener: LocationListener,
        ) {
            if (shouldThrow) {
                throw SecurityException("Simulated permission race")
            }
            lastRegisteredListener = listener
            super.requestLocationUpdates(provider, locationRequest, executor, listener)
        }

        @Implementation
        override fun requestLocationUpdates(
            provider: String,
            minTime: Long,
            minDistance: Float,
            listener: LocationListener,
            looper: Looper?,
        ) {
            if (shouldThrow) {
                throw SecurityException("Simulated permission race")
            }
            lastRegisteredListener = listener
            super.requestLocationUpdates(provider, minTime, minDistance, listener, looper)
        }

        companion object {
            @Volatile
            var shouldThrow: Boolean = false

            @Volatile
            var passiveOnlyProviders: Boolean = false

            @Volatile
            var lastRegisteredListener: LocationListener? = null
        }
    }
}
