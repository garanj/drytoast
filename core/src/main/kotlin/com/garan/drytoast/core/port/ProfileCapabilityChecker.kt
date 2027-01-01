package com.garan.drytoast.core.port

import com.garan.drytoast.core.model.CustomProfile
import com.garan.drytoast.core.model.ProfileCapability
import com.garan.drytoast.core.model.ProfileCapabilityIssue
import com.garan.drytoast.core.model.SavedTrigger

/**
 * Port for checking whether a required [ProfileCapability] is currently granted/enabled on the host OS.
 */
fun interface ProfileCapabilityChecker {
    fun isCapabilityGranted(capability: ProfileCapability): Boolean

    /**
     * Evaluates all enabled [profiles] in priority order and returns a [ProfileCapabilityIssue]
     * for each enabled profile that is missing one or more required capabilities.
     */
    fun findCapabilityIssues(
        profiles: List<CustomProfile>,
        savedTriggers: List<SavedTrigger> = emptyList(),
    ): List<ProfileCapabilityIssue> {
        val savedTriggersById = savedTriggers.associateBy { it.id }
        val grantedCapabilities = ProfileCapability.entries
            .filterTo(linkedSetOf()) { isCapabilityGranted(it) }
        return profiles
            .filter { it.enabled }
            .sortedBy { it.priority }
            .mapNotNull { profile ->
                val missing = profile.missingCapabilities(savedTriggersById, grantedCapabilities)
                if (missing.isEmpty()) null else ProfileCapabilityIssue(profile, missing)
            }
    }
}
