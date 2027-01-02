package com.garan.drytoast.core.model

import kotlin.random.Random

/**
 * Base app configuration defining default friction, quick action slots, and app assignments.
 *
 * @property defaultFriction The default friction policy applied to guarded apps without an explicit override.
 * @property appAssignments Explicit per-app assignments (`Blocked`, `Guarded`, or `Standard`).
 * @property quickActions Pinned applications (component key and display label) displayed on the home surface (up to 7 items).
 */
data class BaseProfileSettings(
    val defaultFriction: FrictionChoice = FrictionChoice.CARET_TRACING,
    val appAssignments: Map<ComponentKey, AppAssignment> = emptyMap(),
    val quickActions: List<InstalledApp> = emptyList(),
    val appRestrictions: Map<String, Map<String, RestrictionValue>> = emptyMap(),
) {
    init {
        require(quickActions.size <= MAX_QUICK_ACTIONS) {
            "Quick actions cannot exceed $MAX_QUICK_ACTIONS slots, had ${quickActions.size}"
        }
        require(quickActions.map { it.quickActionKey }.distinct().size == quickActions.size) {
            "Quick actions cannot contain duplicates: $quickActions"
        }
    }

    /**
     * Resolves the effective [AppAccessState] for a given [component].
     *
     * Invariant: The system default dialer (`isDefaultDialer = true`) is permanently and
     * unconditionally evaluated as [AppAccessState.Direct].
     */
    fun resolveAccess(
        component: ComponentKey,
        isDefaultDialer: Boolean,
        random: Random = Random.Default,
    ): AppAccessState {
        if (isDefaultDialer) {
            return AppAccessState.Direct
        }
        val assignment = appAssignments[component]
            ?: appAssignments.resolveSiblingPackageAssignment(component)
            ?: AppAssignment.Standard

        return when (assignment) {
            is AppAssignment.Standard -> AppAccessState.Direct
            is AppAssignment.Blocked -> AppAccessState.Blocked
            is AppAssignment.Guarded -> {
                val choice = assignment.frictionOverride ?: defaultFriction
                AppAccessState.Guarded(choice.resolvePolicy(random))
            }
        }
    }

    /**
     * Returns an updated [BaseProfileSettings] with the quick action matching [quickActionKey]
     * shifted by [offset] slots (clamped to valid list bounds), or `this` unchanged if
     * [quickActionKey] is absent or already at the requested boundary.
     */
    fun withQuickActionMoved(quickActionKey: String, offset: Int): BaseProfileSettings {
        if (offset == 0 || quickActions.size <= 1) return this
        val currentIndex = quickActions.indexOfFirst { it.quickActionKey == quickActionKey }
        if (currentIndex < 0) return this
        val targetIndex = (currentIndex + offset).coerceIn(0, quickActions.lastIndex)
        if (targetIndex == currentIndex) return this
        val updated = quickActions.toMutableList().apply {
            val item = removeAt(currentIndex)
            add(targetIndex, item)
        }
        return copy(quickActions = updated)
    }

    companion object {
        const val MAX_QUICK_ACTIONS = 7
    }
}

/**
 * Deterministically resolves an unassigned sibling activity/alias of `(component.packageName, component.userSerial)`
 * using strict precedence (`Blocked > Guarded > Standard`) rather than map iteration order.
 */
internal fun Map<ComponentKey, AppAssignment>.resolveSiblingPackageAssignment(component: ComponentKey): AppAssignment? {
    var best: AppAssignment? = null
    for ((key, value) in this) {
        if (key.packageName == component.packageName && key.userSerial == component.userSerial) {
            when (value) {
                is AppAssignment.Blocked -> return value
                is AppAssignment.Guarded -> if (best !is AppAssignment.Guarded) best = value
                is AppAssignment.Standard -> if (best == null) best = value
            }
        }
    }
    return best
}
