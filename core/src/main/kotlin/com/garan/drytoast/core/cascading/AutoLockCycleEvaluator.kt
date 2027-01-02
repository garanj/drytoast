package com.garan.drytoast.core.cascading

import com.garan.drytoast.core.model.CustomProfile
import com.garan.drytoast.core.model.DayOfWeek
import com.garan.drytoast.core.model.LocationFix
import com.garan.drytoast.core.model.NfcLatchState
import com.garan.drytoast.core.model.NfcTrigger
import com.garan.drytoast.core.model.NfcTriggerMode
import com.garan.drytoast.core.model.ProfileTrigger
import com.garan.drytoast.core.model.SavedTrigger
import com.garan.drytoast.core.model.TimeOfDay
import com.garan.drytoast.core.port.LocalDayTime
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/**
 * Resolved active scheduled slot for an [NfcTriggerMode.AUTO_LOCK] trigger.
 *
 * @property cycleKey Canonical local slot identifier (`"YYYY-MM-DDTHH:mm"`).
 * @property cycleAnchorEpochMillis Wall-clock epoch milliseconds corresponding to the scheduled
 *   start boundary instant.
 * @property cycleEndEpochMillis Optional wall-clock epoch milliseconds corresponding to
 *   [NfcTrigger.autoLockEndTime] in the active [ZoneId] (`null` when tag-only).
 */
data class ActiveAutoLockCycle(
    val cycleKey: String,
    val cycleAnchorEpochMillis: Long,
    val cycleEndEpochMillis: Long? = null,
)

/**
 * Outcome of evaluating [NfcTriggerMode.AUTO_LOCK] catch-up and rollover across all saved triggers.
 */
data class AutoLockReconcileResult(
    val updatedLatches: Map<String, NfcLatchState>,
    val updatedHandledCycles: Map<String, String>,
)

/**
 * Pure-Kotlin evaluator for [NfcTriggerMode.AUTO_LOCK] scheduled latching, missed-cycle boot
 * catch-up, manual-tap wall-clock alignment, DST gap/overlap resolution, and clock-jump pruning.
 */
object AutoLockCycleEvaluator {

    private val SYNTHETIC_MONDAY_DATE: LocalDate = LocalDate.of(1970, 1, 5)

    fun resolveReferenceDate(now: LocalDayTime): LocalDate {
        val parsed = runCatching { LocalDate.parse(now.localDate) }.getOrNull()
        val expectedJavaDay = now.dayOfWeek.toJavaDayOfWeek()
        if (parsed != null &&
            (now.localDate != LocalDayTime.DEFAULT_LOCAL_DATE || parsed.dayOfWeek == expectedJavaDay)
        ) {
            return parsed
        }
        return SYNTHETIC_MONDAY_DATE.plusDays(now.dayOfWeek.ordinal.toLong())
    }

    /**
     * Discards any persisted `lastHandledCycleKey` entries that lie strictly in the future relative
     * to [now] so rolling the system clock or timezone forward and back can never permanently
     * poison future `Auto-lock` cycles.
     */
    fun pruneFutureHandledCycles(handledCycles: Map<String, String>, now: LocalDayTime): Map<String, String> {
        if (handledCycles.isEmpty()) return emptyMap()
        val nowCeilingKey = "${resolveReferenceDate(now)}T${now.timeOfDay.formatted()}"
        var anyPruned = false
        val kept = LinkedHashMap<String, String>(handledCycles.size)
        for ((triggerId, cycleKey) in handledCycles) {
            if (triggerId.isNotBlank() && cycleKey.isNotBlank() && cycleKey <= nowCeilingKey) {
                kept[triggerId] = cycleKey
            } else {
                anyPruned = true
            }
        }
        return if (anyPruned) kept else handledCycles
    }

    /**
     * Finds the most recent scheduled [NfcTriggerMode.AUTO_LOCK] cycle whose start boundary `<= now`
     * is currently inside `[autoLockTime, autoLockEndTime)` in [zoneId] (or within
     * [NfcTrigger.DEFAULT_TAG_ONLY_CATCH_UP_MINUTES] when `autoLockEndTime == null`).
     *
     * Maps DST spring-forward non-existent local times (e.g. `02:30` -> `03:00` `transition.instant`)
     * identically to [ScheduleHorizonCalculator] and resolves [NfcTrigger.autoLockEndTime] against
     * local wall-clock transitions so 23h/25h DST nights expire at the exact configured local time.
     */
    fun findActiveCycle(
        nfc: NfcTrigger,
        now: LocalDayTime,
        nowEpochMillis: Long,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): ActiveAutoLockCycle? {
        if (nfc.mode != NfcTriggerMode.AUTO_LOCK || !nfc.hasAnyTags || nfc.autoLockDays.isEmpty()) {
            return null
        }
        val nowDate = resolveReferenceDate(now)
        val nowInstant = resolveNowInstant(
            nowDate = nowDate,
            timeOfDay = now.timeOfDay,
            nowEpochMillis = nowEpochMillis,
            zoneId = zoneId,
        )
        val startLocalTime = LocalTime.of(nfc.autoLockTime.hour, nfc.autoLockTime.minute)
        val endTime = nfc.autoLockEndTime

        for (dayOffset in 0L..2L) {
            val candidateDate = nowDate.minusDays(dayOffset)
            val candidateDay = candidateDate.dayOfWeek.toDryToastDayOfWeek()
            if (candidateDay !in nfc.autoLockDays) continue

            val startInstant = resolveBoundaryInstant(LocalDateTime.of(candidateDate, startLocalTime), zoneId)
            val elapsedMillis = Duration.between(startInstant, nowInstant).toMillis()
            if (elapsedMillis < 0L) continue

            if (endTime != null) {
                val endDate = if (endTime <= nfc.autoLockTime) candidateDate.plusDays(1) else candidateDate
                val endLocalTime = LocalTime.of(endTime.hour, endTime.minute)
                val endInstant = resolveBoundaryInstant(LocalDateTime.of(endDate, endLocalTime), zoneId)
                val remainingMillis = Duration.between(nowInstant, endInstant).toMillis()
                if (remainingMillis > 0L) {
                    return ActiveAutoLockCycle(
                        cycleKey = "${candidateDate}T${nfc.autoLockTime.formatted()}",
                        cycleAnchorEpochMillis = nowEpochMillis - elapsedMillis,
                        cycleEndEpochMillis = nowEpochMillis + remainingMillis,
                    )
                }
            } else {
                val tagOnlyCatchUpMillis = NfcTrigger.DEFAULT_TAG_ONLY_CATCH_UP_MINUTES * 60_000L
                if (elapsedMillis < tagOnlyCatchUpMillis) {
                    return ActiveAutoLockCycle(
                        cycleKey = "${candidateDate}T${nfc.autoLockTime.formatted()}",
                        cycleAnchorEpochMillis = nowEpochMillis - elapsedMillis,
                        cycleEndEpochMillis = null,
                    )
                }
            }
        }
        return null
    }

    /**
     * Computes the wall-clock `expiresAtEpochMillis` when a user manually scans a bound tag to latch
     * an [NfcTriggerMode.AUTO_LOCK] trigger ON at [now] / [nowEpochMillis]:
     * - Inside an active scheduled cycle (`findActiveCycle != null`): expires at that cycle's
     *   wall-clock [NfcTrigger.autoLockEndTime] (so a `13:00` lunch-break re-scan on a `09:00–17:00`
     *   schedule expires at `17:00`, never `21:00`).
     * - Outside an active cycle (e.g. early bedtime tap at `21:30` before `22:00–06:30`): expires at
     *   the next upcoming wall-clock occurrence of [NfcTrigger.autoLockEndTime] after [now] in [zoneId].
     * - Returns `null` when `autoLockEndTime == null` (tag-only unlock).
     */
    fun resolveManualTapExpiresAtEpochMillis(
        nfc: NfcTrigger,
        now: LocalDayTime,
        nowEpochMillis: Long,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): Long? {
        val endTime = nfc.autoLockEndTime ?: return null
        findActiveCycle(nfc, now, nowEpochMillis, zoneId)?.let { active ->
            return active.cycleEndEpochMillis
        }
        val nowDate = resolveReferenceDate(now)
        val nowInstant = resolveNowInstant(
            nowDate = nowDate,
            timeOfDay = now.timeOfDay,
            nowEpochMillis = nowEpochMillis,
            zoneId = zoneId,
        )
        val endLocalTime = LocalTime.of(endTime.hour, endTime.minute)
        for (dayOffset in 0L..2L) {
            val candidateEndDate = nowDate.plusDays(dayOffset)
            val endInstant = resolveBoundaryInstant(LocalDateTime.of(candidateEndDate, endLocalTime), zoneId)
            val remainingMillis = Duration.between(nowInstant, endInstant).toMillis()
            if (remainingMillis > 0L) {
                return nowEpochMillis + remainingMillis
            }
        }
        return null
    }

    /**
     * Evaluates all enabled [CustomProfile] `AUTO_LOCK` triggers at [now] / [nowEpochMillis]:
     * - Prunes future-dated cycle keys after clock/timezone rollbacks.
     * - Skips auto-latching when matching tag/camera hardware is physically absent.
     * - Respects companion ambient (`Schedule`/`Geo`) `AND` conditions without marking the cycle
     *   closed when away, allowing catch-up on arriving home within the active cycle window.
     * - Keeps early manual latches (`21:30` tap) and mid-cycle re-latches (`13:00` lunch re-tap)
     *   aligned to the active cycle's wall-clock [NfcTrigger.autoLockEndTime] (and updates
     *   `expiresAtEpochMillis` immediately on `ACTION_TIMEZONE_CHANGED` or DST transitions).
     */
    fun reconcileAutoLockLatches(
        savedTriggers: List<SavedTrigger>,
        customProfiles: List<CustomProfile>,
        currentLatches: Map<String, NfcLatchState>,
        handledCycles: Map<String, String>,
        now: LocalDayTime,
        nowEpochMillis: Long,
        currentLocation: LocationFix? = null,
        previouslyActiveTriggerIds: Set<String> = emptySet(),
        hasTagHardware: Boolean = true,
        hasCameraHardware: Boolean = true,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): AutoLockReconcileResult {
        val triggersById = savedTriggers.associateBy { it.id }
        val prunedCycles = LinkedHashMap<String, String>()
        for ((id, key) in pruneFutureHandledCycles(handledCycles, now)) {
            if ((triggersById[id]?.trigger as? ProfileTrigger.Nfc)?.nfc?.mode == NfcTriggerMode.AUTO_LOCK) {
                prunedCycles[id] = key
            }
        }

        val nextLatches = LinkedHashMap(currentLatches)
        for ((id, priorLatch) in currentLatches) {
            val nfc = (triggersById[id]?.trigger as? ProfileTrigger.Nfc)?.nfc ?: continue
            if (nfc.mode == NfcTriggerMode.AUTO_LOCK && priorLatch.reconcileWith(nfc, nowEpochMillis) == null) {
                nextLatches.remove(id)
                if (priorLatch.autoLockCycleKey != null && prunedCycles[id] == priorLatch.autoLockCycleKey) {
                    prunedCycles.remove(id)
                }
            }
        }

        if ((!hasTagHardware && !hasCameraHardware) || savedTriggers.isEmpty() || customProfiles.isEmpty()) {
            return AutoLockReconcileResult(
                updatedLatches = nextLatches,
                updatedHandledCycles = prunedCycles,
            )
        }

        val ambientActiveIds = evaluateAmbientActiveTriggerIds(
            savedTriggers = savedTriggers,
            now = now,
            currentLocation = currentLocation,
            previouslyActiveTriggerIds = previouslyActiveTriggerIds,
        )

        for (saved in savedTriggers) {
            val nfc = (saved.trigger as? ProfileTrigger.Nfc)?.nfc ?: continue
            if (nfc.mode != NfcTriggerMode.AUTO_LOCK || !nfc.hasAnyTags) continue
            val triggerHasMatchingHardware =
                (nfc.hasNfcTags && hasTagHardware) || (nfc.hasBarcodeTags && hasCameraHardware)
            if (!triggerHasMatchingHardware) continue

            if (!hasSatisfiedEnabledProfileRule(saved.id, customProfiles, ambientActiveIds)) continue

            val activeCycle = findActiveCycle(
                nfc = nfc,
                now = now,
                nowEpochMillis = nowEpochMillis,
                zoneId = zoneId,
            ) ?: continue

            val existing = nextLatches[saved.id]?.reconcileWith(nfc, nowEpochMillis)
            if (existing != null) {
                val isNewScheduledCycle = existing.autoLockCycleKey != activeCycle.cycleKey
                val desiredExpiresAt = activeCycle.cycleEndEpochMillis
                if (isNewScheduledCycle ||
                    prunedCycles[saved.id] != activeCycle.cycleKey ||
                    existing.cycleAnchorEpochMillis != activeCycle.cycleAnchorEpochMillis ||
                    existing.expiresAtEpochMillis != desiredExpiresAt
                ) {
                    nextLatches[saved.id] = existing.copy(
                        cycleAnchorEpochMillis = activeCycle.cycleAnchorEpochMillis,
                        expiresAtEpochMillis = desiredExpiresAt,
                        autoLockCycleKey = activeCycle.cycleKey,
                        settingsLockCleared = if (isNewScheduledCycle) false else existing.settingsLockCleared,
                        isEnforcingProfile = true,
                    )
                    prunedCycles[saved.id] = activeCycle.cycleKey
                }
            } else if (prunedCycles[saved.id] != activeCycle.cycleKey) {
                nextLatches[saved.id] = NfcLatchState(
                    triggerId = saved.id,
                    latchedAtEpochMillis = nowEpochMillis,
                    expiresAtEpochMillis = activeCycle.cycleEndEpochMillis,
                    latchedByTagUid = null,
                    cycleAnchorEpochMillis = activeCycle.cycleAnchorEpochMillis,
                    autoLockCycleKey = activeCycle.cycleKey,
                    settingsLockCleared = false,
                    isEnforcingProfile = true,
                )
                prunedCycles[saved.id] = activeCycle.cycleKey
            }
        }

        return AutoLockReconcileResult(
            updatedLatches = nextLatches,
            updatedHandledCycles = prunedCycles,
        )
    }

    /**
     * Returns `true` when at least one enabled [CustomProfile] `AUTO_LOCK` trigger configured with
     * [NfcTrigger.lockSettingsWhileActive] has an active, unhandled scheduled cycle at [now] /
     * [nowEpochMillis] (used to guard cold-boot `stagedShadow` promotion when a phone was powered
     * off across an `AUTO_LOCK` start boundary).
     */
    fun hasUnhandledActiveAutoLockWithSettingsLock(
        savedTriggers: List<SavedTrigger>,
        customProfiles: List<CustomProfile>,
        currentLatches: Map<String, NfcLatchState>,
        handledCycles: Map<String, String>,
        now: LocalDayTime,
        nowEpochMillis: Long,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): Boolean {
        if (savedTriggers.isEmpty() || customProfiles.isEmpty()) return false
        val prunedCycles = pruneFutureHandledCycles(handledCycles, now)
        val ambientActiveIds = evaluateAmbientActiveTriggerIds(
            savedTriggers = savedTriggers,
            now = now,
            currentLocation = null,
            previouslyActiveTriggerIds = emptySet(),
        )
        for (saved in savedTriggers) {
            val nfc = (saved.trigger as? ProfileTrigger.Nfc)?.nfc ?: continue
            if (nfc.mode != NfcTriggerMode.AUTO_LOCK || !nfc.hasAnyTags || !nfc.lockSettingsWhileActive) continue
            if (!hasSatisfiedEnabledProfileRule(saved.id, customProfiles, ambientActiveIds)) continue
            val activeCycle = findActiveCycle(nfc, now, nowEpochMillis, zoneId) ?: continue
            val existingLatch = currentLatches[saved.id]?.reconcileWith(nfc, nowEpochMillis)
            if (existingLatch != null) {
                if (!existingLatch.settingsLockCleared) return true
            } else if (prunedCycles[saved.id] != activeCycle.cycleKey) {
                return true
            }
        }
        return false
    }

    private fun evaluateAmbientActiveTriggerIds(
        savedTriggers: List<SavedTrigger>,
        now: LocalDayTime,
        currentLocation: LocationFix?,
        previouslyActiveTriggerIds: Set<String>,
    ): Set<String> {
        val ambientActiveIds = LinkedHashSet<String>()
        for (saved in savedTriggers) {
            if (saved.trigger !is ProfileTrigger.Nfc) {
                val active = saved.trigger.isActive(
                    currentDay = now.dayOfWeek,
                    currentTime = now.timeOfDay,
                    currentLocation = currentLocation,
                    wasPreviouslyActive = saved.id in previouslyActiveTriggerIds,
                )
                if (active) {
                    ambientActiveIds.add(saved.id)
                }
            }
        }
        return ambientActiveIds
    }

    private fun hasSatisfiedEnabledProfileRule(
        triggerId: String,
        customProfiles: List<CustomProfile>,
        ambientActiveIds: Set<String>,
    ): Boolean = customProfiles.any { profile ->
        profile.enabled &&
            (
                profile.activationRules.any { rule ->
                    triggerId in rule.triggerIds &&
                        rule.triggerIds.all { it == triggerId || it in ambientActiveIds }
                } ||
                    (profile.activationRules.isEmpty() && triggerId == "trigger-${profile.id}")
                )
    }

    private fun resolveNowInstant(
        nowDate: LocalDate,
        timeOfDay: TimeOfDay,
        nowEpochMillis: Long,
        zoneId: ZoneId,
    ): Instant {
        val localTime = LocalTime.of(timeOfDay.hour, timeOfDay.minute)
        val localLdt = LocalDateTime.of(nowDate, localTime)
        if (nowEpochMillis > 0L) {
            val epochInstant = Instant.ofEpochMilli(nowEpochMillis)
            val zdt = epochInstant.atZone(zoneId)
            val skewMinutes = kotlin.math.abs(Duration.between(localLdt, zdt.toLocalDateTime()).toMinutes())
            if (skewMinutes <= 5L) {
                return epochInstant
            }
        }
        return resolveBoundaryInstant(localLdt, zoneId)
    }

    private fun resolveBoundaryInstant(localDateTime: LocalDateTime, zoneId: ZoneId): Instant {
        val transition = zoneId.rules.getTransition(localDateTime)
        return when {
            transition == null -> localDateTime.atZone(zoneId).toInstant()
            transition.isGap -> transition.instant
            else -> localDateTime.toInstant(transition.offsetBefore)
        }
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

    private fun java.time.DayOfWeek.toDryToastDayOfWeek(): DayOfWeek = when (this) {
        java.time.DayOfWeek.MONDAY -> DayOfWeek.MONDAY
        java.time.DayOfWeek.TUESDAY -> DayOfWeek.TUESDAY
        java.time.DayOfWeek.WEDNESDAY -> DayOfWeek.WEDNESDAY
        java.time.DayOfWeek.THURSDAY -> DayOfWeek.THURSDAY
        java.time.DayOfWeek.FRIDAY -> DayOfWeek.FRIDAY
        java.time.DayOfWeek.SATURDAY -> DayOfWeek.SATURDAY
        java.time.DayOfWeek.SUNDAY -> DayOfWeek.SUNDAY
    }
}
