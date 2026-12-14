package com.garan.drytoast.ui.settings

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import com.garan.drytoast.core.model.CustomProfile
import com.garan.drytoast.core.model.DayOfWeek
import com.garan.drytoast.core.model.ProfileTrigger
import com.garan.drytoast.core.model.SavedTrigger
import com.garan.drytoast.core.model.ScheduleTrigger
import com.garan.drytoast.core.model.TimeOfDay
import com.garan.drytoast.core.model.TimeWindow
import com.garan.drytoast.core.model.TriggerRule
import com.garan.drytoast.ui.theme.DryToastTheme
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSettings

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-mdpi")
class ScheduleAllDayEditorAndFormattingTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Before
    fun setUp() {
        ShadowSettings.set24HourTimeFormat(true)
    }

    @Test
    fun formatScheduleSummary_rendersAllDayAndLegacyFull24HourWindowsCleanly() {
        val weekendAllDay = ScheduleTrigger(
            days = setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY),
            startTime = TimeOfDay(0, 0),
            endTime = TimeOfDay(0, 0),
        )
        assertThat(formatScheduleSummary(weekendAllDay)).isEqualTo("Weekends · All day")

        val everyDayAllDay = ScheduleTrigger(
            days = DayOfWeek.entries.toSet(),
            startTime = TimeOfDay(0, 0),
            endTime = TimeOfDay(0, 0),
        )
        assertThat(formatScheduleSummary(everyDayAllDay)).isEqualTo("Every day · All day")

        val perDayMixed = ScheduleTrigger(
            dailyWindows = mapOf(
                DayOfWeek.FRIDAY to TimeWindow(TimeOfDay(17, 0), TimeOfDay(23, 0)),
                DayOfWeek.SATURDAY to TimeWindow.ALL_DAY,
            ),
            sameScheduleEveryDay = false,
        )
        assertThat(formatScheduleSummary(perDayMixed)).isEqualTo("Fri 17:00–23:00 · Sat All day")

        val legacyNineToNine = ScheduleTrigger(
            days = setOf(DayOfWeek.MONDAY),
            startTime = TimeOfDay(9, 0),
            endTime = TimeOfDay(9, 0),
        )
        assertThat(formatScheduleSummary(legacyNineToNine)).isEqualTo("Mon 09:00 – Tue 09:00")
    }

    @Test
    fun triggerEditorSheet_uniformAllDayToggle_hidesTimePickersSavesAllDayAndRestoresWorkdayWhenTurnedOff() {
        var savedTrigger: ProfileTrigger? = null

        composeRule.setContent {
            DryToastTheme {
                TriggerEditorSheet(
                    initialName = "Weekend Unplug",
                    initialTrigger = ProfileTrigger.Schedule(
                        ScheduleTrigger(
                            days = setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY),
                            startTime = TimeOfDay(9, 0),
                            endTime = TimeOfDay(17, 0),
                        ),
                    ),
                    isNewTrigger = true,
                    onSaveTrigger = { _, trigger -> savedTrigger = trigger },
                    onDismiss = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(ProfilesTestTags.TRIGGER_EDITOR_SCHEDULE_ALL_DAY).assertIsOff()
        composeRule.onNodeWithTag(ProfilesTestTags.TRIGGER_EDITOR_SCHEDULE_START_TIME)
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithTag(ProfilesTestTags.TRIGGER_EDITOR_SCHEDULE_END_TIME)
            .performScrollTo()
            .assertIsDisplayed()

        // Toggle All day ON -> start/end time rows collapse cleanly
        composeRule.onNodeWithTag(ProfilesTestTags.TRIGGER_EDITOR_SCHEDULE_ALL_DAY)
            .performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(ProfilesTestTags.TRIGGER_EDITOR_SCHEDULE_ALL_DAY).assertIsOn()
        composeRule.onNodeWithTag(ProfilesTestTags.TRIGGER_EDITOR_SCHEDULE_START_TIME).assertDoesNotExist()
        composeRule.onNodeWithTag(ProfilesTestTags.TRIGGER_EDITOR_SCHEDULE_END_TIME).assertDoesNotExist()

        // Toggling All day OFF restores the 09:00 - 17:00 time rows without dumping user onto 00:00 - 00:00
        composeRule.onNodeWithTag(ProfilesTestTags.TRIGGER_EDITOR_SCHEDULE_ALL_DAY)
            .performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(ProfilesTestTags.TRIGGER_EDITOR_SCHEDULE_START_TIME).assertIsDisplayed()
        composeRule.onNodeWithTag(ProfilesTestTags.TRIGGER_EDITOR_SAVE_BUTTON).assertIsEnabled()

        // Toggle All day ON again and save
        composeRule.onNodeWithTag(ProfilesTestTags.TRIGGER_EDITOR_SCHEDULE_ALL_DAY)
            .performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(ProfilesTestTags.TRIGGER_EDITOR_SAVE_BUTTON)
            .performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()

        val savedSchedule = (checkNotNull(savedTrigger) as ProfileTrigger.Schedule).schedule
        assertThat(savedSchedule.dailyWindows).containsExactly(
            DayOfWeek.SATURDAY,
            TimeWindow.ALL_DAY,
            DayOfWeek.SUNDAY,
            TimeWindow.ALL_DAY,
        )
    }

    @Test
    fun triggerEditorSheet_reopeningSavedAllDayAndPerDayAllDayTriggers_restoresAllDaySelections() {
        var savedPerDay: ProfileTrigger? = null

        composeRule.setContent {
            DryToastTheme {
                TriggerEditorSheet(
                    initialName = "Friday & Saturday",
                    initialTrigger = ProfileTrigger.Schedule(
                        ScheduleTrigger(
                            dailyWindows = mapOf(
                                DayOfWeek.FRIDAY to TimeWindow(TimeOfDay(18, 0), TimeOfDay(23, 0)),
                                DayOfWeek.SATURDAY to TimeWindow.ALL_DAY,
                            ),
                            sameScheduleEveryDay = false,
                        ),
                    ),
                    isNewTrigger = false,
                    onSaveTrigger = { _, trigger -> savedPerDay = trigger },
                    onDismiss = {},
                )
            }
        }
        composeRule.waitForIdle()

        // Saturday chip starts selected with its start/end buttons collapsed, while Friday shows start/end buttons
        composeRule.onNodeWithTag(ProfilesTestTags.triggerEditorScheduleDayAllDay(DayOfWeek.SATURDAY))
            .assertIsSelected()
        composeRule.onNodeWithTag(ProfilesTestTags.triggerEditorScheduleDayStart(DayOfWeek.SATURDAY))
            .assertDoesNotExist()
        composeRule.onNodeWithTag(ProfilesTestTags.triggerEditorScheduleDayStart(DayOfWeek.FRIDAY))
            .assertIsDisplayed()

        // Toggle Friday to All day too and save
        composeRule.onNodeWithTag(ProfilesTestTags.triggerEditorScheduleDayAllDay(DayOfWeek.FRIDAY))
            .performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(ProfilesTestTags.TRIGGER_EDITOR_SAVE_BUTTON)
            .performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()

        val savedSchedule = (checkNotNull(savedPerDay) as ProfileTrigger.Schedule).schedule
        assertThat(savedSchedule.sameScheduleEveryDay).isFalse()
        assertThat(savedSchedule.dailyWindows).containsExactly(
            DayOfWeek.FRIDAY,
            TimeWindow.ALL_DAY,
            DayOfWeek.SATURDAY,
            TimeWindow.ALL_DAY,
        )
    }

    @Test
    fun triggerEditorSheet_whenAllDayOffAndStartEqualsEnd_showsErrorAndDisablesSave() {
        composeRule.setContent {
            DryToastTheme {
                TriggerEditorSheet(
                    initialName = "Typo Schedule",
                    initialTrigger = ProfileTrigger.Schedule(
                        ScheduleTrigger(
                            days = setOf(DayOfWeek.MONDAY),
                            startTime = TimeOfDay(14, 30),
                            endTime = TimeOfDay(17, 0),
                        ),
                    ),
                    isNewTrigger = true,
                    onSaveTrigger = { _, _ -> },
                    onDismiss = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(ProfilesTestTags.TRIGGER_EDITOR_SAVE_BUTTON).assertIsEnabled()

        // Open End time picker, switch to keyboard input, and set End time = 14:30 (matching Start time 14:30)
        composeRule.onNodeWithTag(ProfilesTestTags.TRIGGER_EDITOR_SCHEDULE_END_TIME)
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(ProfilesTestTags.TIME_PICKER_MODE_TOGGLE).performClick()
        composeRule.waitForIdle()

        val timeFields = composeRule.onAllNodes(
            hasSetTextAction() and hasAnyAncestor(hasTestTag(ProfilesTestTags.TIME_PICKER_INPUT)),
        )
        timeFields[0].performTextReplacement("14")
        timeFields[1].performTextReplacement("30")
        composeRule.onNodeWithTag(ProfilesTestTags.TIME_PICKER_CONFIRM_BUTTON).performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(ProfilesTestTags.TRIGGER_EDITOR_SCHEDULE_ZERO_DURATION_ERROR, useUnmergedTree = true)
            .assertIsDisplayed()
        composeRule.onNodeWithTag(ProfilesTestTags.TRIGGER_EDITOR_SAVE_BUTTON)
            .assertIsNotEnabled()

        // Turning on All day immediately resolves the conflict and re-enables Save
        composeRule.onNodeWithTag(ProfilesTestTags.TRIGGER_EDITOR_SCHEDULE_ALL_DAY)
            .performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(ProfilesTestTags.TRIGGER_EDITOR_SAVE_BUTTON)
            .assertIsEnabled()
    }

    @Test
    fun triggerEditorSheet_timePickerRespectsSystem12HourFormatPreference() {
        ShadowSettings.set24HourTimeFormat(false)

        composeRule.setContent {
            DryToastTheme {
                TriggerEditorSheet(
                    initialName = "Afternoon Focus",
                    initialTrigger = ProfileTrigger.Schedule(
                        ScheduleTrigger(
                            days = setOf(DayOfWeek.MONDAY),
                            startTime = TimeOfDay(14, 30),
                            endTime = TimeOfDay(17, 0),
                        ),
                    ),
                    isNewTrigger = false,
                    onSaveTrigger = { _, _ -> },
                    onDismiss = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(ProfilesTestTags.TRIGGER_EDITOR_SCHEDULE_START_TIME)
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()

        // 12-hour system preference must render AM/PM period selector on the TimePicker
        composeRule.onNodeWithText("AM").assertIsDisplayed()
        composeRule.onNodeWithText("PM").assertIsDisplayed()
    }

    @Test
    @Config(sdk = [34], qualifiers = "de-w411dp-h891dp-mdpi")
    fun profilesAndTriggerEditor_renderLocalizedGermanStrings() {
        val trigger = SavedTrigger(
            id = "t-work",
            name = "Arbeit",
            trigger = ProfileTrigger.Schedule(
                ScheduleTrigger(
                    days = setOf(
                        DayOfWeek.MONDAY,
                        DayOfWeek.TUESDAY,
                        DayOfWeek.WEDNESDAY,
                        DayOfWeek.THURSDAY,
                        DayOfWeek.FRIDAY,
                    ),
                    startTime = TimeOfDay(9, 0),
                    endTime = TimeOfDay(17, 0),
                ),
            ),
        )
        val profile = CustomProfile(
            id = "p-work",
            name = "Fokus",
            priority = 0,
            enabled = true,
            activationRules = listOf(TriggerRule(listOf(trigger.id))),
        )

        composeRule.setContent {
            DryToastTheme {
                ProfilesScreen(
                    profiles = listOf(profile),
                    savedTriggers = listOf(trigger),
                    onSaveProfile = {},
                    onDeleteProfile = {},
                    onReorderProfiles = {},
                    onConfigureProfileApps = {},
                    onBack = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Auslöser").assertIsDisplayed()
        composeRule.onNodeWithText("Apps anpassen").assertIsDisplayed()
        composeRule.onNodeWithText("Profil hinzufügen").assertIsDisplayed()
        composeRule.onNodeWithText("Arbeit · Werktags · 09:00 – 17:00").assertIsDisplayed()
    }
}
