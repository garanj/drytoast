package com.garan.drytoast.runtime

import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.garan.drytoast.DryToastAppContainer
import com.garan.drytoast.MainActivity
import com.garan.drytoast.core.model.AppAccessState
import com.garan.drytoast.core.model.AppAssignment
import com.garan.drytoast.core.model.BaseProfileSettings
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.CustomProfile
import com.garan.drytoast.core.model.DayOfWeek
import com.garan.drytoast.core.model.GeneralSettings
import com.garan.drytoast.core.model.InstalledApp
import com.garan.drytoast.core.model.NfcTagEntry
import com.garan.drytoast.core.model.NfcTrigger
import com.garan.drytoast.core.model.NfcTriggerMode
import com.garan.drytoast.core.model.ProfileTrigger
import com.garan.drytoast.core.model.SavedTrigger
import com.garan.drytoast.core.model.TimeOfDay
import com.garan.drytoast.core.model.TriggerRule
import com.garan.drytoast.core.port.LocalDayTime
import com.garan.drytoast.core.port.PackageChangeEvent
import com.garan.drytoast.core.port.PackageIndexSource
import com.garan.drytoast.schedule.AndroidScheduleAlarmScheduler
import com.garan.drytoast.schedule.ScheduleAlarmReceiver
import com.garan.drytoast.ui.home.HOME_CANVAS_TEST_TAG
import com.garan.drytoast.ui.search.SEARCH_PLACEHOLDER_TEST_TAG
import com.garan.drytoast.ui.settings.ProfilesTestTags
import com.garan.drytoast.ui.settings.SettingsTestTags
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.ZoneId
import java.time.ZonedDateTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class ScheduledTagMidWindowIntegrationTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private lateinit var appContext: Context
    private lateinit var container: DryToastAppContainer

    private val socialComp = ComponentKey("com.example.social", "com.example.social.MainActivity", 0L)
    private val videoComp = ComponentKey("com.example.video", "com.example.video.MainActivity", 0L)
    private val deskTag = NfcTagEntry(uid = "04:A2:3F:8B", label = "Desk")

    @Before
    fun setUp() {
        appContext = ApplicationProvider.getApplicationContext()
        container = DryToastAppContainer.from(appContext)
        container.pendingOnboardingRoleRequest = false
        container.defaultLauncherOverrideForTesting = true
        container.deviceOwnerOverrideForTesting = false
        container.hasNfcHardwareOverrideForTesting = { true }
        container.exactAlarmOverrideForTesting = true
        container.packageIndexSourceOverrideForTesting = object : PackageIndexSource {
            override suspend fun getInstalledApps(): List<InstalledApp> = listOf(
                InstalledApp(socialComp, "Social Feed"),
                InstalledApp(videoComp, "Video Stream"),
            )
            override fun observePackageChanges(): Flow<PackageChangeEvent> = emptyFlow()
        }

        val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        shadowOf(alarmManager).scheduledAlarms.clear()

        runBlocking {
            container.settingsRepository.setSettingsSessionGraceActive(false)
            container.settingsRepository.setSettingsLocked(false)
            container.settingsRepository.updateNfcLatches(emptyMap(), emptyMap(), emptyMap())
            container.settingsRepository.updateCustomProfiles(emptyList())
            container.settingsRepository.getSettings().savedTriggers.forEach {
                container.settingsRepository.deleteTrigger(it.id)
            }
            container.settingsRepository.updateGeneralSettings(
                GeneralSettings(
                    hasCompletedOnboarding = true,
                    hasSeenFirstRunHint = true,
                ),
            )
            container.settingsRepository.updateBaseProfile(
                BaseProfileSettings(
                    quickActions = listOf(InstalledApp(socialComp, "Social Feed")),
                ),
            )
        }
    }

    @After
    fun tearDown() {
        val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        shadowOf(alarmManager).scheduledAlarms.clear()
        container.clockOverrideForTesting = null
        container.nowEpochMillisOverrideForTesting = null
        container.hasNfcHardwareOverrideForTesting = null
        container.exactAlarmOverrideForTesting = null
        container.packageIndexSourceOverrideForTesting = null
        container.defaultLauncherOverrideForTesting = null
        container.deviceOwnerOverrideForTesting = null
        runBlocking {
            container.lastBackgroundReconcileJobForTesting?.join()
            container.settingsRepository.setSettingsSessionGraceActive(false)
            container.settingsRepository.setSettingsLocked(false)
            container.settingsRepository.updateNfcLatches(emptyMap(), emptyMap(), emptyMap())
            container.settingsRepository.updateCustomProfiles(emptyList())
            container.settingsRepository.getSettings().savedTriggers.forEach {
                container.settingsRepository.deleteTrigger(it.id)
            }
            container.settingsRepository.updateBaseProfile(BaseProfileSettings())
        }
    }

    private fun homeIntent(): Intent = Intent(appContext, MainActivity::class.java).apply {
        action = Intent.ACTION_MAIN
        addCategory(Intent.CATEGORY_HOME)
    }

    @Test
    fun fullStack_saving0900To1102At1100_activatesImmediatelyDefersSettingsLockUntilHomeExitAndTurnsOffAt1102() {
        val zone = ZoneId.systemDefault()
        val zdt0900 = ZonedDateTime.of(2027, 1, 2, 9, 0, 0, 0, zone) // Saturday
        val millis0900 = zdt0900.toInstant().toEpochMilli()
        val millis1100 = millis0900 + 120 * 60_000L
        val millis1102 = millis0900 + 122 * 60_000L

        container.clockOverrideForTesting = {
            LocalDayTime(DayOfWeek.SATURDAY, TimeOfDay(11, 0), "2027-01-02")
        }
        container.nowEpochMillisOverrideForTesting = millis1100

        // Seed an initially Toggle-mode tag trigger & enabled profile ("Plop") before user switches it to Scheduled
        val initialTrigger = SavedTrigger(
            id = "tag-plop",
            name = "Desk Tag",
            trigger = ProfileTrigger.Nfc(
                NfcTrigger(
                    tags = listOf(deskTag),
                    mode = NfcTriggerMode.TOGGLE_ON_TAP,
                ),
            ),
        )
        val plopProfile = CustomProfile(
            id = "plop",
            name = "Plop",
            enabled = true,
            priority = 0,
            trigger = null,
            activationRules = listOf(TriggerRule(listOf("tag-plop"))),
            appAssignments = mapOf(socialComp to AppAssignment.Blocked),
        )
        runBlocking {
            container.settingsRepository.saveTrigger(initialTrigger)
            container.settingsRepository.saveCustomProfile(plopProfile)
        }

        val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager

        Robolectric.buildActivity(MainActivity::class.java, homeIntent()).use { controller ->
            controller.setup()
            val activity = controller.get()

            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithTag(HOME_CANVAS_TEST_TAG).fetchSemanticsNodes().isNotEmpty()
            }
            assertThat(activity.searchViewModel.uiState.value.activeProfiles).isEmpty()

            // 1. Navigate Home -> Settings -> Profiles -> Triggers -> open "Desk Tag"
            composeRule.onNodeWithTag(SEARCH_PLACEHOLDER_TEST_TAG).performClick()
            composeRule.onNode(hasSetTextAction()).performTextInput("settings")
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithText("Dry Toast Settings").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("Dry Toast Settings").performClick()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithTag(SettingsTestTags.SETTINGS_LIST).fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag(SettingsTestTags.NAV_PROFILES).performClick()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithTag(ProfilesTestTags.TAB_TRIGGERS).fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag(ProfilesTestTags.TAB_TRIGGERS)
                .performSemanticsAction(SemanticsActions.OnClick)
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithTag(ProfilesTestTags.triggerCard("tag-plop"))
                    .fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag(ProfilesTestTags.triggerCard("tag-plop"))
                .performSemanticsAction(SemanticsActions.OnClick)

            // 2. Switch to Scheduled (AUTO_LOCK, defaults to 09:00 -> 17:00 & Lock Settings while active = ON) and Save
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithTag(ProfilesTestTags.TRIGGER_EDITOR_NFC_MODE_AUTO_LOCK)
                    .fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag(ProfilesTestTags.TRIGGER_EDITOR_NFC_MODE_AUTO_LOCK)
                .performScrollTo()
                .performSemanticsAction(SemanticsActions.OnClick)
            composeRule.onNodeWithTag(ProfilesTestTags.TRIGGER_EDITOR_SAVE_BUTTON)
                .performScrollTo()
                .performSemanticsAction(SemanticsActions.OnClick)

            // 3. Profile MUST activate immediately at 11:00!
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                activity.searchViewModel.uiState.value.activeProfiles.any { it.id == "plop" }
            }
            assertThat(
                container.profileRuntimeCoordinator.resolveAppAccess(socialComp, isDefaultDialer = false),
            ).isEqualTo(AppAccessState.Blocked)

            // 4. Open-Settings session grace keeps the user on ProfilesScreen (NOT ejected!) and allows
            //    shortening the interval to 09:00 -> 11:02 (`autoLockEndTime = 11:02`) + blocking Video Stream!
            assertThat(
                composeRule.onAllNodesWithTag(ProfilesTestTags.TAB_PROFILES).fetchSemanticsNodes(),
            ).isNotEmpty()
            assertThat(activity.searchViewModel.uiState.value.isSettingsLocked).isFalse()

            val activeSettingsVm = checkNotNull(activity.activeSettingsViewModelOrNull)
            activeSettingsVm.saveTrigger(
                SavedTrigger(
                    id = "tag-plop",
                    name = "Desk Tag",
                    trigger = ProfileTrigger.Nfc(
                        NfcTrigger(
                            tags = listOf(deskTag),
                            mode = NfcTriggerMode.AUTO_LOCK,
                            autoLockTime = TimeOfDay(9, 0),
                            autoLockEndTime = TimeOfDay(11, 2), // 09:00 -> 11:02
                            lockSettingsWhileActive = true,
                        ),
                    ),
                ),
            )
            activeSettingsVm.saveCustomProfile(
                plopProfile.copy(
                    appAssignments = mapOf(
                        socialComp to AppAssignment.Blocked,
                        videoComp to AppAssignment.Blocked,
                    ),
                ),
            )

            composeRule.waitUntil(timeoutMillis = 5_000L) {
                val latch = container.profileRuntimeCoordinator.latestSnapshot.value
                    ?.activeNfcLatches?.get("tag-plop")
                latch?.expiresAtEpochMillis == millis1102 &&
                    container.profileRuntimeCoordinator.resolveAppAccess(videoComp, isDefaultDialer = false) ==
                    AppAccessState.Blocked
            }
            val scheduledExpiry = shadowOf(alarmManager).scheduledAlarms.minOfOrNull { it.triggerAtMs }
            assertThat(scheduledExpiry).isEqualTo(millis1102)

            // 5. User presses Back twice (Profiles -> Settings -> Home): Settings Lock immediately engages!
            activity.onBackPressedDispatcher.onBackPressed()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithTag(SettingsTestTags.SETTINGS_LIST).fetchSemanticsNodes().isNotEmpty()
            }
            activity.onBackPressedDispatcher.onBackPressed()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithTag(HOME_CANVAS_TEST_TAG).fetchSemanticsNodes().isNotEmpty() &&
                    activity.searchViewModel.uiState.value.isSettingsLocked
            }
            assertThat(activity.searchViewModel.uiState.value.activeProfiles.map { it.id }).containsExactly("plop")

            // 6. Clock reaches 11:02 and ScheduleAlarmReceiver fires -> Plop turns OFF & Settings unlocks!
            container.clockOverrideForTesting = {
                LocalDayTime(DayOfWeek.SATURDAY, TimeOfDay(11, 2), "2027-01-02")
            }
            container.nowEpochMillisOverrideForTesting = millis1102
            val alarmIntent = Intent(appContext, ScheduleAlarmReceiver::class.java).apply {
                action = AndroidScheduleAlarmScheduler.ACTION_SCHEDULE_TRANSITION_ALARM
            }
            ScheduleAlarmReceiver(containerOverride = container).onReceive(appContext, alarmIntent)
            runBlocking { container.lastBackgroundReconcileJobForTesting?.join() }

            composeRule.waitUntil(timeoutMillis = 5_000L) {
                activity.searchViewModel.uiState.value.activeProfiles.isEmpty() &&
                    !activity.searchViewModel.uiState.value.isSettingsLocked
            }
            assertThat(
                container.profileRuntimeCoordinator.resolveAppAccess(socialComp, isDefaultDialer = false),
            ).isEqualTo(AppAccessState.Direct)
            assertThat(
                container.profileRuntimeCoordinator.resolveAppAccess(videoComp, isDefaultDialer = false),
            ).isEqualTo(AppAccessState.Direct)
        }
    }
}
