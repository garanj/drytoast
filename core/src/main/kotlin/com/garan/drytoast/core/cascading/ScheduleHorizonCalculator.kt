package com.garan.drytoast.core.cascading

import com.garan.drytoast.core.model.CustomProfile
import com.garan.drytoast.core.model.DayOfWeek
import com.garan.drytoast.core.model.NfcTriggerMode
import com.garan.drytoast.core.model.ProfileTrigger
import com.garan.drytoast.core.model.SavedTrigger
import com.garan.drytoast.core.model.ScheduleTrigger
import com.garan.drytoast.core.model.TimeOfDay
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

/**
 * Represents the next chronological schedule boundary where one or more enabled custom profiles
 * will activate or deactivate.
 */
data class NextScheduleTransition(val targetDay: DayOfWeek, val targetTime: TimeOfDay, val minutesFromNow: Int)

/**
 * Pure Kotlin calculator that inspects all enabled [CustomProfile] schedule triggers and
 * computes the earliest upcoming start or end boundary across the 7-day weekly cycle.
 */
class ScheduleHorizonCalculator {

    fun findNextTransition(
        customProfiles: List<CustomProfile>,
        currentDay: DayOfWeek,
        currentTime: TimeOfDay,
        savedTriggers: List<SavedTrigger> = emptyList(),
    ): NextScheduleTransition? {
        val nowMinuteOfWeek = currentDay.ordinal * MINUTES_PER_DAY + currentTime.totalMinutes
        val savedTriggersById = savedTriggers.associateBy { it.id }
        var bestDelta = Int.MAX_VALUE
        var bestDay: DayOfWeek? = null
        var bestTime: TimeOfDay? = null

        forEachEnabledScheduleTransitionBoundary(customProfiles, savedTriggersById) { targetDay, targetTime ->
            val delta = computeDeltaMinutes(nowMinuteOfWeek, targetDay, targetTime)
            if (delta < bestDelta) {
                bestDelta = delta
                bestDay = targetDay
                bestTime = targetTime
            }
        }

        val resolvedDay = bestDay ?: return null
        val resolvedTime = bestTime ?: return null
        return NextScheduleTransition(
            targetDay = resolvedDay,
            targetTime = resolvedTime,
            minutesFromNow = bestDelta,
        )
    }

    /**
     * Computes the exact epoch milliseconds of the earliest upcoming schedule start or end boundary
     * from a single atomic [ZonedDateTime] snapshot, accounting for DST spring-forward (`23h` days
     * and non-existent gap minutes) and DST fall-back (`25h` days and repeated overlap minutes).
     */
    fun findNextTransitionEpochMillis(
        customProfiles: List<CustomProfile>,
        now: ZonedDateTime,
        savedTriggers: List<SavedTrigger> = emptyList(),
    ): Long? {
        val nowInstant = now.toInstant()
        val nowMinuteFloorInstant = now.truncatedTo(ChronoUnit.MINUTES).toInstant()
        val cutoffInstant = if (nowInstant.isAfter(nowMinuteFloorInstant)) nowInstant else nowMinuteFloorInstant
        val today = now.toLocalDate()
        val zone = now.zone
        val rules = zone.rules
        val savedTriggersById = savedTriggers.associateBy { it.id }

        var earliestEpochMillis: Long? = null

        fun considerBoundary(targetDay: DayOfWeek, targetTime: TimeOfDay) {
            val javaTargetDay = targetDay.toJavaDayOfWeek()
            val localTime = LocalTime.of(targetTime.hour, targetTime.minute)
            for (dayOffset in 0L..8L) {
                val date = today.plusDays(dayOffset)
                if (date.dayOfWeek != javaTargetDay) continue

                val localDateTime = LocalDateTime.of(date, localTime)
                val transition = rules.getTransition(localDateTime)
                val candidateInstants = when {
                    transition == null -> listOf(localDateTime.atZone(zone).toInstant())
                    transition.isGap -> listOf(transition.instant)
                    else -> listOf(
                        localDateTime.toInstant(transition.offsetBefore),
                        localDateTime.toInstant(transition.offsetAfter),
                    )
                }

                val nextValidInstant = candidateInstants.firstOrNull { candidate ->
                    candidate.isAfter(cutoffInstant) &&
                        candidate.atZone(zone).truncatedTo(ChronoUnit.MINUTES).toInstant()
                            .isAfter(nowMinuteFloorInstant)
                }
                if (nextValidInstant != null) {
                    val candidateMillis = nextValidInstant.toEpochMilli()
                    val currentEarliest = earliestEpochMillis
                    if (currentEarliest == null || candidateMillis < currentEarliest) {
                        earliestEpochMillis = candidateMillis
                    }
                    break
                }
            }
        }

        forEachEnabledScheduleTransitionBoundary(customProfiles, savedTriggersById) { targetDay, targetTime ->
            considerBoundary(targetDay, targetTime)
        }

        return earliestEpochMillis
    }

    private inline fun forEachEnabledScheduleTransitionBoundary(
        customProfiles: List<CustomProfile>,
        savedTriggersById: Map<String, SavedTrigger>,
        block: (targetDay: DayOfWeek, targetTime: TimeOfDay) -> Unit,
    ) {
        for (profile in customProfiles) {
            if (!profile.enabled) continue
            val resolvedTriggers = profile.resolvedTriggers(savedTriggersById)
            for (trigger in resolvedTriggers) {
                when (trigger) {
                    is ProfileTrigger.Schedule -> {
                        val schedule = trigger.schedule
                        val dailyWindows = schedule.dailyWindows
                        if (dailyWindows.isEmpty()) continue

                        for ((day, window) in dailyWindows) {
                            if (isGenuineStateTransition(schedule, day, window.startTime)) {
                                block(day, window.startTime)
                            }
                            val endDay = if (window.spansToNextDay) day.nextDay() else day
                            if (isGenuineStateTransition(schedule, endDay, window.endTime)) {
                                block(endDay, window.endTime)
                            }
                        }
                    }
                    is ProfileTrigger.Nfc -> {
                        val nfc = trigger.nfc
                        if (nfc.mode == NfcTriggerMode.AUTO_LOCK && nfc.hasAnyTags) {
                            val endTime = nfc.autoLockEndTime
                            for (day in nfc.autoLockDays) {
                                block(day, nfc.autoLockTime)
                                if (endTime != null) {
                                    val endDay = if (endTime <= nfc.autoLockTime) day.nextDay() else day
                                    block(endDay, endTime)
                                }
                            }
                        }
                    }
                    is ProfileTrigger.Geo -> Unit
                }
            }
        }
    }

    /**
     * Returns `true` iff [schedule]'s active state changes at `(targetDay, targetTime)` compared
     * to the immediately preceding minute of the week. Suppresses redundant internal midnight
     * wakeups across consecutive all-day windows (`true -> true`) and always-on 7-day 24/7 schedules.
     */
    private fun isGenuineStateTransition(
        schedule: ScheduleTrigger,
        targetDay: DayOfWeek,
        targetTime: TimeOfDay,
    ): Boolean {
        val boundaryMinuteOfWeek = targetDay.ordinal * MINUTES_PER_DAY + targetTime.totalMinutes
        val prevMinuteOfWeek = (boundaryMinuteOfWeek - 1 + MINUTES_PER_WEEK) % MINUTES_PER_WEEK
        val prevDay = DayOfWeek.entries[prevMinuteOfWeek / MINUTES_PER_DAY]
        val prevMinuteOfDay = prevMinuteOfWeek % MINUTES_PER_DAY
        val prevTime = TimeOfDay(prevMinuteOfDay / 60, prevMinuteOfDay % 60)
        return schedule.isActive(prevDay, prevTime) != schedule.isActive(targetDay, targetTime)
    }

    private fun computeDeltaMinutes(nowMinuteOfWeek: Int, targetDay: DayOfWeek, targetTime: TimeOfDay): Int {
        val targetMinuteOfWeek = targetDay.ordinal * MINUTES_PER_DAY + targetTime.totalMinutes
        val rawDelta = (targetMinuteOfWeek - nowMinuteOfWeek + MINUTES_PER_WEEK) % MINUTES_PER_WEEK
        return if (rawDelta == 0) MINUTES_PER_WEEK else rawDelta
    }

    private fun DayOfWeek.toJavaDayOfWeek(): java.time.DayOfWeek = when (this) {
        DayOfWeek.MONDAY -> java.time.DayOfWeek.MONDAY
        DayOfWeek.TUESDAY -> java.time.DayOfWeek.TUESDAY
        DayOfWeek.WEDNESDAY -> java.time.DayOfWeek.WEDNESDAY
        DayOfWeek.THURSDAY -> java.time.DayOfWeek.THURSDAY
        DayOfWeek.FRIDAY -> java.time.DayOfWeek.FRIDAY
        DayOfWeek.SATURDAY -> java.time.DayOfWeek.SATURDAY
        DayOfWeek.SUNDAY -> java.time.DayOfWeek.SUNDAY
    }

    companion object {
        private const val MINUTES_PER_DAY = 24 * 60
        private const val MINUTES_PER_WEEK = 7 * MINUTES_PER_DAY
    }
}
