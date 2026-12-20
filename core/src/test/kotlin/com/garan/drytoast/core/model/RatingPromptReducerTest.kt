package com.garan.drytoast.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class RatingPromptReducerTest {

    @Test
    fun sameDayResume_isNoOpAfterFirstIncrement() {
        val day1 = RatingPromptReducer.onHomeResume(
            state = RatingPromptState(),
            todayEpochDay = 20_000L,
            installedDaysAgo = 0L,
            isPlayStoreInstall = true,
            isDefaultHome = true,
            isSetupPromptActive = false,
        )
        assertThat(day1.activeLauncherDays).isEqualTo(1)
        assertThat(day1.lastActiveEpochDay).isEqualTo(20_000L)

        val sameDayAgain = RatingPromptReducer.onHomeResume(
            state = day1,
            todayEpochDay = 20_000L,
            installedDaysAgo = 0L,
            isPlayStoreInstall = true,
            isDefaultHome = true,
            isSetupPromptActive = false,
        )
        assertThat(sameDayAgain).isEqualTo(day1)
    }

    @Test
    fun backwardClockOrTimezoneShift_neverDoubleCountsActiveDays() {
        val day1 = RatingPromptState(lastActiveEpochDay = 20_005L, activeLauncherDays = 3)
        val shiftedBack = RatingPromptReducer.onHomeResume(
            state = day1,
            todayEpochDay = 20_004L,
            installedDaysAgo = 3L,
            isPlayStoreInstall = true,
            isDefaultHome = true,
            isSetupPromptActive = false,
        )
        assertThat(shiftedBack).isEqualTo(day1)
    }

    @Test
    fun nonConsecutiveActiveDays_accumulateTo7_showFor3Days_andRetirePermanentlyOn4thDay() {
        var state = RatingPromptState()
        val days = listOf(100L, 102L, 105L, 106L, 110L, 112L)
        for (d in days) {
            state = RatingPromptReducer.onHomeResume(
                state = state,
                todayEpochDay = d,
                installedDaysAgo = 5L,
                isPlayStoreInstall = true,
                isDefaultHome = true,
                isSetupPromptActive = false,
            )
            assertThat(
                RatingPromptReducer.shouldShow(
                    state = state,
                    installedDaysAgo = 5L,
                    isPlayStoreInstall = true,
                    isDefaultHome = true,
                    isSetupPromptActive = false,
                ),
            ).isFalse()
        }
        assertThat(state.activeLauncherDays).isEqualTo(6)

        // Day 7 -> shown day 1
        state = RatingPromptReducer.onHomeResume(state, 115L, 5L, true, true, false)
        assertThat(state.activeLauncherDays).isEqualTo(7)
        assertThat(state.shownDays).isEqualTo(1)
        assertThat(state.permanentlyDone).isFalse()
        assertThat(RatingPromptReducer.shouldShow(state, 5L, true, true, false)).isTrue()

        // Day 8 -> shown day 2
        state = RatingPromptReducer.onHomeResume(state, 116L, 6L, true, true, false)
        assertThat(state.shownDays).isEqualTo(2)
        assertThat(RatingPromptReducer.shouldShow(state, 6L, true, true, false)).isTrue()

        // Day 9 -> shown day 3 (last visible day)
        state = RatingPromptReducer.onHomeResume(state, 117L, 7L, true, true, false)
        assertThat(state.shownDays).isEqualTo(3)
        assertThat(state.permanentlyDone).isFalse()
        assertThat(RatingPromptReducer.shouldShow(state, 7L, true, true, false)).isTrue()

        // Day 10 -> 4th distinct day permanently retires
        state = RatingPromptReducer.onHomeResume(state, 118L, 8L, true, true, false)
        assertThat(state.permanentlyDone).isTrue()
        assertThat(RatingPromptReducer.shouldShow(state, 8L, true, true, false)).isFalse()
    }

    @Test
    fun hybridFastTrack_existingInstallRequires2VerifiedLauncherDays() {
        var state = RatingPromptState()
        // Pre-update user installed 14 days ago: Day 1 after update does NOT show yet
        state = RatingPromptReducer.onHomeResume(state, 20_000L, 14L, true, true, false)
        assertThat(state.activeLauncherDays).isEqualTo(1)
        assertThat(state.shownDays).isEqualTo(0)
        assertThat(RatingPromptReducer.shouldShow(state, 14L, true, true, false)).isFalse()

        // Day 2 after update: immediately eligible
        state = RatingPromptReducer.onHomeResume(state, 20_001L, 15L, true, true, false)
        assertThat(state.activeLauncherDays).isEqualTo(2)
        assertThat(state.shownDays).isEqualTo(1)
        assertThat(RatingPromptReducer.shouldShow(state, 15L, true, true, false)).isTrue()
    }

    @Test
    fun setupPromptActive_countsActiveDaysWithoutBurningShownBudget() {
        var state = RatingPromptState(lastActiveEpochDay = 100L, activeLauncherDays = 6)
        // Day 7 while Day-0 setup prompt is still visible: active days -> 7, shownDays stays 0
        state = RatingPromptReducer.onHomeResume(
            state = state,
            todayEpochDay = 101L,
            installedDaysAgo = 10L,
            isPlayStoreInstall = true,
            isDefaultHome = true,
            isSetupPromptActive = true,
        )
        assertThat(state.activeLauncherDays).isEqualTo(7)
        assertThat(state.shownDays).isEqualTo(0)
        assertThat(RatingPromptReducer.shouldShow(state, 10L, true, true, isSetupPromptActive = true)).isFalse()

        // User dismisses setup prompt on the same day -> gets full 3-day budget starting at day 1
        state = RatingPromptReducer.onHomeResume(
            state = state,
            todayEpochDay = 101L,
            installedDaysAgo = 10L,
            isPlayStoreInstall = true,
            isDefaultHome = true,
            isSetupPromptActive = false,
        )
        assertThat(state.shownDays).isEqualTo(1)
        assertThat(RatingPromptReducer.shouldShow(state, 10L, true, true, isSetupPromptActive = false)).isTrue()
    }

    @Test
    fun gatingOff_forNonPlayOrNonDefaultHome_andMarkDoneRetiresPermanently() {
        val nonPlay = RatingPromptReducer.onHomeResume(RatingPromptState(), 20_000L, 30L, false, true, false)
        assertThat(nonPlay).isEqualTo(RatingPromptState())

        val nonDefault = RatingPromptReducer.onHomeResume(RatingPromptState(), 20_000L, 30L, true, false, false)
        assertThat(nonDefault).isEqualTo(RatingPromptState())

        val eligible = RatingPromptState(lastActiveEpochDay = 20_000L, activeLauncherDays = 7, shownDays = 1)
        val retired = RatingPromptReducer.markDone(eligible)
        assertThat(retired.permanentlyDone).isTrue()
        assertThat(RatingPromptReducer.shouldShow(retired, 30L, true, true, false)).isFalse()
    }

    @Test
    fun copyVariantIndex_cyclesUnbrokenAcrossAllFourVariants() {
        assertThat(RatingPromptReducer.copyVariantIndex(0L)).isEqualTo(0)
        assertThat(RatingPromptReducer.copyVariantIndex(1L)).isEqualTo(1)
        assertThat(RatingPromptReducer.copyVariantIndex(2L)).isEqualTo(2)
        assertThat(RatingPromptReducer.copyVariantIndex(3L)).isEqualTo(3)
        assertThat(RatingPromptReducer.copyVariantIndex(4L)).isEqualTo(0)
        assertThat(RatingPromptReducer.copyVariantIndex(-1L)).isEqualTo(3)
    }
}
