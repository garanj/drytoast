package com.garan.drytoast.core.model

/**
 * Defines a start and end time window originating on a specific day.
 *
 * - When [endTime] > [startTime] (e.g. `09:00` to `17:00`), the window covers `[startTime, endTime)`
 *   on that calendar day.
 * - When [endTime] < [startTime] (e.g. `19:00` to `06:00`), [isOvernight] is `true`, covering
 *   `[day startTime, nextDay endTime)`.
 * - When [endTime] == [startTime], [isFull24Hours] is `true`, covering the continuous 24-hour
 *   interval `[day startTime, nextDay startTime)`. In particular, [ALL_DAY] (`00:00` to `00:00`)
 *   covers all 1,440 minutes of the scheduled calendar day `[day 00:00, nextDay 00:00)` with zero
 *   `23:59` gap and zero spillover into the next calendar day.
 */
data class TimeWindow(val startTime: TimeOfDay = TimeOfDay(9, 0), val endTime: TimeOfDay = TimeOfDay(17, 0)) {

    /**
     * True when this window represents the canonical 24-hour calendar day (`00:00` to `00:00` next day).
     */
    val isAllDay: Boolean
        get() = startTime == TimeOfDay(0, 0) && endTime == TimeOfDay(0, 0)

    /**
     * True when [startTime] equals [endTime], representing a continuous 24-hour interval
     * `[day startTime, nextDay startTime)`.
     */
    val isFull24Hours: Boolean
        get() = startTime == endTime

    /**
     * True when the end time is strictly earlier on the clock than the start time (e.g. `19:00` to `06:00`),
     * indicating an overnight window that spills past midnight into the next morning.
     */
    val isOvernight: Boolean
        get() = endTime < startTime

    /**
     * True when the window's exclusive end boundary falls on the following calendar day
     * (either an overnight window where [endTime] < [startTime], or a full 24-hour window where
     * [endTime] == [startTime], including [ALL_DAY]).
     */
    val spansToNextDay: Boolean
        get() = endTime <= startTime

    fun formatted(): String = if (isAllDay) "All day" else "${startTime.formatted()} – ${endTime.formatted()}"

    companion object {
        val ALL_DAY = TimeWindow(startTime = TimeOfDay(0, 0), endTime = TimeOfDay(0, 0))
        val DEFAULT_WORKDAY = TimeWindow(startTime = TimeOfDay(9, 0), endTime = TimeOfDay(17, 0))
    }
}

/**
 * Defines a recurring temporal trigger window across specified days of the week.
 *
 * Supports uniform time windows ([sameScheduleEveryDay] = true), distinct per-day time windows
 * ([sameScheduleEveryDay] = false), overnight intervals ([TimeWindow.isOvernight]), and continuous
 * 24-hour / [TimeWindow.ALL_DAY] windows (`00:00 – 00:00`).
 *
 * @property dailyWindows Map of active days of the week to their respective [TimeWindow].
 * @property sameScheduleEveryDay Whether all selected days share a single uniform time window in the UI.
 */
data class ScheduleTrigger(
    val dailyWindows: Map<DayOfWeek, TimeWindow> = emptyMap(),
    val sameScheduleEveryDay: Boolean = true,
) {

    /**
     * Convenience constructor for uniform schedules where all selected [days] share [startTime] and [endTime].
     */
    constructor(
        days: Set<DayOfWeek>,
        startTime: TimeOfDay = TimeOfDay(9, 0),
        endTime: TimeOfDay = TimeOfDay(17, 0),
        sameScheduleEveryDay: Boolean = true,
    ) : this(
        dailyWindows = days.associateWith { TimeWindow(startTime, endTime) },
        sameScheduleEveryDay = sameScheduleEveryDay,
    )

    /**
     * The set of days on which a time window originates.
     */
    val days: Set<DayOfWeek>
        get() = dailyWindows.keys

    /**
     * The primary start time (used when [sameScheduleEveryDay] is true or as default fallback).
     */
    val startTime: TimeOfDay
        get() = dailyWindows.values.firstOrNull()?.startTime ?: TimeOfDay(9, 0)

    /**
     * The primary end time (used when [sameScheduleEveryDay] is true or as default fallback).
     */
    val endTime: TimeOfDay
        get() = dailyWindows.values.firstOrNull()?.endTime ?: TimeOfDay(17, 0)

    /**
     * Determines whether this schedule is currently active at [currentDay] and [currentTime].
     */
    fun isActive(currentDay: DayOfWeek, currentTime: TimeOfDay): Boolean {
        if (dailyWindows.isEmpty()) return false

        val todayWindow = dailyWindows[currentDay]
        val activeToday = if (todayWindow != null) {
            if (!todayWindow.spansToNextDay) {
                // Same-day window (e.g., 09:00 to 17:00)
                currentTime >= todayWindow.startTime && currentTime < todayWindow.endTime
            } else {
                // Overnight (19:00 -> 06:00) or 24-hour / All-day (00:00 -> 00:00) window starting today
                currentTime >= todayWindow.startTime
            }
        } else {
            false
        }

        // Check if yesterday had a window spanning into today (e.g. overnight 19:00 -> 06:00).
        // For ALL_DAY (00:00 -> 00:00), currentTime < TimeOfDay(0, 0) is always false, so yesterday's
        // ALL_DAY window ends cleanly at midnight without spilling into today.
        val yesterdayWindow = dailyWindows[currentDay.previousDay()]
        val activeFromYesterdaySpan = yesterdayWindow != null &&
            yesterdayWindow.spansToNextDay &&
            currentTime < yesterdayWindow.endTime

        return activeToday || activeFromYesterdaySpan
    }
}
