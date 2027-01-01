package com.garan.drytoast.core.cascading

import com.garan.drytoast.core.model.CustomProfile
import com.garan.drytoast.core.model.DayOfWeek
import com.garan.drytoast.core.model.GeoTrigger
import com.garan.drytoast.core.model.GeoTriggerMode
import com.garan.drytoast.core.model.LocationFix
import com.garan.drytoast.core.model.NfcLatchState
import com.garan.drytoast.core.model.NfcTagEntry
import com.garan.drytoast.core.model.NfcTrigger
import com.garan.drytoast.core.model.NfcTriggerMode
import com.garan.drytoast.core.model.ProfileTrigger
import com.garan.drytoast.core.model.SavedTrigger
import com.garan.drytoast.core.model.TimeOfDay
import com.garan.drytoast.core.model.TriggerRule
import com.garan.drytoast.core.port.LocalDayTime
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.time.ZoneId

class AutoLockCycleEvaluatorTest {

    private val fridgeTag = NfcTagEntry(uid = "04:A2:3F:8B", label = "Fridge")

    @Test
    fun dstSpringForwardGap_0230AutoLock_latchesAt0300GapTransitionAndNotBefore() {
        val nyZone = ZoneId.of("America/New_York")
        val nfc = NfcTrigger(
            tags = listOf(fridgeTag),
            mode = NfcTriggerMode.AUTO_LOCK,
            autoLockDays = setOf(DayOfWeek.SUNDAY),
            autoLockTime = TimeOfDay(2, 30),
            autoLockSafetyMinutes = 480,
        )

        // 2026-03-08 01:59 EST is 1 minute before clocks jump to 03:00 EDT -> not active yet
        assertThat(
            AutoLockCycleEvaluator.findActiveCycle(
                nfc = nfc,
                now = LocalDayTime(DayOfWeek.SUNDAY, TimeOfDay(1, 59), "2026-03-08"),
                nowEpochMillis = 1_000_000L,
                zoneId = nyZone,
            ),
        ).isNull()

        // 2026-03-08 03:00 EDT is the exact DST gap instant for 02:30 -> latches with 0ms elapsed
        val gapCycle = AutoLockCycleEvaluator.findActiveCycle(
            nfc = nfc,
            now = LocalDayTime(DayOfWeek.SUNDAY, TimeOfDay(3, 0), "2026-03-08"),
            nowEpochMillis = 2_000_000L,
            zoneId = nyZone,
        )
        assertThat(gapCycle).isEqualTo(
            ActiveAutoLockCycle(
                cycleKey = "2026-03-08T02:30",
                cycleAnchorEpochMillis = 2_000_000L,
            ),
        )
    }

    @Test
    fun dstFallBackRepeatedHour_unlockingAfterFirst0130_doesNotRelockOnSecond0130() {
        val nyZone = ZoneId.of("America/New_York")
        val saved = SavedTrigger(
            id = "nfc-dst",
            name = "Night",
            trigger = ProfileTrigger.Nfc(
                NfcTrigger(
                    tags = listOf(fridgeTag),
                    mode = NfcTriggerMode.AUTO_LOCK,
                    autoLockDays = setOf(DayOfWeek.SUNDAY),
                    autoLockTime = TimeOfDay(1, 30),
                ),
            ),
        )
        val profile = CustomProfile(
            id = "p-night",
            name = "Night",
            enabled = true,
            trigger = null,
            activationRules = listOf(TriggerRule(listOf("nfc-dst"))),
        )

        // First 01:30 EDT on 2026-11-01 latches ON
        val first = AutoLockCycleEvaluator.reconcileAutoLockLatches(
            savedTriggers = listOf(saved),
            customProfiles = listOf(profile),
            currentLatches = emptyMap(),
            handledCycles = emptyMap(),
            now = LocalDayTime(DayOfWeek.SUNDAY, TimeOfDay(1, 30), "2026-11-01"),
            nowEpochMillis = 10_000_000L,
            zoneId = nyZone,
        )
        assertThat(first.updatedLatches).containsKey("nfc-dst")
        assertThat(first.updatedHandledCycles["nfc-dst"]).isEqualTo("2026-11-01T01:30")

        // User unlocks via tag tap at 01:40 EDT (currentLatches becomes empty, handledCycles persists)
        // Second 01:30 EST arrives 50 minutes later -> MUST NOT double-lock!
        val second = AutoLockCycleEvaluator.reconcileAutoLockLatches(
            savedTriggers = listOf(saved),
            customProfiles = listOf(profile),
            currentLatches = emptyMap(),
            handledCycles = first.updatedHandledCycles,
            now = LocalDayTime(DayOfWeek.SUNDAY, TimeOfDay(1, 30), "2026-11-01"),
            nowEpochMillis = 10_000_000L + 60 * 60_000L,
            zoneId = nyZone,
        )
        assertThat(second.updatedLatches).isEmpty()
    }

    @Test
    fun clockJumpForwardTo2099AndBack_prunesPoisonedFutureCycleKeyAndStillLocksTonight() {
        val saved = SavedTrigger(
            id = "nfc-night",
            name = "Night",
            trigger = ProfileTrigger.Nfc(
                NfcTrigger(
                    tags = listOf(fridgeTag),
                    mode = NfcTriggerMode.AUTO_LOCK,
                    autoLockTime = TimeOfDay(22, 0),
                ),
            ),
        )
        val profile = CustomProfile(
            id = "p-night",
            name = "Night",
            enabled = true,
            trigger = null,
            activationRules = listOf(TriggerRule(listOf("nfc-night"))),
        )

        val poisonedHandled = mapOf("nfc-night" to "2099-01-01T22:00")
        val reconciled = AutoLockCycleEvaluator.reconcileAutoLockLatches(
            savedTriggers = listOf(saved),
            customProfiles = listOf(profile),
            currentLatches = emptyMap(),
            handledCycles = poisonedHandled,
            now = LocalDayTime(DayOfWeek.FRIDAY, TimeOfDay(22, 5), "2027-01-01"),
            nowEpochMillis = 50_000_000L,
        )

        assertThat(reconciled.updatedLatches).containsKey("nfc-night")
        assertThat(reconciled.updatedHandledCycles["nfc-night"]).isEqualTo("2027-01-01T22:00")
    }

    @Test
    fun earlyManualTapAt2130_rollingAcross2200Boundary_staysLatchedAndExtendsSafetyExpiry() {
        val saved = SavedTrigger(
            id = "nfc-night",
            name = "Night",
            trigger = ProfileTrigger.Nfc(
                NfcTrigger(
                    tags = listOf(fridgeTag),
                    mode = NfcTriggerMode.AUTO_LOCK,
                    autoLockTime = TimeOfDay(22, 0),
                    autoLockSafetyMinutes = 720, // 12h
                ),
            ),
        )
        val profile = CustomProfile(
            id = "p-night",
            name = "Night",
            enabled = true,
            trigger = null,
            activationRules = listOf(TriggerRule(listOf("nfc-night"))),
        )

        val t2130 = 100_000_000L
        val manualLatch = NfcLatchState(
            triggerId = "nfc-night",
            latchedAtEpochMillis = t2130,
            expiresAtEpochMillis = t2130 + 720 * 60_000L,
            latchedByTagUid = "04:A2:3F:8B",
        )

        val t2200 = t2130 + 30 * 60_000L
        val at2200 = AutoLockCycleEvaluator.reconcileAutoLockLatches(
            savedTriggers = listOf(saved),
            customProfiles = listOf(profile),
            currentLatches = mapOf("nfc-night" to manualLatch),
            handledCycles = emptyMap(),
            now = LocalDayTime(DayOfWeek.FRIDAY, TimeOfDay(22, 0), "2027-01-01"),
            nowEpochMillis = t2200,
        )

        val rolled = at2200.updatedLatches["nfc-night"]
        assertThat(rolled).isNotNull()
        assertThat(rolled!!.expiresAtEpochMillis).isEqualTo(t2200 + 720 * 60_000L)
        assertThat(at2200.updatedHandledCycles["nfc-night"]).isEqualTo("2027-01-01T22:00")
    }

    @Test
    fun companionHomeGeoAndAutoLock_skipsWhenAwayCatchesUpOnLateArrivalAndNeverAmbushesNextAfternoon() {
        val homeGeo = SavedTrigger(
            id = "geo-home",
            name = "Home",
            trigger = ProfileTrigger.Geo(
                GeoTrigger(latitude = 51.5000, longitude = -0.1000, radiusMeters = 100, mode = GeoTriggerMode.INSIDE),
            ),
        )
        val autoLock = SavedTrigger(
            id = "nfc-night",
            name = "Fridge",
            trigger = ProfileTrigger.Nfc(
                NfcTrigger(
                    tags = listOf(fridgeTag),
                    mode = NfcTriggerMode.AUTO_LOCK,
                    autoLockDays = setOf(DayOfWeek.FRIDAY),
                    autoLockTime = TimeOfDay(22, 0),
                    autoLockSafetyMinutes = null, // Tag-only (12h catch-up cap)
                ),
            ),
        )
        val profile = CustomProfile(
            id = "home-night",
            name = "Home Night",
            enabled = true,
            trigger = null,
            activationRules = listOf(TriggerRule(listOf("geo-home", "nfc-night"))),
        )

        val awayLocation = LocationFix(51.6000, -0.1000) // ~11 km away
        val homeLocation = LocationFix(51.5000, -0.1000)

        // 1. At 22:00 Friday while out at dinner -> does NOT latch and does NOT mark cycle closed
        val atDinner = AutoLockCycleEvaluator.reconcileAutoLockLatches(
            savedTriggers = listOf(homeGeo, autoLock),
            customProfiles = listOf(profile),
            currentLatches = emptyMap(),
            handledCycles = emptyMap(),
            now = LocalDayTime(DayOfWeek.FRIDAY, TimeOfDay(22, 0), "2027-01-01"),
            nowEpochMillis = 200_000_000L,
            currentLocation = awayLocation,
        )
        assertThat(atDinner.updatedLatches).isEmpty()
        assertThat(atDinner.updatedHandledCycles).isEmpty()

        // 2. Arrives home at 23:15 Friday -> catches up and latches ON!
        val backHomeTonight = AutoLockCycleEvaluator.reconcileAutoLockLatches(
            savedTriggers = listOf(homeGeo, autoLock),
            customProfiles = listOf(profile),
            currentLatches = emptyMap(),
            handledCycles = atDinner.updatedHandledCycles,
            now = LocalDayTime(DayOfWeek.FRIDAY, TimeOfDay(23, 15), "2027-01-01"),
            nowEpochMillis = 200_000_000L + 75 * 60_000L,
            currentLocation = homeLocation,
        )
        assertThat(backHomeTonight.updatedLatches).containsKey("nfc-night")

        // 3. If instead user stayed away all night and returned Saturday 14:00 (16h > 12h catch-up cap) -> no ambush!
        val saturdayAfternoon = AutoLockCycleEvaluator.reconcileAutoLockLatches(
            savedTriggers = listOf(homeGeo, autoLock),
            customProfiles = listOf(profile),
            currentLatches = emptyMap(),
            handledCycles = emptyMap(),
            now = LocalDayTime(DayOfWeek.SATURDAY, TimeOfDay(14, 0), "2027-01-02"),
            nowEpochMillis = 200_000_000L + 16 * 60 * 60_000L,
            currentLocation = homeLocation,
        )
        assertThat(saturdayAfternoon.updatedLatches).isEmpty()
    }
}
