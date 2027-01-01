package com.garan.drytoast.barcode

import android.Manifest
import android.app.Application
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import com.garan.drytoast.DryToastAppContainer
import com.garan.drytoast.core.cascading.AutoLockCycleEvaluator
import com.garan.drytoast.core.model.BarcodeSymbology
import com.garan.drytoast.core.model.BarcodeTagHasher
import com.garan.drytoast.core.model.CustomProfile
import com.garan.drytoast.core.model.DayOfWeek
import com.garan.drytoast.core.model.NfcTagEntry
import com.garan.drytoast.core.model.NfcTrigger
import com.garan.drytoast.core.model.NfcTriggerMode
import com.garan.drytoast.core.model.ProfileCapability
import com.garan.drytoast.core.model.ProfileTrigger
import com.garan.drytoast.core.model.SavedTrigger
import com.garan.drytoast.core.model.TimeOfDay
import com.garan.drytoast.core.model.TriggerRule
import com.garan.drytoast.core.port.LocalDayTime
import com.garan.drytoast.dpc.AndroidAppAccessController
import com.garan.drytoast.dpc.DpcPolicyBridge
import com.garan.drytoast.dpc.DryToastDeviceAdminReceiver
import com.garan.drytoast.schedule.AndroidProfileCapabilityChecker
import com.garan.drytoast.ui.settings.FakeSettingsRepository
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BarcodeCapabilityAndDpcPermissionTest {

    @Test
    fun hardwareCapabilityMatrix_coversNfcOnlyCameraOnlyDualAndCameraLessEInkDevices() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val shadowPm = shadowOf(app.packageManager)
        val shadowApp = shadowOf(app)

        val barcode = BarcodeTagHasher.createRegisteredBarcode(
            rawPayload = "5000168001231",
            symbology = BarcodeSymbology.EAN_13,
            id = "bc-matrix",
            iterations = 1_000,
        )
        val mixedTrigger = SavedTrigger(
            id = "t-mixed",
            name = "Mixed",
            trigger = ProfileTrigger.Nfc(
                NfcTrigger(
                    tags = listOf(NfcTagEntry("04:A2:3F:8B")),
                    barcodeTags = listOf(barcode),
                    mode = NfcTriggerMode.AUTO_LOCK,
                    autoLockTime = TimeOfDay(22, 0),
                ),
            ),
        )
        val barcodeOnlyTrigger = SavedTrigger(
            id = "t-bc",
            name = "Barcode Only",
            trigger = ProfileTrigger.Nfc(
                NfcTrigger(
                    barcodeTags = listOf(barcode),
                    mode = NfcTriggerMode.AUTO_LOCK,
                    autoLockTime = TimeOfDay(22, 0),
                ),
            ),
        )
        val mixedProfile = CustomProfile(
            id = "p-mixed",
            name = "Mixed Profile",
            enabled = true,
            trigger = null,
            activationRules = listOf(TriggerRule(listOf("t-mixed"))),
        )
        val barcodeProfile = CustomProfile(
            id = "p-bc",
            name = "Barcode Profile",
            enabled = true,
            trigger = null,
            activationRules = listOf(TriggerRule(listOf("t-bc"))),
        )

        var nfcEnabled = false
        val checker = AndroidProfileCapabilityChecker(
            context = app,
            exactAlarmOverride = { true },
            nfcCapabilityOverride = { nfcEnabled },
        )

        // 1. Camera-only phone (no NFC, CAMERA_ANY present + CAMERA granted): ZERO faults for mixed & barcode-only!
        shadowPm.setSystemFeature(PackageManager.FEATURE_CAMERA_ANY, true)
        shadowApp.grantPermissions(Manifest.permission.CAMERA)
        nfcEnabled = false
        assertThat(AndroidProfileCapabilityChecker.hasAnyCameraHardware(app)).isTrue()
        assertThat(
            checker.findCapabilityIssues(
                listOf(mixedProfile, barcodeProfile),
                listOf(mixedTrigger, barcodeOnlyTrigger),
            ),
        ).isEmpty()

        // Auto-lock fires on Camera-only phone (`hasTagHardware = false`, `hasCameraHardware = true`)!
        val cameraOnlyAutoLock = AutoLockCycleEvaluator.reconcileAutoLockLatches(
            savedTriggers = listOf(barcodeOnlyTrigger),
            customProfiles = listOf(barcodeProfile),
            currentLatches = emptyMap(),
            handledCycles = emptyMap(),
            now = LocalDayTime(DayOfWeek.FRIDAY, TimeOfDay(22, 5), "2027-01-01"),
            nowEpochMillis = 1_800_000_300_000L,
            hasTagHardware = false,
            hasCameraHardware = true,
        )
        assertThat(cameraOnlyAutoLock.updatedLatches).containsKey("t-bc")

        // 2. NFC-only device (no camera, NFC enabled): Mixed trigger has ZERO faults; Barcode-only flags CAMERA_ACCESS
        shadowPm.setSystemFeature(PackageManager.FEATURE_CAMERA_ANY, false)
        shadowPm.setSystemFeature(PackageManager.FEATURE_CAMERA, false)
        shadowPm.setSystemFeature(PackageManager.FEATURE_CAMERA_FRONT, false)
        nfcEnabled = true
        assertThat(AndroidProfileCapabilityChecker.hasAnyCameraHardware(app)).isFalse()
        assertThat(checker.findCapabilityIssues(listOf(mixedProfile), listOf(mixedTrigger))).isEmpty()
        val bcIssueOnNfcOnly = checker.findCapabilityIssues(listOf(barcodeProfile), listOf(barcodeOnlyTrigger))
        assertThat(bcIssueOnNfcOnly.single().missingCapabilities).containsExactly(ProfileCapability.CAMERA_ACCESS)

        // Barcode-only Auto-lock does NOT self-lock on a camera-less phone!
        val cameralessAutoLock = AutoLockCycleEvaluator.reconcileAutoLockLatches(
            savedTriggers = listOf(barcodeOnlyTrigger),
            customProfiles = listOf(barcodeProfile),
            currentLatches = emptyMap(),
            handledCycles = emptyMap(),
            now = LocalDayTime(DayOfWeek.FRIDAY, TimeOfDay(22, 5), "2027-01-01"),
            nowEpochMillis = 1_800_000_300_000L,
            hasTagHardware = true,
            hasCameraHardware = false,
        )
        assertThat(cameralessAutoLock.updatedLatches).isEmpty()

        // 3. Neither-hardware E-Ink tablet: flags missing hardware & skips Auto-lock safely
        nfcEnabled = false
        val eInkIssues = checker.findCapabilityIssues(listOf(mixedProfile), listOf(mixedTrigger))
        assertThat(eInkIssues.single().missingCapabilities).containsExactly(
            ProfileCapability.NFC_HARDWARE_ENABLED,
            ProfileCapability.CAMERA_ACCESS,
        )
    }

    @Test
    fun hardenedModeDeviceOwner_locksCameraPermissionGrantedWhileBarcodeTagsExist_andResetsOnExit() = runTest {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val testDispatcher = UnconfinedTestDispatcher(testScheduler)
        val fakeRepo = FakeSettingsRepository()
        val permissionGrants = mutableListOf<Pair<String, Int>>()
        var deviceOwner = true

        val recordingBridge = object : DpcPolicyBridge {
            override fun isDeviceOwnerApp(packageName: String): Boolean = deviceOwner
            override fun setPackagesSuspended(
                admin: ComponentName,
                packageNames: Array<String>,
                suspended: Boolean,
            ): Array<String> = emptyArray()
            override fun setUninstallBlocked(admin: ComponentName, packageName: String, uninstallBlocked: Boolean) {}
            override fun setUserControlDisabledPackages(admin: ComponentName, packages: List<String>) {}
            override fun addUserRestriction(admin: ComponentName, key: String) {}
            override fun clearUserRestriction(admin: ComponentName, key: String) {}
            override fun addPersistentPreferredActivity(
                admin: ComponentName,
                filter: android.content.IntentFilter,
                activity: ComponentName,
            ) {}
            override fun clearPackagePersistentPreferredActivities(admin: ComponentName, packageName: String) {}
            override fun setBackupServiceEnabled(admin: ComponentName, enabled: Boolean) {}
            override fun setOrganizationName(admin: ComponentName, title: CharSequence?) {}
            override fun setShortSupportMessage(admin: ComponentName, message: CharSequence?) {}
            override fun setDeviceOwnerLockScreenInfo(admin: ComponentName, info: CharSequence?) {}
            override fun setPermissionGrantState(
                admin: ComponentName,
                packageName: String,
                permission: String,
                grantState: Int,
            ): Boolean {
                permissionGrants += permission to grantState
                return true
            }
            override fun clearDeviceOwnerApp(packageName: String) {
                deviceOwner = false
            }
        }

        val controller = AndroidAppAccessController(
            context = app,
            settingsRepository = fakeRepo,
            bridge = recordingBridge,
            adminComponent = DryToastDeviceAdminReceiver.getComponentName(app),
            ioDispatcher = testDispatcher,
        )

        // 1. Zero barcode tags -> CAMERA permission is NOT force-granted
        controller.enforceHardenedSelfProtection()
        assertThat(permissionGrants).isEmpty()

        // 2. Barcode tag saved -> CAMERA permission locked to PERMISSION_GRANT_STATE_GRANTED
        val cereal = BarcodeTagHasher.createRegisteredBarcode(
            rawPayload = "5000168001231",
            symbology = BarcodeSymbology.EAN_13,
            id = "cereal-dpc",
            iterations = 1_000,
        )
        fakeRepo.saveTrigger(
            SavedTrigger(
                id = "t-cereal",
                name = "Cereal",
                trigger = ProfileTrigger.Nfc(NfcTrigger(barcodeTags = listOf(cereal))),
            ),
        )
        controller.enforceHardenedSelfProtection()
        assertThat(permissionGrants).containsExactly(
            Manifest.permission.CAMERA to DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED,
        )

        // 3. Exiting Hardened Mode resets CAMERA permission back to PERMISSION_GRANT_STATE_DEFAULT
        controller.deactivateHardenedMode()
        assertThat(permissionGrants.last()).isEqualTo(
            Manifest.permission.CAMERA to DevicePolicyManager.PERMISSION_GRANT_STATE_DEFAULT,
        )
    }

    @Test
    fun coldStartDpcController_resetsStalePolicyGrantedCameraWhenNoTagsRemain_andRetriesFailedSetGrant() = runTest {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val testDispatcher = UnconfinedTestDispatcher(testScheduler)
        val fakeRepo = FakeSettingsRepository()
        var simulatedOsGrantState = DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED
        var failNextSetGrant = false
        val grantCalls = mutableListOf<Int>()

        val bridge = object : DpcPolicyBridge {
            override fun isDeviceOwnerApp(packageName: String): Boolean = true
            override fun setPackagesSuspended(
                admin: ComponentName,
                packageNames: Array<String>,
                suspended: Boolean,
            ): Array<String> = emptyArray()
            override fun setUninstallBlocked(admin: ComponentName, packageName: String, uninstallBlocked: Boolean) {}
            override fun setUserControlDisabledPackages(admin: ComponentName, packages: List<String>) {}
            override fun addUserRestriction(admin: ComponentName, key: String) {}
            override fun clearUserRestriction(admin: ComponentName, key: String) {}
            override fun addPersistentPreferredActivity(
                admin: ComponentName,
                filter: android.content.IntentFilter,
                activity: ComponentName,
            ) {}
            override fun clearPackagePersistentPreferredActivities(admin: ComponentName, packageName: String) {}
            override fun setBackupServiceEnabled(admin: ComponentName, enabled: Boolean) {}
            override fun setOrganizationName(admin: ComponentName, title: CharSequence?) {}
            override fun setShortSupportMessage(admin: ComponentName, message: CharSequence?) {}
            override fun setDeviceOwnerLockScreenInfo(admin: ComponentName, info: CharSequence?) {}
            override fun getPermissionGrantState(admin: ComponentName, packageName: String, permission: String): Int =
                simulatedOsGrantState
            override fun setPermissionGrantState(
                admin: ComponentName,
                packageName: String,
                permission: String,
                grantState: Int,
            ): Boolean {
                grantCalls += grantState
                if (failNextSetGrant) {
                    failNextSetGrant = false
                    return false
                }
                simulatedOsGrantState = grantState
                return true
            }
            override fun clearDeviceOwnerApp(packageName: String) {}
        }

        val coldController = AndroidAppAccessController(
            context = app,
            settingsRepository = fakeRepo,
            bridge = bridge,
            adminComponent = DryToastDeviceAdminReceiver.getComponentName(app),
            ioDispatcher = testDispatcher,
        )

        // 1. Cold start with ZERO barcode tags in settings while OS still has GRANTED pinned from prior session ->
        //    queries getPermissionGrantState and resets CAMERA back to DEFAULT!
        coldController.enforceHardenedSelfProtection()
        assertThat(grantCalls).containsExactly(DevicePolicyManager.PERMISSION_GRANT_STATE_DEFAULT)
        assertThat(simulatedOsGrantState).isEqualTo(DevicePolicyManager.PERMISSION_GRANT_STATE_DEFAULT)

        // 2. First setPermissionGrantState failure does NOT poison cache -> retries on next call!
        val qr = BarcodeTagHasher.createRegisteredBarcode(
            rawPayload = "https://example.org/fridge-qr",
            symbology = BarcodeSymbology.QR_CODE,
            id = "retry-qr",
            iterations = 1_000,
        )
        fakeRepo.transformGeneralSettings { it.copy(breakGlassBarcodeTag = qr) }
        failNextSetGrant = true
        coldController.enforceHardenedSelfProtection()
        assertThat(simulatedOsGrantState).isEqualTo(DevicePolicyManager.PERMISSION_GRANT_STATE_DEFAULT)

        coldController.enforceHardenedSelfProtection()
        assertThat(simulatedOsGrantState).isEqualTo(DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED)
    }

    @Test
    fun devicePolicyCameraDisabled_marksCameraAccessCapabilityMissingAndBlocksAutoLockCameraEligibility() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val shadowPm = shadowOf(app.packageManager)
        val shadowApp = shadowOf(app)
        shadowPm.setSystemFeature(PackageManager.FEATURE_CAMERA_ANY, true)
        shadowApp.grantPermissions(Manifest.permission.CAMERA)

        val dpm = app.getSystemService(Application.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        val admin = DryToastDeviceAdminReceiver.getComponentName(app)
        val shadowDpm = shadowOf(dpm)
        shadowDpm.setActiveAdmin(admin)
        shadowDpm.setDeviceOwner(admin)
        try {
            dpm.setCameraDisabled(admin, true)
            val checker = AndroidProfileCapabilityChecker(context = app)
            assertThat(AndroidProfileCapabilityChecker.isCameraDisabledByDevicePolicy(app)).isTrue()
            assertThat(checker.isCapabilityGranted(ProfileCapability.CAMERA_ACCESS)).isFalse()
            assertThat(DryToastAppContainer.from(app).hasUsableCameraForAutoLock()).isFalse()
        } finally {
            dpm.setCameraDisabled(admin, false)
        }
    }
}
