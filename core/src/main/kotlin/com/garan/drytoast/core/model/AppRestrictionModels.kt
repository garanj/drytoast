package com.garan.drytoast.core.model

/**
 * A reusable, user-named list of URL/domain patterns (e.g. "Social Media", "News") that can be
 * attached to `URLBlocklist` or `URLAllowlist` restrictions in Base defaults or any CustomProfile.
 */
data class SavedUrlList(val id: String, val name: String, val entries: List<String> = emptyList())

/**
 * Supported Android Managed Configuration (`RestrictionEntry`) types in v1.
 * `BUNDLE`, `BUNDLE_ARRAY`, and `HIDDEN` are intentionally omitted.
 */
enum class AppRestrictionType {
    BOOLEAN,
    INTEGER,
    STRING,
    CHOICE,
    MULTI_SELECT,
}

/**
 * Pure-Kotlin representation of an app-declared Managed Configuration entry read via
 * [com.garan.drytoast.core.port.AppRestrictionSchemaSource].
 */
data class AppRestrictionDefinition(
    val key: String,
    val type: AppRestrictionType,
    val title: String,
    val description: String = "",
    val choiceEntries: List<String> = emptyList(),
    val choiceValues: List<String> = emptyList(),
)

/**
 * Typed restriction value persisted in configuration.
 *
 * The declared type is stored alongside the value so headless reconciliation can push exact
 * Android `Bundle` wire types without loading app restriction schemas from `PackageManager`.
 */
sealed interface RestrictionValue {
    data class Bool(val value: Boolean) : RestrictionValue
    data class IntVal(val value: Int) : RestrictionValue
    data class Str(val value: String) : RestrictionValue
    data class Choice(val value: String) : RestrictionValue
    data class StrList(val values: List<String>) : RestrictionValue

    /**
     * References one or more [SavedUrlList]s by ID for `URLBlocklist` / `URLAllowlist`.
     * [blockAll] is valid only on `URLBlocklist` and injects `"*"` into the resolved list.
     */
    data class UrlListRefs(val listIds: List<String> = emptyList(), val blockAll: Boolean = false) : RestrictionValue
}

/**
 * Per-profile override for a single restriction key.
 * Omitting a key from a profile's map means `Inherit` (fall through to lower profiles / Base).
 */
sealed interface RestrictionOverride {
    data class Set(val value: RestrictionValue) : RestrictionOverride
    data object Clear : RestrictionOverride
}

/**
 * Wire-ready resolved value produced by [com.garan.drytoast.core.restrictions.AppRestrictionResolver]
 * for direct mapping into an Android `Bundle` by the DPC adapter.
 */
sealed interface ResolvedRestrictionValue {
    data class Bool(val value: Boolean) : ResolvedRestrictionValue
    data class IntVal(val value: Int) : ResolvedRestrictionValue
    data class Str(val value: String) : ResolvedRestrictionValue
    data class StrArray(val values: List<String>) : ResolvedRestrictionValue
}
