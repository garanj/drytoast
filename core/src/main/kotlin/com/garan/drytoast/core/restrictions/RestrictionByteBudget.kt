package com.garan.drytoast.core.restrictions

import com.garan.drytoast.core.model.RestrictionOverride
import com.garan.drytoast.core.model.RestrictionValue
import com.garan.drytoast.core.model.SavedUrlList

/**
 * Enforces the serialized byte caps ([AppRestrictionLimits.MAX_SERIALIZED_URL_LISTS_BYTES] and
 * [AppRestrictionLimits.MAX_SERIALIZED_RESTRICTIONS_BYTES]) by deterministic tail-truncation, so a
 * blob that is written can always be read back losslessly (#354 P0).
 *
 * Truncation never wipes a whole blob:
 * - URL lists keep every list (so `UrlListRefs` never dangle) and drop trailing entries only.
 * - Restrictions drop whole overflowing packages (first-seen order wins), keeping each package's `URLBlocklist` /
 *   `URLAllowlist` pair together so a coupled pair is never split into a fail-open half.
 */
object RestrictionByteBudget {

    fun fitUrlLists(lists: List<SavedUrlList>): List<SavedUrlList> {
        var current = lists
        while (true) {
            val size = utf8Size(RestrictionsJson.encodeUrlLists(current))
            if (size <= AppRestrictionLimits.MAX_SERIALIZED_URL_LISTS_BYTES) return current
            val totalEntries = current.sumOf { it.entries.size }
            if (totalEntries == 0) return current
            val avgBytesPerEntry = maxOf(1, size / totalEntries)
            val overflow = size - AppRestrictionLimits.MAX_SERIALIZED_URL_LISTS_BYTES
            current = dropTrailingEntries(current, count = overflow / avgBytesPerEntry + 1)
        }
    }

    fun fitBaseRestrictions(
        restrictions: Map<String, Map<String, RestrictionValue>>,
    ): Map<String, Map<String, RestrictionValue>> = fitPackages(restrictions, RestrictionsJson::encodeBaseRestrictions)

    fun fitProfileRestrictions(
        restrictions: Map<String, Map<String, RestrictionOverride>>,
    ): Map<String, Map<String, RestrictionOverride>> =
        fitPackages(restrictions, RestrictionsJson::encodeProfileRestrictions)

    private fun <V> fitPackages(
        restrictions: Map<String, Map<String, V>>,
        encode: (Map<String, Map<String, V>>) -> String,
    ): Map<String, Map<String, V>> {
        if (restrictions.isEmpty()) return restrictions
        if (utf8Size(encode(restrictions)) <= AppRestrictionLimits.MAX_SERIALIZED_RESTRICTIONS_BYTES) {
            return restrictions
        }
        val kept = LinkedHashMap<String, Map<String, V>>()
        for ((pkg, keys) in restrictions) {
            kept[pkg] = keys
            if (utf8Size(encode(kept)) > AppRestrictionLimits.MAX_SERIALIZED_RESTRICTIONS_BYTES) {
                // Skip only the package that overflows; later smaller packages are still kept.
                kept.remove(pkg)
            }
        }
        return kept
    }

    private fun dropTrailingEntries(lists: List<SavedUrlList>, count: Int): List<SavedUrlList> {
        var remaining = count
        val result = lists.toMutableList()
        for (index in result.indices.reversed()) {
            if (remaining <= 0) break
            val list = result[index]
            val drop = minOf(remaining, list.entries.size)
            if (drop > 0) {
                result[index] = list.copy(entries = list.entries.dropLast(drop))
                remaining -= drop
            }
        }
        return result
    }

    internal fun utf8Size(value: String): Int = value.toByteArray(Charsets.UTF_8).size
}
