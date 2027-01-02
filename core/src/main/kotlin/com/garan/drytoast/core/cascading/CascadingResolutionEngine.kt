package com.garan.drytoast.core.cascading

import com.garan.drytoast.core.model.AppAccessState
import com.garan.drytoast.core.model.AppAssignment
import com.garan.drytoast.core.model.BarcodeTagHasher
import com.garan.drytoast.core.model.BaseProfileSettings
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.CustomProfile
import com.garan.drytoast.core.model.DayOfWeek
import com.garan.drytoast.core.model.LocationFix
import com.garan.drytoast.core.model.NfcDailyUsage
import com.garan.drytoast.core.model.NfcLatchState
import com.garan.drytoast.core.model.NfcTagEntry
import com.garan.drytoast.core.model.NfcTriggerMode
import com.garan.drytoast.core.model.Profile
import com.garan.drytoast.core.model.ProfileDefaultRule
import com.garan.drytoast.core.model.ProfileTrigger
import com.garan.drytoast.core.model.RegisteredTag
import com.garan.drytoast.core.model.SavedTrigger
import com.garan.drytoast.core.model.ScannedTag
import com.garan.drytoast.core.model.TimeOfDay
import com.garan.drytoast.core.model.resolveSiblingPackageAssignment
import com.garan.drytoast.core.port.LocalDayTime
import java.time.ZoneId
import kotlin.random.Random

/**
 * Outcome of tapping a physical NFC tag against [CascadingResolutionEngine.processNfcTagTap].
 */
enum class NfcTapOutcome {
    /**
     * At least one matching [ProfileTrigger.Nfc] was latched ON (and its companion `AND` conditions were satisfied).
     */
    LATCHED_ON,

    /**
     * At least one matching [ProfileTrigger.Nfc] that was currently active was unlatched OFF.
     */
    UNLATCHED_OFF,

    /**
     * The tapped tag matched an [ProfileTrigger.Nfc], but no enabled profile rule referencing it had its
     * companion `AND` conditions (`Schedule` / `Geo`) satisfied, so early latching was rejected.
     */
    COMPANION_CONDITIONS_NOT_MET,

    /**
     * The tapped tag matched a [NfcTriggerMode.TIMED_SESSION] trigger whose companion conditions were met,
     * but its [com.garan.drytoast.core.model.NfcTrigger.maxDailyUses] limit for the current local calendar
     * day has already been reached.
     */
    DAILY_LIMIT_REACHED,

    /**
     * The tapped tag UID is not registered in any [SavedTrigger].
     */
    UNRECOGNIZED_TAG,
}

/**
 * Result of processing a physical NFC tag tap.
 */
data class NfcTapResult(
    val outcome: NfcTapOutcome,
    val updatedLatches: Map<String, NfcLatchState>,
    val affectedTriggerIds: Set<String> = emptySet(),
    val updatedDailyUsage: Map<String, NfcDailyUsage> = emptyMap(),
)

/**
 * Snapshot of the currently active custom profiles, active trigger IDs, active NFC latches,
 * and the precomputed effective access rules for all configured applications.
 */
data class ResolvedWorkingSet(
    val activeProfiles: List<CustomProfile>,
    val effectiveProfile: Profile,
    val activeTriggerIds: Set<String> = emptySet(),
    val activeNfcLatches: Map<String, NfcLatchState> = emptyMap(),
) {
    val blockedComponents: Set<ComponentKey>
        get() {
            val nonBlockedPackageUsers = effectiveProfile.appRules.entries
                .asSequence()
                .filter { it.value !is AppAccessState.Blocked }
                .mapTo(HashSet()) { it.key.packageName to it.key.userSerial }
            return effectiveProfile.appRules.entries
                .asSequence()
                .filter { (key, state) ->
                    state is AppAccessState.Blocked && (key.packageName to key.userSerial) !in nonBlockedPackageUsers
                }
                .mapTo(LinkedHashSet()) { it.key }
        }

    val guardedComponents: Set<ComponentKey>
        get() = effectiveProfile.appRules.filterValues { it is AppAccessState.Guarded }.keys
}

/**
 * Conflict Resolution Engine evaluating application access states across user-defined profiles
 * and cascading fallback baselines.
 *
 * Evaluation hierarchy:
 * 1. **Universal Dialer Safety Invariant**: The default dialer (`isDefaultDialer = true`) is
 *    permanently and unconditionally resolved as [AppAccessState.Direct] across all tiers.
 * 2. **Active Custom Profiles**: Evaluated in user-defined priority order (top-to-bottom, lowest
 *    priority integer first). The first active profile providing an explicit assignment for the app
 *    determines its access state.
 * 3. **Base Profile Fallback**: If no active profile defines an explicit assignment for the app
 *    (or no profiles are currently active), evaluation cascades down to the base profile.
 */
class CascadingResolutionEngine {

    /**
     * Evaluates all [savedTriggers] and returns the IDs of triggers that are currently active.
     *
     * For [ProfileTrigger.Nfc] triggers:
     * - An NFC trigger is only considered active if it is currently latched in [nfcLatchStates]
     *   (and not expired at [nowEpochMillis]) or present in [previouslyActiveTriggerIds] when
     *   [nfcLatchStates] is omitted.
     * - When [customProfiles] is non-empty, a latched NFC trigger automatically unlatches if no
     *   enabled profile's `AND` rule containing that NFC trigger has all of its companion conditions
     *   (`Schedule` / `Geo` / other required triggers) currently satisfied.
     */
    fun evaluateActiveTriggerIds(
        savedTriggers: List<SavedTrigger>,
        currentDay: DayOfWeek,
        currentTime: TimeOfDay,
        currentLocation: LocationFix? = null,
        previouslyActiveTriggerIds: Set<String> = emptySet(),
        customProfiles: List<CustomProfile> = emptyList(),
        previouslyActiveProfileIds: Set<String> = emptySet(),
        nfcLatchStates: Map<String, NfcLatchState>? = null,
        nowEpochMillis: Long = 0L,
    ): Set<String> {
        if (savedTriggers.isEmpty()) return emptySet()

        // 1. Evaluate ambient (non-NFC) triggers first
        val ambientActiveIds = LinkedHashSet<String>()
        val candidateNfcIds = LinkedHashSet<String>()
        val validNfcTriggerIds = LinkedHashSet<String>()

        for (saved in savedTriggers) {
            when (val spec = saved.trigger) {
                is ProfileTrigger.Schedule, is ProfileTrigger.Geo -> {
                    val wasActive = saved.id in previouslyActiveTriggerIds ||
                        (
                            previouslyActiveTriggerIds.isEmpty() &&
                                customProfiles.any { profile ->
                                    profile.id in previouslyActiveProfileIds &&
                                        profile.activationRules.size == 1 &&
                                        profile.activationRules[0].triggerIds.size == 1 &&
                                        profile.activationRules[0].triggerIds[0] == saved.id
                                }
                            )
                    if (saved.isActive(
                            currentDay = currentDay,
                            currentTime = currentTime,
                            currentLocation = currentLocation,
                            wasPreviouslyActive = wasActive,
                        )
                    ) {
                        ambientActiveIds.add(saved.id)
                    }
                }
                is ProfileTrigger.Nfc -> {
                    if (spec.nfc.hasAnyTags) {
                        validNfcTriggerIds.add(saved.id)
                        val isLatchedAndValid = if (nfcLatchStates != null) {
                            nfcLatchStates[saved.id]?.reconcileWith(spec.nfc, nowEpochMillis) != null
                        } else {
                            saved.id in previouslyActiveTriggerIds
                        }
                        if (isLatchedAndValid) {
                            candidateNfcIds.add(saved.id)
                        }
                    }
                }
            }
        }

        if (candidateNfcIds.isEmpty()) return ambientActiveIds

        // 2. If customProfiles are provided, verify each candidate NFC trigger still has at least one
        //    enabled profile rule (with at most 1 NFC trigger) whose ambient companion conditions
        //    (`Schedule` / `Geo`) are satisfied; otherwise auto-unlatch it.
        val survivingNfcIds = if (customProfiles.isEmpty()) {
            candidateNfcIds
        } else {
            candidateNfcIds.filterTo(linkedSetOf()) { nfcId ->
                customProfiles.any { profile ->
                    profile.enabled &&
                        (
                            profile.activationRules.any { rule ->
                                nfcId in rule.triggerIds &&
                                    rule.triggerIds.all { it == nfcId || it in ambientActiveIds }
                            } ||
                                (profile.activationRules.isEmpty() && nfcId == "trigger-${profile.id}")
                            )
                }
            }
        }

        return ambientActiveIds + survivingNfcIds
    }

    /**
     * Reconciles [nfcLatchStates] against the current [savedTriggers] definitions and [activeTriggerIds],
     * pruning expired or unreferenced latches and updating expiry timestamps if trigger mode/duration changed.
     *
     * When [currentLocation] is `null` (Location Services disabled or permission missing), an
     * already-enforcing [NfcTriggerMode.AUTO_LOCK] latch whose only unsatisfied companion condition
     * is a [ProfileTrigger.Geo] trigger retains `isEnforcingProfile = true` so toggling Location
     * off in Quick Settings cannot unlock Dry Toast Settings to delete or disable the lock.
     */
    fun reconcileNfcLatches(
        savedTriggers: List<SavedTrigger>,
        activeTriggerIds: Set<String>,
        nfcLatchStates: Map<String, NfcLatchState>?,
        nowEpochMillis: Long,
        customProfiles: List<CustomProfile> = emptyList(),
        currentLocation: LocationFix? = null,
    ): Map<String, NfcLatchState> {
        if (nfcLatchStates.isNullOrEmpty()) return emptyMap()
        val triggersById = savedTriggers.associateBy { it.id }
        val result = LinkedHashMap<String, NfcLatchState>()
        for ((triggerId, latch) in nfcLatchStates) {
            val nfcSpec = (triggersById[triggerId]?.trigger as? ProfileTrigger.Nfc)?.nfc ?: continue
            val reconciled = latch.reconcileWith(nfcSpec, nowEpochMillis) ?: continue
            val isCurrentlyActive = triggerId in activeTriggerIds
            if (isCurrentlyActive) {
                result[triggerId] = if (reconciled.isEnforcingProfile) {
                    reconciled
                } else {
                    reconciled.copy(isEnforcingProfile = true)
                }
            } else if (customProfiles.any { profile ->
                    profile.enabled &&
                        (
                            triggerId in profile.referencedTriggerIds ||
                                (profile.activationRules.isEmpty() && triggerId == "trigger-${profile.id}")
                            )
                }
            ) {
                val blockedOnlyByUnknownGeo = currentLocation == null &&
                    hasRuleBlockedOnlyByUnknownGeo(
                        triggerId = triggerId,
                        customProfiles = customProfiles,
                        activeTriggerIds = activeTriggerIds,
                        triggersById = triggersById,
                    )
                if (nfcSpec.mode == NfcTriggerMode.AUTO_LOCK || blockedOnlyByUnknownGeo) {
                    val keepEnforcing = reconciled.isEnforcingProfile && blockedOnlyByUnknownGeo
                    result[triggerId] = if (reconciled.isEnforcingProfile == keepEnforcing) {
                        reconciled
                    } else {
                        reconciled.copy(isEnforcingProfile = keepEnforcing)
                    }
                }
            }
        }
        return result
    }

    private fun hasRuleBlockedOnlyByUnknownGeo(
        triggerId: String,
        customProfiles: List<CustomProfile>,
        activeTriggerIds: Set<String>,
        triggersById: Map<String, SavedTrigger>,
    ): Boolean = customProfiles.any { profile ->
        profile.enabled &&
            profile.activationRules.any { rule ->
                triggerId in rule.triggerIds &&
                    rule.triggerIds.any { otherId ->
                        otherId != triggerId && triggersById[otherId]?.trigger is ProfileTrigger.Geo
                    } &&
                    rule.triggerIds.all { otherId ->
                        otherId == triggerId ||
                            otherId in activeTriggerIds ||
                            triggersById[otherId]?.trigger is ProfileTrigger.Geo
                    }
            }
    }

    /**
     * Processes a physical NFC tag tap for [rawTagUid] at [nowEpochMillis]:
     * - If any matching [ProfileTrigger.Nfc] is currently active, tapping unlatches it OFF without
     *   consuming a daily activation.
     * - If matching [ProfileTrigger.Nfc] triggers are currently OFF, each trigger latches ON only if:
     *   1. At least one enabled profile's single-NFC `AND` rule referencing it has all of its ambient
     *      companion conditions (`Schedule` / `Geo`) currently satisfied ("no early taps"), and
     *   2. For [NfcTriggerMode.TIMED_SESSION] triggers with a configured `maxDailyUses`, the trigger
     *      has remaining activations on [currentLocalDate].
     */
    fun processNfcTagTap(
        rawTagUid: String,
        savedTriggers: List<SavedTrigger>,
        customProfiles: List<CustomProfile>,
        currentDay: DayOfWeek,
        currentTime: TimeOfDay,
        currentLocation: LocationFix? = null,
        previouslyActiveTriggerIds: Set<String> = emptySet(),
        previouslyActiveProfileIds: Set<String> = emptySet(),
        currentNfcLatches: Map<String, NfcLatchState> = emptyMap(),
        nowEpochMillis: Long = 0L,
        currentDailyUsage: Map<String, NfcDailyUsage> = emptyMap(),
        currentLocalDate: String = LocalDayTime.DEFAULT_LOCAL_DATE,
    ): NfcTapResult = processTagScan(
        scannedTag = ScannedTag.Nfc(rawTagUid),
        savedTriggers = savedTriggers,
        customProfiles = customProfiles,
        currentDay = currentDay,
        currentTime = currentTime,
        currentLocation = currentLocation,
        previouslyActiveTriggerIds = previouslyActiveTriggerIds,
        previouslyActiveProfileIds = previouslyActiveProfileIds,
        currentNfcLatches = currentNfcLatches,
        nowEpochMillis = nowEpochMillis,
        currentDailyUsage = currentDailyUsage,
        currentLocalDate = currentLocalDate,
    )

    /**
     * Channel-isolated physical tag scan handler supporting both [ScannedTag.Nfc] and
     * [ScannedTag.Barcode] without allowing cross-channel spoofing.
     */
    fun processTagScan(
        scannedTag: ScannedTag,
        savedTriggers: List<SavedTrigger>,
        customProfiles: List<CustomProfile>,
        currentDay: DayOfWeek,
        currentTime: TimeOfDay,
        currentLocation: LocationFix? = null,
        previouslyActiveTriggerIds: Set<String> = emptySet(),
        previouslyActiveProfileIds: Set<String> = emptySet(),
        currentNfcLatches: Map<String, NfcLatchState> = emptyMap(),
        nowEpochMillis: Long = 0L,
        currentDailyUsage: Map<String, NfcDailyUsage> = emptyMap(),
        currentLocalDate: String = LocalDayTime.DEFAULT_LOCAL_DATE,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): NfcTapResult {
        val matchedTagKeysByTriggerId = LinkedHashMap<String, String>()
        val matchingNfcTriggers = savedTriggers.filter { saved ->
            val nfcSpec = saved.trigger as? ProfileTrigger.Nfc ?: return@filter false
            val matchedKey = nfcSpec.nfc.matchesScannedTag(scannedTag) ?: return@filter false
            matchedTagKeysByTriggerId[saved.id] = matchedKey
            true
        }
        if (matchingNfcTriggers.isEmpty()) {
            return NfcTapResult(
                outcome = NfcTapOutcome.UNRECOGNIZED_TAG,
                updatedLatches = currentNfcLatches,
                updatedDailyUsage = currentDailyUsage,
            )
        }

        // First prune any expired or companion-invalidated latches
        val currentlyActiveIds = evaluateActiveTriggerIds(
            savedTriggers = savedTriggers,
            currentDay = currentDay,
            currentTime = currentTime,
            currentLocation = currentLocation,
            previouslyActiveTriggerIds = previouslyActiveTriggerIds,
            customProfiles = customProfiles,
            previouslyActiveProfileIds = previouslyActiveProfileIds,
            nfcLatchStates = currentNfcLatches,
            nowEpochMillis = nowEpochMillis,
        )
        val validCurrentLatches = reconcileNfcLatches(
            savedTriggers = savedTriggers,
            activeTriggerIds = currentlyActiveIds,
            nfcLatchStates = currentNfcLatches,
            nowEpochMillis = nowEpochMillis,
            customProfiles = customProfiles,
            currentLocation = currentLocation,
        )

        // If any matching tag trigger is currently active or holds an unexpired AUTO_LOCK latch -> toggle it OFF
        val activeMatches = matchingNfcTriggers.filter { it.id in currentlyActiveIds || it.id in validCurrentLatches }
        if (activeMatches.isNotEmpty()) {
            val idsToUnlatch = activeMatches.mapTo(linkedSetOf()) { it.id }
            return NfcTapResult(
                outcome = NfcTapOutcome.UNLATCHED_OFF,
                updatedLatches = validCurrentLatches - idsToUnlatch,
                affectedTriggerIds = idsToUnlatch,
                updatedDailyUsage = currentDailyUsage,
            )
        }

        // Otherwise, matching tag triggers are currently OFF -> check if ambient companion AND conditions
        // in a single-tag rule allow latching
        val ambientActiveIds = savedTriggers.mapNotNullTo(linkedSetOf()) { saved ->
            if (saved.trigger !is ProfileTrigger.Nfc && saved.id in currentlyActiveIds) saved.id else null
        }

        val companionSatisfiedTriggers = matchingNfcTriggers.filter { nfcTrigger ->
            val nfcSpec = (nfcTrigger.trigger as? ProfileTrigger.Nfc)?.nfc ?: return@filter false
            if (!nfcSpec.hasAnyTags) return@filter false
            customProfiles.any { profile ->
                profile.enabled &&
                    profile.activationRules.any { rule ->
                        nfcTrigger.id in rule.triggerIds &&
                            rule.triggerIds.all { it == nfcTrigger.id || it in ambientActiveIds }
                    }
            }
        }

        if (companionSatisfiedTriggers.isEmpty()) {
            return NfcTapResult(
                outcome = NfcTapOutcome.COMPANION_CONDITIONS_NOT_MET,
                updatedLatches = validCurrentLatches,
                updatedDailyUsage = currentDailyUsage,
            )
        }

        val latchableTriggers = companionSatisfiedTriggers.filter { saved ->
            val nfc = (saved.trigger as ProfileTrigger.Nfc).nfc
            nfc.hasRemainingTaps(currentDailyUsage[saved.id], currentLocalDate)
        }

        if (latchableTriggers.isEmpty()) {
            return NfcTapResult(
                outcome = NfcTapOutcome.DAILY_LIMIT_REACHED,
                updatedLatches = validCurrentLatches,
                updatedDailyUsage = currentDailyUsage,
            )
        }

        val nowDayTime = LocalDayTime(currentDay, currentTime, currentLocalDate)
        val newLatches = LinkedHashMap(validCurrentLatches)
        val newDailyUsage = LinkedHashMap(currentDailyUsage)
        val newlyLatchedIds = LinkedHashSet<String>()
        for (saved in latchableTriggers) {
            val nfc = (saved.trigger as ProfileTrigger.Nfc).nfc
            val activeAutoCycle = if (nfc.mode == NfcTriggerMode.AUTO_LOCK) {
                AutoLockCycleEvaluator.findActiveCycle(
                    nfc = nfc,
                    now = nowDayTime,
                    nowEpochMillis = nowEpochMillis,
                    zoneId = zoneId,
                )
            } else {
                null
            }
            val expiresAt = when (nfc.mode) {
                NfcTriggerMode.TOGGLE_ON_TAP -> null
                NfcTriggerMode.TIMED_SESSION -> nowEpochMillis + nfc.durationMinutes * 60_000L
                NfcTriggerMode.AUTO_LOCK ->
                    activeAutoCycle?.cycleEndEpochMillis
                        ?: AutoLockCycleEvaluator.resolveManualTapExpiresAtEpochMillis(
                            nfc = nfc,
                            now = nowDayTime,
                            nowEpochMillis = nowEpochMillis,
                            zoneId = zoneId,
                        )
            }
            val latchedKey = when (scannedTag) {
                is ScannedTag.Nfc -> NfcTagEntry.normalizeUid(scannedTag.rawUid)
                is ScannedTag.Barcode -> matchedTagKeysByTriggerId[saved.id]
            }
            newLatches[saved.id] = NfcLatchState(
                triggerId = saved.id,
                latchedAtEpochMillis = nowEpochMillis,
                expiresAtEpochMillis = expiresAt,
                latchedByTagUid = latchedKey,
                cycleAnchorEpochMillis = activeAutoCycle?.cycleAnchorEpochMillis,
                autoLockCycleKey = activeAutoCycle?.cycleKey,
            )
            if (nfc.mode == NfcTriggerMode.TIMED_SESSION) {
                newDailyUsage[saved.id] = nfc.markTapUsed(currentDailyUsage[saved.id], currentLocalDate)
            }
            newlyLatchedIds.add(saved.id)
        }

        return NfcTapResult(
            outcome = NfcTapOutcome.LATCHED_ON,
            updatedLatches = newLatches,
            affectedTriggerIds = newlyLatchedIds,
            updatedDailyUsage = newDailyUsage,
        )
    }

    /**
     * Filters and returns active custom profiles sorted in priority order (0 = highest priority).
     */
    fun getActiveProfiles(
        customProfiles: List<CustomProfile>,
        currentDay: DayOfWeek,
        currentTime: TimeOfDay,
        currentLocation: LocationFix? = null,
        previouslyActiveProfileIds: Set<String> = emptySet(),
        savedTriggers: List<SavedTrigger> = emptyList(),
        previouslyActiveTriggerIds: Set<String> = emptySet(),
        nfcLatchStates: Map<String, NfcLatchState>? = null,
        nowEpochMillis: Long = 0L,
    ): List<CustomProfile> {
        val activeTriggerIds = evaluateActiveTriggerIds(
            savedTriggers = savedTriggers,
            currentDay = currentDay,
            currentTime = currentTime,
            currentLocation = currentLocation,
            previouslyActiveTriggerIds = previouslyActiveTriggerIds,
            customProfiles = customProfiles,
            previouslyActiveProfileIds = previouslyActiveProfileIds,
            nfcLatchStates = nfcLatchStates,
            nowEpochMillis = nowEpochMillis,
        )
        return customProfiles
            .filter {
                it.isActive(
                    currentDay = currentDay,
                    currentTime = currentTime,
                    currentLocation = currentLocation,
                    wasPreviouslyActive = it.id in previouslyActiveProfileIds,
                    activeTriggerIds = activeTriggerIds,
                )
            }
            .sortedBy { it.priority }
    }

    /**
     * Resolves the effective [AppAccessState] for [component] against active profiles and base configuration.
     */
    fun resolveAppAccess(
        component: ComponentKey,
        baseProfile: BaseProfileSettings,
        customProfiles: List<CustomProfile>,
        currentDay: DayOfWeek,
        currentTime: TimeOfDay,
        isDefaultDialer: Boolean,
        currentLocation: LocationFix? = null,
        previouslyActiveProfileIds: Set<String> = emptySet(),
        savedTriggers: List<SavedTrigger> = emptyList(),
        previouslyActiveTriggerIds: Set<String> = emptySet(),
        nfcLatchStates: Map<String, NfcLatchState>? = null,
        nowEpochMillis: Long = 0L,
        random: Random = Random.Default,
        isBreakGlassActive: Boolean = false,
    ): AppAccessState {
        // Prime Invariant 2 (Universal Dialer Safety Invariant) & active Break-Glass emergency pass
        if (isDefaultDialer || isBreakGlassActive) {
            return AppAccessState.Direct
        }

        val activeProfiles = getActiveProfiles(
            customProfiles = customProfiles,
            currentDay = currentDay,
            currentTime = currentTime,
            currentLocation = currentLocation,
            previouslyActiveProfileIds = previouslyActiveProfileIds,
            savedTriggers = savedTriggers,
            previouslyActiveTriggerIds = previouslyActiveTriggerIds,
            nfcLatchStates = nfcLatchStates,
            nowEpochMillis = nowEpochMillis,
        )

        return resolveWithActiveProfiles(
            component = component,
            baseProfile = baseProfile,
            activeProfiles = activeProfiles,
            isDefaultDialer = false,
            random = random,
        )
    }

    /**
     * Returns `true` if [rawTagUid] matches the registered [registeredBreakGlassUid] after canonical
     * UID normalization.
     */
    fun matchesBreakGlassTag(rawTagUid: String, registeredBreakGlassUid: String?): Boolean {
        val registered = registeredBreakGlassUid?.let(NfcTagEntry::normalizeUid)?.takeIf { it.isNotBlank() }
            ?: return false
        val tapped = NfcTagEntry.normalizeUid(rawTagUid)
        return tapped.isNotBlank() && tapped == registered
    }

    /**
     * Channel-isolated Break-Glass check: [ScannedTag.Nfc] only matches [registeredBreakGlassUid]
     * and [ScannedTag.Barcode] only matches [registeredBreakGlassBarcode].
     */
    fun matchesBreakGlassTag(
        scannedTag: ScannedTag,
        registeredBreakGlassUid: String?,
        registeredBreakGlassBarcode: RegisteredTag.Barcode?,
    ): Boolean = when (scannedTag) {
        is ScannedTag.Nfc -> matchesBreakGlassTag(scannedTag.rawUid, registeredBreakGlassUid)
        is ScannedTag.Barcode ->
            registeredBreakGlassBarcode != null &&
                BarcodeTagHasher.matches(registeredBreakGlassBarcode, scannedTag)
    }

    /**
     * Computes the complete [ResolvedWorkingSet] (active custom profiles, active trigger IDs, and
     * merged effective [Profile] across all configured components in [baseProfile] and [customProfiles]).
     */
    fun resolveWorkingSet(
        baseProfile: BaseProfileSettings,
        customProfiles: List<CustomProfile>,
        currentDay: DayOfWeek,
        currentTime: TimeOfDay,
        defaultDialerPackage: String,
        additionalComponents: Collection<ComponentKey> = emptyList(),
        currentLocation: LocationFix? = null,
        previouslyActiveProfileIds: Set<String> = emptySet(),
        savedTriggers: List<SavedTrigger> = emptyList(),
        previouslyActiveTriggerIds: Set<String> = emptySet(),
        nfcLatchStates: Map<String, NfcLatchState>? = null,
        nowEpochMillis: Long = 0L,
        random: Random = Random.Default,
        isBreakGlassActive: Boolean = false,
    ): ResolvedWorkingSet {
        val activeTriggerIds = evaluateActiveTriggerIds(
            savedTriggers = savedTriggers,
            currentDay = currentDay,
            currentTime = currentTime,
            currentLocation = currentLocation,
            previouslyActiveTriggerIds = previouslyActiveTriggerIds,
            customProfiles = customProfiles,
            previouslyActiveProfileIds = previouslyActiveProfileIds,
            nfcLatchStates = nfcLatchStates,
            nowEpochMillis = nowEpochMillis,
        )
        val activeNfcLatches = reconcileNfcLatches(
            savedTriggers = savedTriggers,
            activeTriggerIds = activeTriggerIds,
            nfcLatchStates = nfcLatchStates,
            nowEpochMillis = nowEpochMillis,
            customProfiles = customProfiles,
            currentLocation = currentLocation,
        )

        if (isBreakGlassActive) {
            return ResolvedWorkingSet(
                activeProfiles = emptyList(),
                effectiveProfile = Profile(
                    id = "break-glass",
                    name = "Break-Glass",
                    defaultAccess = AppAccessState.Direct,
                    appRules = emptyMap(),
                ),
                activeTriggerIds = activeTriggerIds,
                activeNfcLatches = activeNfcLatches,
            )
        }

        val activeProfiles = customProfiles
            .filter {
                it.isActive(
                    currentDay = currentDay,
                    currentTime = currentTime,
                    currentLocation = currentLocation,
                    wasPreviouslyActive = it.id in previouslyActiveProfileIds,
                    activeTriggerIds = activeTriggerIds,
                )
            }
            .sortedBy { it.priority }

        val candidateComponents = buildSet {
            addAll(baseProfile.appAssignments.keys)
            for (profile in activeProfiles) {
                addAll(profile.appAssignments.keys)
            }
            addAll(additionalComponents)
        }

        val appRules = candidateComponents.associateWith { comp ->
            resolveWithActiveProfiles(
                component = comp,
                baseProfile = baseProfile,
                activeProfiles = activeProfiles,
                isDefaultDialer = comp.packageName.equals(defaultDialerPackage, ignoreCase = true),
                random = random,
            )
        }

        val topProfile = activeProfiles.firstOrNull()
        val effectiveDefaultAccess = resolveDefaultAccess(
            activeProfiles = activeProfiles,
            baseProfile = baseProfile,
            random = random,
        )
        val effectiveProfile = Profile(
            id = topProfile?.id ?: "base",
            name = topProfile?.name ?: "Base",
            defaultAccess = effectiveDefaultAccess,
            appRules = appRules,
        )

        return ResolvedWorkingSet(
            activeProfiles = activeProfiles,
            effectiveProfile = effectiveProfile,
            activeTriggerIds = activeTriggerIds,
            activeNfcLatches = activeNfcLatches,
        )
    }

    private fun resolveDefaultAccess(
        activeProfiles: List<CustomProfile>,
        baseProfile: BaseProfileSettings,
        random: Random,
    ): AppAccessState {
        for (profile in activeProfiles) {
            when (profile.defaultRule) {
                ProfileDefaultRule.FALLTHROUGH -> Unit
                ProfileDefaultRule.ALLOW_ALL -> return AppAccessState.Direct
                ProfileDefaultRule.BLOCK_ALL -> return AppAccessState.Blocked
                ProfileDefaultRule.GUARD_ALL -> {
                    val frictionChoice = profile.frictionOverride ?: baseProfile.defaultFriction
                    return AppAccessState.Guarded(frictionChoice.resolvePolicy(random))
                }
            }
        }
        return AppAccessState.Direct
    }

    private fun resolveWithActiveProfiles(
        component: ComponentKey,
        baseProfile: BaseProfileSettings,
        activeProfiles: List<CustomProfile>,
        isDefaultDialer: Boolean,
        random: Random,
    ): AppAccessState {
        if (isDefaultDialer) {
            return AppAccessState.Direct
        }

        for (profile in activeProfiles) {
            val assignment = profile.appAssignments[component]
                ?: profile.appAssignments.resolveSiblingPackageAssignment(component)

            if (assignment != null) {
                return when (assignment) {
                    is AppAssignment.Standard -> AppAccessState.Direct
                    is AppAssignment.Blocked -> AppAccessState.Blocked
                    is AppAssignment.Guarded -> {
                        val frictionChoice = assignment.frictionOverride
                            ?: profile.frictionOverride
                            ?: baseProfile.defaultFriction
                        AppAccessState.Guarded(frictionChoice.resolvePolicy(random))
                    }
                }
            }

            when (profile.defaultRule) {
                ProfileDefaultRule.FALLTHROUGH -> Unit
                ProfileDefaultRule.ALLOW_ALL -> return AppAccessState.Direct
                ProfileDefaultRule.BLOCK_ALL -> return AppAccessState.Blocked
                ProfileDefaultRule.GUARD_ALL -> {
                    val frictionChoice = profile.frictionOverride ?: baseProfile.defaultFriction
                    return AppAccessState.Guarded(frictionChoice.resolvePolicy(random))
                }
            }
        }

        return baseProfile.resolveAccess(component, isDefaultDialer = false, random = random)
    }
}
