package com.garan.drytoast.core.cascading

import com.garan.drytoast.core.model.CustomProfile
import com.garan.drytoast.core.model.DayOfWeek
import com.garan.drytoast.core.model.LocationFix
import com.garan.drytoast.core.model.NfcLatchState
import com.garan.drytoast.core.model.NfcTrigger
import com.garan.drytoast.core.model.NfcTriggerMode
import com.garan.drytoast.core.model.ProfileTrigger
import com.garan.drytoast.core.model.SavedTrigger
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
 *   boundary instant (used to anchor [NfcTrigger.autoLockSafetyMinutes] deterministically even on
 *   late boot catch-up or early manual-tap rollover).
 */
data class ActiveAutoLockCycle(val cycleKey: String, val cycleAnchorEpochMillis: Long)

/**
 * Outcome of evaluating [NfcTriggerMode.AUTO_LOCK] catch-up and rollover across all saved triggers.
 */
data class AutoLockReconcileResult(
    val updatedLatches: Map<String, NfcLatchState>,
    val updatedHandledCycles: Map<String, String>,
)

/**
 * Pure-Kotlin evaluator for [NfcTriggerMode.AUTO_LOCK] scheduled latching, missed-cycle boot
 * catch-up, early manual-tap rollover, DST gap/overlap alignment, and clock-jump pruning.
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
     * Finds the most recent scheduled [NfcTriggerMode.AUTO_LOCK] cycle whose boundary `<= now`
     * is still within its active catch-up window (`autoLockSafetyMinutes` when set, or
     * [NfcTrigger.DEFAULT_TAG_ONLY_CATCH_UP_MINUTES] when `Tag only`).
     *
     * Maps DST spring-forward non-existent local times (e.g. `02:30` -> `03:00` `transition.instant`)
     * identically to [ScheduleHorizonCalculator] so gap-night alarms never miss latching.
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
        val targetLocalTime = LocalTime.of(nfc.autoLockTime.hour, nfc.autoLockTime.minute)
        val catchUpMillis =
            (nfc.autoLockSafetyMinutes ?: NfcTrigger.DEFAULT_TAG_ONLY_CATCH_UP_MINUTES) * 60_000L

        for (dayOffset in 0L..2L) {
            val candidateDate = nowDate.minusDays(dayOffset)
            val candidateDay = candidateDate.dayOfWeek.toDryToastDayOfWeek()
            if (candidateDay !in nfc.autoLockDays) continue

            val boundaryLdt = LocalDateTime.of(candidateDate, targetLocalTime)
            val boundaryInstant = resolveBoundaryInstant(boundaryLdt, zoneId)
            val elapsedMillis = Duration.between(boundaryInstant, nowInstant).toMillis()
            if (elapsedMillis in 0L until catchUpMillis) {
                return ActiveAutoLockCycle(
                    cycleKey = "${candidateDate}T${nfc.autoLockTime.formatted()}",
                    cycleAnchorEpochMillis = nowEpochMillis - elapsedMillis,
                )
            }
        }
        return null
    }

    /**
     * Evaluates all enabled [CustomProfile] `AUTO_LOCK` triggers at [now] / [nowEpochMillis]:
     * - Prunes future-dated cycle keys after clock/timezone rollbacks.
     * - Skips auto-latching when `!hasTagHardware` (e.g. phone backup imported onto an NFC-less
     *   device), while STILL auto-latching when hardware exists even if NFC was toggled off in software.
     * - Respects companion ambient (`Schedule`/`Geo`) `AND` conditions without marking the cycle
     *   closed when away, allowing catch-up on arriving home within the active cycle window.
     * - Keeps early manual latches (`21:30` tap) latched across the `22:00` boundary (idempotent ON)
     *   and extends safety expiry to `22:00 + autoLockSafetyMinutes`.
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

        for (saved in savedTriggers) {
            val nfc = (saved.trigger as? ProfileTrigger.Nfc)?.nfc ?: continue
            if (nfc.mode != NfcTriggerMode.AUTO_LOCK || !nfc.hasAnyTags) continue
            val triggerHasMatchingHardware =
                (nfc.hasNfcTags && hasTagHardware) || (nfc.hasBarcodeTags && hasCameraHardware)
            if (!triggerHasMatchingHardware) continue

            val hasSatisfiedEnabledProfileRule = customProfiles.any { profile ->
                profile.enabled &&
                    (
                        profile.activationRules.any { rule ->
                            saved.id in rule.triggerIds &&
                                rule.triggerIds.all { it == saved.id || it in ambientActiveIds }
                        } ||
                            (profile.activationRules.isEmpty() && saved.id == "trigger-${profile.id}")
                        )
            }
            if (!hasSatisfiedEnabledProfileRule) continue

            val activeCycle = findActiveCycle(
                nfc = nfc,
                now = now,
                nowEpochMillis = nowEpochMillis,
                zoneId = zoneId,
            ) ?: continue

            val existing = nextLatches[saved.id]?.reconcileWith(nfc, nowEpochMillis)
            if (existing != null) {
                if (existing.autoLockCycleKey != activeCycle.cycleKey ||
                    prunedCycles[saved.id] != activeCycle.cycleKey
                ) {
                    val isNewScheduledCycle = existing.autoLockCycleKey != activeCycle.cycleKey
                    val currentAnchor = existing.cycleAnchorEpochMillis ?: existing.latchedAtEpochMillis
                    val mergedAnchor = if (existing.latchedByTagUid == null && isNewScheduledCycle) {
                        activeCycle.cycleAnchorEpochMillis
                    } else {
                        maxOf(currentAnchor, activeCycle.cycleAnchorEpochMillis)
                    }
                    val mergedExpiresAt = nfc.autoLockSafetyMinutes?.let { mergedAnchor + it * 60_000L }
                    nextLatches[saved.id] = existing.copy(
                        cycleAnchorEpochMillis = mergedAnchor,
                        expiresAtEpochMillis = mergedExpiresAt,
                        autoLockCycleKey = activeCycle.cycleKey,
                        settingsLockCleared = if (isNewScheduledCycle) false else existing.settingsLockCleared,
                        isEnforcingProfile = true,
                    )
                    prunedCycles[saved.id] = activeCycle.cycleKey
                }
            } else if (prunedCycles[saved.id] != activeCycle.cycleKey) {
                val expiresAt = nfc.autoLockSafetyMinutes?.let {
                    activeCycle.cycleAnchorEpochMillis + it * 60_000L
                }
                nextLatches[saved.id] = NfcLatchState(
                    triggerId = saved.id,
                    latchedAtEpochMillis = nowEpochMillis,
                    expiresAtEpochMillis = expiresAt,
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

    private fun resolveNowInstant(
        nowDate: LocalDate,
        timeOfDay: com.garan.drytoast.core.model.TimeOfDay,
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
