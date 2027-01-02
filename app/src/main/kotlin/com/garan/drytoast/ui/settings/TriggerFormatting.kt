package com.garan.drytoast.ui.settings

import android.content.res.Resources
import androidx.compose.ui.graphics.vector.ImageVector
import com.garan.drytoast.R
import com.garan.drytoast.core.model.CustomProfile
import com.garan.drytoast.core.model.DayOfWeek
import com.garan.drytoast.core.model.GeoTrigger
import com.garan.drytoast.core.model.GeoTriggerMode
import com.garan.drytoast.core.model.LocationFix
import com.garan.drytoast.core.model.NfcTrigger
import com.garan.drytoast.core.model.NfcTriggerMode
import com.garan.drytoast.core.model.ProfileTrigger
import com.garan.drytoast.core.model.SavedTrigger
import com.garan.drytoast.core.model.ScheduleTrigger
import com.garan.drytoast.core.model.TimeOfDay
import com.garan.drytoast.core.port.LocationTelemetry
import java.time.format.TextStyle
import java.util.Locale

internal fun ProfileTrigger.Nfc.leadingIcon(hasNfcHardware: Boolean = true): ImageVector =
    if ((nfc.tags.isEmpty() && nfc.barcodeTags.isNotEmpty()) || (!hasNfcHardware && nfc.tags.isEmpty())) {
        com.garan.drytoast.barcode.BarcodeScannerIcons.BarcodeScan
    } else {
        DryToastIcons.Nfc
    }

internal fun formatDurationLocalized(minutes: Int, resources: Resources? = null): String {
    if (resources == null) return NfcTrigger.formatDuration(minutes)
    return if (minutes >= 60 && minutes % 60 == 0) {
        resources.getString(R.string.unit_hours_short_format, minutes / 60)
    } else {
        resources.getString(R.string.unit_minutes_short_format, minutes)
    }
}

internal fun formatRadiusLocalized(meters: Int, resources: Resources? = null): String {
    if (resources == null) return GeoTrigger.formatRadius(meters)
    val locale = resources.activeLocale()
    return if (meters >= 1000 && meters % 1000 == 0) {
        String.format(locale, resources.getString(R.string.unit_kilometers_short_format), meters / 1000.0)
    } else if (meters >= 1000) {
        String.format(locale, resources.getString(R.string.unit_kilometers_short_format), meters / 1000.0)
    } else {
        resources.getString(R.string.unit_meters_short_format, meters)
    }
}

internal fun formatDistanceLocalized(meters: Double, resources: Resources? = null): String {
    if (resources == null) return GeoTrigger.formatDistance(meters)
    val locale = resources.activeLocale()
    val roundedMeters = kotlin.math.round(meters).toInt().coerceAtLeast(0)
    return if (roundedMeters >= 1000) {
        String.format(locale, resources.getString(R.string.unit_kilometers_short_format), meters / 1000.0)
    } else {
        resources.getString(R.string.unit_meters_short_format, roundedMeters)
    }
}

internal fun DayOfWeek.displayName(locale: Locale = Locale.ENGLISH): String {
    if (locale.language == "en") {
        return name.lowercase().replaceFirstChar { it.uppercase() }
    }
    return java.time.DayOfWeek.of(ordinal + 1)
        .getDisplayName(TextStyle.FULL, locale)
        .replaceFirstChar { if (it.isLowerCase()) it.titlecase(locale) else it.toString() }
}

internal fun DayOfWeek.shortName(locale: Locale = Locale.ENGLISH): String {
    if (locale.language == "en") {
        return name.take(3).lowercase().replaceFirstChar { it.uppercase() }
    }
    return java.time.DayOfWeek.of(ordinal + 1)
        .getDisplayName(TextStyle.SHORT, locale)
        .trimEnd('.')
}

internal fun DayOfWeek.narrowName(locale: Locale = Locale.ENGLISH): String {
    if (locale.language == "en") {
        return when (this) {
            DayOfWeek.MONDAY -> "M"
            DayOfWeek.TUESDAY -> "T"
            DayOfWeek.WEDNESDAY -> "W"
            DayOfWeek.THURSDAY -> "T"
            DayOfWeek.FRIDAY -> "F"
            DayOfWeek.SATURDAY -> "S"
            DayOfWeek.SUNDAY -> "S"
        }
    }
    return java.time.DayOfWeek.of(ordinal + 1).getDisplayName(TextStyle.NARROW, locale)
}

private fun Resources?.activeLocale(): Locale =
    this?.configuration?.locales?.takeIf { !it.isEmpty }?.get(0) ?: Locale.ENGLISH

internal fun formatProfileRulesSummary(
    profile: CustomProfile,
    savedTriggersById: Map<String, SavedTrigger>,
    currentLocation: LocationFix?,
    resources: Resources? = null,
): String {
    val noneAssigned = resources?.getString(R.string.trigger_summary_none_assigned) ?: "No triggers assigned"
    val orOperator = resources?.getString(R.string.profile_editor_operator_or) ?: "OR"
    if (profile.activationRules.isNotEmpty()) {
        if (profile.activationRules.size == 1 && profile.activationRules[0].triggerIds.size == 1) {
            val singleId = profile.activationRules[0].triggerIds[0]
            val saved = savedTriggersById[singleId]
            if (saved != null) {
                val detail = formatTriggerDetail(saved.trigger, currentLocation, resources)
                return if (saved.name.equals(profile.name, ignoreCase = true) || saved.id == "trigger-${profile.id}") {
                    detail
                } else {
                    "${saved.name} · $detail"
                }
            }
        }
        val formattedRules = profile.activationRules.mapNotNull { rule ->
            val names = rule.triggerIds.mapNotNull { savedTriggersById[it]?.name }
            if (names.isEmpty()) null else names.joinToString(" + ")
        }
        return if (formattedRules.isEmpty()) {
            noneAssigned
        } else {
            formattedRules.joinToString(" $orOperator ")
        }
    }

    val legacyTrigger = profile.trigger ?: return noneAssigned
    return formatTriggerDetail(legacyTrigger, currentLocation, resources)
}

internal fun formatTriggerDetail(
    trigger: ProfileTrigger,
    currentLocation: LocationFix?,
    resources: Resources? = null,
): String = when (trigger) {
    is ProfileTrigger.Schedule -> formatScheduleSummary(trigger.schedule, resources)
    is ProfileTrigger.Geo -> formatGeoSummary(trigger.geo, currentLocation, resources)
    is ProfileTrigger.Nfc -> formatNfcSummary(trigger.nfc, resources)
}

internal fun formatNfcSummary(nfc: NfcTrigger, resources: Resources? = null): String {
    val modeText = when (nfc.mode) {
        NfcTriggerMode.TOGGLE_ON_TAP ->
            resources?.getString(R.string.trigger_nfc_mode_toggle) ?: "Toggle on tap"
        NfcTriggerMode.TIMED_SESSION -> {
            val durationText = formatDurationLocalized(nfc.durationMinutes, resources)
            val limit = nfc.effectiveMaxDailyUses
            if (limit != null) {
                resources?.getString(R.string.trigger_summary_nfc_timed_limit_format, durationText, limit)
                    ?: "Timed session ($durationText, max $limit/day)"
            } else {
                resources?.getString(R.string.trigger_summary_nfc_timed_format, durationText)
                    ?: "Timed session ($durationText)"
            }
        }
        NfcTriggerMode.AUTO_LOCK -> {
            if (nfc.autoLockDays.isEmpty()) {
                formatSelectedDaysSummary(nfc.autoLockDays, resources)
            } else {
                val timeText = nfc.autoLockTime.formatted()
                val endTime = nfc.autoLockEndTime
                val baseScheduled = if (endTime != null) {
                    val endText = if (endTime < nfc.autoLockTime) {
                        resources?.getString(
                            R.string.trigger_overnight_next_day_suffix_format,
                            endTime.formatted(),
                        ) ?: "${endTime.formatted()} (+1d)"
                    } else {
                        endTime.formatted()
                    }
                    resources?.getString(R.string.trigger_summary_nfc_auto_lock_safety_format, timeText, endText)
                        ?: "Scheduled $timeText – $endText"
                } else {
                    resources?.getString(R.string.trigger_summary_nfc_auto_lock_tag_only_format, timeText)
                        ?: "Scheduled $timeText (tag off)"
                }
                if (nfc.autoLockDays.size < DayOfWeek.entries.size) {
                    val daysSummary = formatSelectedDaysSummary(nfc.autoLockDays, resources)
                    "$baseScheduled ($daysSummary)"
                } else {
                    baseScheduled
                }
            }
        }
    }
    val totalCount = nfc.totalTagCount
    return when {
        totalCount == 0 ->
            resources?.getString(R.string.trigger_summary_nfc_no_tags_format, modeText)
                ?: "$modeText · No tags registered"
        totalCount == 1 -> {
            val tagDesc = if (nfc.tags.isNotEmpty()) {
                val single = nfc.tags.first()
                if (single.label.isNotBlank()) "${single.label} (${single.uid})" else single.uid
            } else {
                val bc = nfc.barcodeTags.first()
                val typeName = bc.symbology.name.replace('_', '-')
                if (bc.label.isNotBlank()) "${bc.label} (${bc.maskedTail})" else "$typeName (${bc.maskedTail})"
            }
            "$modeText · $tagDesc"
        }
        else -> {
            val labeled = nfc.tags.mapNotNull { it.label.takeIf(String::isNotBlank) } +
                nfc.barcodeTags.mapNotNull { it.label.takeIf(String::isNotBlank) }
            if (labeled.isNotEmpty()) {
                val joined = labeled.joinToString(", ")
                resources?.getString(
                    R.string.trigger_summary_nfc_multi_tags_labeled_format,
                    modeText,
                    totalCount,
                    joined,
                )
                    ?: "$modeText · $totalCount tags ($joined)"
            } else {
                resources?.getString(R.string.trigger_summary_nfc_multi_tags_format, modeText, totalCount)
                    ?: "$modeText · $totalCount tags"
            }
        }
    }
}

internal fun formatGeoSummary(geo: GeoTrigger, currentLocation: LocationFix?, resources: Resources? = null): String {
    val modeLabel = when (geo.mode) {
        GeoTriggerMode.INSIDE -> resources?.getString(R.string.trigger_summary_geo_inside) ?: "Inside"
        GeoTriggerMode.OUTSIDE -> resources?.getString(R.string.trigger_summary_geo_outside) ?: "Outside"
    }
    val radiusLabel = formatRadiusLocalized(geo.radiusMeters, resources)
    val prefix = "$modeLabel $radiusLabel"

    if (currentLocation == null) {
        return "$prefix · ${geo.center.formattedCoordinates()}"
    }

    val distanceMeters = geo.distanceMetersFrom(currentLocation)
    val distanceLabel = formatDistanceLocalized(distanceMeters, resources)
    return if (distanceMeters <= geo.radiusMeters) {
        resources?.getString(R.string.trigger_summary_geo_currently_inside_format, prefix, distanceLabel)
            ?: "$prefix · Currently inside ($distanceLabel away)"
    } else {
        resources?.getString(R.string.trigger_summary_geo_distance_away_format, prefix, distanceLabel)
            ?: "$prefix · $distanceLabel away"
    }
}

internal fun formatLocationTelemetryFooter(telemetry: LocationTelemetry, resources: Resources? = null): String {
    val base = resources?.getString(
        R.string.trigger_summary_location_telemetry_base_format,
        telemetry.activeChecksLastHour,
        telemetry.activeChecksLast24h,
        telemetry.cacheHitsLast24h,
    ) ?: (
        "Location checks: ${telemetry.activeChecksLastHour}/hr · " +
            "${telemetry.activeChecksLast24h}/24h (${telemetry.cacheHitsLast24h} cached)"
        )
    val provider = telemetry.lastProviderUsed ?: return base
    val latency = telemetry.lastFixLatencyMs
    return if (latency != null) {
        "$base · $provider (${latency}ms)"
    } else {
        "$base · $provider"
    }
}

internal fun computeFallbackEndTime(startTime: TimeOfDay, safetyMinutes: Int): TimeOfDay {
    val totalMinutes = ((startTime.hour * 60 + startTime.minute) + safetyMinutes).mod(24 * 60)
    return TimeOfDay(totalMinutes / 60, totalMinutes % 60)
}

internal fun computeMinutesUntilEndTime(startTime: TimeOfDay, endTime: TimeOfDay): Int {
    val startTotal = startTime.hour * 60 + startTime.minute
    val endTotal = endTime.hour * 60 + endTime.minute
    return (endTotal - startTotal).mod(24 * 60)
}

internal fun formatSelectedDaysSummary(
    days: Set<DayOfWeek>,
    resources: Resources? = null,
    localeOverride: Locale? = null,
): String {
    val locale = localeOverride ?: resources.activeLocale()
    val orderedDays = DayOfWeek.entries.filter { it in days }
    if (orderedDays.isEmpty()) {
        return resources?.getString(R.string.trigger_summary_schedule_inactive)
            ?: "Inactive (No days selected)"
    }
    return if (orderedDays.size == 7) {
        resources?.getString(R.string.trigger_summary_schedule_every_day) ?: "Every day"
    } else if (orderedDays.toSet() ==
        setOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY)
    ) {
        resources?.getString(R.string.trigger_summary_schedule_weekdays) ?: "Weekdays"
    } else if (orderedDays.toSet() == setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)) {
        resources?.getString(R.string.trigger_summary_schedule_weekends) ?: "Weekends"
    } else {
        orderedDays.joinToString(", ") { it.shortName(locale) }
    }
}

internal fun formatScheduleSummary(schedule: ScheduleTrigger, resources: Resources? = null): String {
    val locale = resources.activeLocale()
    val orderedDays = DayOfWeek.entries.filter { it in schedule.days }
    if (orderedDays.isEmpty()) {
        return resources?.getString(R.string.trigger_summary_schedule_inactive)
            ?: "Inactive (No days selected)"
    }

    val allDayText = resources?.getString(R.string.trigger_schedule_all_day) ?: "All day"
    val daysText = formatSelectedDaysSummary(schedule.days, resources, locale)

    val distinctWindows = orderedDays.mapNotNull { schedule.dailyWindows[it] }.distinct()
    return if (schedule.sameScheduleEveryDay || distinctWindows.size <= 1) {
        val window = distinctWindows.firstOrNull()
        val start = window?.startTime ?: schedule.startTime
        val end = window?.endTime ?: schedule.endTime
        when {
            window?.isAllDay == true -> "$daysText · $allDayText"
            window?.spansToNextDay == true -> {
                if (orderedDays.size == 1) {
                    val day = orderedDays.first()
                    val dayShort = day.shortName(locale)
                    val nextShort = day.nextDay().shortName(locale)
                    "$dayShort ${start.formatted()} – $nextShort ${end.formatted()}"
                } else {
                    val endWithNextDay = resources?.getString(
                        R.string.trigger_overnight_next_day_suffix_format,
                        end.formatted(),
                    ) ?: "${end.formatted()} (+1d)"
                    "$daysText · ${start.formatted()} – $endWithNextDay"
                }
            }
            else -> "$daysText · ${start.formatted()} – ${end.formatted()}"
        }
    } else {
        if (orderedDays.size <= 3) {
            orderedDays.joinToString(" · ") { day ->
                val dayShort = day.shortName(locale)
                val w = schedule.dailyWindows[day]
                when {
                    w == null -> dayShort
                    w.isAllDay -> "$dayShort $allDayText"
                    w.spansToNextDay -> {
                        val nextShort = day.nextDay().shortName(locale)
                        "$dayShort ${w.startTime.formatted()}–$nextShort ${w.endTime.formatted()}"
                    }
                    else -> "$dayShort ${w.startTime.formatted()}–${w.endTime.formatted()}"
                }
            }
        } else {
            resources?.getString(R.string.trigger_summary_schedule_custom_daily_format, daysText)
                ?: "$daysText · Custom daily times"
        }
    }
}
