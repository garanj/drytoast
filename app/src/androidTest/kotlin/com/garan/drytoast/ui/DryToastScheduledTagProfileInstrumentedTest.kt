package com.garan.drytoast.ui

import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Process
import android.os.UserManager
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import com.garan.drytoast.DryToastAppContainer
import com.garan.drytoast.MainActivity
import com.garan.drytoast.barcode.DecodedBarcodeFrame
import com.garan.drytoast.barcode.ZxingLumaAnalyzer
import com.garan.drytoast.barcode.ZxingLumaAnalyzer.Companion.toDryToastSymbology
import com.garan.drytoast.core.model.AppAssignment
import com.garan.drytoast.core.model.BarcodeSymbology
import com.garan.drytoast.core.model.BarcodeTagHasher
import com.garan.drytoast.core.model.BaseProfileSettings
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.CustomProfile
import com.garan.drytoast.core.model.DayOfWeek
import com.garan.drytoast.core.model.GeneralSettings
import com.garan.drytoast.core.model.NfcTagEntry
import com.garan.drytoast.core.model.NfcTrigger
import com.garan.drytoast.core.model.NfcTriggerMode
import com.garan.drytoast.core.model.ProfileTrigger
import com.garan.drytoast.core.model.SavedTrigger
import com.garan.drytoast.core.model.TimeOfDay
import com.garan.drytoast.core.model.TriggerRule
import com.garan.drytoast.core.port.ClockSource
import com.garan.drytoast.core.port.LocalDayTime
import com.garan.drytoast.schedule.AndroidScheduleAlarmScheduler
import com.garan.drytoast.schedule.ScheduleAlarmReceiver
import com.garan.drytoast.ui.launcher.DialerPackageResolver
import com.garan.drytoast.ui.settings.ProfilesTestTags
import com.garan.drytoast.ui.settings.SettingsTestTags
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import zxingcpp.BarcodeReader
import java.time.ZoneId
import java.time.ZonedDateTime

@RunWith(AndroidJUnit4::class)
class DryToastScheduledTagProfileInstrumentedTest {

    private lateinit var device: UiDevice
    private var scenario: ActivityScenario<MainActivity>? = null

    @Before
    fun setUp() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        device = UiDevice.getInstance(instrumentation)
        instrumentation.uiAutomation.adoptShellPermissionIdentity("android.permission.QUERY_ALL_PACKAGES")

        device.wakeUp()
        device.executeShellCommand("wm dismiss-keyguard")
        val container = DryToastAppContainer.from(instrumentation.targetContext)
        container.defaultLauncherOverrideForTesting = true
        container.hasNfcHardwareOverrideForTesting = { true }
        container.hasCameraHardwareOverrideForTesting = { true }
        container.exactAlarmOverrideForTesting = true
        runBlocking {
            container.settingsRepository.setSettingsLocked(false)
            container.settingsRepository.updateCustomProfiles(emptyList())
            container.settingsRepository.getSettings().savedTriggers.forEach {
                container.settingsRepository.deleteTrigger(it.id)
            }
            container.settingsRepository.updateNfcLatches(emptyMap(), emptyMap(), emptyMap())
            container.settingsRepository.setSettingsSessionGraceActive(false)
            container.settingsRepository.updateGeneralSettings(
                GeneralSettings(
                    hasCompletedOnboarding = true,
                    hasSeenFirstRunHint = true,
                    showSettingsIcon = true,
                ),
            )
            container.settingsRepository.setHasCompletedOnboarding(true)
        }
    }

    @After
    fun tearDown() {
        val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        val container = DryToastAppContainer.from(targetContext)
        scenario?.close()
        scenario = null
        container.clockOverrideForTesting = null
        container.nowEpochMillisOverrideForTesting = null
        container.hasNfcHardwareOverrideForTesting = null
        container.hasCameraHardwareOverrideForTesting = null
        container.exactAlarmOverrideForTesting = null
        runBlocking {
            container.lastBackgroundReconcileJobForTesting?.join()
            container.settingsRepository.setSettingsLocked(false)
            container.settingsRepository.updateCustomProfiles(emptyList())
            container.settingsRepository.getSettings().savedTriggers.forEach {
                container.settingsRepository.deleteTrigger(it.id)
            }
            container.settingsRepository.updateNfcLatches(emptyMap(), emptyMap(), emptyMap())
            container.settingsRepository.setSettingsSessionGraceActive(false)
            container.settingsRepository.updateBaseProfile(BaseProfileSettings())
        }
        try {
            InstrumentationRegistry.getInstrumentation().uiAutomation.dropShellPermissionIdentity()
        } catch (_: Exception) {}
        device.pressHome()
        device.waitForIdle()
    }

    private fun waitForActivityWindowFocus(): Boolean = pollFresh(5_000L) {
        var focused = false
        runCatching {
            scenario?.onActivity { activity ->
                focused = activity.hasWindowFocus()
            }
        }
        focused
    }

    @Test
    fun scheduledTag_savedMidWindowAt1100_activatesImmediatelyKeepsSettingsGraceUntilExitAndTurnsOffAt1102() {
        val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        val container = DryToastAppContainer.from(targetContext)
        val (targetLabel, searchPrefix, targetComponent) = pickUniqueLaunchableTargetApp(targetContext)

        val zone = ZoneId.systemDefault()
        val millis0900 = ZonedDateTime.of(2027, 1, 2, 9, 0, 0, 0, zone).toInstant().toEpochMilli()
        val millis1100 = millis0900 + 120 * 60_000L
        val millis1102 = millis0900 + 122 * 60_000L

        container.clockOverrideForTesting = ClockSource {
            LocalDayTime(DayOfWeek.SATURDAY, TimeOfDay(11, 0), "2027-01-02")
        }
        container.nowEpochMillisOverrideForTesting = millis1100

        val intent = Intent(targetContext, MainActivity::class.java).apply {
            action = Intent.ACTION_MAIN
            addCategory(Intent.CATEGORY_HOME)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        scenario = ActivityScenario.launch(intent)
        scenario?.onActivity { activity ->
            activity.setShowWhenLocked(true)
            activity.setTurnScreenOn(true)
        }
        assertThat(waitForActivityWindowFocus()).isTrue()

        // 1. Open Settings -> Profiles on the live device at 11:00 while unlocked
        scenario?.onActivity { activity ->
            activity.searchViewModel.activateSearch()
            activity.searchViewModel.onQueryChanged("settings")
        }
        val settingsActionRow = device.waitForFresh(By.text("Dry Toast Settings"), 5_000L)
        assertThat(settingsActionRow).isNotNull()
        settingsActionRow!!.click()

        val navProfilesRow = device.waitForFresh(By.res(SettingsTestTags.NAV_PROFILES), 5_000L)
        assertThat(navProfilesRow).isNotNull()
        navProfilesRow!!.click()

        val tabProfiles = device.waitForFresh(By.res(ProfilesTestTags.TAB_PROFILES), 5_000L)
        assertThat(tabProfiles).isNotNull()

        // 2. While inside Profiles at 11:00, save a 09:00 -> 11:02 Scheduled tag trigger + enabled profile ("Plop")
        val scheduledTrigger = SavedTrigger(
            id = "tag-plop",
            name = "Desk Tag",
            trigger = ProfileTrigger.Nfc(
                NfcTrigger(
                    tags = listOf(NfcTagEntry("04:A2:3F:8B", "Desk")),
                    mode = NfcTriggerMode.AUTO_LOCK,
                    autoLockTime = TimeOfDay(9, 0),
                    autoLockEndTime = TimeOfDay(11, 2), // 09:00 -> 11:02
                    lockSettingsWhileActive = true,
                ),
            ),
        )
        val initialProfileWithoutApp = CustomProfile(
            id = "plop",
            name = "Plop",
            priority = 0,
            enabled = true,
            colorIndex = 0,
            trigger = null,
            activationRules = listOf(TriggerRule(listOf("tag-plop"))),
            appAssignments = emptyMap(),
        )
        scenario?.onActivity { activity ->
            val settingsVm = checkNotNull(activity.activeSettingsViewModelOrNull)
            settingsVm.saveTrigger(scheduledTrigger)
            settingsVm.saveCustomProfile(initialProfileWithoutApp)
        }

        // 3. Profile MUST activate immediately at 11:00, AND open-Settings grace keeps ProfilesScreen open
        //    so a follow-up app assignment succeeds without ejecting the user!
        val activatedImmediately = pollFresh(5_000L) {
            var active = false
            scenario?.onActivity { activity ->
                active = activity.searchViewModel.uiState.value.activeProfiles.any { it.id == "plop" } &&
                    !activity.searchViewModel.uiState.value.isSettingsLocked
            }
            active
        }
        assertThat(activatedImmediately).isTrue()
        assertThat(device.waitForFresh(By.res(ProfilesTestTags.TAB_PROFILES), 2_000L)).isNotNull()

        scenario?.onActivity { activity ->
            val settingsVm = checkNotNull(activity.activeSettingsViewModelOrNull)
            settingsVm.saveCustomProfile(
                initialProfileWithoutApp.copy(
                    appAssignments = mapOf(targetComponent to AppAssignment.Blocked),
                ),
            )
        }

        // 4. Exit Profiles -> Settings -> Home: Settings Lock engages immediately & Plop blocks target app!
        scenario?.onActivity { activity -> activity.onBackPressedDispatcher.onBackPressed() }
        assertThat(device.waitForFresh(By.res(SettingsTestTags.SETTINGS_LIST), 5_000L)).isNotNull()
        scenario?.onActivity { activity -> activity.onBackPressedDispatcher.onBackPressed() }

        val lockedOnHome = pollFresh(5_000L) {
            var locked = false
            scenario?.onActivity { activity ->
                locked = activity.searchViewModel.uiState.value.isSettingsLocked
            }
            locked
        }
        assertThat(lockedOnHome).isTrue()
        assertThat(device.waitForFresh(By.desc("Active profile: Plop"), 5_000L)).isNotNull()

        scenario?.onActivity { activity ->
            activity.searchViewModel.activateSearch()
            activity.searchViewModel.onQueryChanged(searchPrefix)
        }
        assertThat(device.waitUntilGoneFresh(By.text(targetLabel), 5_000L)).isTrue()

        // 5. At 11:02, ScheduleAlarmReceiver broadcast fires -> Plop turns OFF, target app returns, Settings unlocks!
        container.clockOverrideForTesting = ClockSource {
            LocalDayTime(DayOfWeek.SATURDAY, TimeOfDay(11, 2), "2027-01-02")
        }
        container.nowEpochMillisOverrideForTesting = millis1102
        val alarmIntent = Intent(targetContext, ScheduleAlarmReceiver::class.java).apply {
            action = AndroidScheduleAlarmScheduler.ACTION_SCHEDULE_TRANSITION_ALARM
            setPackage(targetContext.packageName)
        }
        ScheduleAlarmReceiver(containerOverride = container).onReceive(targetContext, alarmIntent)
        runBlocking { container.lastBackgroundReconcileJobForTesting?.join() }

        assertThat(device.waitUntilGoneFresh(By.desc("Active profile: Plop"), 5_000L)).isTrue()
        assertThat(device.waitForFresh(By.text(targetLabel), 5_000L)).isNotNull()
        val unlockedAfter1102 = pollFresh(5_000L) {
            var unlocked = false
            scenario?.onActivity { activity ->
                unlocked = !activity.searchViewModel.uiState.value.isSettingsLocked
            }
            unlocked
        }
        assertThat(unlockedAfter1102).isTrue()
    }

    @Test
    fun scheduledTag_nativeZxingCppDecodesHouseholdBarcodeBitmapToUnlockEarlyAndRelocksNextMorning() {
        val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        val container = DryToastAppContainer.from(targetContext)
        val (targetLabel, searchPrefix, targetComponent) = pickUniqueLaunchableTargetApp(targetContext)

        // 1. Decode a rendered EAN-8 ("55123457") bitmap through the REAL native C++ zxing-cpp JNI BarcodeReader!
        val ean8Payload = "55123457"
        val barcodeBitmap = renderEan8Bitmap(ean8Payload)
        val nativeReader = BarcodeReader(ZxingLumaAnalyzer.defaultReaderOptions())
        val nativeResult = nativeReader.read(barcodeBitmap).firstOrNull()
        assertThat(nativeResult).isNotNull()
        assertThat(nativeResult!!.text).isEqualTo(ean8Payload)
        assertThat(nativeResult.format.toDryToastSymbology()).isEqualTo(BarcodeSymbology.EAN_8)

        val registeredBarcode = BarcodeTagHasher.createRegisteredBarcode(
            rawPayload = ean8Payload,
            symbology = BarcodeSymbology.EAN_8,
            label = "Cereal Box",
        )

        val zone = ZoneId.systemDefault()
        val millisSat0900 = ZonedDateTime.of(2027, 1, 2, 9, 0, 0, 0, zone).toInstant().toEpochMilli()
        val millisSat1115 = millisSat0900 + 135 * 60_000L
        val millisSun0905 = ZonedDateTime.of(2027, 1, 3, 9, 5, 0, 0, zone).toInstant().toEpochMilli()

        container.clockOverrideForTesting = ClockSource {
            LocalDayTime(DayOfWeek.SATURDAY, TimeOfDay(11, 15), "2027-01-02")
        }
        container.nowEpochMillisOverrideForTesting = millisSat1115

        val trigger = SavedTrigger(
            id = "tag-cereal",
            name = "Fridge Cereal",
            trigger = ProfileTrigger.Nfc(
                NfcTrigger(
                    barcodeTags = listOf(registeredBarcode),
                    mode = NfcTriggerMode.AUTO_LOCK,
                    autoLockTime = TimeOfDay(9, 0),
                    autoLockEndTime = TimeOfDay(17, 0), // 09:00 -> 17:00
                    lockSettingsWhileActive = true,
                ),
            ),
        )
        val profile = CustomProfile(
            id = "work-lock",
            name = "Work Lock",
            priority = 0,
            enabled = true,
            trigger = null,
            activationRules = listOf(TriggerRule(listOf("tag-cereal"))),
            appAssignments = mapOf(targetComponent to AppAssignment.Blocked),
        )
        runBlocking {
            container.settingsRepository.saveTrigger(trigger)
            container.settingsRepository.saveCustomProfile(profile)
        }

        val intent = Intent(targetContext, MainActivity::class.java).apply {
            action = Intent.ACTION_MAIN
            addCategory(Intent.CATEGORY_HOME)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        scenario = ActivityScenario.launch(intent)
        scenario?.onActivity { activity ->
            activity.setShowWhenLocked(true)
            activity.setTurnScreenOn(true)
        }
        assertThat(waitForActivityWindowFocus()).isTrue()

        // Active immediately at Saturday 11:15
        assertThat(device.waitForFresh(By.desc("Active profile: Work Lock"), 5_000L)).isNotNull()
        scenario?.onActivity { activity ->
            activity.searchViewModel.activateSearch()
            activity.searchViewModel.onQueryChanged(searchPrefix)
        }
        assertThat(device.waitUntilGoneFresh(By.text(targetLabel), 5_000L)).isTrue()

        // 2. Feed two consecutive JNI-decoded frames through ZxingLumaAnalyzer -> unlocks Work Lock early!
        val analyzer = ZxingLumaAnalyzer(requiredConsecutiveMatches = 2)
        val frame = DecodedBarcodeFrame(
            rawPayload = nativeResult.text!!,
            symbology = nativeResult.format.toDryToastSymbology()!!,
        )
        assertThat(analyzer.processDecodedFrame(frame)).isNull()
        val confirmedScan = checkNotNull(analyzer.processDecodedFrame(frame))
        scenario?.onActivity { activity ->
            runBlocking {
                activity.searchViewModel.processScannedTag(confirmedScan)
            }
        }

        assertThat(device.waitUntilGoneFresh(By.desc("Active profile: Work Lock"), 5_000L)).isTrue()
        assertThat(device.waitForFresh(By.text(targetLabel), 5_000L)).isNotNull()

        // 3. Next morning (Sunday 09:05) -> Scheduled cycle automatically re-locks!
        container.clockOverrideForTesting = ClockSource {
            LocalDayTime(DayOfWeek.SUNDAY, TimeOfDay(9, 5), "2027-01-03")
        }
        container.nowEpochMillisOverrideForTesting = millisSun0905
        val alarmIntent = Intent(targetContext, ScheduleAlarmReceiver::class.java).apply {
            action = AndroidScheduleAlarmScheduler.ACTION_SCHEDULE_TRANSITION_ALARM
            setPackage(targetContext.packageName)
        }
        ScheduleAlarmReceiver(containerOverride = container).onReceive(targetContext, alarmIntent)
        runBlocking { container.lastBackgroundReconcileJobForTesting?.join() }

        assertThat(device.waitForFresh(By.desc("Active profile: Work Lock"), 5_000L)).isNotNull()
        assertThat(device.waitUntilGoneFresh(By.text(targetLabel), 5_000L)).isTrue()
    }

    private fun pickUniqueLaunchableTargetApp(targetContext: Context): Triple<String, String, ComponentKey> {
        val launcherApps = targetContext.getSystemService(Context.LAUNCHER_APPS_SERVICE) as LauncherApps
        val userManager = targetContext.getSystemService(Context.USER_SERVICE) as UserManager
        val myUser = Process.myUserHandle()
        val userSerial = userManager.getSerialNumberForUser(myUser)
        val dialerPkg = DialerPackageResolver.resolveDefaultDialerPackage(targetContext)

        val allActivities = launcherApps.getActivityList(null, myUser)
        val labelCounts = allActivities.groupingBy { it.label.toString().trim() }.eachCount()
        val targetActivity = allActivities.first { info ->
            val label = info.label.toString().trim()
            info.applicationInfo.packageName != targetContext.packageName &&
                info.applicationInfo.packageName != dialerPkg &&
                label.length >= 4 &&
                labelCounts[label] == 1
        }
        val targetLabel = targetActivity.label.toString().trim()
        val targetComponent = ComponentKey(
            packageName = targetActivity.componentName.packageName,
            activityName = targetActivity.componentName.className,
            userSerial = userSerial,
        )
        return Triple(targetLabel, targetLabel.take(3), targetComponent)
    }

    private fun renderEan8Bitmap(digits: String): Bitmap {
        require(digits.length == 8 && digits.all { it.isDigit() })
        val lCodes = arrayOf(
            "0001101",
            "0011001",
            "0010011",
            "0111101",
            "0100011",
            "0110001",
            "0101111",
            "0111011",
            "0110111",
            "0001011",
        )
        val bits = buildString {
            append("0000000000") // left quiet zone
            append("101")
            for (i in 0..3) append(lCodes[digits[i] - '0'])
            append("01010")
            for (i in 4..7) {
                val l = lCodes[digits[i] - '0']
                for (ch in l) append(if (ch == '0') '1' else '0')
            }
            append("101")
            append("0000000000") // right quiet zone
        }
        val modulePx = 4
        val width = bits.length * modulePx
        val height = 120
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.WHITE)
        for (m in bits.indices) {
            if (bits[m] == '1') {
                for (x in (m * modulePx) until ((m + 1) * modulePx)) {
                    for (y in 12 until (height - 12)) {
                        bmp.setPixel(x, y, Color.BLACK)
                    }
                }
            }
        }
        return bmp
    }
}
