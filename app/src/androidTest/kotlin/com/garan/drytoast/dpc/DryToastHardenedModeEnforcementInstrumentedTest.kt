package com.garan.drytoast.dpc

import android.content.ComponentName
import android.content.Intent
import android.provider.Settings
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.garan.drytoast.core.model.AppAccessState
import com.garan.drytoast.core.model.AppAssignment
import com.garan.drytoast.core.model.BaseProfileSettings
import com.garan.drytoast.core.model.CustomProfile
import com.garan.drytoast.core.model.DayOfWeek
import com.garan.drytoast.core.model.FrictionPolicy
import com.garan.drytoast.core.model.ProfileDefaultRule
import com.garan.drytoast.core.model.ProfileTrigger
import com.garan.drytoast.core.model.ScheduleTrigger
import com.garan.drytoast.core.model.TimeOfDay
import com.garan.drytoast.core.port.ClockSource
import com.garan.drytoast.core.port.LocalDayTime
import com.garan.drytoast.core.search.SearchItem
import com.garan.drytoast.schedule.ScheduleAlarmReceiver
import com.garan.drytoast.ui.launcher.DialerPackageResolver
import com.garan.drytoast.ui.pollFresh
import com.garan.drytoast.ui.search.SearchViewModel
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Group 2 real-OS Hardened Mode (Device Owner) integration tests covering:
 * 5. Real `ActivityTaskManagerService` launch rejection on OS-suspended `Blocked` & resting `Guarded`
 *    packages vs. authorized foreground launch after `grantGuardedSession`.
 * 6. `BLOCK_ALL` & `GUARD_ALL` system survival: active soft keyboard (`DEFAULT_INPUT_METHOD`),
 *    `com.android.settings`, and `ROLE_DIALER` remain unsuspended in real `DevicePolicyManager`.
 * 7. Headless `pm uninstall` + `pm install` bypass prevention (#301): `DryToastApplication`'s
 *    `LauncherApps.Callback` automatically re-suspends a freshly reinstalled `Blocked` APK.
 * 8. `requireRebootForSettingsChange` (`STAGED_SHADOW`): staging an unblock keeps the package
 *    OS-suspended in real `DevicePolicyManager` until `ACTION_BOOT_COMPLETED` promotes it.
 */
@RunWith(AndroidJUnit4::class)
class DryToastHardenedModeEnforcementInstrumentedTest {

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
    fun realOsLaunchGatekeeping_blocksSuspendedAppFromEnteringForegroundUntilGuardedSessionGranted() {
        val launchIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
            component = ComponentName(env.dummyPackage, env.dummyActivity)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        // 1. Blocked app is suspended in real OS -> attempting to startActivity is blocked by Android
        runBlocking {
            env.container.settingsRepository.updateBaseProfile(
                BaseProfileSettings(appAssignments = mapOf(env.dummyComponent to AppAssignment.Blocked)),
            )
            env.container.reconcileDpcFromSettings()
        }
        assertThat(env.dpm.isPackageSuspended(env.adminComponent, env.dummyPackage)).isTrue()

        runCatching { env.targetContext.startActivity(launchIntent) }
        val enteredWhileBlocked = pollFresh(1_500L) {
            env.device.currentPackageName == env.dummyPackage
        }
        assertThat(enteredWhileBlocked).isFalse()
        // Dismiss any system "App is paused/suspended" dialog before next check
        env.device.pressBack()
        env.device.pressHome()

        // 2. Resting Guarded app is also OS-suspended -> direct launch without lease is blocked by Android
        runBlocking {
            env.container.settingsRepository.updateBaseProfile(
                BaseProfileSettings(appAssignments = mapOf(env.dummyComponent to AppAssignment.Guarded())),
            )
            env.container.reconcileDpcFromSettings()
        }
        assertThat(env.dpm.isPackageSuspended(env.adminComponent, env.dummyPackage)).isTrue()

        runCatching { env.targetContext.startActivity(launchIntent) }
        val enteredWhileRestingGuarded = pollFresh(1_500L) {
            env.device.currentPackageName == env.dummyPackage
        }
        assertThat(enteredWhileRestingGuarded).isFalse()
        env.device.pressBack()
        env.device.pressHome()

        // 3. Granting a Guarded session lease unsuspends in real OS -> dummy app enters foreground cleanly!
        val granted = runBlocking {
            env.container.appAccessController.grantGuardedSession(
                component = env.dummyComponent,
                graceDurationMillis = 60_000L,
            )
        }
        assertThat(granted).isTrue()
        assertThat(env.dpm.isPackageSuspended(env.adminComponent, env.dummyPackage)).isFalse()

        env.targetContext.startActivity(launchIntent)
        val enteredAfterLease = pollFresh(5_000L) {
            env.device.currentPackageName == env.dummyPackage
        }
        assertThat(enteredAfterLease).isTrue()
    }

    @Test
    fun blockAllAndGuardAllProfiles_suspendDummyAppWhilePreservingActiveImeSettingsAndDefaultDialer() {
        val resolver = env.targetContext.contentResolver
        val activeImePkg = Settings.Secure.getString(resolver, Settings.Secure.DEFAULT_INPUT_METHOD)
            ?.substringBefore(';')
            ?.let(ComponentName::unflattenFromString)
            ?.packageName
        val dialerPkg = DialerPackageResolver.resolveDefaultDialerPackage(env.targetContext)

        env.container.clockOverrideForTesting = ClockSource {
            LocalDayTime(DayOfWeek.MONDAY, TimeOfDay(12, 0))
        }

        for (rule in listOf(ProfileDefaultRule.BLOCK_ALL, ProfileDefaultRule.GUARD_ALL)) {
            val lockdownProfile = CustomProfile(
                id = "lockdown-${rule.name.lowercase()}",
                name = "Lockdown",
                enabled = true,
                priority = 0,
                trigger = ProfileTrigger.Schedule(
                    ScheduleTrigger(
                        days = setOf(DayOfWeek.MONDAY),
                        startTime = TimeOfDay(9, 0),
                        endTime = TimeOfDay(17, 0),
                    ),
                ),
                defaultRule = rule,
            )
            runBlocking {
                env.container.settingsRepository.updateCustomProfiles(listOf(lockdownProfile))
                env.container.reconcileDpcFromSettings()
            }

            assertThat(env.dpm.isPackageSuspended(env.adminComponent, env.dummyPackage)).isTrue()
            assertThat(env.dpm.isPackageSuspended(env.adminComponent, env.targetContext.packageName)).isFalse()
            assertThat(env.dpm.isPackageSuspended(env.adminComponent, "com.android.settings")).isFalse()
            if (dialerPkg.isNotBlank()) {
                assertThat(env.dpm.isPackageSuspended(env.adminComponent, dialerPkg)).isFalse()
            }
            if (!activeImePkg.isNullOrBlank()) {
                assertThat(env.dpm.isPackageSuspended(env.adminComponent, activeImePkg)).isFalse()
            }
        }
    }

    @Test
    fun headlessUninstallAndReinstallOfBlockedApp_automaticallyResuspendsFreshApkViaLauncherAppsCallback() {
        // 1. Block dummy app -> OS suspends it
        runBlocking {
            env.container.settingsRepository.updateBaseProfile(
                BaseProfileSettings(appAssignments = mapOf(env.dummyComponent to AppAssignment.Blocked)),
            )
            env.container.reconcileDpcFromSettings()
        }
        assertThat(env.dpm.isPackageSuspended(env.adminComponent, env.dummyPackage)).isTrue()

        // 2. Uninstall dummy app via real OS PackageManager while MainActivity is closed
        val uninstallOut = env.device.executeShellCommand("pm uninstall ${env.dummyPackage}")
        assertThat(uninstallOut).contains("Success")
        env.device.executeShellCommand("am wait-for-broadcast-idle")

        // Tombstone Blocked rule MUST remain preserved in DataStore (#301)
        val settingsWhileUninstalled = runBlocking { env.container.settingsRepository.getSettings() }
        assertThat(settingsWhileUninstalled.baseProfile.appAssignments[env.dummyComponent])
            .isEqualTo(AppAssignment.Blocked)

        // 3. Reinstall dummy-app.apk (fresh install starts unsuspended in PackageManagerService) ->
        //    DryToastApplication's process-scoped LauncherApps.Callback must wake headlessly and re-suspend!
        val reinstallOut = env.installBundledDummyApk()
        assertThat(reinstallOut).contains("Success")

        val autoResuspended = pollFresh(8_000L) {
            env.dpm.isPackageSuspended(env.adminComponent, env.dummyPackage)
        }
        assertThat(autoResuspended).isTrue()
    }

    @Test
    fun requireRebootStagedShadow_keepsBlockedAppSuspendedInOsUntilBootCompletedPromotion() {
        // 1. Block dummy app AND enable Require Reboot for Settings Change on live configuration
        runBlocking {
            env.container.settingsRepository.updateBaseProfile(
                BaseProfileSettings(appAssignments = mapOf(env.dummyComponent to AppAssignment.Blocked)),
            )
            env.container.settingsRepository.transformGeneralSettings {
                it.copy(requireRebootForSettingsChange = true)
            }
            env.container.reconcileDpcFromSettings()
        }
        assertThat(env.dpm.isPackageSuspended(env.adminComponent, env.dummyPackage)).isTrue()

        // 2. Attempt to unblock dummy app -> staged in shadow only; live OS suspension MUST hold firm!
        runBlocking {
            env.container.settingsRepository.updateBaseProfile(BaseProfileSettings())
            env.container.reconcileDpcFromSettings()
        }
        val stagedState = runBlocking { env.container.settingsRepository.getSettings() }
        assertThat(stagedState.stagedShadow).isNotNull()
        assertThat(stagedState.baseProfile.appAssignments[env.dummyComponent])
            .isEqualTo(AppAssignment.Blocked)
        assertThat(env.dpm.isPackageSuspended(env.adminComponent, env.dummyPackage)).isTrue()

        // 3. Dispatch BOOT_COMPLETED to ScheduleAlarmReceiver -> promotes staged shadow & unsuspends in OS!
        env.container.lastBackgroundReconcileJobForTesting = null
        ScheduleAlarmReceiver().onReceive(
            env.targetContext,
            Intent(Intent.ACTION_BOOT_COMPLETED),
        )
        runBlocking {
            pollFresh(3_000L) { env.container.lastBackgroundReconcileJobForTesting != null }
            env.container.lastBackgroundReconcileJobForTesting?.join()
        }

        val promoted = pollFresh(5_000L) {
            !env.dpm.isPackageSuspended(env.adminComponent, env.dummyPackage)
        }
        assertThat(promoted).isTrue()
        val afterBootSettings = runBlocking { env.container.settingsRepository.getSettings() }
        assertThat(afterBootSettings.stagedShadow).isNull()
        assertThat(afterBootSettings.baseProfile.appAssignments).isEmpty()
    }

    @Test
    fun midCheckpointBlockedScheduleTransition_refusesDpcSessionLeaseAndKeepsPackageSuspendedInRealOs() {
        val bedtimeProfile = CustomProfile(
            id = "prof-bedtime-dpc",
            name = "Bedtime Lockdown",
            enabled = true,
            priority = 0,
            trigger = ProfileTrigger.Schedule(
                ScheduleTrigger(
                    days = setOf(DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY),
                    startTime = TimeOfDay(22, 0),
                    endTime = TimeOfDay(6, 0),
                ),
            ),
            appAssignments = mapOf(env.dummyComponent to AppAssignment.Blocked),
        )
        env.container.clockOverrideForTesting = ClockSource {
            LocalDayTime(DayOfWeek.WEDNESDAY, TimeOfDay(21, 59))
        }
        runBlocking {
            env.container.settingsRepository.updateBaseProfile(
                BaseProfileSettings(appAssignments = mapOf(env.dummyComponent to AppAssignment.Guarded())),
            )
            env.container.settingsRepository.updateCustomProfiles(listOf(bedtimeProfile))
            env.container.reconcileDpcFromSettings()
        }
        assertThat(env.dpm.isPackageSuspended(env.adminComponent, env.dummyPackage)).isTrue()

        val vmStore = ViewModelStore()
        try {
            val vm = ViewModelProvider(
                vmStore,
                object : ViewModelProvider.Factory {
                    @Suppress("UNCHECKED_CAST")
                    override fun <T : ViewModel> create(modelClass: Class<T>): T = SearchViewModel(
                        packageIndexSource = env.container.packageIndexSource,
                        hapticEngine = env.container.hapticEngine,
                        dialerPackageResolver = env.container.dialerPackageResolver,
                        settingsRepository = env.container.settingsRepository,
                        clockSource = env.container.activeClockSource,
                        scheduleAlarmScheduler = env.container.scheduleAlarmScheduler,
                        capabilityChecker = env.container.capabilityChecker,
                        locationSource = env.container.locationSource,
                        nfcReaderSource = env.container.nfcReaderSource,
                        appAccessController = env.container.appAccessController,
                        nowEpochMillisProvider = env.container.activeNowEpochMillisProvider,
                        runtimeCoordinator = env.container.profileRuntimeCoordinator,
                    ) as T
                },
            )[SearchViewModel::class.java]

            val policy = FrictionPolicy.TimedDelay(15)
            vm.openFriction(
                app = SearchItem.App(env.dummyComponent, "Dummy App", AppAccessState.Guarded(policy)),
                policy = policy,
            )
            assertThat(vm.uiState.value.activeFriction).isNotNull()

            // Clock crosses 22:00 Bedtime boundary BEFORE any OS schedule alarm fires (#309)
            env.container.clockOverrideForTesting = ClockSource {
                LocalDayTime(DayOfWeek.WEDNESDAY, TimeOfDay(22, 0))
            }
            var authorizedLaunchCalled = false
            vm.confirmFrictionAndLaunch(env.dummyComponent) {
                authorizedLaunchCalled = true
            }

            assertThat(pollFresh(3_000L) { vm.uiState.value.activeFriction == null }).isTrue()
            assertThat(authorizedLaunchCalled).isFalse()
            assertThat(env.dpm.isPackageSuspended(env.adminComponent, env.dummyPackage)).isTrue()

            val launchIntent = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
                component = ComponentName(env.dummyPackage, env.dummyActivity)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { env.targetContext.startActivity(launchIntent) }
            val enteredForeground = pollFresh(1_500L) {
                env.device.currentPackageName == env.dummyPackage
            }
            assertThat(enteredForeground).isFalse()
            env.device.pressBack()
            env.device.pressHome()
        } finally {
            vmStore.clear()
        }
    }
}
