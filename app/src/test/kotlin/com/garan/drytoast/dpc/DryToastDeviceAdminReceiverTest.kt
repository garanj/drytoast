package com.garan.drytoast.dpc

import android.app.Application
import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.garan.drytoast.DryToastAppContainer
import com.garan.drytoast.core.model.AppAssignment
import com.garan.drytoast.core.model.BaseProfileSettings
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.CustomProfile
import com.garan.drytoast.core.model.GeneralSettings
import com.garan.drytoast.core.model.InstalledApp
import com.garan.drytoast.core.model.NfcTagEntry
import com.garan.drytoast.core.model.NfcTrigger
import com.garan.drytoast.core.model.NfcTriggerMode
import com.garan.drytoast.core.model.ProfileTrigger
import com.garan.drytoast.core.model.SavedTrigger
import com.garan.drytoast.core.model.TriggerRule
import com.garan.drytoast.core.port.PackageChangeEvent
import com.garan.drytoast.core.port.PackageIndexSource
import com.garan.drytoast.core.port.ScheduleAlarmScheduler
import com.garan.drytoast.nfc.NfcTagDispatchActivity
import com.garan.drytoast.schedule.ScheduleTransitionNotifier
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DryToastDeviceAdminReceiverTest {

    private val context: Application = ApplicationProvider.getApplicationContext()
    private lateinit var dpm: DevicePolicyManager
    private lateinit var container: DryToastAppContainer

    private val socialKey = ComponentKey("com.social.feed", "com.social.feed.MainActivity")
    private val dialerKey = ComponentKey("com.google.android.dialer", "com.google.android.dialer.MainActivity")

    @Before
    fun setUp() {
        dpm = context.getSystemService(DevicePolicyManager::class.java)
        shadowOf(context.packageManager).installPackage(
            android.content.pm.PackageInfo().apply {
                packageName = "com.social.feed"
                applicationInfo = android.content.pm.ApplicationInfo().apply {
                    packageName = "com.social.feed"
                }
            },
        )
        shadowOf(context.packageManager).installPackage(
            android.content.pm.PackageInfo().apply {
                packageName = "com.google.android.dialer"
                applicationInfo = android.content.pm.ApplicationInfo().apply {
                    packageName = "com.google.android.dialer"
                }
            },
        )
        container = DryToastAppContainer.from(context)
        container.deviceOwnerOverrideForTesting = null
        container.nowEpochMillisOverrideForTesting = 1_750_000_000_000L
        container.scheduleAlarmSchedulerOverrideForTesting = null
        container.packageIndexSourceOverrideForTesting = object : PackageIndexSource {
            override suspend fun getInstalledApps(): List<InstalledApp> = listOf(
                InstalledApp(socialKey, "Social Feed"),
                InstalledApp(dialerKey, "Phone"),
            )
            override fun observePackageChanges(): Flow<PackageChangeEvent> = emptyFlow()
        }
    }

    @After
    fun tearDown() {
        container.deviceOwnerOverrideForTesting = null
        container.nowEpochMillisOverrideForTesting = null
        container.scheduleAlarmSchedulerOverrideForTesting = null
        container.packageIndexSourceOverrideForTesting = null
    }

    @Test
    fun deviceAdminReceiver_onEnabled_onProfileProvisioningComplete_andOnDisabled_syncDpcAndNotify() = runTest {
        container.settingsRepository.updateBaseProfile(
            BaseProfileSettings(
                appAssignments = mapOf(socialKey to AppAssignment.Blocked),
            ),
        )
        container.settingsRepository.updateCustomProfiles(emptyList())

        val alarmSyncCount = AtomicInteger(0)
        container.scheduleAlarmSchedulerOverrideForTesting = object : ScheduleAlarmScheduler {
            override fun canScheduleExactAlarms(): Boolean = true
            override fun syncNextScheduleAlarm(profiles: List<CustomProfile>) {
                alarmSyncCount.incrementAndGet()
            }
        }

        val transitionEvents = AtomicInteger(0)
        val collectorJob = launch(UnconfinedTestDispatcher(testScheduler)) {
            ScheduleTransitionNotifier.events.collect {
                transitionEvents.incrementAndGet()
            }
        }

        val adminComponent = DryToastDeviceAdminReceiver.getComponentName(context)
        shadowOf(dpm).setDeviceOwner(adminComponent)
        container.deviceOwnerOverrideForTesting = true

        // 1. onEnabled enforces self-protection, reconciles blocked packages, syncs alarms, and notifies UI
        val receiver = DryToastDeviceAdminReceiver()
        receiver.onEnabled(context, Intent(DeviceAdminReceiver.ACTION_DEVICE_ADMIN_ENABLED))
        receiver.lastSyncJobForTesting?.join()

        assertThat(container.appAccessController.isDeviceOwnerFlow.value).isTrue()
        assertThat(dpm.isUninstallBlocked(adminComponent, context.packageName)).isTrue()
        assertThat(container.settingsRepository.getSettings().dpcSuspendedPackages)
            .contains("com.social.feed")
        assertThat(alarmSyncCount.get()).isAtLeast(1)
        assertThat(transitionEvents.get()).isAtLeast(1)

        // 2. onProfileProvisioningComplete also reconciles DPC + alarms and notifies transition listeners
        val syncsBeforeProvisionComplete = alarmSyncCount.get()
        val eventsBeforeProvisionComplete = transitionEvents.get()
        val receiver2 = DryToastDeviceAdminReceiver()
        receiver2.onProfileProvisioningComplete(
            context,
            Intent(DeviceAdminReceiver.ACTION_PROFILE_PROVISIONING_COMPLETE),
        )
        receiver2.lastSyncJobForTesting?.join()

        assertThat(alarmSyncCount.get()).isGreaterThan(syncsBeforeProvisionComplete)
        assertThat(transitionEvents.get()).isGreaterThan(eventsBeforeProvisionComplete)

        // 3. onDisabled refreshes Device Owner state to false and emits transition notification
        container.deviceOwnerOverrideForTesting = false
        val eventsBeforeDisable = transitionEvents.get()
        receiver2.onDisabled(context, Intent(DeviceAdminReceiver.ACTION_DEVICE_ADMIN_DISABLED))

        assertThat(container.appAccessController.isDeviceOwnerFlow.value).isFalse()
        assertThat(transitionEvents.get()).isGreaterThan(eventsBeforeDisable)

        collectorJob.cancel()
    }

    @Test
    fun nfcTagDispatchActivity_withoutForegroundSearchCollector_processesProfileAndBreakGlassTagsInBackground() =
        runTest {
            assertThat(container.nfcReaderSource.hasActiveScanCollectors).isFalse()
            assertThat(container.nfcReaderSource.hasActiveRegistrationListener).isFalse()

            val deskTrigger = SavedTrigger(
                id = "t-bg-nfc",
                name = "Desk Tag",
                trigger = ProfileTrigger.Nfc(
                    NfcTrigger(
                        tags = listOf(NfcTagEntry(uid = "04:AA:BB:11", label = "Desk")),
                        mode = NfcTriggerMode.TOGGLE_ON_TAP,
                    ),
                ),
            )
            val focusProfile = CustomProfile(
                id = "bg-focus",
                name = "Background Focus",
                enabled = true,
                activationRules = listOf(TriggerRule(listOf("t-bg-nfc"))),
                appAssignments = mapOf(socialKey to AppAssignment.Blocked),
            )
            container.settingsRepository.saveTrigger(deskTrigger)
            container.settingsRepository.updateCustomProfiles(listOf(focusProfile))
            container.settingsRepository.updateGeneralSettings(
                GeneralSettings(
                    breakGlassTagUid = "04:FF:EE:99",
                    breakGlassDurationMinutes = 15,
                ),
            )
            container.settingsRepository.updateBreakGlassUntil(null)

            val adminComponent = DryToastDeviceAdminReceiver.getComponentName(context)
            shadowOf(dpm).setDeviceOwner(adminComponent)
            container.deviceOwnerOverrideForTesting = true

            // 1. Launch headless NfcTagDispatchActivity with Profile NFC tag while no SearchViewModel is active
            val profileTapIntent = Intent(context, NfcTagDispatchActivity::class.java).apply {
                putExtra(NfcTagDispatchActivity.EXTRA_TEST_TAG_UID, "04aabb11")
            }
            Robolectric.buildActivity(NfcTagDispatchActivity::class.java, profileTapIntent).use { controller ->
                controller.create()
                assertThat(controller.get().isFinishing).isTrue()
            }
            container.lastBackgroundNfcScanJobForTesting?.join()

            assertThat(container.settingsRepository.getSettings().nfcLatches).containsKey("t-bg-nfc")
            assertThat(container.settingsRepository.getSettings().dpcSuspendedPackages)
                .contains("com.social.feed")

            // 2. Tap Break-Glass card via headless NfcTagDispatchActivity -> activates override & unsuspends app
            val breakGlassIntent = Intent(context, NfcTagDispatchActivity::class.java).apply {
                putExtra(NfcTagDispatchActivity.EXTRA_TEST_TAG_UID, "04ffee99")
            }
            Robolectric.buildActivity(NfcTagDispatchActivity::class.java, breakGlassIntent).use { controller ->
                controller.create()
                assertThat(controller.get().isFinishing).isTrue()
            }
            container.lastBackgroundNfcScanJobForTesting?.join()

            val afterBreakGlass = container.settingsRepository.getSettings()
            assertThat(afterBreakGlass.breakGlassUntilEpochMillis)
                .isEqualTo(1_750_000_000_000L + 15 * 60_000L)
            assertThat(afterBreakGlass.dpcSuspendedPackages).doesNotContain("com.social.feed")
        }
}
