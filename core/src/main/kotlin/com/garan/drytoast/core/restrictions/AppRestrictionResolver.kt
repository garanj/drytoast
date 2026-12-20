package com.garan.drytoast.core.restrictions

import com.garan.drytoast.core.model.ProfileDefaultRule
import com.garan.drytoast.core.model.ResolvedRestrictionValue
import com.garan.drytoast.core.model.RestrictionOverride
import com.garan.drytoast.core.model.RestrictionValue
import com.garan.drytoast.core.model.SavedUrlList
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/**
 * Input slice representing a single active [com.garan.drytoast.core.model.CustomProfile]'s
 * restriction overrides and default rule, ordered highest-priority first.
 */
data class ActiveProfileRestrictions(
    val profileId: String,
    val defaultRule: ProfileDefaultRule,
    val appRestrictions: Map<String, Map<String, RestrictionOverride>>,
)

/**
 * Overflow warning emitted when the de-duplicated union of attached [SavedUrlList]s for a
 * `(packageName, restrictionKey)` pair exceeds [AppRestrictionLimits.CHROMIUM_EFFECTIVE_URL_LIMIT].
 */
data class UrlUnionOverflow(val packageName: String, val restrictionKey: String, val overflowCount: Int)

/**
 * Deterministic result of [AppRestrictionResolver.resolve].
 *
 * @property byPackage Wire-ready restrictions grouped by `packageName -> (restrictionKey -> value)`.
 *   Packages with zero effective keys are omitted so the DPC adapter pushes an empty `Bundle()`
 *   to any previously managed package not present in this map.
 * @property urlOverflows Warnings for any effective URL list truncated at Chromium's 1,000-entry cap.
 */
data class ResolvedAppRestrictions(
    val byPackage: Map<String, Map<String, ResolvedRestrictionValue>>,
    val urlOverflows: List<UrlUnionOverflow> = emptyList(),
)

/**
 * Pure, deterministic resolver for Managed App Restrictions.
 *
 * Enforces all locked product decisions from #299:
 * - **Break-Glass:** When [breakGlassActive] is `true`, returns empty restrictions (never falls back to Base).
 * - **D1 (Coupled URL pair):** `{URLBlocklist, URLAllowlist}` resolve as one unit — the topmost layer
 *   that defines either key (explicit `Set`/`Clear` or via `ALLOW_ALL`) supplies both keys.
 * - **D2 (`ALLOW_ALL`):** A profile with [ProfileDefaultRule.ALLOW_ALL] acts as `Clear` for every
 *   restriction key it does not explicitly set (`BLOCK_ALL` and `GUARD_ALL` do not alter restrictions).
 * - **D4 (Denylists):** Enforces [AppRestrictionDenylist] for packages, keys, and `chrome://` URL entries.
 * - **Chromium 1,000-entry union cap:** De-duplicates attached [SavedUrlList]s, preserves `"*"` when
 *   `blockAll = true`, sorts deterministically, truncates to 1,000 entries, and serializes to a JSON array string.
 */
object AppRestrictionResolver {

    private val compactJson = Json { encodeDefaults = false }
    private val stringListSerializer = ListSerializer(String.serializer())

    fun resolve(
        baseRestrictions: Map<String, Map<String, RestrictionValue>>,
        activeProfiles: List<ActiveProfileRestrictions>,
        savedUrlLists: List<SavedUrlList>,
        breakGlassActive: Boolean,
        selfPackageName: String = "com.garan.drytoast",
        dialerPackageName: String = "",
        dynamicProtectedPackages: Set<String> = emptySet(),
    ): ResolvedAppRestrictions {
        if (breakGlassActive) {
            return ResolvedAppRestrictions(byPackage = emptyMap(), urlOverflows = emptyList())
        }

        val urlListsById = savedUrlLists.associateBy { it.id }
        val candidatePackages = linkedSetOf<String>()
        candidatePackages.addAll(baseRestrictions.keys)
        for (profile in activeProfiles) {
            candidatePackages.addAll(profile.appRestrictions.keys)
        }

        val resolvedByPackage = LinkedHashMap<String, Map<String, ResolvedRestrictionValue>>()
        val overflows = mutableListOf<UrlUnionOverflow>()

        for (pkg in candidatePackages.sorted()) {
            if (!AppRestrictionDenylist.isPackageAllowed(
                    packageName = pkg,
                    selfPackageName = selfPackageName,
                    dialerPackageName = dialerPackageName,
                    dynamicProtectedPackages = dynamicProtectedPackages,
                )
            ) {
                continue
            }

            val basePkgMap = baseRestrictions[pkg].orEmpty()
            val candidateKeys = linkedSetOf<String>()
            candidateKeys.addAll(basePkgMap.keys)
            for (profile in activeProfiles) {
                candidateKeys.addAll(profile.appRestrictions[pkg].orEmpty().keys)
            }

            val resolvedPkgMap = LinkedHashMap<String, ResolvedRestrictionValue>()

            // 1. Resolve coupled {URLBlocklist, URLAllowlist} pair (D1 + D2)
            val hasAnyUrlKey = candidateKeys.any { it in AppRestrictionDenylist.COUPLED_URL_KEYS }
            if (hasAnyUrlKey) {
                val (blockVal, allowVal) = resolveCoupledUrlPair(
                    pkg = pkg,
                    basePkgMap = basePkgMap,
                    activeProfiles = activeProfiles,
                )
                resolveRestrictionValue(
                    pkg = pkg,
                    key = AppRestrictionDenylist.URL_BLOCKLIST_KEY,
                    value = blockVal,
                    urlListsById = urlListsById,
                    overflows = overflows,
                )?.let { resolvedPkgMap[AppRestrictionDenylist.URL_BLOCKLIST_KEY] = it }
                resolveRestrictionValue(
                    pkg = pkg,
                    key = AppRestrictionDenylist.URL_ALLOWLIST_KEY,
                    value = allowVal,
                    urlListsById = urlListsById,
                    overflows = overflows,
                )?.let { resolvedPkgMap[AppRestrictionDenylist.URL_ALLOWLIST_KEY] = it }
            }

            // 2. Resolve all non-URL keys independently via top-wins + ALLOW_ALL (D2)
            for (key in candidateKeys.sorted()) {
                if (key in AppRestrictionDenylist.COUPLED_URL_KEYS) continue
                if (!AppRestrictionDenylist.isKeyAllowed(key)) continue

                val winningValue = resolveSingleKey(
                    pkg = pkg,
                    key = key,
                    basePkgMap = basePkgMap,
                    activeProfiles = activeProfiles,
                )
                resolveRestrictionValue(
                    pkg = pkg,
                    key = key,
                    value = winningValue,
                    urlListsById = urlListsById,
                    overflows = overflows,
                )?.let { resolvedPkgMap[key] = it }
            }

            if (resolvedPkgMap.isNotEmpty()) {
                resolvedByPackage[pkg] = resolvedPkgMap
            }
        }

        return ResolvedAppRestrictions(byPackage = resolvedByPackage, urlOverflows = overflows)
    }

    /**
     * D5 helper: removes [urlListId] from all [RestrictionValue.UrlListRefs] in a Base defaults map.
     * When `listIds` becomes empty and `blockAll == false`, removes the key (reverts to Not set).
     */
    fun removeUrlListFromBase(
        baseRestrictions: Map<String, Map<String, RestrictionValue>>,
        urlListId: String,
    ): Map<String, Map<String, RestrictionValue>> {
        val result = LinkedHashMap<String, Map<String, RestrictionValue>>()
        for ((pkg, keys) in baseRestrictions) {
            val updatedKeys = LinkedHashMap<String, RestrictionValue>()
            for ((key, value) in keys) {
                if (value is RestrictionValue.UrlListRefs) {
                    val remaining = value.listIds.filterNot { it == urlListId }
                    if (remaining.isNotEmpty() || value.blockAll) {
                        updatedKeys[key] = value.copy(listIds = remaining)
                    }
                } else {
                    updatedKeys[key] = value
                }
            }
            if (updatedKeys.isNotEmpty()) {
                result[pkg] = updatedKeys
            }
        }
        return result
    }

    /**
     * D5 helper: removes [urlListId] from all [RestrictionOverride.Set] entries in a CustomProfile map.
     * When `listIds` becomes empty and `blockAll == false`, removes the key (reverts to Inherit rather
     * than `Clear` so deleting a list never fails open by suppressing Base defaults).
     */
    fun removeUrlListFromProfile(
        profileRestrictions: Map<String, Map<String, RestrictionOverride>>,
        urlListId: String,
    ): Map<String, Map<String, RestrictionOverride>> {
        val result = LinkedHashMap<String, Map<String, RestrictionOverride>>()
        for ((pkg, keys) in profileRestrictions) {
            val updatedKeys = LinkedHashMap<String, RestrictionOverride>()
            var blocklistEmptied = false
            for ((key, override) in keys) {
                val value = (override as? RestrictionOverride.Set)?.value
                if (value is RestrictionValue.UrlListRefs) {
                    val remaining = value.listIds.filterNot { it == urlListId }
                    if (remaining.isNotEmpty() || value.blockAll) {
                        updatedKeys[key] = RestrictionOverride.Set(value.copy(listIds = remaining))
                    } else if (key == AppRestrictionDenylist.URL_BLOCKLIST_KEY) {
                        blocklistEmptied = true
                    }
                } else {
                    updatedKeys[key] = override
                }
            }
            // D5 + D1 fail-safe: if deleting this list emptied URLBlocklist (!blockAll), drop any
            // remaining coupled URLAllowlist on the same profile so the whole URL pair reverts to
            // Inherit rather than claiming pair ownership and suppressing Base's URLBlocklist.
            if (blocklistEmptied &&
                AppRestrictionDenylist.URL_BLOCKLIST_KEY !in updatedKeys &&
                AppRestrictionDenylist.URL_ALLOWLIST_KEY in updatedKeys
            ) {
                updatedKeys.remove(AppRestrictionDenylist.URL_ALLOWLIST_KEY)
            }
            if (updatedKeys.isNotEmpty()) {
                result[pkg] = updatedKeys
            }
        }
        return result
    }

    private fun resolveCoupledUrlPair(
        pkg: String,
        basePkgMap: Map<String, RestrictionValue>,
        activeProfiles: List<ActiveProfileRestrictions>,
    ): Pair<RestrictionValue?, RestrictionValue?> {
        for (profile in activeProfiles) {
            val pkgOverrides = profile.appRestrictions[pkg].orEmpty()
            val blockOverride = pkgOverrides[AppRestrictionDenylist.URL_BLOCKLIST_KEY]
            val allowOverride = pkgOverrides[AppRestrictionDenylist.URL_ALLOWLIST_KEY]
            if (blockOverride != null || allowOverride != null) {
                val blockVal = (blockOverride as? RestrictionOverride.Set)?.value
                val allowVal = (allowOverride as? RestrictionOverride.Set)?.value
                return blockVal to allowVal
            }
            if (profile.defaultRule == ProfileDefaultRule.ALLOW_ALL) {
                return null to null
            }
        }
        return basePkgMap[AppRestrictionDenylist.URL_BLOCKLIST_KEY] to
            basePkgMap[AppRestrictionDenylist.URL_ALLOWLIST_KEY]
    }

    private fun resolveSingleKey(
        pkg: String,
        key: String,
        basePkgMap: Map<String, RestrictionValue>,
        activeProfiles: List<ActiveProfileRestrictions>,
    ): RestrictionValue? {
        for (profile in activeProfiles) {
            val override = profile.appRestrictions[pkg]?.get(key)
            if (override != null) {
                return when (override) {
                    is RestrictionOverride.Set -> override.value
                    is RestrictionOverride.Clear -> null
                }
            }
            if (profile.defaultRule == ProfileDefaultRule.ALLOW_ALL) {
                return null
            }
        }
        return basePkgMap[key]
    }

    private fun resolveRestrictionValue(
        pkg: String,
        key: String,
        value: RestrictionValue?,
        urlListsById: Map<String, SavedUrlList>,
        overflows: MutableList<UrlUnionOverflow>,
    ): ResolvedRestrictionValue? {
        if (value == null) return null
        if (AppRestrictionDenylist.isUrlListKey(key) && value !is RestrictionValue.UrlListRefs) {
            return null
        }
        return when (value) {
            is RestrictionValue.Bool -> ResolvedRestrictionValue.Bool(value.value)
            is RestrictionValue.IntVal -> ResolvedRestrictionValue.IntVal(value.value)
            is RestrictionValue.Str -> ResolvedRestrictionValue.Str(
                value.value.take(AppRestrictionLimits.MAX_STRING_VALUE_CHARS),
            )
            is RestrictionValue.Choice -> ResolvedRestrictionValue.Str(
                value.value.take(AppRestrictionLimits.MAX_STRING_VALUE_CHARS),
            )
            is RestrictionValue.StrList -> ResolvedRestrictionValue.StrArray(
                value.values
                    .take(AppRestrictionLimits.MAX_STR_LIST_ITEMS)
                    .map { it.take(AppRestrictionLimits.MAX_STRING_VALUE_CHARS) },
            )
            is RestrictionValue.UrlListRefs -> resolveUrlListRefs(
                pkg = pkg,
                key = key,
                refs = value,
                urlListsById = urlListsById,
                overflows = overflows,
            )
        }
    }

    private fun resolveUrlListRefs(
        pkg: String,
        key: String,
        refs: RestrictionValue.UrlListRefs,
        urlListsById: Map<String, SavedUrlList>,
        overflows: MutableList<UrlUnionOverflow>,
    ): ResolvedRestrictionValue.Str? {
        if (!AppRestrictionDenylist.isUrlListKey(key)) return null
        val effectiveBlockAll = refs.blockAll && key == AppRestrictionDenylist.URL_BLOCKLIST_KEY

        val uniqueEntries = LinkedHashSet<String>()
        for (listId in refs.listIds) {
            val list = urlListsById[listId] ?: continue
            for (rawEntry in list.entries) {
                val trimmed = rawEntry.trim()
                if (trimmed.isEmpty() || trimmed.length > AppRestrictionLimits.MAX_URL_ENTRY_CHARS) continue
                if (AppRestrictionDenylist.isUrlEntryDenylisted(trimmed)) continue
                if (trimmed == AppRestrictionDenylist.BLOCK_ALL_WILDCARD && !effectiveBlockAll) {
                    if (key == AppRestrictionDenylist.URL_BLOCKLIST_KEY) {
                        uniqueEntries.add(trimmed)
                    }
                } else {
                    uniqueEntries.add(trimmed)
                }
            }
        }

        val sortedNonWildcard = uniqueEntries
            .filterNot { it == AppRestrictionDenylist.BLOCK_ALL_WILDCARD }
            .sorted()

        val includeWildcard = effectiveBlockAll ||
            (
                key == AppRestrictionDenylist.URL_BLOCKLIST_KEY &&
                    AppRestrictionDenylist.BLOCK_ALL_WILDCARD in uniqueEntries
                )

        val effectiveList = if (includeWildcard) {
            val maxOther = AppRestrictionLimits.CHROMIUM_EFFECTIVE_URL_LIMIT - 1
            if (sortedNonWildcard.size > maxOther) {
                overflows.add(
                    UrlUnionOverflow(
                        packageName = pkg,
                        restrictionKey = key,
                        overflowCount = sortedNonWildcard.size - maxOther,
                    ),
                )
            }
            listOf(AppRestrictionDenylist.BLOCK_ALL_WILDCARD) + sortedNonWildcard.take(maxOther)
        } else {
            if (sortedNonWildcard.size > AppRestrictionLimits.CHROMIUM_EFFECTIVE_URL_LIMIT) {
                overflows.add(
                    UrlUnionOverflow(
                        packageName = pkg,
                        restrictionKey = key,
                        overflowCount = sortedNonWildcard.size - AppRestrictionLimits.CHROMIUM_EFFECTIVE_URL_LIMIT,
                    ),
                )
            }
            sortedNonWildcard.take(AppRestrictionLimits.CHROMIUM_EFFECTIVE_URL_LIMIT)
        }

        if (effectiveList.isEmpty()) return null
        val encodedJsonArray = compactJson.encodeToString(stringListSerializer, effectiveList)
        return ResolvedRestrictionValue.Str(encodedJsonArray)
    }
}
