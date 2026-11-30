package com.garan.drytoast.core.cascading

import com.garan.drytoast.core.model.CustomProfile
import com.garan.drytoast.core.model.DayOfWeek
import com.garan.drytoast.core.model.ProfileTrigger
import com.garan.drytoast.core.model.SavedTrigger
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

        forEachEnabledScheduleWindow(customProfiles, savedTriggersById) { day, startTime, endDay, endTime ->
            val startDelta = computeDeltaMinutes(nowMinuteOfWeek, day, startTime)
            if (startDelta < bestDelta) {
                bestDelta = startDelta
                bestDay = day
                bestTime = startTime
            }

            val endDelta = computeDeltaMinutes(nowMinuteOfWeek, endDay, endTime)
            if (endDelta < bestDelta) {
                bestDelta = endDelta
                bestDay = endDay
                bestTime = endTime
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

        forEachEnabledScheduleWindow(customProfiles, savedTriggersById) { day, startTime, endDay, endTime ->
            considerBoundary(day, startTime)
            considerBoundary(endDay, endTime)
        }

        return earliestEpochMillis
    }

    private inline fun forEachEnabledScheduleWindow(
        customProfiles: List<CustomProfile>,
        savedTriggersById: Map<String, SavedTrigger>,
        block: (day: DayOfWeek, startTime: TimeOfDay, endDay: DayOfWeek, endTime: TimeOfDay) -> Unit,
    ) {
        for (profile in customProfiles) {
            if (!profile.enabled) continue
            val resolvedTriggers = profile.resolvedTriggers(savedTriggersById)
            for (trigger in resolvedTriggers) {
                val scheduleTrigger = trigger as? ProfileTrigger.Schedule ?: continue
                val dailyWindows = scheduleTrigger.schedule.dailyWindows
                if (dailyWindows.isEmpty()) continue

                for ((day, window) in dailyWindows) {
                    val endDay = if (window.isOvernight) day.nextDay() else day
                    block(day, window.startTime, endDay, window.endTime)
                }
            }
        }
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
