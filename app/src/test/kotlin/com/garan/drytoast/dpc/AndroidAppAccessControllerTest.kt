package com.garan.drytoast.dpc

import android.Manifest
import android.app.Activity
import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.UserManager
import androidx.test.core.app.ApplicationProvider
import com.garan.drytoast.DryToastAppContainer
import com.garan.drytoast.core.model.AppAssignment
import com.garan.drytoast.core.model.BaseProfileSettings
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.CustomProfile
import com.garan.drytoast.core.model.DayOfWeek
import com.garan.drytoast.core.model.NfcLatchState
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
import com.garan.drytoast.settings.SettingsLockReceiver
import com.garan.drytoast.ui.settings.FakeSettingsRepository
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AndroidAppAccessControllerTest {

    private lateinit var context: Context
    private lateinit var fakeRepository: FakeSettingsRepository
    private lateinit var recordingBridge: RecordingDpcPolicyBridge
    private lateinit var controller: AndroidAppAccessController
    private var currentNowMillis: Long = 1_000_000L

    private val dialerKey = ComponentKey("com.google.android.dialer", "DialtactsActivity")
    private val instagramKey = ComponentKey("com.instagram.android", "MainActivity")
    private val tiktokKey = ComponentKey("com.zhiliaoapp.musically", "MainActivity")
    private val youtubeKey = ComponentKey("com.google.android.youtube", "HomeActivity")
    private val dryToastSelfKey = ComponentKey("com.garan.drytoast", "MainActivity")
    private val systemSettingsKey = ComponentKey("com.android.settings", "Settings")
    private val systemUiKey = ComponentKey("com.android.systemui", "SystemUIService")

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        fakeRepository = FakeSettingsRepository()
        recordingBridge = RecordingDpcPolicyBridge(isDeviceOwner = false)
        currentNowMillis = 1_000_000L
        controller = AndroidAppAccessController(
            context = context,
            settingsRepository = fakeRepository,
            bridge = recordingBridge,
            nowEpochMillisProvider = { currentNowMillis },
        )
    }

    @Test
    fun manifestRegistration_exportsDryToastDeviceAdminReceiverWithBindDeviceAdminPermission() {
        val pm = context.packageManager
        val component = DryToastDeviceAdminReceiver.getComponentName(context)
        val receiverInfo = pm.getReceiverInfo(component, PackageManager.GET_META_DATA)

        assertThat(receiverInfo.exported).isTrue()
        assertThat(receiverInfo.permission).isEqualTo(Manifest.permission.BIND_DEVICE_ADMIN)
        assertThat(receiverInfo.metaData?.getInt(DeviceAdminReceiver.DEVICE_ADMIN_META_DATA, 0))
            .isNotEqualTo(0)

        val provisioningComponent = ComponentName(context, DryToastProvisioningActivity::class.java)
        val activityInfo = pm.getActivityInfo(provisioningComponent, 0)
        assertThat(activityInfo.exported).isTrue()
        assertThat(activityInfo.permission).isEqualTo(Manifest.permission.BIND_DEVICE_ADMIN)
    }

    @Test
    fun dryToastProvisioningActivity_handlesGetProvisioningModeAndAdminPolicyCompliance() {
        val getModeIntent = Intent(DevicePolicyManager.ACTION_GET_PROVISIONING_MODE)
        Robolectric.buildActivity(DryToastProvisioningActivity::class.java, getModeIntent).use { controller ->
            controller.setup()
            val activity = controller.get()
            val shadowActivity = Shadows.shadowOf(activity)
            assertThat(shadowActivity.resultCode).isEqualTo(Activity.RESULT_OK)
            assertThat(
                shadowActivity.resultIntent.getIntExtra(
                    DevicePolicyManager.EXTRA_PROVISIONING_MODE,
                    -1,
                ),
            ).isEqualTo(DevicePolicyManager.PROVISIONING_MODE_FULLY_MANAGED_DEVICE)
            assertThat(activity.isFinishing).isTrue()
        }

        val complianceIntent = Intent(DevicePolicyManager.ACTION_ADMIN_POLICY_COMPLIANCE)
        Robolectric.buildActivity(DryToastProvisioningActivity::class.java, complianceIntent).use { controller ->
            controller.setup()
            val activity = controller.get()
            val shadowActivity = Shadows.shadowOf(activity)
            assertThat(shadowActivity.resultCode).isEqualTo(Activity.RESULT_OK)
            assertThat(activity.isFinishing).isTrue()
        }
    }

    @Test
    fun standardMode_whenNotDeviceOwner_performsZeroDpcOperations() = runTest {
        recordingBridge.isDeviceOwner = false

        assertThat(controller.isDeviceOwner()).isFalse()
        assertThat(controller.isDeviceOwnerFlow.value).isFalse()

        val selfProtected = controller.enforceHardenedSelfProtection()
        val suspended = controller.reconcileBlockedPackages(
            blockedComponents = setOf(instagramKey, tiktokKey),
            defaultDialerPackage = dialerKey.packageName,
        )
        val directSuspend = controller.setPackagesSuspended(setOf(instagramKey), suspended = true)

        assertThat(selfProtected).isFalse()
        assertThat(suspended).isEmpty()
        assertThat(directSuspend).isFalse()
        assertThat(recordingBridge.suspendCalls).isEmpty()
        assertThat(recordingBridge.uninstallBlockedCalls).isEmpty()
        assertThat(recordingBridge.userControlDisabledCalls).isEmpty()
        assertThat(recordingBridge.persistentHomeAddedCalls).isEqualTo(0)
        assertThat(recordingBridge.backupServiceEnabledCalls).isEmpty()
    }

    @Test
    fun hardenedMode_enforceSelfProtection_blocksUninstallAndUserControlAndSetsPersistentHome() = runTest {
        recordingBridge.isDeviceOwner = true

        val applied = controller.enforceHardenedSelfProtection()

        assertThat(applied).isTrue()
        assertThat(controller.isDeviceOwnerFlow.value).isTrue()
        assertThat(recordingBridge.uninstallBlockedCalls).containsExactly("com.garan.drytoast" to true)
        assertThat(recordingBridge.userControlDisabledCalls).containsExactly(listOf("com.garan.drytoast"))
        assertThat(recordingBridge.addedUserRestrictions).containsExactly(
            UserManager.DISALLOW_SAFE_BOOT,
            UserManager.DISALLOW_ADD_USER,
            UserManager.DISALLOW_CONFIG_DATE_TIME,
        )
        assertThat(recordingBridge.persistentHomeAddedCalls).isEqualTo(1)
        assertThat(recordingBridge.backupServiceEnabledCalls).containsExactly(true)
        assertThat(recordingBridge.organizationNameCalls)
            .containsExactly(AndroidAppAccessController.HARDENED_ORGANIZATION_NAME)
        assertThat(recordingBridge.shortSupportMessageCalls)
            .containsExactly(AndroidAppAccessController.HARDENED_SHORT_SUPPORT_MESSAGE)
    }

    @Test
    fun hardenedMode_blockNewAppInstalls_enforcesAndClearsDisallowInstallApps() = runTest {
        recordingBridge.isDeviceOwner = true

        // Default is false -> DISALLOW_INSTALL_APPS is not added
        controller.enforceHardenedSelfProtection()
        assertThat(recordingBridge.addedUserRestrictions).doesNotContain(UserManager.DISALLOW_INSTALL_APPS)
        assertThat(recordingBridge.clearedUserRestrictions).doesNotContain(UserManager.DISALLOW_INSTALL_APPS)

        // Enable blockNewAppInstalls -> adds DISALLOW_INSTALL_APPS
        val currentGeneral = fakeRepository.getSettings().general
        fakeRepository.updateGeneralSettings(currentGeneral.copy(blockNewAppInstalls = true))
        recordingBridge.addedUserRestrictions.clear()
        controller.enforceHardenedSelfProtection()
        assertThat(recordingBridge.addedUserRestrictions).contains(UserManager.DISALLOW_INSTALL_APPS)

        // Reconciling again while unchanged does not emit duplicate DISALLOW_INSTALL_APPS calls
        recordingBridge.addedUserRestrictions.clear()
        controller.reconcileBlockedPackages(emptySet(), defaultDialerPackage = dialerKey.packageName)
        assertThat(recordingBridge.addedUserRestrictions).doesNotContain(UserManager.DISALLOW_INSTALL_APPS)

        // Disable blockNewAppInstalls -> clears DISALLOW_INSTALL_APPS immediately on next reconcile
        fakeRepository.updateGeneralSettings(currentGeneral.copy(blockNewAppInstalls = false))
        recordingBridge.clearedUserRestrictions.clear()
        controller.reconcileBlockedPackages(emptySet(), defaultDialerPackage = dialerKey.packageName)
        assertThat(recordingBridge.clearedUserRestrictions).containsExactly(UserManager.DISALLOW_INSTALL_APPS)
    }

    @Test
    fun hardenedMode_breakGlassActive_temporarilyLiftsDisallowInstallAppsAndRestoresOnExpiry() = runTest {
        recordingBridge.isDeviceOwner = true

        // Enable blockNewAppInstalls -> DISALLOW_INSTALL_APPS added
        val currentGeneral = fakeRepository.getSettings().general
        fakeRepository.updateGeneralSettings(currentGeneral.copy(blockNewAppInstalls = true))
        controller.reconcileBlockedPackages(
            blockedComponents = setOf(instagramKey),
            defaultDialerPackage = dialerKey.packageName,
        )
        assertThat(recordingBridge.addedUserRestrictions).contains(UserManager.DISALLOW_INSTALL_APPS)

        // Activate Break-Glass for 30 minutes -> clears DISALLOW_INSTALL_APPS without mutating general setting
        recordingBridge.clearedUserRestrictions.clear()
        recordingBridge.addedUserRestrictions.clear()
        fakeRepository.updateBreakGlassUntil(currentNowMillis + 30 * 60_000L)
        controller.reconcileBlockedPackages(
            blockedComponents = emptySet(),
            defaultDialerPackage = dialerKey.packageName,
        )
        assertThat(recordingBridge.clearedUserRestrictions).contains(UserManager.DISALLOW_INSTALL_APPS)
        assertThat(fakeRepository.getSettings().general.blockNewAppInstalls).isTrue()

        // Advance past Break-Glass expiry -> DISALLOW_INSTALL_APPS is automatically restored
        recordingBridge.addedUserRestrictions.clear()
        currentNowMillis += 31 * 60_000L
        controller.reconcileBlockedPackages(
            blockedComponents = setOf(instagramKey),
            defaultDialerPackage = dialerKey.packageName,
        )
        assertThat(recordingBridge.addedUserRestrictions).contains(UserManager.DISALLOW_INSTALL_APPS)
    }

    @Test
    fun hardenedMode_customLockScreenText_appliesOwnerNameAndOptionalInfoAndClearsWhenBlank() = runTest {
        recordingBridge.isDeviceOwner = true

        // Custom owner name + optional info line
        val baseGeneral = fakeRepository.getSettings().general
        fakeRepository.updateGeneralSettings(
            baseGeneral.copy(
                hardenedOwnerName = "Garan",
                hardenedLockScreenInfo = "If found, call 555-0199",
            ),
        )
        controller.enforceHardenedSelfProtection()
        assertThat(recordingBridge.organizationNameCalls).containsExactly("Garan")
        assertThat(recordingBridge.lockScreenInfoCalls).containsExactly("If found, call 555-0199")

        // Clearing both reverts owner name to "Dry Toast" and clears lock screen info with null
        fakeRepository.updateGeneralSettings(
            baseGeneral.copy(
                hardenedOwnerName = "   ",
                hardenedLockScreenInfo = "",
            ),
        )
        recordingBridge.organizationNameCalls.clear()
        recordingBridge.lockScreenInfoCalls.clear()
        controller.reconcileBlockedPackages(emptySet(), defaultDialerPackage = dialerKey.packageName)
        assertThat(recordingBridge.organizationNameCalls).containsExactly("Dry Toast")
        assertThat(recordingBridge.lockScreenInfoCalls).containsExactly(null)
    }

    @Test
    fun reconcileBlockedPackages_appliesDiffOnly_andAvoidsRedundantDpcCalls() = runTest {
        recordingBridge.isDeviceOwner = true

        // 1. Initial block of Instagram + TikTok -> 1 suspend call with both packages
        val firstSuspended = controller.reconcileBlockedPackages(
            blockedComponents = setOf(instagramKey, tiktokKey),
            defaultDialerPackage = dialerKey.packageName,
        )
        assertThat(firstSuspended).containsExactly("com.instagram.android", "com.zhiliaoapp.musically")
        assertThat(recordingBridge.suspendCalls).containsExactly(
            SuspendCall(
                packages = listOf("com.instagram.android", "com.zhiliaoapp.musically"),
                suspended = true,
            ),
        )
        assertThat(fakeRepository.getSettings().dpcSuspendedPackages)
            .containsExactly("com.instagram.android", "com.zhiliaoapp.musically")

        // 2. Reconcile identical set (e.g. minute tick) -> ZERO additional DPC calls!
        recordingBridge.suspendCalls.clear()
        val secondSuspended = controller.reconcileBlockedPackages(
            blockedComponents = setOf(instagramKey, tiktokKey),
            defaultDialerPackage = dialerKey.packageName,
        )
        assertThat(secondSuspended).containsExactly("com.instagram.android", "com.zhiliaoapp.musically")
        assertThat(recordingBridge.suspendCalls).isEmpty()

        // 3. Unblock TikTok and block YouTube -> only YouTube is suspended and only TikTok is unsuspended
        val thirdSuspended = controller.reconcileBlockedPackages(
            blockedComponents = setOf(instagramKey, youtubeKey),
            defaultDialerPackage = dialerKey.packageName,
        )
        assertThat(thirdSuspended).containsExactly("com.instagram.android", "com.google.android.youtube")
        assertThat(recordingBridge.suspendCalls).containsExactly(
            SuspendCall(packages = listOf("com.google.android.youtube"), suspended = true),
            SuspendCall(packages = listOf("com.zhiliaoapp.musically"), suspended = false),
        )
        assertThat(fakeRepository.getSettings().dpcSuspendedPackages)
            .containsExactly("com.instagram.android", "com.google.android.youtube")

        // 4. All profiles end (empty blocked set) -> both Instagram and YouTube are unsuspended
        recordingBridge.suspendCalls.clear()
        val fourthSuspended = controller.reconcileBlockedPackages(
            blockedComponents = emptySet(),
            defaultDialerPackage = dialerKey.packageName,
        )
        assertThat(fourthSuspended).isEmpty()
        assertThat(recordingBridge.suspendCalls).containsExactly(
            SuspendCall(
                packages = listOf("com.google.android.youtube", "com.instagram.android"),
                suspended = false,
            ),
        )
        assertThat(fakeRepository.getSettings().dpcSuspendedPackages).isEmpty()
    }

    @Test
    fun reconcileBlockedPackages_neverSuspendsDefaultDialerDryToastOrProtectedSystemPackages() = runTest {
        recordingBridge.isDeviceOwner = true

        val suspended = controller.reconcileBlockedPackages(
            blockedComponents = setOf(
                dialerKey,
                dryToastSelfKey,
                systemSettingsKey,
                systemUiKey,
                ComponentKey("android", "ResolverActivity"),
                ComponentKey("com.android.phone", "EmergencyDialer"),
                instagramKey,
            ),
            defaultDialerPackage = dialerKey.packageName,
        )

        // Only Instagram may be suspended; Dialer, Dry Toast, Settings, SystemUI, Phone, and "android" are protected
        assertThat(suspended).containsExactly("com.instagram.android")
        assertThat(recordingBridge.suspendCalls).containsExactly(
            SuspendCall(packages = listOf("com.instagram.android"), suspended = true),
        )
    }

    @Test
    fun reconcileBlockedPackages_recoversPersistedSuspendedSetAfterProcessRestartAndUnsuspendsWhenProfileEnds() =
        runTest {
            recordingBridge.isDeviceOwner = true

            // Session 1: Suspend Instagram and TikTok
            controller.reconcileBlockedPackages(
                blockedComponents = setOf(instagramKey, tiktokKey),
                defaultDialerPackage = dialerKey.packageName,
            )
            assertThat(fakeRepository.getSettings().dpcSuspendedPackages)
                .containsExactly("com.instagram.android", "com.zhiliaoapp.musically")

            // Simulate process restart: new AndroidAppAccessController instance with empty in-memory state,
            // sharing the same persisted SettingsRepository
            val freshBridge = RecordingDpcPolicyBridge(isDeviceOwner = true)
            val restartedController = AndroidAppAccessController(
                context = context,
                settingsRepository = fakeRepository,
                bridge = freshBridge,
            )

            // Profile ends after process restart (blockedComponents is now empty)
            val remaining = restartedController.reconcileBlockedPackages(
                blockedComponents = emptySet(),
                defaultDialerPackage = dialerKey.packageName,
            )

            assertThat(remaining).isEmpty()
            assertThat(freshBridge.suspendCalls).containsExactly(
                SuspendCall(
                    packages = listOf("com.instagram.android", "com.zhiliaoapp.musically"),
                    suspended = false,
                ),
            )
            assertThat(fakeRepository.getSettings().dpcSuspendedPackages).isEmpty()
        }

    @Test
    fun reconcileBlockedPackages_handlesPartialOsRejectionAndRetriesRejectedPackageOnNextPass() = runTest {
        recordingBridge.isDeviceOwner = true
        // Simulate OS temporarily refusing to suspend TikTok (returning it in failed array)
        recordingBridge.packagesRefusedToSuspend = setOf("com.zhiliaoapp.musically")

        val firstPass = controller.reconcileBlockedPackages(
            blockedComponents = setOf(instagramKey, tiktokKey),
            defaultDialerPackage = dialerKey.packageName,
        )
        assertThat(firstPass).containsExactly("com.instagram.android")
        assertThat(fakeRepository.getSettings().dpcSuspendedPackages).containsExactly("com.instagram.android")

        // Next pass: OS now allows suspending TikTok -> only TikTok is retried and succeeds
        recordingBridge.packagesRefusedToSuspend = emptySet()
        recordingBridge.suspendCalls.clear()
        val secondPass = controller.reconcileBlockedPackages(
            blockedComponents = setOf(instagramKey, tiktokKey),
            defaultDialerPackage = dialerKey.packageName,
        )
        assertThat(secondPass).containsExactly("com.instagram.android", "com.zhiliaoapp.musically")
        assertThat(recordingBridge.suspendCalls).containsExactly(
            SuspendCall(packages = listOf("com.zhiliaoapp.musically"), suspended = true),
        )
    }

    @Test
    fun deactivateHardenedMode_unsuspendsAllAppsClearsSelfProtectionAndRelinquishesDeviceOwner() = runTest {
        recordingBridge.isDeviceOwner = true
        fakeRepository.updateBaseProfile(
            BaseProfileSettings(
                appAssignments = mapOf(
                    instagramKey to AppAssignment.Blocked,
                    youtubeKey to AppAssignment.Guarded(),
                ),
            ),
        )
        controller.reconcileBlockedPackages(
            blockedComponents = setOf(instagramKey, tiktokKey),
            defaultDialerPackage = dialerKey.packageName,
        )
        recordingBridge.suspendCalls.clear()

        val deactivated = controller.deactivateHardenedMode()

        assertThat(deactivated).isTrue()
        // Unsuspends both actively suspended packages (Instagram, TikTok) and configured packages (YouTube)
        assertThat(recordingBridge.suspendCalls).containsExactly(
            SuspendCall(
                packages = listOf(
                    "com.google.android.youtube",
                    "com.instagram.android",
                    "com.zhiliaoapp.musically",
                ),
                suspended = false,
            ),
        )
        assertThat(recordingBridge.persistentHomeClearedPackages).containsExactly("com.garan.drytoast")
        assertThat(recordingBridge.clearedUserRestrictions).containsExactly(
            UserManager.DISALLOW_SAFE_BOOT,
            UserManager.DISALLOW_ADD_USER,
            UserManager.DISALLOW_CONFIG_DATE_TIME,
            UserManager.DISALLOW_INSTALL_APPS,
        )
        assertThat(recordingBridge.organizationNameCalls.last()).isNull()
        assertThat(recordingBridge.shortSupportMessageCalls.last()).isNull()
        assertThat(recordingBridge.lockScreenInfoCalls.last()).isNull()
        assertThat(recordingBridge.userControlDisabledCalls.last()).isEmpty()
        assertThat(recordingBridge.uninstallBlockedCalls.last()).isEqualTo("com.garan.drytoast" to false)
        assertThat(recordingBridge.clearedDeviceOwnerPackages).containsExactly("com.garan.drytoast")
        assertThat(controller.isDeviceOwnerFlow.value).isFalse()
        assertThat(fakeRepository.getSettings().dpcSuspendedPackages).isEmpty()
    }

    @Test
    fun settingsLockReceiver_disableHardenedModeBroadcast_triggersFullCleanupViaAdb() = runTest {
        recordingBridge.isDeviceOwner = true
        controller.reconcileBlockedPackages(
            blockedComponents = setOf(instagramKey),
            defaultDialerPackage = dialerKey.packageName,
        )
        recordingBridge.suspendCalls.clear()

        val testDispatcher = UnconfinedTestDispatcher(testScheduler)
        val receiver = SettingsLockReceiver(
            settingsRepositoryOverride = fakeRepository,
            appAccessControllerOverride = controller,
            ioDispatcher = testDispatcher,
        )

        receiver.onReceive(context, Intent(SettingsLockReceiver.ACTION_DISABLE_HARDENED_MODE))

        assertThat(recordingBridge.suspendCalls).containsExactly(
            SuspendCall(packages = listOf("com.instagram.android"), suspended = false),
        )
        assertThat(recordingBridge.clearedDeviceOwnerPackages).containsExactly("com.garan.drytoast")
        assertThat(controller.isDeviceOwnerFlow.value).isFalse()
    }

    @Test
    fun realShadowDevicePolicyManager_endToEndProvisioningAndScheduleAlarmBackgroundSuspension() = runTest {
        val container = DryToastAppContainer.from(context)
        val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        val shadowDpm = Shadows.shadowOf(dpm)
        val shadowPm = Shadows.shadowOf(context.packageManager)
        val adminComponent = DryToastDeviceAdminReceiver.getComponentName(context)

        shadowPm.installPackage(
            android.content.pm.PackageInfo().apply {
                packageName = "com.instagram.android"
                applicationInfo = android.content.pm.ApplicationInfo().apply {
                    packageName = "com.instagram.android"
                }
            },
        )

        try {
            // 1. Configure a schedule profile blocking Instagram on Monday 09:00..17:00
            val workProfile = CustomProfile(
                id = "work",
                name = "Work",
                enabled = true,
                priority = 0,
                trigger = ProfileTrigger.Schedule(
                    ScheduleTrigger(
                        days = setOf(DayOfWeek.MONDAY),
                        startTime = TimeOfDay(9, 0),
                        endTime = TimeOfDay(17, 0),
                    ),
                ),
                appAssignments = mapOf(instagramKey to AppAssignment.Blocked),
            )
            container.settingsRepository.updateBaseProfile(BaseProfileSettings())
            container.settingsRepository.updateCustomProfiles(listOf(workProfile))
            container.clockOverrideForTesting = ClockSource {
                LocalDayTime(DayOfWeek.MONDAY, TimeOfDay(10, 0))
            }

            // 2. Provision DryToastDeviceAdminReceiver as Device Owner in ShadowDevicePolicyManager
            shadowDpm.setActiveAdmin(adminComponent)
            shadowDpm.setDeviceOwner(adminComponent)
            assertThat(container.appAccessController.isDeviceOwner()).isTrue()

            // 3. Reconcile from background (as ScheduleAlarmReceiver / DryToastDeviceAdminReceiver does)
            container.appAccessController.enforceHardenedSelfProtection()
            container.reconcileDpcFromSettings()

            assertThat(dpm.isUninstallBlocked(adminComponent, context.packageName)).isTrue()
            assertThat(container.settingsRepository.getSettings().dpcSuspendedPackages)
                .containsExactly("com.instagram.android")

            // 4. Advance clock past 17:00 (profile inactive) and trigger ScheduleAlarmReceiver
            container.clockOverrideForTesting = ClockSource {
                LocalDayTime(DayOfWeek.MONDAY, TimeOfDay(18, 0))
            }
            container.reconcileDpcFromSettings()

            assertThat(container.settingsRepository.getSettings().dpcSuspendedPackages).isEmpty()

            // 5. Deactivate Hardened Mode
            container.appAccessController.deactivateHardenedMode()
            assertThat(dpm.isUninstallBlocked(adminComponent, context.packageName)).isFalse()
        } finally {
            container.clockOverrideForTesting = null
            container.deviceOwnerOverrideForTesting = null
            container.settingsRepository.updateDpcSuspendedPackages(emptySet())
            container.settingsRepository.updateCustomProfiles(emptyList())
        }
    }

    @Test
    fun backgroundReconcile_prunesCompanionInvalidatedNfcLatchesEvenInStandardMode() = runTest {
        val container = DryToastAppContainer.from(context)
        try {
            container.deviceOwnerOverrideForTesting = false
            val scheduleTrigger = SavedTrigger(
                id = "trig-schedule",
                name = "Work Hours",
                trigger = ProfileTrigger.Schedule(
                    ScheduleTrigger(
                        days = setOf(DayOfWeek.MONDAY),
                        startTime = TimeOfDay(9, 0),
                        endTime = TimeOfDay(17, 0),
                    ),
                ),
            )
            val nfcTrigger = SavedTrigger(
                id = "trig-nfc",
                name = "Desk Tag",
                trigger = ProfileTrigger.Nfc(
                    NfcTrigger(
                        tags = listOf(NfcTagEntry("04:A1:B2:C3", "Desk")),
                        mode = NfcTriggerMode.TOGGLE_ON_TAP,
                    ),
                ),
            )
            val profile = CustomProfile(
                id = "work-nfc",
                name = "Work NFC",
                enabled = true,
                priority = 0,
                activationRules = listOf(TriggerRule(listOf("trig-schedule", "trig-nfc"))),
                appAssignments = mapOf(instagramKey to AppAssignment.Blocked),
            )
            container.settingsRepository.saveTrigger(scheduleTrigger)
            container.settingsRepository.saveTrigger(nfcTrigger)
            container.settingsRepository.updateCustomProfiles(listOf(profile))
            container.settingsRepository.updateNfcLatches(
                mapOf(
                    "trig-nfc" to NfcLatchState(
                        triggerId = "trig-nfc",
                        latchedAtEpochMillis = 1_000L,
                        latchedByTagUid = "04:A1:B2:C3",
                    ),
                ),
            )

            // At 18:00 Monday (schedule ended), background reconciliation must unlatch and persist empty latches
            container.clockOverrideForTesting = ClockSource {
                LocalDayTime(DayOfWeek.MONDAY, TimeOfDay(18, 0))
            }
            container.reconcileDpcFromSettings()

            assertThat(container.settingsRepository.getSettings().nfcLatches).isEmpty()
        } finally {
            container.clockOverrideForTesting = null
            container.deviceOwnerOverrideForTesting = null
            container.settingsRepository.updateNfcLatches(emptyMap())
            container.settingsRepository.updateCustomProfiles(emptyList())
            container.settingsRepository.deleteTrigger("trig-schedule")
            container.settingsRepository.deleteTrigger("trig-nfc")
        }
    }

    @Test
    fun guardedComponents_suspendedAtRest_unsuspendedDuringGraceLease_andResuspendedWhenLeaseExpires() = runTest {
        recordingBridge.isDeviceOwner = true

        // 1. At rest: Instagram is Blocked, YouTube and Dialer are Guarded -> Instagram and YouTube suspended
        val suspendedAtRest = controller.reconcileBlockedPackages(
            blockedComponents = setOf(instagramKey),
            defaultDialerPackage = dialerKey.packageName,
            guardedComponents = setOf(youtubeKey, dialerKey),
        )
        assertThat(suspendedAtRest).containsExactly("com.instagram.android", "com.google.android.youtube")
        assertThat(recordingBridge.suspendCalls).containsExactly(
            SuspendCall(
                packages = listOf("com.google.android.youtube", "com.instagram.android"),
                suspended = true,
            ),
        )

        // 2. User completes friction gate for YouTube with 5-minute grace period
        recordingBridge.suspendCalls.clear()
        val granted = controller.grantGuardedSession(
            component = youtubeKey,
            graceDurationMillis = 5 * 60_000L,
            defaultDialerPackage = dialerKey.packageName,
        )
        assertThat(granted).isTrue()
        assertThat(recordingBridge.suspendCalls).containsExactly(
            SuspendCall(packages = listOf("com.google.android.youtube"), suspended = false),
        )
        assertThat(fakeRepository.getSettings().dpcSuspendedPackages).containsExactly("com.instagram.android")

        // 3. Two minutes later (within 5-min grace period), user returns home (ON_RESUME) -> stays unsuspended
        recordingBridge.suspendCalls.clear()
        currentNowMillis += 2 * 60_000L
        val suspendedDuringLease = controller.reconcileBlockedPackages(
            blockedComponents = setOf(instagramKey),
            defaultDialerPackage = dialerKey.packageName,
            guardedComponents = setOf(youtubeKey, dialerKey),
        )
        assertThat(suspendedDuringLease).containsExactly("com.instagram.android")
        assertThat(recordingBridge.suspendCalls).isEmpty()

        // 4. Five minutes elapsed -> next ON_RESUME or ACTION_SCREEN_OFF re-suspends YouTube
        currentNowMillis += 3 * 60_000L
        val suspendedAfterExpiry = controller.reconcileBlockedPackages(
            blockedComponents = setOf(instagramKey),
            defaultDialerPackage = dialerKey.packageName,
            guardedComponents = setOf(youtubeKey, dialerKey),
        )
        assertThat(suspendedAfterExpiry).containsExactly("com.instagram.android", "com.google.android.youtube")
        assertThat(recordingBridge.suspendCalls).containsExactly(
            SuspendCall(packages = listOf("com.google.android.youtube"), suspended = true),
        )
        assertThat(fakeRepository.getSettings().dpcSuspendedPackages)
            .containsExactly("com.instagram.android", "com.google.android.youtube")
    }

    @Test
    fun guardedSession_immediatelyRevokedAndSuspended_whenProfileUpgradesAppFromGuardedToBlocked() = runTest {
        recordingBridge.isDeviceOwner = true

        controller.reconcileBlockedPackages(
            blockedComponents = emptySet(),
            defaultDialerPackage = dialerKey.packageName,
            guardedComponents = setOf(youtubeKey),
        )
        controller.grantGuardedSession(
            component = youtubeKey,
            graceDurationMillis = 15 * 60_000L,
            defaultDialerPackage = dialerKey.packageName,
        )
        recordingBridge.suspendCalls.clear()

        // Custom profile activates 1 minute later and blocks YouTube
        currentNowMillis += 60_000L
        val suspendedWhenBlocked = controller.reconcileBlockedPackages(
            blockedComponents = setOf(youtubeKey),
            defaultDialerPackage = dialerKey.packageName,
            guardedComponents = emptySet(),
        )
        assertThat(suspendedWhenBlocked).containsExactly("com.google.android.youtube")
        assertThat(recordingBridge.suspendCalls).containsExactly(
            SuspendCall(packages = listOf("com.google.android.youtube"), suspended = true),
        )
    }

    @Test
    fun zeroMinuteGracePeriod_appliesMinimumLaunchHandoverGuard_thenResuspendsAfterHandoverWindow() = runTest {
        recordingBridge.isDeviceOwner = true

        controller.reconcileBlockedPackages(
            blockedComponents = emptySet(),
            defaultDialerPackage = dialerKey.packageName,
            guardedComponents = setOf(youtubeKey),
        )
        controller.grantGuardedSession(
            component = youtubeKey,
            graceDurationMillis = 0L,
            defaultDialerPackage = dialerKey.packageName,
        )
        recordingBridge.suspendCalls.clear()

        // 1 second later (during activity start handover): still unsuspended
        currentNowMillis += 1_000L
        val duringHandover = controller.reconcileBlockedPackages(
            blockedComponents = emptySet(),
            defaultDialerPackage = dialerKey.packageName,
            guardedComponents = setOf(youtubeKey),
        )
        assertThat(duringHandover).isEmpty()
        assertThat(recordingBridge.suspendCalls).isEmpty()

        // 6 seconds later (user returns home or locks screen): re-suspended
        currentNowMillis += 5_000L
        val afterReturn = controller.reconcileBlockedPackages(
            blockedComponents = emptySet(),
            defaultDialerPackage = dialerKey.packageName,
            guardedComponents = setOf(youtubeKey),
        )
        assertThat(afterReturn).containsExactly("com.google.android.youtube")
        assertThat(recordingBridge.suspendCalls).containsExactly(
            SuspendCall(packages = listOf("com.google.android.youtube"), suspended = true),
        )
    }

    @Test
    fun revokeGuardedSession_clearsActiveLeaseSoNextReconcileResuspendsImmediately() = runTest {
        recordingBridge.isDeviceOwner = true

        controller.reconcileBlockedPackages(
            blockedComponents = emptySet(),
            defaultDialerPackage = dialerKey.packageName,
            guardedComponents = setOf(youtubeKey),
        )
        controller.grantGuardedSession(
            component = youtubeKey,
            graceDurationMillis = 15 * 60_000L,
            defaultDialerPackage = dialerKey.packageName,
        )
        recordingBridge.suspendCalls.clear()

        val revoked = controller.revokeGuardedSession(youtubeKey.packageName)
        assertThat(revoked).isTrue()

        val suspended = controller.reconcileBlockedPackages(
            blockedComponents = emptySet(),
            defaultDialerPackage = dialerKey.packageName,
            guardedComponents = setOf(youtubeKey),
        )
        assertThat(suspended).containsExactly("com.google.android.youtube")
        assertThat(recordingBridge.suspendCalls).containsExactly(
            SuspendCall(packages = listOf("com.google.android.youtube"), suspended = true),
        )
    }

    @Test
    fun workProfileComponents_neverBleedToOwnerSuspension_andSetPackagesSuspendedProtectsDynamicDialer() = runTest {
        recordingBridge.isDeviceOwner = true
        val personalSlack = ComponentKey("com.Slack", "com.Slack.MainActivity", userSerial = 0L)
        val workSlack = ComponentKey("com.Slack", "com.Slack.MainActivity", userSerial = 10L)
        val workZoom = ComponentKey("com.zoom.videomeetings", "MainActivity", userSerial = 10L)
        val truecallerKey = ComponentKey("com.truecaller", "com.truecaller.MainActivity", userSerial = 0L)

        // 1. Work Profile (#10) Blocked/Guarded components must NEVER suspend Personal (#0) packages
        val initialSuspended = controller.reconcileBlockedPackages(
            blockedComponents = setOf(workSlack),
            defaultDialerPackage = dialerKey.packageName,
            guardedComponents = setOf(workZoom),
        )
        assertThat(initialSuspended).isEmpty()
        assertThat(recordingBridge.suspendCalls).isEmpty()

        // 2. When Personal Slack (#0) is Guarded (suspended at rest), granting a guarded session for
        //    Work Slack (#10) must NOT unsuspend Personal Slack (#0)!
        controller.reconcileBlockedPackages(
            blockedComponents = emptySet(),
            defaultDialerPackage = dialerKey.packageName,
            guardedComponents = setOf(personalSlack),
        )
        recordingBridge.suspendCalls.clear()

        val workLeaseGranted = controller.grantGuardedSession(
            component = workSlack,
            graceDurationMillis = 15 * 60_000L,
            defaultDialerPackage = dialerKey.packageName,
        )
        assertThat(workLeaseGranted).isFalse()
        assertThat(recordingBridge.suspendCalls).isEmpty()

        // 3. Direct setPackagesSuspended ignores Work Profile (#10) AND protects the live OS Default Dialer!
        val telecomManager = context.getSystemService(Context.TELECOM_SERVICE) as android.telecom.TelecomManager
        Shadows.shadowOf(telecomManager).setDefaultDialerPackage("com.truecaller")

        controller.setPackagesSuspended(
            components = setOf(truecallerKey, instagramKey, workZoom),
            suspended = true,
        )
        assertThat(recordingBridge.suspendCalls).containsExactly(
            SuspendCall(packages = listOf("com.instagram.android"), suspended = true),
        )
    }

    @Test
    fun uninstalledBlockedPackage_isExcludedFromSuspendCalls_clearsTrackedSet_andPreservesO1FastPath() = runTest {
        recordingBridge.isDeviceOwner = true
        recordingBridge.uninstalledPackages.add("com.instagram.android")

        // 1. First reconcile: Instagram is uninstalled, TikTok is installed -> only TikTok is suspended
        val suspended = controller.reconcileBlockedPackages(
            blockedComponents = setOf(instagramKey, tiktokKey),
            defaultDialerPackage = dialerKey.packageName,
        )
        assertThat(suspended).containsExactly("com.zhiliaoapp.musically")
        assertThat(recordingBridge.suspendCalls).containsExactly(
            SuspendCall(packages = listOf("com.zhiliaoapp.musically"), suspended = true),
        )
        assertThat(fakeRepository.getSettings().dpcSuspendedPackages)
            .containsExactly("com.zhiliaoapp.musically")

        // 2. Second reconcile with identical inputs MUST hit the O(1) fast-path (zero extra DPM calls!)
        recordingBridge.suspendCalls.clear()
        val second = controller.reconcileBlockedPackages(
            blockedComponents = setOf(instagramKey, tiktokKey),
            defaultDialerPackage = dialerKey.packageName,
        )
        assertThat(second).containsExactly("com.zhiliaoapp.musically")
        assertThat(recordingBridge.suspendCalls).isEmpty()
    }

    @Test
    fun uninstallAndReinstallBlockedPackage_immediatelyResuspendsFreshlyInstalledApp() = runTest {
        recordingBridge.isDeviceOwner = true

        // 1. Instagram is installed & Blocked -> suspended
        val initial = controller.reconcileBlockedPackages(
            blockedComponents = setOf(instagramKey),
            defaultDialerPackage = dialerKey.packageName,
        )
        assertThat(initial).containsExactly("com.instagram.android")
        assertThat(recordingBridge.currentlySuspendedInOs).contains("com.instagram.android")
        recordingBridge.suspendCalls.clear()

        // 2. User uninstalls Instagram -> rules stay in blockedComponents, DPC drops it from tracked set cleanly
        recordingBridge.simulateUninstall("com.instagram.android")
        controller.invalidatePackageCache(removedPackageName = "com.instagram.android")
        val whileUninstalled = controller.reconcileBlockedPackages(
            blockedComponents = setOf(instagramKey),
            defaultDialerPackage = dialerKey.packageName,
        )
        assertThat(whileUninstalled).isEmpty()
        assertThat(recordingBridge.suspendCalls).isEmpty()
        assertThat(fakeRepository.getSettings().dpcSuspendedPackages).isEmpty()

        // 3. User reinstalls Instagram from Play Store (OS installs fresh APK unsuspended!)
        recordingBridge.simulateReinstall("com.instagram.android")
        controller.invalidatePackageCache()
        val afterReinstall = controller.reconcileBlockedPackages(
            blockedComponents = setOf(instagramKey),
            defaultDialerPackage = dialerKey.packageName,
        )
        assertThat(afterReinstall).containsExactly("com.instagram.android")
        assertThat(recordingBridge.suspendCalls).containsExactly(
            SuspendCall(packages = listOf("com.instagram.android"), suspended = true),
        )
        assertThat(recordingBridge.currentlySuspendedInOs).contains("com.instagram.android")
    }

    @Test
    fun uninstallAndReinstallWhileProcessDead_stalePersistedSuspendedSetStillResuspendsViaOsReadback() = runTest {
        recordingBridge.isDeviceOwner = true

        // 1. Instagram is suspended and persisted in dpcSuspendedPackages
        controller.reconcileBlockedPackages(
            blockedComponents = setOf(instagramKey),
            defaultDialerPackage = dialerKey.packageName,
        )
        assertThat(fakeRepository.getSettings().dpcSuspendedPackages)
            .containsExactly("com.instagram.android")

        // 2. Process dies; while dead, Instagram is uninstalled and freshly reinstalled (unsuspended in OS!),
        //    leaving "com.instagram.android" still present in persisted dpcSuspendedPackages!
        recordingBridge.simulateUninstall("com.instagram.android")
        recordingBridge.simulateReinstall("com.instagram.android")
        recordingBridge.suspendCalls.clear()
        assertThat(recordingBridge.currentlySuspendedInOs).doesNotContain("com.instagram.android")

        val restartedController = AndroidAppAccessController(
            context = context,
            settingsRepository = fakeRepository,
            bridge = recordingBridge,
            nowEpochMillisProvider = { currentNowMillis },
        )

        // 3. Cold reconcile checks bridge.isPackageSuspended -> sees false -> MUST re-suspend!
        val afterColdReconcile = restartedController.reconcileBlockedPackages(
            blockedComponents = setOf(instagramKey),
            defaultDialerPackage = dialerKey.packageName,
        )
        assertThat(afterColdReconcile).containsExactly("com.instagram.android")
        assertThat(recordingBridge.suspendCalls).containsExactly(
            SuspendCall(packages = listOf("com.instagram.android"), suspended = true),
        )
        assertThat(recordingBridge.currentlySuspendedInOs).contains("com.instagram.android")
    }

    @Test
    fun guardedPackage_uninstalledDuringActiveSessionLease_revokesLeaseAndSuspendsAtRestUponReinstall() = runTest {
        recordingBridge.isDeviceOwner = true

        // 1. Guarded Instagram suspended at rest, then user passes friction for a 15m lease
        controller.reconcileBlockedPackages(
            blockedComponents = emptySet(),
            defaultDialerPackage = dialerKey.packageName,
            guardedComponents = setOf(instagramKey),
        )
        assertThat(
            controller.grantGuardedSession(
                component = instagramKey,
                graceDurationMillis = 15 * 60_000L,
                defaultDialerPackage = dialerKey.packageName,
            ),
        ).isTrue()
        assertThat(recordingBridge.currentlySuspendedInOs).doesNotContain("com.instagram.android")
        recordingBridge.suspendCalls.clear()

        // 2. User uninstalls Instagram 1 minute into the lease and immediately reinstalls it
        currentNowMillis += 60_000L
        recordingBridge.simulateUninstall("com.instagram.android")
        controller.invalidatePackageCache(removedPackageName = "com.instagram.android")
        recordingBridge.simulateReinstall("com.instagram.android")
        controller.invalidatePackageCache()

        // 3. Freshly reinstalled Guarded app MUST NOT inherit the pre-uninstall lease — suspended at rest!
        val afterReinstall = controller.reconcileBlockedPackages(
            blockedComponents = emptySet(),
            defaultDialerPackage = dialerKey.packageName,
            guardedComponents = setOf(instagramKey),
        )
        assertThat(afterReinstall).containsExactly("com.instagram.android")
        assertThat(recordingBridge.currentlySuspendedInOs).contains("com.instagram.android")
    }

    @Test
    fun deactivateHardenedMode_skipsUninstalledTombstonePackages_whileUnsuspendingInstalledOnes() = runTest {
        recordingBridge.isDeviceOwner = true
        recordingBridge.uninstalledPackages.add("com.zhiliaoapp.musically")

        fakeRepository.updateBaseProfile(
            BaseProfileSettings(
                appAssignments = mapOf(
                    instagramKey to AppAssignment.Blocked,
                    tiktokKey to AppAssignment.Blocked,
                ),
            ),
        )
        controller.reconcileBlockedPackages(
            blockedComponents = setOf(instagramKey, tiktokKey),
            defaultDialerPackage = dialerKey.packageName,
        )
        recordingBridge.suspendCalls.clear()

        val deactivated = controller.deactivateHardenedMode()
        assertThat(deactivated).isTrue()
        // Only installed Instagram is passed to setPackagesSuspended(false); uninstalled TikTok is skipped
        assertThat(recordingBridge.suspendCalls).containsExactly(
            SuspendCall(packages = listOf("com.instagram.android"), suspended = false),
        )
        assertThat(fakeRepository.getSettings().dpcSuspendedPackages).isEmpty()
    }

    @Test
    fun reinstalledPackageThatBecomesDefaultDialer_isNeverSuspendedDespiteTombstoneBlockedRule() = runTest {
        recordingBridge.isDeviceOwner = true
        val thirdPartyDialerKey = ComponentKey("com.truecaller", "MainActivity")
        recordingBridge.simulateUninstall("com.truecaller")

        // 1. Reconcile while com.truecaller is uninstalled with a tombstone Blocked rule
        assertThat(
            controller.reconcileBlockedPackages(
                blockedComponents = setOf(thirdPartyDialerKey, instagramKey),
                defaultDialerPackage = dialerKey.packageName,
            ),
        ).containsExactly("com.instagram.android")
        recordingBridge.suspendCalls.clear()

        // 2. User reinstalls com.truecaller AND selects it as the system default ROLE_DIALER
        recordingBridge.simulateReinstall("com.truecaller")
        controller.invalidatePackageCache()
        val afterReinstallAsDialer = controller.reconcileBlockedPackages(
            blockedComponents = setOf(thirdPartyDialerKey, instagramKey),
            defaultDialerPackage = "com.truecaller",
        )

        // Prime Invariant #2: Default Dialer is permanently exempt from suspension!
        assertThat(afterReinstallAsDialer).containsExactly("com.instagram.android")
        assertThat(recordingBridge.currentlySuspendedInOs).doesNotContain("com.truecaller")
        assertThat(recordingBridge.suspendCalls).isEmpty()
    }

    private data class SuspendCall(val packages: List<String>, val suspended: Boolean)

    private class RecordingDpcPolicyBridge(var isDeviceOwner: Boolean) : DpcPolicyBridge {
        var packagesRefusedToSuspend: Set<String> = emptySet()
        val uninstalledPackages = mutableSetOf<String>()
        val currentlySuspendedInOs = mutableSetOf<String>()
        val suspendCalls = mutableListOf<SuspendCall>()
        val uninstallBlockedCalls = mutableListOf<Pair<String, Boolean>>()
        val userControlDisabledCalls = mutableListOf<List<String>>()
        val addedUserRestrictions = mutableListOf<String>()
        val clearedUserRestrictions = mutableListOf<String>()
        var persistentHomeAddedCalls = 0
        val persistentHomeClearedPackages = mutableListOf<String>()
        val backupServiceEnabledCalls = mutableListOf<Boolean>()
        val organizationNameCalls = mutableListOf<CharSequence?>()
        val shortSupportMessageCalls = mutableListOf<CharSequence?>()
        val lockScreenInfoCalls = mutableListOf<CharSequence?>()
        val clearedDeviceOwnerPackages = mutableListOf<String>()

        fun simulateUninstall(packageName: String) {
            uninstalledPackages.add(packageName)
            currentlySuspendedInOs.remove(packageName)
        }

        fun simulateReinstall(packageName: String) {
            uninstalledPackages.remove(packageName)
            currentlySuspendedInOs.remove(packageName)
        }

        override fun isDeviceOwnerApp(packageName: String): Boolean = isDeviceOwner

        override fun isPackageInstalled(packageName: String): Boolean = packageName !in uninstalledPackages

        override fun isPackageSuspended(admin: ComponentName, packageName: String): Boolean =
            packageName !in uninstalledPackages && packageName in currentlySuspendedInOs

        override fun setPackagesSuspended(
            admin: ComponentName,
            packageNames: Array<String>,
            suspended: Boolean,
        ): Array<String> {
            suspendCalls.add(SuspendCall(packageNames.toList(), suspended))
            val failed = packageNames.filter { pkg ->
                pkg in uninstalledPackages || (suspended && pkg in packagesRefusedToSuspend)
            }.toSet()
            for (pkg in packageNames) {
                if (pkg !in failed) {
                    if (suspended) currentlySuspendedInOs.add(pkg) else currentlySuspendedInOs.remove(pkg)
                }
            }
            return failed.toTypedArray()
        }

        override fun setUninstallBlocked(admin: ComponentName, packageName: String, uninstallBlocked: Boolean) {
            uninstallBlockedCalls.add(packageName to uninstallBlocked)
        }

        override fun setUserControlDisabledPackages(admin: ComponentName, packages: List<String>) {
            userControlDisabledCalls.add(packages)
        }

        override fun addUserRestriction(admin: ComponentName, key: String) {
            addedUserRestrictions.add(key)
        }

        override fun clearUserRestriction(admin: ComponentName, key: String) {
            clearedUserRestrictions.add(key)
        }

        override fun addPersistentPreferredActivity(
            admin: ComponentName,
            filter: IntentFilter,
            activity: ComponentName,
        ) {
            persistentHomeAddedCalls++
        }

        override fun clearPackagePersistentPreferredActivities(admin: ComponentName, packageName: String) {
            persistentHomeClearedPackages.add(packageName)
        }

        override fun setBackupServiceEnabled(admin: ComponentName, enabled: Boolean) {
            backupServiceEnabledCalls.add(enabled)
        }

        override fun setOrganizationName(admin: ComponentName, title: CharSequence?) {
            organizationNameCalls.add(title)
        }

        override fun setShortSupportMessage(admin: ComponentName, message: CharSequence?) {
            shortSupportMessageCalls.add(message)
        }

        override fun setDeviceOwnerLockScreenInfo(admin: ComponentName, info: CharSequence?) {
            lockScreenInfoCalls.add(info)
        }

        override fun clearDeviceOwnerApp(packageName: String) {
            clearedDeviceOwnerPackages.add(packageName)
            isDeviceOwner = false
        }
    }
}
