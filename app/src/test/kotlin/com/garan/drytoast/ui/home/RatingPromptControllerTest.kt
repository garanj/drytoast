package com.garan.drytoast.ui.home

import com.garan.drytoast.core.model.GeneralSettings
import com.garan.drytoast.core.model.RatingPromptState
import com.garan.drytoast.ui.settings.FakeSettingsRepository
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalCoroutinesApi::class)
class RatingPromptControllerTest {

    private val londonZone = ZoneId.of("Europe/London")

    @Test
    fun tenSameDayOnResumes_performSingleWriteAndSingleInstallMetadataLookup() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val repo = FakeSettingsRepository()
        repo.updateGeneralSettings(GeneralSettings(hasCompletedOnboarding = true, hasDismissedHomeSetupPrompt = true))

        var installLookups = 0
        val day1Noon = ZonedDateTime.of(2026, 12, 20, 12, 0, 0, 0, londonZone).toInstant().toEpochMilli()
        val installed10DaysAgo = day1Noon - TimeUnit.DAYS.toMillis(10)

        val controller = RatingPromptController(
            settingsRepository = repo,
            isDefaultLauncherProvider = { true },
            installMetadataProvider = {
                installLookups++
                InstallMetadata(isPlayStoreInstall = true, firstInstallTimeMillis = installed10DaysAgo)
            },
            scope = backgroundScope,
            ioDispatcher = dispatcher,
            nowEpochMillisProvider = { day1Noon },
            zoneIdProvider = { londonZone },
        )

        repeat(10) { controller.onHomeResumed() }
        assertThat(installLookups).isEqualTo(1)
        assertThat(repo.getSettings().ratingPromptState.activeLauncherDays).isEqualTo(1)
    }

    @Test
    fun terminalShortCircuit_andNonPlayInstall_performZeroSubsequentLookups() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val repo = FakeSettingsRepository()
        var installLookups = 0
        val controller = RatingPromptController(
            settingsRepository = repo,
            isDefaultLauncherProvider = { true },
            installMetadataProvider = {
                installLookups++
                InstallMetadata(isPlayStoreInstall = false, firstInstallTimeMillis = 1L)
            },
            scope = backgroundScope,
            ioDispatcher = dispatcher,
            nowEpochMillisProvider = { 1_000_000_000L },
            zoneIdProvider = { londonZone },
        )

        repeat(5) { controller.onHomeResumed() }
        assertThat(installLookups).isEqualTo(1)
        assertThat(controller.calloutCopyVariant.value).isNull()
        assertThat(repo.getSettings().ratingPromptState).isEqualTo(RatingPromptState())
    }

    @Test
    fun nonDefaultHome_skipsIncrementWithoutLockingMidnight_soGrantingLaterTodayCounts() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val repo = FakeSettingsRepository()
        repo.updateGeneralSettings(GeneralSettings(hasCompletedOnboarding = true, hasDismissedHomeSetupPrompt = true))
        var isDefault = false
        val noon = ZonedDateTime.of(2026, 12, 20, 12, 0, 0, 0, londonZone).toInstant().toEpochMilli()

        val controller = RatingPromptController(
            settingsRepository = repo,
            isDefaultLauncherProvider = { isDefault },
            installMetadataProvider = {
                InstallMetadata(isPlayStoreInstall = true, firstInstallTimeMillis = noon - TimeUnit.DAYS.toMillis(14))
            },
            scope = backgroundScope,
            ioDispatcher = dispatcher,
            nowEpochMillisProvider = { noon },
            zoneIdProvider = { londonZone },
        )

        controller.onHomeResumed()
        assertThat(repo.getSettings().ratingPromptState.activeLauncherDays).isEqualTo(0)

        // User grants ROLE_HOME later the exact same day -> must count immediately
        isDefault = true
        controller.onHomeResumed()
        assertThat(repo.getSettings().ratingPromptState.activeLauncherDays).isEqualTo(1)
    }

    @Test
    fun dstSpringForward23HourDay_advancesCleanlyAcrossLocalMidnight() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val repo = FakeSettingsRepository()
        repo.updateGeneralSettings(GeneralSettings(hasCompletedOnboarding = true, hasDismissedHomeSetupPrompt = true))

        // Europe/London springs forward on 2026-03-29 (23-hour day)
        var nowMillis = ZonedDateTime.of(2026, 3, 29, 0, 30, 0, 0, londonZone).toInstant().toEpochMilli()
        val installed14DaysAgo = nowMillis - TimeUnit.DAYS.toMillis(14)

        val controller = RatingPromptController(
            settingsRepository = repo,
            isDefaultLauncherProvider = { true },
            installMetadataProvider = {
                InstallMetadata(isPlayStoreInstall = true, firstInstallTimeMillis = installed14DaysAgo)
            },
            scope = backgroundScope,
            ioDispatcher = dispatcher,
            nowEpochMillisProvider = { nowMillis },
            zoneIdProvider = { londonZone },
        )

        controller.onHomeResumed()
        assertThat(repo.getSettings().ratingPromptState.activeLauncherDays).isEqualTo(1)
        assertThat(controller.calloutCopyVariant.value).isNull()

        // 23h40m later -> 00:10 on 2026-03-30 (past the 23-hour DST day's local midnight!)
        nowMillis = ZonedDateTime.of(2026, 3, 30, 0, 10, 0, 0, londonZone).toInstant().toEpochMilli()
        controller.onHomeResumed()
        assertThat(repo.getSettings().ratingPromptState.activeLauncherDays).isEqualTo(2)
        assertThat(controller.calloutCopyVariant.value).isNotNull()

        // Dismissing permanently retires and hides immediately
        controller.markDismissedOrRated()
        assertThat(controller.calloutCopyVariant.value).isNull()
        assertThat(repo.getSettings().ratingPromptState.permanentlyDone).isTrue()
    }
}
