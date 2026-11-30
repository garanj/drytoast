package com.garan.drytoast.schedule

import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.garan.drytoast.core.model.CustomProfile
import com.garan.drytoast.core.model.DayOfWeek
import com.garan.drytoast.core.model.GeoTrigger
import com.garan.drytoast.core.model.NfcLatchState
import com.garan.drytoast.core.model.NfcTagEntry
import com.garan.drytoast.core.model.NfcTrigger
import com.garan.drytoast.core.model.NfcTriggerMode
import com.garan.drytoast.core.model.ProfileTrigger
import com.garan.drytoast.core.model.SavedTrigger
import com.garan.drytoast.core.model.ScheduleTrigger
import com.garan.drytoast.core.model.TimeOfDay
import com.garan.drytoast.core.model.TriggerRule
import com.garan.drytoast.core.port.LocalDayTime
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.ZoneId
import java.time.ZonedDateTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AndroidScheduleAlarmSchedulerTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    @Test
    fun syncNextScheduleAlarm_schedulesAlarmAtNextBoundaryAndCancelsWhenEmpty() {
        val baseMillis = 1_700_000_000_000L
        val scheduler = AndroidScheduleAlarmScheduler(
            context = context,
            clockSource = {
                LocalDayTime(
                    dayOfWeek = DayOfWeek.MONDAY,
                    timeOfDay = TimeOfDay(8, 30),
                )
            },
            nowEpochMillisProvider = { baseMillis },
        )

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

        scheduler.syncNextScheduleAlarm(listOf(profile))

        val shadowAlarmManager = shadowOf(alarmManager)
        val alarms = shadowAlarmManager.scheduledAlarms
        assertThat(alarms).hasSize(1)
        assertThat(alarms.first().triggerAtMs).isEqualTo(baseMillis + 30 * 60_000L)

        // When profile is disabled, alarm is cancelled
        scheduler.syncNextScheduleAlarm(listOf(profile.copy(enabled = false)))
        assertThat(shadowAlarmManager.scheduledAlarms).isEmpty()
    }

    @Test
    fun syncNextScheduleAlarm_withSavedTriggersAndOrRules_schedulesEarliestReferencedBoundary() {
        val baseMillis = 1_700_000_000_000L
        val scheduler = AndroidScheduleAlarmScheduler(
            context = context,
            clockSource = {
                LocalDayTime(
                    dayOfWeek = DayOfWeek.MONDAY,
                    timeOfDay = TimeOfDay(8, 30),
                )
            },
            nowEpochMillisProvider = { baseMillis },
        )

        val workHours = SavedTrigger(
            id = "t-work",
            name = "Work Hours",
            trigger = ProfileTrigger.Schedule(
                ScheduleTrigger(
                    days = setOf(DayOfWeek.MONDAY),
                    startTime = TimeOfDay(9, 15),
                    endTime = TimeOfDay(17, 0),
                ),
            ),
        )
        val atOffice = SavedTrigger(
            id = "t-office",
            name = "At Office",
            trigger = ProfileTrigger.Geo(GeoTrigger(latitude = 51.5, longitude = -0.1)),
        )
        val unreferencedEarly = SavedTrigger(
            id = "t-unused",
            name = "Unused Early",
            trigger = ProfileTrigger.Schedule(
                ScheduleTrigger(
                    days = setOf(DayOfWeek.MONDAY),
                    startTime = TimeOfDay(8, 40),
                    endTime = TimeOfDay(9, 0),
                ),
            ),
        )

        val focusProfile = CustomProfile(
            id = "focus",
            name = "Focus",
            enabled = true,
            trigger = null,
            activationRules = listOf(
                TriggerRule(listOf("t-work", "t-office")),
            ),
        )

        scheduler.syncNextScheduleAlarm(
            profiles = listOf(focusProfile),
            savedTriggers = listOf(workHours, atOffice, unreferencedEarly),
        )

        val shadowAlarmManager = shadowOf(alarmManager)
        val alarms = shadowAlarmManager.scheduledAlarms
        assertThat(alarms).hasSize(1)
        // Must schedule for t-work at 09:15 (45 mins from 08:30), ignoring t-unused at 08:40
        assertThat(alarms.first().triggerAtMs).isEqualTo(baseMillis + 45 * 60_000L)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun scheduleAlarmReceiver_emitsTransitionSignalOnHandledActionsAndIgnoresUnknownActions() =
        runTest(UnconfinedTestDispatcher()) {
            val receiver = ScheduleAlarmReceiver()
            var transitionCount = 0
            val job = launch {
                ScheduleTransitionNotifier.events.collect {
                    transitionCount++
                }
            }

            // Unhandled action -> ignored
            receiver.onReceive(context, Intent("com.example.UNRELATED_ACTION"))
            assertThat(transitionCount).isEqualTo(0)

            // Handled schedule alarm action -> emits transition event
            receiver.onReceive(
                context,
                Intent(AndroidScheduleAlarmScheduler.ACTION_SCHEDULE_TRANSITION_ALARM),
            )
            assertThat(transitionCount).isEqualTo(1)

            // Exact alarm permission state changed -> emits transition event
            receiver.onReceive(
                context,
                Intent(AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED),
            )
            assertThat(transitionCount).isEqualTo(2)

            // NFC adapter state changed -> emits transition event
            receiver.onReceive(
                context,
                Intent("android.nfc.action.ADAPTER_STATE_CHANGED"),
            )
            assertThat(transitionCount).isEqualTo(3)

            job.cancel()
        }

    @Test
    fun syncNextScheduleAlarm_withActiveTimedNfcLatch_schedulesAlarmAtLatchExpiry() {
        val baseMillis = 1_700_000_000_000L
        val scheduler = AndroidScheduleAlarmScheduler(
            context = context,
            clockSource = {
                LocalDayTime(
                    dayOfWeek = DayOfWeek.MONDAY,
                    timeOfDay = TimeOfDay(8, 30),
                )
            },
            nowEpochMillisProvider = { baseMillis },
        )

        val nfcTrigger = SavedTrigger(
            id = "t-nfc",
            name = "Desk Tag",
            trigger = ProfileTrigger.Nfc(
                NfcTrigger(
                    tags = listOf(NfcTagEntry(uid = "04:A2:3F:8B", label = "Desk")),
                    mode = NfcTriggerMode.TIMED_SESSION,
                    durationMinutes = 30,
                ),
            ),
        )
        val nfcProfile = CustomProfile(
            id = "deep-focus",
            name = "Deep Focus",
            enabled = true,
            trigger = null,
            activationRules = listOf(TriggerRule(listOf("t-nfc"))),
        )
        val latchExpiryMillis = baseMillis + 15 * 60_000L

        scheduler.syncNextScheduleAlarm(
            profiles = listOf(nfcProfile),
            savedTriggers = listOf(nfcTrigger),
            nfcLatches = mapOf(
                "t-nfc" to NfcLatchState(
                    triggerId = "t-nfc",
                    latchedAtEpochMillis = baseMillis,
                    expiresAtEpochMillis = latchExpiryMillis,
                ),
            ),
        )

        val shadowAlarmManager = shadowOf(alarmManager)
        val alarms = shadowAlarmManager.scheduledAlarms
        assertThat(alarms).hasSize(1)
        assertThat(alarms.first().triggerAtMs).isEqualTo(latchExpiryMillis)
    }

    @Test
    fun syncNextScheduleAlarm_whenNfcLatchExpiredMidMinute_doesNotScheduleAlarmInPast() {
        val minuteFloorMillis = 1_700_000_000_000L
        val exactNowMillis = minuteFloorMillis + 46_000L // 46s into the minute
        val expiredMidMinuteMillis = minuteFloorMillis + 45_000L // expired 1s ago (45s into the minute)

        val scheduler = AndroidScheduleAlarmScheduler(
            context = context,
            clockSource = {
                LocalDayTime(
                    dayOfWeek = DayOfWeek.MONDAY,
                    timeOfDay = TimeOfDay(10, 0),
                )
            },
            nowEpochMillisProvider = { minuteFloorMillis },
            exactNowEpochMillisProvider = { exactNowMillis },
        )

        val nfcTrigger = SavedTrigger(
            id = "t-nfc",
            name = "Desk Tag",
            trigger = ProfileTrigger.Nfc(
                NfcTrigger(
                    tags = listOf(NfcTagEntry(uid = "04:A2:3F:8B", label = "Desk")),
                    mode = NfcTriggerMode.TIMED_SESSION,
                    durationMinutes = 15,
                ),
            ),
        )
        val nfcProfile = CustomProfile(
            id = "deep-focus",
            name = "Deep Focus",
            enabled = true,
            trigger = null,
            activationRules = listOf(TriggerRule(listOf("t-nfc"))),
        )

        scheduler.syncNextScheduleAlarm(
            profiles = listOf(nfcProfile),
            savedTriggers = listOf(nfcTrigger),
            nfcLatches = mapOf(
                "t-nfc" to NfcLatchState(
                    triggerId = "t-nfc",
                    latchedAtEpochMillis = expiredMidMinuteMillis - 15 * 60_000L,
                    expiresAtEpochMillis = expiredMidMinuteMillis,
                ),
            ),
        )

        val shadowAlarmManager = shadowOf(alarmManager)
        assertThat(shadowAlarmManager.scheduledAlarms).isEmpty()
    }

    @Test
    fun syncNextScheduleAlarm_withBreakGlassExtraExpiry_schedulesEarliestWakeupAndIgnoresPastExpiry() {
        val baseMillis = 1_700_000_000_000L
        val scheduler = AndroidScheduleAlarmScheduler(
            context = context,
            clockSource = {
                LocalDayTime(
                    dayOfWeek = DayOfWeek.MONDAY,
                    timeOfDay = TimeOfDay(8, 30),
                )
            },
            nowEpochMillisProvider = { baseMillis },
            exactNowEpochMillisProvider = { baseMillis },
        )

        // Schedule profile boundary is 30 minutes away (09:00); Break-Glass expires in 15 minutes
        val scheduleProfile = CustomProfile(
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
        val breakGlassExpiryMillis = baseMillis + 15 * 60_000L

        scheduler.syncNextScheduleAlarm(
            profiles = listOf(scheduleProfile),
            savedTriggers = emptyList(),
            nfcLatches = emptyMap(),
            extraExpiryEpochMillis = breakGlassExpiryMillis,
        )

        val shadowAlarmManager = shadowOf(alarmManager)
        assertThat(shadowAlarmManager.scheduledAlarms).hasSize(1)
        assertThat(shadowAlarmManager.scheduledAlarms.first().triggerAtMs).isEqualTo(breakGlassExpiryMillis)

        // Past extraExpiryEpochMillis with no profiles must not schedule an alarm
        scheduler.syncNextScheduleAlarm(
            profiles = emptyList(),
            savedTriggers = emptyList(),
            nfcLatches = emptyMap(),
            extraExpiryEpochMillis = baseMillis - 1_000L,
        )
        assertThat(shadowAlarmManager.scheduledAlarms).isEmpty()
    }

    @Test
    fun syncNextScheduleAlarm_withAtomicZonedNow_handlesDstSpringForwardFallBackAndMinuteBoundaryWithoutDrift() {
        val nyZone = ZoneId.of("America/New_York")
        var currentZonedNow = ZonedDateTime.of(2026, 3, 7, 22, 0, 0, 0, nyZone)
        var snapshotReads = 0
        val scheduler = AndroidScheduleAlarmScheduler(
            context = context,
            zonedNowProvider = {
                snapshotReads++
                currentZonedNow
            },
        )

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

        val shadowAlarmManager = shadowOf(alarmManager)

        // 1. DST Spring-Forward night (Saturday 22:00 EST -> Sunday 07:00 EDT = 8 real hours, single clock read)
        scheduler.syncNextScheduleAlarm(listOf(bedtimeProfile))
        val expectedSpringMorningMillis = ZonedDateTime.of(2026, 3, 8, 7, 0, 0, 0, nyZone).toInstant().toEpochMilli()
        assertThat(snapshotReads).isEqualTo(1)
        assertThat(shadowAlarmManager.scheduledAlarms.single().triggerAtMs).isEqualTo(expectedSpringMorningMillis)

        // 2. DST Fall-Back night (Saturday 22:00 EDT -> Sunday 07:00 EST = 10 real hours)
        currentZonedNow = ZonedDateTime.of(2026, 10, 31, 22, 0, 0, 0, nyZone)
        scheduler.syncNextScheduleAlarm(listOf(bedtimeProfile))
        val expectedFallMorningMillis = ZonedDateTime.of(2026, 11, 1, 7, 0, 0, 0, nyZone).toInstant().toEpochMilli()
        assertThat(shadowAlarmManager.scheduledAlarms.single().triggerAtMs).isEqualTo(expectedFallMorningMillis)

        // 3. Sub-millisecond before minute rollover (21:59:59.999) -> schedules exact 22:00:00.000 without 1m slip
        currentZonedNow = ZonedDateTime.of(2026, 3, 7, 21, 59, 59, 999_000_000, nyZone)
        scheduler.syncNextScheduleAlarm(listOf(bedtimeProfile))
        val expectedExactStartMillis = ZonedDateTime.of(2026, 3, 7, 22, 0, 0, 0, nyZone).toInstant().toEpochMilli()
        assertThat(shadowAlarmManager.scheduledAlarms.single().triggerAtMs).isEqualTo(expectedExactStartMillis)
    }
}
