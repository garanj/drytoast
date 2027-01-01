package com.garan.drytoast.core.onboarding

import com.garan.drytoast.core.model.AppAssignment
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.CustomProfile
import com.garan.drytoast.core.model.DayOfWeek
import com.garan.drytoast.core.model.NfcTrigger
import com.garan.drytoast.core.model.NfcTriggerMode
import com.garan.drytoast.core.model.ProfileDefaultRule
import com.garan.drytoast.core.model.ProfileTrigger
import com.garan.drytoast.core.model.SavedTrigger
import com.garan.drytoast.core.model.ScheduleTrigger
import com.garan.drytoast.core.model.TimeOfDay
import com.garan.drytoast.core.model.TriggerRule

/**
 * Localized display names for the three disabled-by-default Day-0 starter profiles and their
 * reusable triggers.
 */
data class StarterProfileLabels(
    val workdayProfileName: String = DEFAULT_WORKDAY_PROFILE_NAME,
    val workdayTriggerName: String = DEFAULT_WORKDAY_TRIGGER_NAME,
    val bedtimeProfileName: String = DEFAULT_BEDTIME_PROFILE_NAME,
    val bedtimeTriggerName: String = DEFAULT_BEDTIME_TRIGGER_NAME,
    val nfcDeskProfileName: String = DEFAULT_NFC_DESK_PROFILE_NAME,
    val nfcDeskTriggerName: String = DEFAULT_NFC_DESK_TRIGGER_NAME,
) {
    companion object {
        const val DEFAULT_WORKDAY_PROFILE_NAME = "Workday"
        const val DEFAULT_WORKDAY_TRIGGER_NAME = "Work Hours"
        const val DEFAULT_BEDTIME_PROFILE_NAME = "Bedtime"
        const val DEFAULT_BEDTIME_TRIGGER_NAME = "Night Hours"
        const val DEFAULT_NFC_DESK_PROFILE_NAME = "Desk NFC Lock"
        const val DEFAULT_NFC_DESK_TRIGGER_NAME = "Desk NFC Tag"
    }
}

/**
 * Pair of starter [CustomProfile] templates (all `enabled = false`) and their linked reusable
 * [SavedTrigger] definitions seeded once on fresh onboarding completion.
 */
data class StarterProfilesBundle(val profiles: List<CustomProfile>, val triggers: List<SavedTrigger>)

/**
 * Pure-Kotlin factory constructing the three disabled-by-default starter profile templates:
 * 1. **Workday** (Weekdays `09:00–17:00`) — blocks any distractions already guarded/blocked during onboarding.
 * 2. **Bedtime** (Every day `22:00–06:30`) — `ProfileDefaultRule.BLOCK_ALL` overnight wind-down template.
 * 3. **Desk NFC Lock** (`NfcTriggerMode.TOGGLE_ON_TAP`, no tags registered yet) — physical NFC lock template.
 */
object StarterProfilesFactory {

    const val WORKDAY_PROFILE_ID = "starter-profile-workday"
    const val WORKDAY_TRIGGER_ID = "starter-trigger-workday"

    const val BEDTIME_PROFILE_ID = "starter-profile-bedtime"
    const val BEDTIME_TRIGGER_ID = "starter-trigger-bedtime"

    const val NFC_DESK_PROFILE_ID = "starter-profile-nfc-desk"
    const val NFC_DESK_TRIGGER_ID = "starter-trigger-nfc-desk"

    private val WEEKDAYS = setOf(
        DayOfWeek.MONDAY,
        DayOfWeek.TUESDAY,
        DayOfWeek.WEDNESDAY,
        DayOfWeek.THURSDAY,
        DayOfWeek.FRIDAY,
    )

    fun create(
        labels: StarterProfileLabels = StarterProfileLabels(),
        baseAppAssignments: Map<ComponentKey, AppAssignment> = emptyMap(),
    ): StarterProfilesBundle {
        val distractionBlocks: Map<ComponentKey, AppAssignment> = baseAppAssignments.entries
            .asSequence()
            .filter { (_, assignment) ->
                assignment is AppAssignment.Guarded || assignment is AppAssignment.Blocked
            }
            .associate { (component, _) -> component to AppAssignment.Blocked }

        val workdayTrigger = SavedTrigger(
            id = WORKDAY_TRIGGER_ID,
            name = labels.workdayTriggerName.trim().ifEmpty { StarterProfileLabels.DEFAULT_WORKDAY_TRIGGER_NAME },
            trigger = ProfileTrigger.Schedule(
                ScheduleTrigger(
                    days = WEEKDAYS,
                    startTime = TimeOfDay(9, 0),
                    endTime = TimeOfDay(17, 0),
                ),
            ),
        )
        val bedtimeTrigger = SavedTrigger(
            id = BEDTIME_TRIGGER_ID,
            name = labels.bedtimeTriggerName.trim().ifEmpty { StarterProfileLabels.DEFAULT_BEDTIME_TRIGGER_NAME },
            trigger = ProfileTrigger.Schedule(
                ScheduleTrigger(
                    days = DayOfWeek.entries.toSet(),
                    startTime = TimeOfDay(22, 0),
                    endTime = TimeOfDay(6, 30),
                ),
            ),
        )
        val nfcDeskTrigger = SavedTrigger(
            id = NFC_DESK_TRIGGER_ID,
            name = labels.nfcDeskTriggerName.trim().ifEmpty { StarterProfileLabels.DEFAULT_NFC_DESK_TRIGGER_NAME },
            trigger = ProfileTrigger.Nfc(
                NfcTrigger(
                    tags = emptyList(),
                    mode = NfcTriggerMode.TOGGLE_ON_TAP,
                ),
            ),
        )

        val workdayProfile = CustomProfile(
            id = WORKDAY_PROFILE_ID,
            name = labels.workdayProfileName.trim().ifEmpty { StarterProfileLabels.DEFAULT_WORKDAY_PROFILE_NAME },
            enabled = false,
            priority = 0,
            trigger = null,
            activationRules = listOf(TriggerRule(listOf(WORKDAY_TRIGGER_ID))),
            appAssignments = distractionBlocks,
            defaultRule = ProfileDefaultRule.FALLTHROUGH,
            colorIndex = 0,
        )
        val bedtimeProfile = CustomProfile(
            id = BEDTIME_PROFILE_ID,
            name = labels.bedtimeProfileName.trim().ifEmpty { StarterProfileLabels.DEFAULT_BEDTIME_PROFILE_NAME },
            enabled = false,
            priority = 1,
            trigger = null,
            activationRules = listOf(TriggerRule(listOf(BEDTIME_TRIGGER_ID))),
            appAssignments = emptyMap(),
            defaultRule = ProfileDefaultRule.BLOCK_ALL,
            colorIndex = 1,
        )
        val nfcDeskProfile = CustomProfile(
            id = NFC_DESK_PROFILE_ID,
            name = labels.nfcDeskProfileName.trim().ifEmpty { StarterProfileLabels.DEFAULT_NFC_DESK_PROFILE_NAME },
            enabled = false,
            priority = 2,
            trigger = null,
            activationRules = listOf(TriggerRule(listOf(NFC_DESK_TRIGGER_ID))),
            appAssignments = distractionBlocks,
            defaultRule = ProfileDefaultRule.FALLTHROUGH,
            colorIndex = 2,
        )

        return StarterProfilesBundle(
            profiles = listOf(workdayProfile, bedtimeProfile, nfcDeskProfile),
            triggers = listOf(workdayTrigger, bedtimeTrigger, nfcDeskTrigger),
        )
    }
}
