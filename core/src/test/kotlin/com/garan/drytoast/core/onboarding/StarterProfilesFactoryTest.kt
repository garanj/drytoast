package com.garan.drytoast.core.onboarding

import com.garan.drytoast.core.model.AppAssignment
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.DayOfWeek
import com.garan.drytoast.core.model.NfcTriggerMode
import com.garan.drytoast.core.model.ProfileDefaultRule
import com.garan.drytoast.core.model.ProfileTrigger
import com.garan.drytoast.core.model.TimeOfDay
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class StarterProfilesFactoryTest {

    @Test
    fun `create builds three disabled starter profiles and triggers blocking guarded distractions`() {
        val youtube = ComponentKey("com.google.android.youtube", "HomeActivity")
        val tiktok = ComponentKey("com.zhiliaoapp.musically", "MainActivity")
        val camera = ComponentKey("com.android.camera2", "CameraActivity")

        val bundle = StarterProfilesFactory.create(
            labels = StarterProfileLabels(
                workdayProfileName = "Arbeitstag",
                workdayTriggerName = "Arbeitszeit",
                bedtimeProfileName = "Schlafenszeit",
                bedtimeTriggerName = "Nachtruhe",
                nfcDeskProfileName = "Schreibtisch-NFC-Sperre",
                nfcDeskTriggerName = "Schreibtisch-NFC-Tag",
            ),
            baseAppAssignments = mapOf(
                youtube to AppAssignment.Guarded(),
                tiktok to AppAssignment.Blocked,
                camera to AppAssignment.Standard,
            ),
        )

        assertThat(bundle.profiles).hasSize(3)
        assertThat(bundle.triggers).hasSize(3)
        assertThat(bundle.profiles.all { !it.enabled }).isTrue()
        assertThat(bundle.profiles.map { it.priority }).containsExactly(0, 1, 2).inOrder()
        assertThat(bundle.profiles.map { it.colorIndex }).containsExactly(0, 1, 2).inOrder()

        val (workday, bedtime, nfcDesk) = bundle.profiles
        assertThat(workday.name).isEqualTo("Arbeitstag")
        assertThat(workday.defaultRule).isEqualTo(ProfileDefaultRule.FALLTHROUGH)
        assertThat(workday.appAssignments).containsExactly(
            youtube,
            AppAssignment.Blocked,
            tiktok,
            AppAssignment.Blocked,
        )

        assertThat(bedtime.name).isEqualTo("Schlafenszeit")
        assertThat(bedtime.defaultRule).isEqualTo(ProfileDefaultRule.BLOCK_ALL)
        assertThat(bedtime.appAssignments).isEmpty()

        assertThat(nfcDesk.name).isEqualTo("Schreibtisch-NFC-Sperre")
        assertThat(nfcDesk.defaultRule).isEqualTo(ProfileDefaultRule.FALLTHROUGH)
        assertThat(nfcDesk.appAssignments).containsExactly(
            youtube,
            AppAssignment.Blocked,
            tiktok,
            AppAssignment.Blocked,
        )

        val triggersById = bundle.triggers.associateBy { it.id }
        val workdayTrigger = triggersById.getValue(StarterProfilesFactory.WORKDAY_TRIGGER_ID).trigger
        val workdaySchedule = (workdayTrigger as ProfileTrigger.Schedule).schedule
        assertThat(workdaySchedule.days).containsExactly(
            DayOfWeek.MONDAY,
            DayOfWeek.TUESDAY,
            DayOfWeek.WEDNESDAY,
            DayOfWeek.THURSDAY,
            DayOfWeek.FRIDAY,
        )
        assertThat(workdaySchedule.startTime).isEqualTo(TimeOfDay(9, 0))
        assertThat(workdaySchedule.endTime).isEqualTo(TimeOfDay(17, 0))

        val bedtimeTrigger = triggersById.getValue(StarterProfilesFactory.BEDTIME_TRIGGER_ID).trigger
        val bedtimeSchedule = (bedtimeTrigger as ProfileTrigger.Schedule).schedule
        assertThat(bedtimeSchedule.days).containsExactlyElementsIn(DayOfWeek.entries)
        assertThat(bedtimeSchedule.startTime).isEqualTo(TimeOfDay(22, 0))
        assertThat(bedtimeSchedule.endTime).isEqualTo(TimeOfDay(6, 30))

        val nfcSavedTrigger = triggersById.getValue(StarterProfilesFactory.NFC_DESK_TRIGGER_ID).trigger
        val nfcTrigger = (nfcSavedTrigger as ProfileTrigger.Nfc).nfc
        assertThat(nfcTrigger.tags).isEmpty()
        assertThat(nfcTrigger.mode).isEqualTo(NfcTriggerMode.TOGGLE_ON_TAP)
    }
}
