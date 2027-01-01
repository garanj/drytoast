package com.garan.drytoast.core.cascading

import com.garan.drytoast.core.model.CustomProfile
import com.garan.drytoast.core.model.DayOfWeek
import com.garan.drytoast.core.model.GeoTrigger
import com.garan.drytoast.core.model.ProfileTrigger
import com.garan.drytoast.core.model.SavedTrigger
import com.garan.drytoast.core.model.ScheduleTrigger
import com.garan.drytoast.core.model.TimeOfDay
import com.garan.drytoast.core.model.TimeWindow
import com.garan.drytoast.core.model.TriggerRule
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class ScheduleHorizonCalculatorTest {

    private val calculator = ScheduleHorizonCalculator()

    @Test
    fun findNextTransition_returnsNullWhenNoProfilesEnabled() {
        val disabledProfile = CustomProfile(
            id = "p1",
            name = "Disabled",
            enabled = false,
            trigger = ProfileTrigger.Schedule(
                ScheduleTrigger(
                    days = setOf(DayOfWeek.MONDAY),
                    startTime = TimeOfDay(9, 0),
                    endTime = TimeOfDay(17, 0),
                ),
            ),
        )

        val result = calculator.findNextTransition(
            customProfiles = listOf(disabledProfile),
            currentDay = DayOfWeek.MONDAY,
            currentTime = TimeOfDay(8, 0),
        )

        assertThat(result).isNull()
    }

    @Test
    fun findNextTransition_beforeSameDayStart_returnsStartBoundary() {
        val profile = CustomProfile(
            id = "work",
            name = "Work",
            enabled = true,
            trigger = ProfileTrigger.Schedule(
                ScheduleTrigger(
                    days = setOf(DayOfWeek.MONDAY),
                    startTime = TimeOfDay(9, 0),
                    endTime = TimeOfDay(17, 0),
                ),
            ),
        )

        val result = calculator.findNextTransition(
            customProfiles = listOf(profile),
            currentDay = DayOfWeek.MONDAY,
            currentTime = TimeOfDay(8, 30),
        )

        assertThat(result).isEqualTo(
            NextScheduleTransition(
                targetDay = DayOfWeek.MONDAY,
                targetTime = TimeOfDay(9, 0),
                minutesFromNow = 30,
            ),
        )
    }

    @Test
    fun findNextTransition_atExactStartTime_returnsEndBoundary() {
        val profile = CustomProfile(
            id = "work",
            name = "Work",
            enabled = true,
            trigger = ProfileTrigger.Schedule(
                ScheduleTrigger(
                    days = setOf(DayOfWeek.MONDAY),
                    startTime = TimeOfDay(9, 0),
                    endTime = TimeOfDay(17, 0),
                ),
            ),
        )

        // When alarm fires right at 09:00 Monday, the next transition is 17:00 Monday (8 hours = 480 mins)
        val result = calculator.findNextTransition(
            customProfiles = listOf(profile),
            currentDay = DayOfWeek.MONDAY,
            currentTime = TimeOfDay(9, 0),
        )

        assertThat(result).isEqualTo(
            NextScheduleTransition(
                targetDay = DayOfWeek.MONDAY,
                targetTime = TimeOfDay(17, 0),
                minutesFromNow = 8 * 60,
            ),
        )
    }

    @Test
    fun findNextTransition_overnightSchedule_targetsNextMorningEndTime() {
        // Monday 19:00 -> Tuesday 06:00
        val profile = CustomProfile(
            id = "bedtime",
            name = "Bedtime",
            enabled = true,
            trigger = ProfileTrigger.Schedule(
                ScheduleTrigger(
                    dailyWindows = mapOf(
                        DayOfWeek.MONDAY to TimeWindow(TimeOfDay(19, 0), TimeOfDay(6, 0)),
                    ),
                    sameScheduleEveryDay = false,
                ),
            ),
        )

        // At Monday 20:00, next transition is Tuesday 06:00 (10 hours = 600 mins)
        val result = calculator.findNextTransition(
            customProfiles = listOf(profile),
            currentDay = DayOfWeek.MONDAY,
            currentTime = TimeOfDay(20, 0),
        )

        assertThat(result).isEqualTo(
            NextScheduleTransition(
                targetDay = DayOfWeek.TUESDAY,
                targetTime = TimeOfDay(6, 0),
                minutesFromNow = 10 * 60,
            ),
        )
    }

    @Test
    fun findNextTransition_wrapsAroundFromSundayNightToMondayMorning() {
        // Sunday 22:00 -> Monday 06:00
        val profile = CustomProfile(
            id = "sunday-sleep",
            name = "Sunday Sleep",
            enabled = true,
            trigger = ProfileTrigger.Schedule(
                ScheduleTrigger(
                    days = setOf(DayOfWeek.SUNDAY),
                    startTime = TimeOfDay(22, 0),
                    endTime = TimeOfDay(6, 0),
                ),
            ),
        )

        // At Sunday 23:00, next transition is Monday 06:00 (7 hours = 420 mins)
        val result = calculator.findNextTransition(
            customProfiles = listOf(profile),
            currentDay = DayOfWeek.SUNDAY,
            currentTime = TimeOfDay(23, 0),
        )

        assertThat(result).isEqualTo(
            NextScheduleTransition(
                targetDay = DayOfWeek.MONDAY,
                targetTime = TimeOfDay(6, 0),
                minutesFromNow = 7 * 60,
            ),
        )
    }

    @Test
    fun findNextTransition_multipleProfiles_picksEarliestBoundary() {
        val p1 = CustomProfile(
            id = "p1",
            name = "P1",
            enabled = true,
            trigger = ProfileTrigger.Schedule(
                ScheduleTrigger(
                    days = setOf(DayOfWeek.TUESDAY),
                    startTime = TimeOfDay(14, 0),
                    endTime = TimeOfDay(16, 0),
                ),
            ),
        )
        val p2 = CustomProfile(
            id = "p2",
            name = "P2",
            enabled = true,
            trigger = ProfileTrigger.Schedule(
                ScheduleTrigger(
                    days = setOf(DayOfWeek.TUESDAY),
                    startTime = TimeOfDay(10, 0),
                    endTime = TimeOfDay(11, 0),
                ),
            ),
        )

        val result = calculator.findNextTransition(
            customProfiles = listOf(p1, p2),
            currentDay = DayOfWeek.TUESDAY,
            currentTime = TimeOfDay(9, 15),
        )

        assertThat(result).isEqualTo(
            NextScheduleTransition(
                targetDay = DayOfWeek.TUESDAY,
                targetTime = TimeOfDay(10, 0),
                minutesFromNow = 45,
            ),
        )
    }

    @Test
    fun findNextTransition_savedTriggersWithAndOrRules_picksEarliestReferencedScheduleAndIgnoresUnreferenced() {
        val morningSchedule = SavedTrigger(
            id = "t-morning",
            name = "Morning Focus",
            trigger = ProfileTrigger.Schedule(
                ScheduleTrigger(
                    days = setOf(DayOfWeek.MONDAY),
                    startTime = TimeOfDay(9, 0),
                    endTime = TimeOfDay(12, 0),
                ),
            ),
        )
        val officeGeo = SavedTrigger(
            id = "t-office",
            name = "At Office",
            trigger = ProfileTrigger.Geo(GeoTrigger(latitude = 51.5, longitude = -0.1)),
        )
        val eveningSchedule = SavedTrigger(
            id = "t-evening",
            name = "Evening Wind Down",
            trigger = ProfileTrigger.Schedule(
                ScheduleTrigger(
                    days = setOf(DayOfWeek.MONDAY),
                    startTime = TimeOfDay(18, 0),
                    endTime = TimeOfDay(21, 0),
                ),
            ),
        )
        // Unreferenced trigger with an earlier 08:15 boundary that MUST be ignored
        val unreferencedEarly = SavedTrigger(
            id = "t-unreferenced",
            name = "Unreferenced Early",
            trigger = ProfileTrigger.Schedule(
                ScheduleTrigger(
                    days = setOf(DayOfWeek.MONDAY),
                    startTime = TimeOfDay(8, 15),
                    endTime = TimeOfDay(8, 45),
                ),
            ),
        )
        // Trigger referenced only by a disabled profile that MUST also be ignored
        val disabledOnlyTrigger = SavedTrigger(
            id = "t-disabled",
            name = "Disabled Only",
            trigger = ProfileTrigger.Schedule(
                ScheduleTrigger(
                    days = setOf(DayOfWeek.MONDAY),
                    startTime = TimeOfDay(8, 20),
                    endTime = TimeOfDay(8, 50),
                ),
            ),
        )

        val enabledCompositeProfile = CustomProfile(
            id = "composite",
            name = "Composite",
            enabled = true,
            trigger = null,
            activationRules = listOf(
                TriggerRule(listOf("t-morning", "t-office")),
                TriggerRule(listOf("t-evening")),
            ),
        )
        val disabledProfile = CustomProfile(
            id = "disabled",
            name = "Disabled",
            enabled = false,
            trigger = null,
            activationRules = listOf(TriggerRule(listOf("t-disabled"))),
        )

        val savedTriggers = listOf(
            morningSchedule,
            officeGeo,
            eveningSchedule,
            unreferencedEarly,
            disabledOnlyTrigger,
        )

        // At Monday 08:00, earliest referenced active schedule boundary is t-morning at 09:00 (60m)
        val atEight = calculator.findNextTransition(
            customProfiles = listOf(enabledCompositeProfile, disabledProfile),
            currentDay = DayOfWeek.MONDAY,
            currentTime = TimeOfDay(8, 0),
            savedTriggers = savedTriggers,
        )
        assertThat(atEight).isEqualTo(
            NextScheduleTransition(
                targetDay = DayOfWeek.MONDAY,
                targetTime = TimeOfDay(9, 0),
                minutesFromNow = 60,
            ),
        )

        // At Monday 13:00 (after morning ends), next referenced boundary is t-evening at 18:00 (300m)
        val atOnePm = calculator.findNextTransition(
            customProfiles = listOf(enabledCompositeProfile, disabledProfile),
            currentDay = DayOfWeek.MONDAY,
            currentTime = TimeOfDay(13, 0),
            savedTriggers = savedTriggers,
        )
        assertThat(atOnePm).isEqualTo(
            NextScheduleTransition(
                targetDay = DayOfWeek.MONDAY,
                targetTime = TimeOfDay(18, 0),
                minutesFromNow = 5 * 60,
            ),
        )
    }

    @Test
    fun findNextTransitionEpochMillis_acrossDstSpringForward_schedulesExactMorningHourWithoutOneHourDrift() {
        val nyZone = ZoneId.of("America/New_York")
        // Saturday 2026-03-07 22:00 EST (-05:00); clocks spring forward 02:00 -> 03:00 on Sunday 2026-03-08
        val satNight = ZonedDateTime.of(2026, 3, 7, 22, 0, 0, 0, nyZone)
        val expectedSunMorning = ZonedDateTime.of(2026, 3, 8, 7, 0, 0, 0, nyZone)

        val bedtimeProfile = CustomProfile(
            id = "bedtime",
            name = "Bedtime",
            enabled = true,
            trigger = ProfileTrigger.Schedule(
                ScheduleTrigger(
                    days = setOf(DayOfWeek.SATURDAY),
                    startTime = TimeOfDay(22, 0),
                    endTime = TimeOfDay(7, 0),
                ),
            ),
        )

        val nextMillis = calculator.findNextTransitionEpochMillis(
            customProfiles = listOf(bedtimeProfile),
            now = satNight,
        )

        // Real elapsed duration across 23-hour spring-forward night is 8 hours (not 9 hours)
        assertThat(nextMillis).isEqualTo(expectedSunMorning.toInstant().toEpochMilli())
        assertThat(nextMillis!! - satNight.toInstant().toEpochMilli()).isEqualTo(8L * 60L * 60_000L)
    }

    @Test
    fun findNextTransitionEpochMillis_acrossDstFallBack_schedulesExactMorningHourWithoutOneHourEarlyDrift() {
        val nyZone = ZoneId.of("America/New_York")
        // Saturday 2026-10-31 22:00 EDT (-04:00); clocks fall back 02:00 -> 01:00 on Sunday 2026-11-01
        val satNight = ZonedDateTime.of(2026, 10, 31, 22, 0, 0, 0, nyZone)
        val expectedSunMorning = ZonedDateTime.of(2026, 11, 1, 7, 0, 0, 0, nyZone)

        val bedtimeProfile = CustomProfile(
            id = "bedtime",
            name = "Bedtime",
            enabled = true,
            trigger = ProfileTrigger.Schedule(
                ScheduleTrigger(
                    days = setOf(DayOfWeek.SATURDAY),
                    startTime = TimeOfDay(22, 0),
                    endTime = TimeOfDay(7, 0),
                ),
            ),
        )

        val nextMillis = calculator.findNextTransitionEpochMillis(
            customProfiles = listOf(bedtimeProfile),
            now = satNight,
        )

        // Real elapsed duration across 25-hour fall-back night is 10 hours (not 9 hours)
        assertThat(nextMillis).isEqualTo(expectedSunMorning.toInstant().toEpochMilli())
        assertThat(nextMillis!! - satNight.toInstant().toEpochMilli()).isEqualTo(10L * 60L * 60_000L)
    }

    @Test
    fun findNextTransitionEpochMillis_whenBoundaryFallsInSpringForwardGap_firesAtGapJumpAndAdvancesCleanly() {
        val nyZone = ZoneId.of("America/New_York")
        val beforeGap = ZonedDateTime.of(2026, 3, 8, 1, 30, 0, 0, nyZone)
        val gapJumpInstant = ZonedDateTime.of(2026, 3, 8, 3, 0, 0, 0, nyZone)
        val endBoundary = ZonedDateTime.of(2026, 3, 8, 6, 0, 0, 0, nyZone)

        val gapProfile = CustomProfile(
            id = "gap-profile",
            name = "Gap Profile",
            enabled = true,
            trigger = ProfileTrigger.Schedule(
                ScheduleTrigger(
                    days = setOf(DayOfWeek.SUNDAY),
                    startTime = TimeOfDay(2, 30),
                    endTime = TimeOfDay(6, 0),
                ),
            ),
        )

        val triggerAtGap = calculator.findNextTransitionEpochMillis(
            customProfiles = listOf(gapProfile),
            now = beforeGap,
        )
        assertThat(triggerAtGap).isEqualTo(gapJumpInstant.toInstant().toEpochMilli())

        // Once the alarm fires at 03:00:00.100 EDT, next boundary must advance to 06:00 EDT (never re-firing 03:00)
        val justAfterGapJump = gapJumpInstant.plusNanos(100_000_000L)
        val nextAfterJump = calculator.findNextTransitionEpochMillis(
            customProfiles = listOf(gapProfile),
            now = justAfterGapJump,
        )
        assertThat(nextAfterJump).isEqualTo(endBoundary.toInstant().toEpochMilli())
    }

    @Test
    fun findNextTransitionEpochMillis_at59Seconds999Millis_usesSingleSnapshotWithoutMinuteTear() {
        val nyZone = ZoneId.of("America/New_York")
        val almostNineAm = ZonedDateTime.of(2026, 3, 2, 8, 59, 59, 999_000_000, nyZone)
        val exactNineAm = ZonedDateTime.of(2026, 3, 2, 9, 0, 0, 0, nyZone)

        val workProfile = CustomProfile(
            id = "work",
            name = "Work",
            enabled = true,
            trigger = ProfileTrigger.Schedule(
                ScheduleTrigger(
                    days = setOf(DayOfWeek.MONDAY),
                    startTime = TimeOfDay(9, 0),
                    endTime = TimeOfDay(17, 0),
                ),
            ),
        )

        val nextMillis = calculator.findNextTransitionEpochMillis(
            customProfiles = listOf(workProfile),
            now = almostNineAm,
        )
        assertThat(nextMillis).isEqualTo(exactNineAm.toInstant().toEpochMilli())
    }

    @Test
    fun findNextTransition_singleAllDaySaturday_targetsSaturdayStartThenSundayMidnightEnd() {
        val satAllDayProfile = CustomProfile(
            id = "sat-all-day",
            name = "Saturday Offline",
            enabled = true,
            trigger = ProfileTrigger.Schedule(
                ScheduleTrigger(
                    days = setOf(DayOfWeek.SATURDAY),
                    startTime = TimeOfDay(0, 0),
                    endTime = TimeOfDay(0, 0),
                ),
            ),
        )

        // Friday 20:00 -> next transition is Saturday 00:00 (4h = 240 mins)
        val beforeStart = calculator.findNextTransition(
            customProfiles = listOf(satAllDayProfile),
            currentDay = DayOfWeek.FRIDAY,
            currentTime = TimeOfDay(20, 0),
        )
        assertThat(beforeStart).isEqualTo(
            NextScheduleTransition(
                targetDay = DayOfWeek.SATURDAY,
                targetTime = TimeOfDay(0, 0),
                minutesFromNow = 4 * 60,
            ),
        )

        // At Saturday 00:00 -> next transition MUST be Sunday 00:00 (24h = 1,440 mins), NOT next Saturday!
        val atStart = calculator.findNextTransition(
            customProfiles = listOf(satAllDayProfile),
            currentDay = DayOfWeek.SATURDAY,
            currentTime = TimeOfDay(0, 0),
        )
        assertThat(atStart).isEqualTo(
            NextScheduleTransition(
                targetDay = DayOfWeek.SUNDAY,
                targetTime = TimeOfDay(0, 0),
                minutesFromNow = 24 * 60,
            ),
        )
    }

    @Test
    fun findNextTransition_consecutiveWeekendAllDay_suppressesNoOpSundayMidnightWakeupAndTargetsMonday() {
        val weekendProfile = CustomProfile(
            id = "weekend-all-day",
            name = "Weekend Unplug",
            enabled = true,
            trigger = ProfileTrigger.Schedule(
                ScheduleTrigger(
                    days = setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY),
                    startTime = TimeOfDay(0, 0),
                    endTime = TimeOfDay(0, 0),
                ),
            ),
        )

        // Saturday 12:00 -> Sunday 00:00 is a no-op (true -> true); next real transition is Monday 00:00 (36h)
        val midSaturday = calculator.findNextTransition(
            customProfiles = listOf(weekendProfile),
            currentDay = DayOfWeek.SATURDAY,
            currentTime = TimeOfDay(12, 0),
        )
        assertThat(midSaturday).isEqualTo(
            NextScheduleTransition(
                targetDay = DayOfWeek.MONDAY,
                targetTime = TimeOfDay(0, 0),
                minutesFromNow = 36 * 60,
            ),
        )

        // Verify epoch-millis DST Spring-Forward weekend (America/New_York: Sun 2026-03-08 is 23h long!)
        // From Saturday 2026-03-07 12:00 EST -> Monday 2026-03-09 00:00 EDT is 35 real hours (12h + 23h)!
        val nyZone = ZoneId.of("America/New_York")
        val satNoonEst = ZonedDateTime.of(2026, 3, 7, 12, 0, 0, 0, nyZone)
        val monMidnightEdt = ZonedDateTime.of(2026, 3, 9, 0, 0, 0, 0, nyZone)
        val nextEpochMillis = calculator.findNextTransitionEpochMillis(
            customProfiles = listOf(weekendProfile),
            now = satNoonEst,
        )
        assertThat(nextEpochMillis).isEqualTo(monMidnightEdt.toInstant().toEpochMilli())
        assertThat(nextEpochMillis!! - satNoonEst.toInstant().toEpochMilli()).isEqualTo(35L * 60L * 60_000L)
    }

    @Test
    fun findNextTransition_sevenDay24x7AllDaySchedule_returnsNullToSuppressPointlessNightlyAlarms() {
        val alwaysOnProfile = CustomProfile(
            id = "always-on",
            name = "24/7 Minimalist",
            enabled = true,
            trigger = ProfileTrigger.Schedule(
                ScheduleTrigger(
                    days = DayOfWeek.entries.toSet(),
                    startTime = TimeOfDay(0, 0),
                    endTime = TimeOfDay(0, 0),
                ),
            ),
        )

        assertThat(
            calculator.findNextTransition(
                customProfiles = listOf(alwaysOnProfile),
                currentDay = DayOfWeek.WEDNESDAY,
                currentTime = TimeOfDay(14, 0),
            ),
        ).isNull()

        val londonZone = ZoneId.of("Europe/London")
        val autumnFallbackDay = ZonedDateTime.of(2026, 10, 25, 12, 0, 0, 0, londonZone)
        assertThat(
            calculator.findNextTransitionEpochMillis(
                customProfiles = listOf(alwaysOnProfile),
                now = autumnFallbackDay,
            ),
        ).isNull()
    }

    @Test
    fun findNextTransition_autoLockNfcTriggers_emitsBoundariesIncludingDstSpringForwardGap() {
        val autoLockSaved = SavedTrigger(
            id = "nfc-night",
            name = "Night Fridge",
            trigger = ProfileTrigger.Nfc(
                com.garan.drytoast.core.model.NfcTrigger(
                    tags = listOf(com.garan.drytoast.core.model.NfcTagEntry("04:A2:3F:8B")),
                    mode = com.garan.drytoast.core.model.NfcTriggerMode.AUTO_LOCK,
                    autoLockDays = setOf(DayOfWeek.SUNDAY),
                    autoLockTime = TimeOfDay(2, 30),
                ),
            ),
        )
        val untaggedSaved = SavedTrigger(
            id = "nfc-untagged",
            name = "Untagged",
            trigger = ProfileTrigger.Nfc(
                com.garan.drytoast.core.model.NfcTrigger(
                    tags = emptyList(),
                    mode = com.garan.drytoast.core.model.NfcTriggerMode.AUTO_LOCK,
                    autoLockDays = setOf(DayOfWeek.SUNDAY),
                    autoLockTime = TimeOfDay(1, 0),
                ),
            ),
        )
        val enabledProfile = CustomProfile(
            id = "night",
            name = "Night",
            enabled = true,
            trigger = null,
            activationRules = listOf(com.garan.drytoast.core.model.TriggerRule(listOf("nfc-night"))),
        )
        val untaggedProfile = CustomProfile(
            id = "untagged",
            name = "Untagged",
            enabled = true,
            trigger = null,
            activationRules = listOf(com.garan.drytoast.core.model.TriggerRule(listOf("nfc-untagged"))),
        )
        val disabledProfile = enabledProfile.copy(id = "disabled", enabled = false)

        // Disabled profile returns null
        assertThat(
            calculator.findNextTransition(
                customProfiles = listOf(disabledProfile, untaggedProfile),
                currentDay = DayOfWeek.SUNDAY,
                currentTime = TimeOfDay(0, 15),
                savedTriggers = listOf(autoLockSaved, untaggedSaved),
            ),
        ).isNull()

        // DST Spring-Forward in America/New_York (Sun 2026-03-08: 02:30 does not exist -> fires at 03:00 EDT)
        val nyZone = ZoneId.of("America/New_York")
        val beforeGap = ZonedDateTime.of(2026, 3, 8, 1, 45, 0, 0, nyZone)
        val expectedGapTransition = ZonedDateTime.of(2026, 3, 8, 3, 0, 0, 0, nyZone)
        val nextMillis = calculator.findNextTransitionEpochMillis(
            customProfiles = listOf(enabledProfile, untaggedProfile),
            now = beforeGap,
            savedTriggers = listOf(autoLockSaved, untaggedSaved),
        )
        assertThat(nextMillis).isEqualTo(expectedGapTransition.toInstant().toEpochMilli())
    }
}
