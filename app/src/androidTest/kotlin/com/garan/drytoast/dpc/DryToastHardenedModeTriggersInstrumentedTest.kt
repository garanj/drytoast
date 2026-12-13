package com.garan.drytoast.dpc

import android.content.Context
import android.content.Intent
import android.location.Location
import android.location.LocationManager
import android.location.provider.ProviderProperties
import android.os.SystemClock
import android.os.UserManager
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.garan.drytoast.MainActivity
import com.garan.drytoast.core.model.AppAssignment
import com.garan.drytoast.core.model.BaseProfileSettings
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.CustomProfile
import com.garan.drytoast.core.model.DayOfWeek
import com.garan.drytoast.core.model.GeoTrigger
import com.garan.drytoast.core.model.GeoTriggerMode
import com.garan.drytoast.core.model.NfcTagEntry
import com.garan.drytoast.core.model.NfcTrigger
import com.garan.drytoast.core.model.NfcTriggerMode
import com.garan.drytoast.core.model.ProfileTrigger
import com.garan.drytoast.core.model.SavedTrigger
import com.garan.drytoast.core.model.ScheduleTrigger
import com.garan.drytoast.core.model.TimeOfDay
import com.garan.drytoast.core.model.TriggerRule
import com.garan.drytoast.core.port.ClockSource
import com.garan.drytoast.core.port.LocalDayTime
import com.garan.drytoast.nfc.NfcTagDispatchActivity
import com.garan.drytoast.schedule.AndroidScheduleAlarmScheduler
import com.garan.drytoast.schedule.ScheduleAlarmReceiver
import com.garan.drytoast.ui.pollFresh
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Group 3 real-OS Hardened Mode (Device Owner) integration tests covering:
 * 9. Headless NFC tag taps (`NfcTagDispatchActivity`) latching/unlatching profiles in real OS,
 *    timed session expiry, and `maxDailyUses` cap rejection.
 * 10. Physical Break-Glass NFC card + `blockNewAppInstalls` (`UserManager.DISALLOW_INSTALL_APPS`)
 *     lifting both package suspension and install lock immediately, then restoring both on relock.
 * 11. Schedule boundary transitions and real `LocationManager` GPS test-provider geofence entry,
 *     25m exit hysteresis retention, and exit unsuspension in real `DevicePolicyManager`.
 * 12. Work Profile (`userSerial != 0L`) component isolation from owner `DevicePolicyManager` calls.
 */
@RunWith(AndroidJUnit4::class)
class DryToastHardenedModeTriggersInstrumentedTest {

    private lateinit var env: HardenedModeEmulatorTestSupport
    private lateinit var locationManager: LocationManager
    private var scenario: ActivityScenario<MainActivity>? = null

    @Before
    fun setUp() {
        env = HardenedModeEmulatorTestSupport()
        locationManager =
            env.targetContext.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        env.setUpDeviceOwnerAndDummyApp()
    }

    @After
    fun tearDown() {
        runCatching { scenario?.close() }
        scenario = null
        runCatching {
            locationManager.setTestProviderEnabled(TEST_GPS_PROVIDER, false)
            locationManager.removeTestProvider(TEST_GPS_PROVIDER)
        }
        env.tearDownDeviceOwnerAndDummyApp()
    }

    @Test
    fun headlessNfcTagDispatch_togglesLatchExpiresTimedSessionAndEnforcesDailyCapInRealOs() {
        val deskTagUid = "04:A1:B2:C3:D4"

        // --- Part A: TOGGLE_ON_TAP headless latch ON -> OS suspend, second tap -> OS unsuspend ---
        val toggleTrigger = SavedTrigger(
            id = "trig-desk-nfc",
            name = "Desk NFC",
            trigger = ProfileTrigger.Nfc(
                NfcTrigger(
                    tags = listOf(NfcTagEntry(deskTagUid, "Desk")),
                    mode = NfcTriggerMode.TOGGLE_ON_TAP,
                ),
            ),
        )
        val nfcProfile = CustomProfile(
            id = "prof-nfc-focus",
            name = "NFC Focus",
            enabled = true,
            priority = 0,
            trigger = null,
            activationRules = listOf(TriggerRule(listOf(toggleTrigger.id))),
            appAssignments = mapOf(env.dummyComponent to AppAssignment.Blocked),
        )
        runBlocking {
            env.container.settingsRepository.saveTrigger(toggleTrigger)
            env.container.settingsRepository.updateCustomProfiles(listOf(nfcProfile))
            env.container.reconcileDpcFromSettings(syncAlarms = true)
        }
        assertThat(env.dpm.isPackageSuspended(env.adminComponent, env.dummyPackage)).isFalse()

        // Tap 1 via NfcTagDispatchActivity -> suspends dummy app in real OS
        dispatchNfcTap(deskTagUid)
        assertThat(
            pollFresh(5_000L) { env.dpm.isPackageSuspended(env.adminComponent, env.dummyPackage) },
        ).isTrue()

        // Tap 2 via NfcTagDispatchActivity -> unlatches & unsuspends in real OS
        dispatchNfcTap(deskTagUid)
        assertThat(
            pollFresh(5_000L) { !env.dpm.isPackageSuspended(env.adminComponent, env.dummyPackage) },
        ).isTrue()

        // --- Part B: TIMED_SESSION with maxDailyUses = 1 -> auto-expires & rejects 2nd session ---
        var fakeNowMillis = 1_700_000_000_000L
        env.container.nowEpochMillisOverrideForTesting = fakeNowMillis
        env.container.clockOverrideForTesting = ClockSource {
            LocalDayTime(DayOfWeek.TUESDAY, TimeOfDay(10, 0))
        }
        val timedTrigger = SavedTrigger(
            id = "trig-desk-nfc",
            name = "Desk Timed NFC",
            trigger = ProfileTrigger.Nfc(
                NfcTrigger(
                    tags = listOf(NfcTagEntry(deskTagUid, "Desk")),
                    mode = NfcTriggerMode.TIMED_SESSION,
                    durationMinutes = 15,
                    maxDailyUses = 1,
                ),
            ),
        )
        runBlocking {
            env.container.settingsRepository.saveTrigger(timedTrigger)
            env.container.reconcileDpcFromSettings(syncAlarms = true)
        }

        // Session 1 tap -> latches ON and suspends dummy app
        dispatchNfcTap(deskTagUid)
        assertThat(
            pollFresh(5_000L) { env.dpm.isPackageSuspended(env.adminComponent, env.dummyPackage) },
        ).isTrue()

        // Advance past 15-minute duration and fire ScheduleAlarmReceiver -> auto-unsuspends in OS!
        fakeNowMillis += 16 * 60_000L
        env.container.nowEpochMillisOverrideForTesting = fakeNowMillis
        fireScheduleAlarmBroadcast()
        assertThat(
            pollFresh(5_000L) { !env.dpm.isPackageSuspended(env.adminComponent, env.dummyPackage) },
        ).isTrue()

        // Attempt 2nd session on the same calendar day -> rejected by maxDailyUses = 1!
        dispatchNfcTap(deskTagUid)
        assertThat(
            pollFresh(1_500L) { env.dpm.isPackageSuspended(env.adminComponent, env.dummyPackage) },
        ).isFalse()
    }

    @Test
    fun breakGlassNfcCardAndBlockNewAppInstalls_liftsBothSuspensionAndInstallRestrictionThenRelocks() {
        val breakGlassUid = "04:99:88:77:66"
        var fakeNowMillis = 1_700_000_000_000L
        env.container.nowEpochMillisOverrideForTesting = fakeNowMillis

        // 1. Enable blockNewAppInstalls + Break-Glass card + Blocked dummy app
        runBlocking {
            env.container.settingsRepository.transformGeneralSettings {
                it.copy(
                    blockNewAppInstalls = true,
                    breakGlassTagUid = breakGlassUid,
                    breakGlassDurationMinutes = 30,
                )
            }
            env.container.settingsRepository.updateBaseProfile(
                BaseProfileSettings(appAssignments = mapOf(env.dummyComponent to AppAssignment.Blocked)),
            )
            env.container.reconcileDpcFromSettings(syncAlarms = true)
        }

        assertThat(env.userManager.hasUserRestriction(UserManager.DISALLOW_INSTALL_APPS)).isTrue()
        assertThat(env.dpm.isPackageSuspended(env.adminComponent, env.dummyPackage)).isTrue()

        // 2. Tap physical Break-Glass NFC card -> lifts BOTH DISALLOW_INSTALL_APPS and OS suspension!
        dispatchNfcTap(breakGlassUid)
        assertThat(
            pollFresh(5_000L) {
                !env.userManager.hasUserRestriction(UserManager.DISALLOW_INSTALL_APPS) &&
                    !env.dpm.isPackageSuspended(env.adminComponent, env.dummyPackage)
            },
        ).isTrue()

        // 3. Advance past 30-minute Break-Glass window & fire alarm -> automatically re-locks BOTH!
        fakeNowMillis += 31 * 60_000L
        env.container.nowEpochMillisOverrideForTesting = fakeNowMillis
        fireScheduleAlarmBroadcast()

        assertThat(
            pollFresh(5_000L) {
                env.userManager.hasUserRestriction(UserManager.DISALLOW_INSTALL_APPS) &&
                    env.dpm.isPackageSuspended(env.adminComponent, env.dummyPackage)
            },
        ).isTrue()

        // 4. Tap Break-Glass card ON again, then tap a second time to relock early immediately!
        dispatchNfcTap(breakGlassUid)
        assertThat(
            pollFresh(5_000L) { !env.dpm.isPackageSuspended(env.adminComponent, env.dummyPackage) },
        ).isTrue()
        dispatchNfcTap(breakGlassUid)
        assertThat(
            pollFresh(5_000L) {
                env.userManager.hasUserRestriction(UserManager.DISALLOW_INSTALL_APPS) &&
                    env.dpm.isPackageSuspended(env.adminComponent, env.dummyPackage)
            },
        ).isTrue()
    }

    @Test
    fun scheduleBoundaryAndRealLocationManagerGeofence_driveRealOsSuspensionWith25mExitHysteresis() {
        // --- Part A: Schedule boundary transitions ---
        val workScheduleProfile = CustomProfile(
            id = "prof-schedule",
            name = "Work Hours",
            enabled = true,
            priority = 0,
            trigger = ProfileTrigger.Schedule(
                ScheduleTrigger(
                    days = setOf(DayOfWeek.WEDNESDAY),
                    startTime = TimeOfDay(9, 0),
                    endTime = TimeOfDay(17, 0),
                ),
            ),
            appAssignments = mapOf(env.dummyComponent to AppAssignment.Blocked),
        )
        env.container.clockOverrideForTesting = ClockSource {
            LocalDayTime(DayOfWeek.WEDNESDAY, TimeOfDay(8, 59))
        }
        runBlocking {
            env.container.settingsRepository.updateCustomProfiles(listOf(workScheduleProfile))
            env.container.reconcileDpcFromSettings()
        }
        assertThat(env.dpm.isPackageSuspended(env.adminComponent, env.dummyPackage)).isFalse()

        // 09:00 boundary -> suspends in real OS
        env.container.clockOverrideForTesting = ClockSource {
            LocalDayTime(DayOfWeek.WEDNESDAY, TimeOfDay(9, 0))
        }
        fireScheduleAlarmBroadcast()
        assertThat(env.dpm.isPackageSuspended(env.adminComponent, env.dummyPackage)).isTrue()

        // 17:00 boundary -> unsuspends in real OS
        env.container.clockOverrideForTesting = ClockSource {
            LocalDayTime(DayOfWeek.WEDNESDAY, TimeOfDay(17, 0))
        }
        fireScheduleAlarmBroadcast()
        assertThat(env.dpm.isPackageSuspended(env.adminComponent, env.dummyPackage)).isFalse()

        // --- Part B: Real LocationManager GPS test provider + 25m exit hysteresis ---
        // Dry Toast intentionally declares only foreground location permissions (zero
        // `ACCESS_BACKGROUND_LOCATION`), refreshing geofence state while `MainActivity` is visible.
        setUpMockGpsProvider()
        scenario = ActivityScenario.launch(MainActivity::class.java)
        env.device.waitForIdle()
        val centerLat = 51.50740
        val centerLon = -0.12780
        val officeGeoProfile = CustomProfile(
            id = "prof-geo-office",
            name = "Office Geofence",
            enabled = true,
            priority = 0,
            trigger = ProfileTrigger.Geo(
                GeoTrigger(
                    latitude = centerLat,
                    longitude = centerLon,
                    radiusMeters = 200,
                    mode = GeoTriggerMode.INSIDE,
                ),
            ),
            appAssignments = mapOf(env.dummyComponent to AppAssignment.Blocked),
        )
        runBlocking {
            env.container.settingsRepository.updateCustomProfiles(listOf(officeGeoProfile))
        }

        // 1. Inside 200m zone (0m from center) -> OS suspends dummy app
        pushMockGpsFix(centerLat, centerLon)
        runBlocking {
            env.container.locationSource.refreshLocation()
            env.container.reconcileDpcFromSettings()
        }
        assertThat(env.dpm.isPackageSuspended(env.adminComponent, env.dummyPackage)).isTrue()

        // 2. Drift to ~211m north (outside 200m radius, INSIDE 200m + 25m hysteresis buffer) -> stays suspended!
        pushMockGpsFix(centerLat + 0.00190, centerLon)
        runBlocking {
            env.container.locationSource.refreshLocation()
            env.container.reconcileDpcFromSettings()
        }
        assertThat(env.dpm.isPackageSuspended(env.adminComponent, env.dummyPackage)).isTrue()

        // 3. Walk to ~550m north (outside 225m exit boundary) -> OS unsuspends dummy app!
        pushMockGpsFix(centerLat + 0.00500, centerLon)
        runBlocking {
            env.container.locationSource.refreshLocation()
            env.container.reconcileDpcFromSettings()
        }
        assertThat(env.dpm.isPackageSuspended(env.adminComponent, env.dummyPackage)).isFalse()
    }

    @Test
    fun workProfileNonOwnerUserSerialRules_neverBleedIntoOwnerDevicePolicyManagerSuspension() {
        val workProfileDummy = ComponentKey(
            packageName = env.dummyPackage,
            activityName = env.dummyActivity,
            userSerial = env.ownerUserSerial + 10L,
        )

        // 1. Blocking only Work Profile serial (!= 0L) MUST NOT suspend Personal Owner user's package
        runBlocking {
            env.container.settingsRepository.updateBaseProfile(
                BaseProfileSettings(appAssignments = mapOf(workProfileDummy to AppAssignment.Blocked)),
            )
            env.container.reconcileDpcFromSettings()
        }
        assertThat(env.dpm.isPackageSuspended(env.adminComponent, env.dummyPackage)).isFalse()

        // 2. Blocking Owner serial (0L) alongside Work Profile serial cleanly suspends Owner package
        runBlocking {
            env.container.settingsRepository.updateBaseProfile(
                BaseProfileSettings(
                    appAssignments = mapOf(
                        workProfileDummy to AppAssignment.Blocked,
                        env.dummyComponent to AppAssignment.Blocked,
                    ),
                ),
            )
            env.container.reconcileDpcFromSettings()
        }
        assertThat(env.dpm.isPackageSuspended(env.adminComponent, env.dummyPackage)).isTrue()
    }

    private fun dispatchNfcTap(tagUid: String) {
        val nfcIntent = Intent(env.targetContext, NfcTagDispatchActivity::class.java).apply {
            putExtra(NfcTagDispatchActivity.EXTRA_TEST_TAG_UID, tagUid)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        env.targetContext.startActivity(nfcIntent)
        env.device.waitForIdle()
    }

    private fun fireScheduleAlarmBroadcast() {
        env.container.lastBackgroundReconcileJobForTesting = null
        ScheduleAlarmReceiver().onReceive(
            env.targetContext,
            Intent(AndroidScheduleAlarmScheduler.ACTION_SCHEDULE_TRANSITION_ALARM),
        )
        runBlocking {
            pollFresh(3_000L) { env.container.lastBackgroundReconcileJobForTesting != null }
            env.container.lastBackgroundReconcileJobForTesting?.join()
        }
    }

    private fun setUpMockGpsProvider() {
        val selfPkg = env.targetContext.packageName
        env.device.executeShellCommand("pm grant $selfPkg android.permission.ACCESS_FINE_LOCATION")
        env.device.executeShellCommand("pm grant $selfPkg android.permission.ACCESS_COARSE_LOCATION")
        env.device.executeShellCommand("appops set $selfPkg android:mock_location allow")
        env.device.executeShellCommand("cmd location set-location-enabled true")

        runCatching { locationManager.removeTestProvider(TEST_GPS_PROVIDER) }
        locationManager.addTestProvider(
            TEST_GPS_PROVIDER,
            false,
            false,
            false,
            false,
            true,
            true,
            true,
            ProviderProperties.POWER_USAGE_LOW,
            ProviderProperties.ACCURACY_FINE,
        )
        locationManager.setTestProviderEnabled(TEST_GPS_PROVIDER, true)
    }

    private fun pushMockGpsFix(latitude: Double, longitude: Double) {
        val location = Location(TEST_GPS_PROVIDER).apply {
            this.latitude = latitude
            this.longitude = longitude
            this.accuracy = 5.0f
            this.altitude = 0.0
            this.time = System.currentTimeMillis()
            this.elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
        }
        locationManager.setTestProviderLocation(TEST_GPS_PROVIDER, location)
    }

    private companion object {
        const val TEST_GPS_PROVIDER = "dry_toast_mock_gps"
    }
}
