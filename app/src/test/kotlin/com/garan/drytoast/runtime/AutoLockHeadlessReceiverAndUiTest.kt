package com.garan.drytoast.runtime

import android.app.AlarmManager
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import com.garan.drytoast.DryToastAppContainer
import com.garan.drytoast.core.backup.ConfigBackupCodec
import com.garan.drytoast.core.model.AppAssignment
import com.garan.drytoast.core.model.BaseProfileSettings
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.CustomProfile
import com.garan.drytoast.core.model.DayOfWeek
import com.garan.drytoast.core.model.DryToastSettings
import com.garan.drytoast.core.model.InstalledApp
import com.garan.drytoast.core.model.NfcTagEntry
import com.garan.drytoast.core.model.NfcTrigger
import com.garan.drytoast.core.model.NfcTriggerMode
import com.garan.drytoast.core.model.ProfileTrigger
import com.garan.drytoast.core.model.RestrictionValue
import com.garan.drytoast.core.model.SavedTrigger
import com.garan.drytoast.core.model.SavedUrlList
import com.garan.drytoast.core.model.StagedSettingsSnapshot
import com.garan.drytoast.core.model.TimeOfDay
import com.garan.drytoast.core.model.TriggerRule
import com.garan.drytoast.core.port.LocalDayTime
import com.garan.drytoast.core.port.PackageChangeEvent
import com.garan.drytoast.core.port.PackageIndexSource
import com.garan.drytoast.dpc.DryToastDeviceAdminReceiver
import com.garan.drytoast.schedule.ScheduleAlarmReceiver
import com.garan.drytoast.settings.SettingsLockReceiver
import com.garan.drytoast.ui.settings.ConfigImportOutcome
import com.garan.drytoast.ui.settings.FakeSettingsRepository
import com.garan.drytoast.ui.settings.ProfilesTestTags
import com.garan.drytoast.ui.settings.SettingsViewModel
import com.garan.drytoast.ui.settings.TriggerEditorSheet
import com.garan.drytoast.ui.theme.DryToastTheme
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class AutoLockHeadlessReceiverAndUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val emptyPackageSource = object : PackageIndexSource {
        override suspend fun getInstalledApps(): List<InstalledApp> = emptyList()
        override fun observePackageChanges(): Flow<PackageChangeEvent> = emptyFlow()
    }

    @After
    fun tearDown() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val container = DryToastAppContainer.from(context)
        val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

        container.appAccessController.deactivateHardenedMode()
        shadowOf(dpm).setDeviceOwner(null)
        container.packageIndexSourceOverrideForTesting = null
        container.clockOverrideForTesting = null
        container.nowEpochMillisOverrideForTesting = null
        container.hasNfcHardwareOverrideForTesting = null
        container.lastBackgroundReconcileJobForTesting?.join()
        container.settingsRepository.setSettingsLocked(false)
        container.settingsRepository.updateNfcLatches(emptyMap(), emptyMap(), emptyMap())
        container.settingsRepository.updateCustomProfiles(emptyList())
        container.settingsRepository.deleteTrigger("nfc-fridge")
        container.settingsRepository.updateBaseProfile(BaseProfileSettings())
        shadowOf(alarmManager).scheduledAlarms.clear()
    }

    @Test
    fun headlessScheduleAlarmReceiver_autoLocksOnBootCatchUpSuspendsPackagesAndSchedulesSafetyAlarm() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        val adminComponent = ComponentName(context, DryToastDeviceAdminReceiver::class.java)
        shadowOf(dpm).setActiveAdmin(adminComponent)
        shadowOf(dpm).setDeviceOwner(adminComponent)

        val socialComp = ComponentKey("com.social.app", "com.social.app.MainActivity")
        val t2200 = 1_800_000_000_000L

        val autoTrigger = SavedTrigger(
            id = "nfc-fridge",
            name = "Fridge",
            trigger = ProfileTrigger.Nfc(
                NfcTrigger(
                    tags = listOf(NfcTagEntry("04:A2:3F:8B", "Fridge")),
                    mode = NfcTriggerMode.AUTO_LOCK,
                    autoLockTime = TimeOfDay(22, 0),
                    autoLockSafetyMinutes = 480, // 8h -> 06:00 tomorrow
                    lockSettingsWhileActive = true,
                ),
            ),
        )
        val nightProfile = CustomProfile(
            id = "night-lock",
            name = "Night Lock",
            enabled = true,
            trigger = null,
            activationRules = listOf(TriggerRule(listOf("nfc-fridge"))),
            appAssignments = mapOf(socialComp to AppAssignment.Blocked),
        )

        // Seed trigger & profile at 21:00 BEFORE the 22:00 boundary so it arms for tonight's 22:00
        val container = DryToastAppContainer.from(context).apply {
            packageIndexSourceOverrideForTesting = object : PackageIndexSource {
                override suspend fun getInstalledApps(): List<InstalledApp> = listOf(
                    InstalledApp(socialComp, "Social"),
                )
                override fun observePackageChanges(): Flow<PackageChangeEvent> = emptyFlow()
            }
            clockOverrideForTesting = { LocalDayTime(DayOfWeek.FRIDAY, TimeOfDay(21, 0), "2027-01-01") }
            nowEpochMillisOverrideForTesting = t2200 - 60 * 60_000L
            hasNfcHardwareOverrideForTesting = { true }
        }
        container.settingsRepository.setSettingsLocked(false)
        container.settingsRepository.updateNfcLatches(emptyMap(), emptyMap(), emptyMap())
        container.settingsRepository.saveTrigger(autoTrigger)
        container.settingsRepository.saveCustomProfile(nightProfile)

        // Advance clock to 22:15 (device powered off at 21:45 and booted at 22:15)
        val nowMillisAt2215 = t2200 + 15 * 60_000L
        container.clockOverrideForTesting = { LocalDayTime(DayOfWeek.FRIDAY, TimeOfDay(22, 15), "2027-01-01") }
        container.nowEpochMillisOverrideForTesting = nowMillisAt2215

        // 1. Headless BOOT_COMPLETED at 22:15 (no Activity or ViewModel alive!) catches up 22:00 auto-lock
        val receiver = ScheduleAlarmReceiver(containerOverride = container)
        receiver.onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))
        container.lastBackgroundReconcileJobForTesting?.join()

        val postBoot = container.settingsRepository.getSettings()
        assertThat(postBoot.nfcLatches).containsKey("nfc-fridge")
        assertThat(postBoot.nfcLatches["nfc-fridge"]?.expiresAtEpochMillis).isEqualTo(t2200 + 480 * 60_000L)
        assertThat(postBoot.isEffectivelySettingsLocked(nowMillisAt2215)).isTrue()
        assertThat(shadowOf(alarmManager).scheduledAlarms).isNotEmpty()

        // 2. ADB SettingsLockReceiver ACTION_UNLOCK_SETTINGS releases the derived active-latch Settings lock
        val fakeLockedRepo = FakeSettingsRepository(
            initialSettings = postBoot,
            nowEpochMillisProvider = { nowMillisAt2215 },
        )
        assertThat(fakeLockedRepo.getSettings().isEffectivelySettingsLocked(nowMillisAt2215)).isTrue()
        val lockReceiver = SettingsLockReceiver(
            settingsRepositoryOverride = fakeLockedRepo,
            ioDispatcher = UnconfinedTestDispatcher(testScheduler),
        )
        lockReceiver.onReceive(context, Intent(SettingsLockReceiver.ACTION_UNLOCK_SETTINGS))
        assertThat(fakeLockedRepo.getSettings().isEffectivelySettingsLocked(nowMillisAt2215)).isFalse()
    }

    @Test
    fun triggerEditorSheet_autoLockModeDefaultsSettingsLockAndHandlesLargeFontScaleWithoutClipping() {
        var savedTrigger: ProfileTrigger? = null
        var scanCallback: ((String) -> Unit)? = null

        composeRule.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.FontScale(1.4f)) {
                DryToastTheme {
                    TriggerEditorSheet(
                        initialName = "Night Fridge",
                        initialTrigger = ProfileTrigger.Nfc(),
                        isNewTrigger = true,
                        onSaveTrigger = { _, trigger -> savedTrigger = trigger },
                        onDismiss = {},
                        onRegisterNfcScanListener = { listener -> scanCallback = listener },
                    )
                }
            }
        }

        // Simulate scanning a physical NFC tag
        composeRule.runOnIdle { scanCallback?.invoke("04:A2:3F:8B") }

        // Select Auto-lock at fontScale = 1.4x -> Lock Settings while active auto-defaults ON
        composeRule.onNodeWithTag(ProfilesTestTags.TRIGGER_EDITOR_NFC_MODE_AUTO_LOCK)
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)

        composeRule.onNodeWithTag(ProfilesTestTags.TRIGGER_EDITOR_NFC_LOCK_SETTINGS_WHILE_ACTIVE)
            .performScrollTo()
            .assertIsOn()

        // Switch safety preset to Tag only
        composeRule.onNodeWithTag(ProfilesTestTags.triggerEditorNfcAutoLockSafety(null))
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)

        composeRule.onNodeWithTag(ProfilesTestTags.TRIGGER_EDITOR_SAVE_BUTTON)
            .performScrollTo()
            .assertIsEnabled()
            .performSemanticsAction(SemanticsActions.OnClick)

        val nfc = (savedTrigger as? ProfileTrigger.Nfc)?.nfc
        assertThat(nfc).isNotNull()
        assertThat(nfc!!.mode).isEqualTo(NfcTriggerMode.AUTO_LOCK)
        assertThat(nfc.autoLockSafetyMinutes).isNull()
        assertThat(nfc.lockSettingsWhileActive).isTrue()
        assertThat(nfc.tags.map { it.normalizedUid }).containsExactly("04:A2:3F:8B")
    }

    @Test
    fun settingsViewModel_importingV2BackupOverExistingRestrictions_doesNotTriggerFalseV1Warning() = runTest {
        val testDispatcher = UnconfinedTestDispatcher(testScheduler)
        val urlList = SavedUrlList(id = "list-1", name = "Social", entries = listOf("reddit.com"))
        val existingSettings = DryToastSettings(
            savedUrlLists = listOf(urlList),
            baseProfile = BaseProfileSettings(
                appRestrictions = mapOf("com.android.chrome" to mapOf("URLBlocklist" to RestrictionValue.Str("x"))),
            ),
        )
        val fakeRepo = FakeSettingsRepository(initialSettings = existingSettings)
        val fastCodec = ConfigBackupCodec(pbkdf2Iterations = 1_000)

        val v3Encoded = fastCodec.encode(StagedSettingsSnapshot(savedUrlLists = listOf(urlList)))
        val v2Encoded = JSONObject(v3Encoded).apply { put("version", 2) }.toString()
        val v1Encoded = JSONObject(v3Encoded).apply { put("version", 1) }.toString()

        val vmStore = ViewModelStore()
        try {
            val vm = ViewModelProvider(
                vmStore,
                object : ViewModelProvider.Factory {
                    @Suppress("UNCHECKED_CAST")
                    override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T = SettingsViewModel(
                        packageIndexSource = emptyPackageSource,
                        settingsRepository = fakeRepo,
                        dialerPackageResolver = { "com.android.dialer" },
                        ioDispatcher = testDispatcher,
                        configBackupCodec = fastCodec,
                    ) as T
                },
            )[SettingsViewModel::class.java]

            // v2 import must succeed directly without ConfirmV1Overwrite!
            val v2Outcome = vm.importConfigurationJson(v2Encoded)
            assertThat(v2Outcome).isEqualTo(ConfigImportOutcome.Success(stagedForReboot = false))
            assertThat(vm.uiState.value.showImportV1WarningDialog).isFalse()

            // v1 import over existing restrictions MUST still warn with ConfirmV1Overwrite
            val v1Outcome = vm.importConfigurationJson(v1Encoded)
            assertThat(v1Outcome).isEqualTo(ConfigImportOutcome.ConfirmV1Overwrite)
            assertThat(vm.uiState.value.showImportV1WarningDialog).isTrue()
        } finally {
            vmStore.clear()
        }
    }
}
