package com.garan.drytoast.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class RatingPromptReducerTest {

    private val postCutoffInstallEpochDay = RatingPromptReducer.LEGACY_INSTALL_CUTOFF_EPOCH_DAY + 1L // 2026-12-16
    private val cutoffInstallEpochDay = RatingPromptReducer.LEGACY_INSTALL_CUTOFF_EPOCH_DAY // 2026-12-15

    @Test
    fun sameDayResume_isNoOpAfterFirstIncrement() {
        val day1 = RatingPromptReducer.onHomeResume(
            state = RatingPromptState(),
            todayEpochDay = 20_810L,
            firstInstallEpochDay = postCutoffInstallEpochDay,
            isPlayStoreInstall = true,
            isDefaultHome = true,
            isSetupPromptActive = false,
        )
        assertThat(day1.activeLauncherDays).isEqualTo(1)
        assertThat(day1.lastActiveEpochDay).isEqualTo(20_810L)

        val sameDayAgain = RatingPromptReducer.onHomeResume(
            state = day1,
            todayEpochDay = 20_810L,
            firstInstallEpochDay = postCutoffInstallEpochDay,
            isPlayStoreInstall = true,
            isDefaultHome = true,
            isSetupPromptActive = false,
        )
        assertThat(sameDayAgain).isEqualTo(day1)
    }

    @Test
    fun backwardClockOrTimezoneShift_neverDoubleCountsActiveDays() {
        val day1 = RatingPromptState(lastActiveEpochDay = 20_815L, activeLauncherDays = 3)
        val shiftedBack = RatingPromptReducer.onHomeResume(
            state = day1,
            todayEpochDay = 20_814L,
            firstInstallEpochDay = postCutoffInstallEpochDay,
            isPlayStoreInstall = true,
            isDefaultHome = true,
            isSetupPromptActive = false,
        )
        assertThat(shiftedBack).isEqualTo(day1)
    }

    @Test
    fun nonConsecutiveActiveDays_accumulateTo7_showFor3Days_andRetirePermanentlyOn4thDay() {
        var state = RatingPromptState()
        val days = listOf(20_810L, 20_812L, 20_815L, 20_816L, 20_820L, 20_822L)
        for (d in days) {
            state = RatingPromptReducer.onHomeResume(
                state = state,
                todayEpochDay = d,
                firstInstallEpochDay = postCutoffInstallEpochDay,
                isPlayStoreInstall = true,
                isDefaultHome = true,
                isSetupPromptActive = false,
            )
            assertThat(
                RatingPromptReducer.shouldShow(
                    state = state,
                    firstInstallEpochDay = postCutoffInstallEpochDay,
                    isPlayStoreInstall = true,
                    isDefaultHome = true,
                    isSetupPromptActive = false,
                ),
            ).isFalse()
        }
        assertThat(state.activeLauncherDays).isEqualTo(6)

        // Day 7 -> shown day 1
        state = RatingPromptReducer.onHomeResume(state, 20_825L, postCutoffInstallEpochDay, true, true, false)
        assertThat(state.activeLauncherDays).isEqualTo(7)
        assertThat(state.shownDays).isEqualTo(1)
        assertThat(state.permanentlyDone).isFalse()
        assertThat(RatingPromptReducer.shouldShow(state, postCutoffInstallEpochDay, true, true, false)).isTrue()

        // Day 8 -> shown day 2
        state = RatingPromptReducer.onHomeResume(state, 20_826L, postCutoffInstallEpochDay, true, true, false)
        assertThat(state.shownDays).isEqualTo(2)
        assertThat(RatingPromptReducer.shouldShow(state, postCutoffInstallEpochDay, true, true, false)).isTrue()

        // Day 9 -> shown day 3 (last visible day)
        state = RatingPromptReducer.onHomeResume(state, 20_827L, postCutoffInstallEpochDay, true, true, false)
        assertThat(state.shownDays).isEqualTo(3)
        assertThat(state.permanentlyDone).isFalse()
        assertThat(RatingPromptReducer.shouldShow(state, postCutoffInstallEpochDay, true, true, false)).isTrue()

        // Day 10 -> 4th distinct day permanently retires
        state = RatingPromptReducer.onHomeResume(state, 20_828L, postCutoffInstallEpochDay, true, true, false)
        assertThat(state.permanentlyDone).isTrue()
        assertThat(RatingPromptReducer.shouldShow(state, postCutoffInstallEpochDay, true, true, false)).isFalse()
    }

    @Test
    fun legacyFastTrack_installedOnOrBeforeDec15_2026_isEligibleOnDay1_whileDec16Requires7Days() {
        // Installed ON 2026-12-15 -> eligible immediately on Day 1 (activeLauncherDays == 1)
        val onCutoff = RatingPromptReducer.onHomeResume(
            state = RatingPromptState(),
            todayEpochDay = 20_807L,
            firstInstallEpochDay = cutoffInstallEpochDay,
            isPlayStoreInstall = true,
            isDefaultHome = true,
            isSetupPromptActive = false,
        )
        assertThat(onCutoff.activeLauncherDays).isEqualTo(1)
        assertThat(onCutoff.shownDays).isEqualTo(1)
        assertThat(RatingPromptReducer.shouldShow(onCutoff, cutoffInstallEpochDay, true, true, false)).isTrue()

        // Installed BEFORE 2026-12-15 -> eligible immediately on Day 1
        val beforeCutoffDay = cutoffInstallEpochDay - 10L
        val beforeCutoff = RatingPromptReducer.onHomeResume(
            state = RatingPromptState(),
            todayEpochDay = 20_807L,
            firstInstallEpochDay = beforeCutoffDay,
            isPlayStoreInstall = true,
            isDefaultHome = true,
            isSetupPromptActive = false,
        )
        assertThat(beforeCutoff.shownDays).isEqualTo(1)
        assertThat(RatingPromptReducer.shouldShow(beforeCutoff, beforeCutoffDay, true, true, false)).isTrue()

        // Installed ON 2026-12-16 (after cutoff) -> NOT eligible on Day 1
        val afterCutoff = RatingPromptReducer.onHomeResume(
            state = RatingPromptState(),
            todayEpochDay = 20_807L,
            firstInstallEpochDay = postCutoffInstallEpochDay,
            isPlayStoreInstall = true,
            isDefaultHome = true,
            isSetupPromptActive = false,
        )
        assertThat(afterCutoff.activeLauncherDays).isEqualTo(1)
        assertThat(afterCutoff.shownDays).isEqualTo(0)
        assertThat(RatingPromptReducer.shouldShow(afterCutoff, postCutoffInstallEpochDay, true, true, false)).isFalse()

        // Unknown install date (NO_EPOCH_DAY) -> NOT treated as legacy; requires 7 active days
        val unknownInstall = RatingPromptReducer.onHomeResume(
            state = RatingPromptState(),
            todayEpochDay = 20_807L,
            firstInstallEpochDay = RatingPromptState.NO_EPOCH_DAY,
            isPlayStoreInstall = true,
            isDefaultHome = true,
            isSetupPromptActive = false,
        )
        assertThat(unknownInstall.shownDays).isEqualTo(0)
        assertThat(
            RatingPromptReducer.shouldShow(unknownInstall, RatingPromptState.NO_EPOCH_DAY, true, true, false),
        ).isFalse()
    }

    @Test
    fun setupPromptActive_countsActiveDaysWithoutBurningShownBudget() {
        var state = RatingPromptState(lastActiveEpochDay = 20_810L, activeLauncherDays = 6)
        // Day 7 while Day-0 setup prompt is still visible: active days -> 7, shownDays stays 0
        state = RatingPromptReducer.onHomeResume(
            state = state,
            todayEpochDay = 20_811L,
            firstInstallEpochDay = postCutoffInstallEpochDay,
            isPlayStoreInstall = true,
            isDefaultHome = true,
            isSetupPromptActive = true,
        )
        assertThat(state.activeLauncherDays).isEqualTo(7)
        assertThat(state.shownDays).isEqualTo(0)
        assertThat(
            RatingPromptReducer.shouldShow(state, postCutoffInstallEpochDay, true, true, isSetupPromptActive = true),
        ).isFalse()

        // User dismisses setup prompt on the same day -> gets full 3-day budget starting at day 1
        state = RatingPromptReducer.onHomeResume(
            state = state,
            todayEpochDay = 20_811L,
            firstInstallEpochDay = postCutoffInstallEpochDay,
            isPlayStoreInstall = true,
            isDefaultHome = true,
            isSetupPromptActive = false,
        )
        assertThat(state.shownDays).isEqualTo(1)
        assertThat(
            RatingPromptReducer.shouldShow(state, postCutoffInstallEpochDay, true, true, isSetupPromptActive = false),
        ).isTrue()
    }

    @Test
    fun gatingOff_forNonPlayOrNonDefaultHome_andMarkDoneRetiresPermanently() {
        val nonPlay = RatingPromptReducer.onHomeResume(
            RatingPromptState(),
            20_810L,
            cutoffInstallEpochDay,
            false,
            true,
            false,
        )
        assertThat(nonPlay).isEqualTo(RatingPromptState())

        val nonDefault = RatingPromptReducer.onHomeResume(
            RatingPromptState(),
            20_810L,
            cutoffInstallEpochDay,
            true,
            false,
            false,
        )
        assertThat(nonDefault).isEqualTo(RatingPromptState())

        val eligible = RatingPromptState(lastActiveEpochDay = 20_810L, activeLauncherDays = 7, shownDays = 1)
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
