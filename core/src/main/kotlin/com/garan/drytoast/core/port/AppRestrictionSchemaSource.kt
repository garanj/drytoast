package com.garan.drytoast.core.port

import com.garan.drytoast.core.model.AppRestrictionDefinition

/**
 * Lightweight summary of an installed app that declares at least one supported Managed Configuration.
 */
data class ManagedAppSchemaSummary(val packageName: String, val label: String, val restrictionCount: Int)

/**
 * Outbound port for enumerating app-declared Android Managed Configurations (`APP_RESTRICTIONS`).
 *
 * Implementations MUST only be invoked on-demand inside the Managed Apps / Restriction Editor UI
 * ViewModels — never on Home, Onboarding, or headless background reconciliation.
 */
interface AppRestrictionSchemaSource {
    suspend fun getManagedApps(): List<ManagedAppSchemaSummary> = emptyList()
    suspend fun getRestrictionsForPackage(packageName: String): List<AppRestrictionDefinition> = emptyList()
}

object NoOpAppRestrictionSchemaSource : AppRestrictionSchemaSource
