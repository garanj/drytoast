package com.garan.drytoast.core.model

/**
 * Fallback behavior applied by a [CustomProfile] to apps that do not have an explicit
 * [CustomProfile.appAssignments] entry in that profile.
 */
enum class ProfileDefaultRule {
    /** Unspecified apps fall through to lower-priority active profiles or the base profile. */
    FALLTHROUGH,

    /** Unspecified apps are allowed, overriding lower-priority profiles and the base profile. */
    ALLOW_ALL,

    /** Unspecified apps are guarded using the profile's friction override or base default friction. */
    GUARD_ALL,

    /** Unspecified apps are blocked (permanent default dialer allowlist still applies). */
    BLOCK_ALL,
}

/**
 * A user-defined behavioral profile overriding base app access rules when triggered.
 *
 * @property id Stable unique identifier for this profile.
 * @property name User-facing display name (e.g. "Deep Work", "Bedtime").
 * @property enabled Whether this profile is active for trigger evaluation.
 * @property priority User-ordered priority ranking (0 = highest priority). Evaluated top-to-bottom.
 * @property trigger Optional legacy inline trigger fallback when [activationRules] is not populated.
 * @property activationRules Disjunction (`OR` list) of [TriggerRule] conjunctions (`AND` groups) of [SavedTrigger] IDs.
 * @property appAssignments Explicit app overrides (`Standard`/Allow, `Guarded`, `Blocked`). Apps omitted here use [defaultRule].
 * @property defaultRule Fallback behavior for apps omitted from [appAssignments]. Defaults to [ProfileDefaultRule.FALLTHROUGH].
 * @property frictionOverride Optional profile-wide friction override for guarded apps in this profile.
 * @property colorIndex Index into the profile color palette assigned when the profile is created.
 * @property themeTintOverride Optional subtle [ThemeTint] override applied across the app while this profile is active.
 */
data class CustomProfile(
    val id: String,
    val name: String,
    val enabled: Boolean = true,
    val priority: Int = 0,
    val trigger: ProfileTrigger? = ProfileTrigger.Schedule(),
    val activationRules: List<TriggerRule> = emptyList(),
    val appAssignments: Map<ComponentKey, AppAssignment> = emptyMap(),
    val appRestrictions: Map<String, Map<String, RestrictionOverride>> = emptyMap(),
    val defaultRule: ProfileDefaultRule = ProfileDefaultRule.FALLTHROUGH,
    val frictionOverride: FrictionChoice? = null,
    val colorIndex: Int = 0,
    val themeTintOverride: ThemeTint? = null,
) {
    init {
        require(id.isNotBlank()) { "Profile id must not be blank" }
        require(name.isNotBlank()) { "Profile name must not be blank" }
        require(priority >= 0) { "Profile priority must be non-negative, was $priority" }
    }

    /**
     * Single uppercase starting letter of [name] for compact square status indicators.
     */
    val initialLetter: String
        get() = name.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "P"

    /**
     * Ordered set of all [SavedTrigger] IDs referenced across [activationRules], cached once per instance.
     */
    val referencedTriggerIds: Set<String> =
        activationRules.flatMapTo(linkedSetOf()) { it.triggerIds }

    /**
     * Resolves all [ProfileTrigger] instances attached to this profile via [activationRules]
     * (looking up IDs in [savedTriggersById]), falling back to legacy inline [trigger] only when
     * [activationRules] is empty and [trigger] is non-null.
     */
    fun resolvedTriggers(savedTriggersById: Map<String, SavedTrigger> = emptyMap()): List<ProfileTrigger> {
        if (activationRules.isNotEmpty()) {
            return referencedTriggerIds.mapNotNull { savedTriggersById[it]?.trigger }
        }
        return listOfNotNull(trigger)
    }

    /**
     * OS permissions or hardware capabilities required by this profile's inline [trigger]
     * when [activationRules] is empty.
     */
    val requiredCapabilities: Set<ProfileCapability>
        get() = if (activationRules.isNotEmpty()) emptySet() else trigger?.requiredCapabilities ?: emptySet()

    /**
     * OS permissions or hardware capabilities required across all [activationRules] (or legacy [trigger]).
     */
    fun requiredCapabilities(savedTriggersById: Map<String, SavedTrigger>): Set<ProfileCapability> =
        resolvedTriggers(savedTriggersById).flatMapTo(linkedSetOf()) { it.requiredCapabilities }

    /**
     * Evaluates missing [ProfileCapability] items across all [activationRules] (or legacy [trigger]),
     * preserving `(NFC || CAMERA)` disjunction semantics for mixed NFC + QR/barcode triggers.
     */
    fun missingCapabilities(
        savedTriggersById: Map<String, SavedTrigger>,
        availableCapabilities: Set<ProfileCapability>,
    ): Set<ProfileCapability> = resolvedTriggers(savedTriggersById).flatMapTo(linkedSetOf()) {
        it.missingCapabilities(availableCapabilities)
    }

    /**
     * Determines whether this profile is currently active based on its enabled state and trigger rules.
     *
     * - When [activationRules] is non-empty, evaluates as `OR` of `AND`s against [activeTriggerIds].
     * - When [activationRules] is empty and [trigger] is `null` (an unassigned profile), returns `false`.
     * - When [activationRules] is empty and [trigger] is non-null (legacy inline trigger), delegates to [trigger].
     */
    fun isActive(
        currentDay: DayOfWeek,
        currentTime: TimeOfDay,
        currentLocation: LocationFix? = null,
        wasPreviouslyActive: Boolean = false,
        activeTriggerIds: Set<String>? = null,
    ): Boolean {
        if (!enabled) return false
        if (activationRules.isNotEmpty()) {
            val activeIds = activeTriggerIds ?: return false
            return activationRules.any { rule -> rule.isActive(activeIds) }
        }
        return trigger?.isActive(currentDay, currentTime, currentLocation, wasPreviouslyActive) ?: false
    }

    /**
     * Removes [deletedTriggerId] from all [activationRules], dropping any rule that becomes empty.
     * If all rules are removed as a result, automatically sets [enabled] to `false` and clears [trigger]
     * so a profile left with zero triggers is never active.
     */
    fun withoutTrigger(deletedTriggerId: String): CustomProfile {
        if (deletedTriggerId !in referencedTriggerIds) return this
        val updatedRules = activationRules.mapNotNull { rule ->
            val remaining = rule.triggerIds.filterNot { it == deletedTriggerId }
            if (remaining.isEmpty()) null else TriggerRule(remaining)
        }
        return if (updatedRules.isEmpty()) {
            copy(
                enabled = false,
                trigger = null,
                activationRules = emptyList(),
            )
        } else {
            copy(
                trigger = null,
                activationRules = updatedRules,
            )
        }
    }

    companion object {
        const val PALETTE_SIZE = 6

        /**
         * Selects the next available palette index not currently used by [existingProfiles],
         * cycling deterministically when all palette slots are in use.
         */
        fun nextColorIndex(existingProfiles: List<CustomProfile>): Int {
            val usedIndices = existingProfiles.map {
                ((it.colorIndex % PALETTE_SIZE) + PALETTE_SIZE) % PALETTE_SIZE
            }.toSet()
            return (0 until PALETTE_SIZE).firstOrNull { it !in usedIndices }
                ?: (existingProfiles.size % PALETTE_SIZE)
        }
    }
}
