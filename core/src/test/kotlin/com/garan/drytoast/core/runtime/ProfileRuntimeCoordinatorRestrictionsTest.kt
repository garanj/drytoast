package com.garan.drytoast.core.runtime

import com.garan.drytoast.core.model.BaseProfileSettings
import com.garan.drytoast.core.model.CustomProfile
import com.garan.drytoast.core.model.DayOfWeek
import com.garan.drytoast.core.model.DryToastSettings
import com.garan.drytoast.core.model.InstalledApp
import com.garan.drytoast.core.model.ProfileDefaultRule
import com.garan.drytoast.core.model.ProfileTrigger
import com.garan.drytoast.core.model.ResolvedRestrictionValue
import com.garan.drytoast.core.model.RestrictionOverride
import com.garan.drytoast.core.model.RestrictionValue
import com.garan.drytoast.core.model.SavedUrlList
import com.garan.drytoast.core.model.ScheduleTrigger
import com.garan.drytoast.core.model.TimeOfDay
import com.garan.drytoast.core.model.TimeWindow
import com.garan.drytoast.core.port.AppAccessController
import com.garan.drytoast.core.port.ClockSource
import com.garan.drytoast.core.port.LocalDayTime
import com.garan.drytoast.core.port.PackageChangeEvent
import com.garan.drytoast.core.port.PackageIndexSource
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runTest
import org.junit.Test

class ProfileRuntimeCoordinatorRestrictionsTest {

    private val workClock = ClockSource {
        LocalDayTime(
            dayOfWeek = DayOfWeek.MONDAY,
            timeOfDay = TimeOfDay(10, 0),
            localDate = "2026-12-16",
        )
    }

    private val emptyPackageIndex = object : PackageIndexSource {
        override suspend fun getInstalledApps(): List<InstalledApp> = emptyList()
        override fun observePackageChanges(): Flow<PackageChangeEvent> = emptyFlow()
    }

    @Test
    fun reconcile_resolvesBaseAndActiveProfileRestrictions_andClearsOnBreakGlass() = runTest {
        val urlList = SavedUrlList(id = "l1", name = "Social", entries = listOf("reddit.com"))
        val settings = DryToastSettings(
            baseProfile = BaseProfileSettings(
                appRestrictions = mapOf(
                    "com.android.chrome" to mapOf(
                        "ForceGoogleSafeSearch" to RestrictionValue.Bool(true),
                    ),
                ),
            ),
            customProfiles = listOf(
                CustomProfile(
                    id = "work",
                    name = "Work",
                    enabled = true,
                    priority = 0,
                    trigger = ProfileTrigger.Schedule(
                        ScheduleTrigger(
                            dailyWindows = mapOf(
                                DayOfWeek.MONDAY to TimeWindow(TimeOfDay(9, 0), TimeOfDay(17, 0)),
                            ),
                        ),
                    ),
                    appRestrictions = mapOf(
                        "com.android.chrome" to mapOf(
                            "URLBlocklist" to RestrictionOverride.Set(
                                RestrictionValue.UrlListRefs(listIds = listOf("l1"), blockAll = false),
                            ),
                        ),
                    ),
                    defaultRule = ProfileDefaultRule.FALLTHROUGH,
                ),
            ),
            savedUrlLists = listOf(urlList),
        )

        val recordingController = RecordingRestrictionsAppAccessController(deviceOwner = true)
        val coordinator = ProfileRuntimeCoordinator(
            settingsRepository = null,
            packageIndexSourceProvider = { emptyPackageIndex },
            dialerPackageResolver = { "com.google.android.dialer" },
            appAccessController = recordingController,
            clockSource = workClock,
            nowEpochMillisProvider = { 10_000L },
        )

        coordinator.reconcile(settingsOverride = settings)
        assertThat(recordingController.reconcileRestrictionCalls).hasSize(1)
        val applied = recordingController.reconcileRestrictionCalls.last()
        assertThat(applied["com.android.chrome"]?.get("ForceGoogleSafeSearch"))
            .isEqualTo(ResolvedRestrictionValue.Bool(true))
        assertThat(applied["com.android.chrome"]?.get("URLBlocklist"))
            .isEqualTo(ResolvedRestrictionValue.Str("""["reddit.com"]"""))

        // Break-Glass active clears all effective restrictions
        coordinator.reconcile(settingsOverride = settings.copy(breakGlassUntilEpochMillis = 60_000L))
        assertThat(recordingController.reconcileRestrictionCalls).hasSize(2)
        assertThat(recordingController.reconcileRestrictionCalls.last()).isEmpty()
    }

    @Test
    fun reconcile_skipsAppRestrictionsWhenNotDeviceOwner() = runTest {
        val recordingController = RecordingRestrictionsAppAccessController(deviceOwner = false)
        val coordinator = ProfileRuntimeCoordinator(
            settingsRepository = null,
            packageIndexSourceProvider = { emptyPackageIndex },
            dialerPackageResolver = { "com.google.android.dialer" },
            appAccessController = recordingController,
            clockSource = workClock,
        )

        coordinator.reconcile(
            settingsOverride = DryToastSettings(
                baseProfile = BaseProfileSettings(
                    appRestrictions = mapOf(
                        "com.android.chrome" to mapOf("ForceGoogleSafeSearch" to RestrictionValue.Bool(true)),
                    ),
                ),
            ),
        )
        assertThat(recordingController.reconcileRestrictionCalls).isEmpty()
    }

    private class RecordingRestrictionsAppAccessController(private val deviceOwner: Boolean) : AppAccessController {
        private val _isDeviceOwnerFlow = MutableStateFlow(deviceOwner)
        override val isDeviceOwnerFlow: StateFlow<Boolean> = _isDeviceOwnerFlow.asStateFlow()
        val reconcileRestrictionCalls = mutableListOf<Map<String, Map<String, ResolvedRestrictionValue>>>()

        override fun isDeviceOwner(): Boolean = deviceOwner

        override suspend fun reconcileAppRestrictions(
            effectiveRestrictions: Map<String, Map<String, ResolvedRestrictionValue>>,
            defaultDialerPackage: String,
        ): Set<String> {
            reconcileRestrictionCalls.add(effectiveRestrictions)
            return effectiveRestrictions.keys
        }
    }
}
