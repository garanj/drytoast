package com.garan.drytoast.core.restrictions

import com.garan.drytoast.core.model.BaseProfileSettings
import com.garan.drytoast.core.model.CustomProfile
import com.garan.drytoast.core.model.DryToastSettings
import com.garan.drytoast.core.model.RestrictionOverride
import com.garan.drytoast.core.model.RestrictionValue
import com.garan.drytoast.core.model.SavedUrlList
import com.garan.drytoast.core.settings.SettingsNormalizer
import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test

/**
 * #354 P0: oversized URL lists / restrictions must be capped on write and tail-truncated (never
 * wiped) on lenient read, so the `URLBlocklist` / `URLAllowlist` cascade can never fail open.
 */
class RestrictionByteBudgetTest {

    private val urlCap = AppRestrictionLimits.MAX_SERIALIZED_URL_LISTS_BYTES
    private val restrictionsCap = AppRestrictionLimits.MAX_SERIALIZED_RESTRICTIONS_BYTES

    @Test
    fun fitUrlLists_underCap_returnsInputUnchanged() {
        val lists = listOf(SavedUrlList("l1", "Social", listOf("reddit.com", "x.com")))
        assertThat(RestrictionByteBudget.fitUrlLists(lists)).isSameInstanceAs(lists)
    }

    @Test
    fun fitUrlLists_overCap_keepsEveryListAndTailTruncatesEntriesWithinCap() {
        val lists = oversizedUrlLists()
        assertThat(utf8(RestrictionsJson.encodeUrlLists(lists))).isGreaterThan(urlCap)

        val fitted = RestrictionByteBudget.fitUrlLists(lists)

        assertThat(utf8(RestrictionsJson.encodeUrlLists(fitted))).isAtMost(urlCap)
        assertThat(fitted.map { it.id }).containsExactlyElementsIn(lists.map { it.id }).inOrder()
        // ~520 x 500-byte entries fit in 256 KB: earliest entries win, later lists empty out first.
        assertThat(fitted.first().entries).isNotEmpty()
        assertThat(fitted.last().entries).isEmpty()
        fitted.zip(lists).forEach { (kept, original) ->
            assertThat(original.entries.take(kept.entries.size)).isEqualTo(kept.entries)
        }
        // Must still fit comfortably: dropping far more than necessary would be silent data loss.
        assertThat(utf8(RestrictionsJson.encodeUrlLists(fitted))).isGreaterThan(urlCap - 2 * ENTRY_CHARS)
    }

    @Test
    fun fitUrlLists_output_roundTripsThroughStrictDecode() {
        val fitted = RestrictionByteBudget.fitUrlLists(oversizedUrlLists())
        val decoded = RestrictionsJson.decodeUrlLists(RestrictionsJson.encodeUrlLists(fitted), strict = true)
        assertThat(decoded).isEqualTo(fitted)
    }

    @Test
    fun decodeUrlLists_lenientLegacyOverCapBlob_truncatesInsteadOfWiping() {
        val legacyRaw = RestrictionsJson.encodeUrlLists(oversizedUrlLists())
        assertThat(utf8(legacyRaw)).isGreaterThan(urlCap)

        val decoded = RestrictionsJson.decodeUrlLists(legacyRaw, strict = false)

        assertThat(decoded.map { it.id }).containsExactly("l0", "l1", "l2", "l3", "l4").inOrder()
        assertThat(decoded.first().entries).isNotEmpty()
        assertThat(decoded.first().entries.first()).startsWith("site-0-0-")
        assertThat(utf8(RestrictionsJson.encodeUrlLists(decoded))).isAtMost(urlCap)
    }

    @Test
    fun decodeUrlLists_strictOverCapBlob_stillThrows() {
        val legacyRaw = RestrictionsJson.encodeUrlLists(oversizedUrlLists())
        assertThrows(IllegalArgumentException::class.java) {
            RestrictionsJson.decodeUrlLists(legacyRaw, strict = true)
        }
    }

    @Test
    fun fitBaseRestrictions_overCap_keepsWholePackagesInOrderWithinCap() {
        val restrictions = oversizedBaseRestrictions()
        assertThat(utf8(RestrictionsJson.encodeBaseRestrictions(restrictions))).isGreaterThan(restrictionsCap)

        val fitted = RestrictionByteBudget.fitBaseRestrictions(restrictions)

        assertThat(fitted).isNotEmpty()
        assertThat(utf8(RestrictionsJson.encodeBaseRestrictions(fitted))).isAtMost(restrictionsCap)
        assertThat(fitted.keys.toList()).isEqualTo(restrictions.keys.take(fitted.size))
        fitted.forEach { (pkg, keys) -> assertThat(keys).isEqualTo(restrictions.getValue(pkg)) }
    }

    @Test
    fun fitBaseRestrictions_neverSplitsCoupledUrlPair() {
        val coupled = mapOf(
            AppRestrictionDenylist.URL_BLOCKLIST_KEY to RestrictionValue.UrlListRefs(listOf("l1")),
            AppRestrictionDenylist.URL_ALLOWLIST_KEY to RestrictionValue.UrlListRefs(listOf("l2")),
        ) + bigStringKeys(count = 2)
        val restrictions = linkedMapOf("com.example.browser" to coupled) + oversizedBaseRestrictions()

        val fitted = RestrictionByteBudget.fitBaseRestrictions(restrictions)

        assertThat(fitted["com.example.browser"]).isEqualTo(coupled)
        fitted.values.forEach { keys ->
            val hasBlock = AppRestrictionDenylist.URL_BLOCKLIST_KEY in keys
            val hasAllow = AppRestrictionDenylist.URL_ALLOWLIST_KEY in keys
            assertThat(hasBlock).isEqualTo(hasAllow)
        }
        assertThat(utf8(RestrictionsJson.encodeBaseRestrictions(fitted))).isAtMost(restrictionsCap)
    }

    @Test
    fun fitBaseRestrictions_singleOversizedPackage_skipsOnlyThatPackage() {
        val restrictions = linkedMapOf(
            "com.example.small1" to bigStringKeys(count = 1),
            "com.example.huge" to bigStringKeys(count = 70),
            "com.example.small2" to bigStringKeys(count = 1),
        )

        val fitted = RestrictionByteBudget.fitBaseRestrictions(restrictions)

        assertThat(fitted.keys).containsExactly("com.example.small1", "com.example.small2").inOrder()
    }

    @Test
    fun decodeBaseRestrictions_lenientLegacyOverCapBlob_truncatesInsteadOfWiping() {
        val legacyRaw = RestrictionsJson.encodeBaseRestrictions(oversizedBaseRestrictions())
        assertThat(utf8(legacyRaw)).isGreaterThan(restrictionsCap)

        val decoded = RestrictionsJson.decodeBaseRestrictions(legacyRaw, knownUrlListIds = emptySet(), strict = false)

        assertThat(decoded).isNotEmpty()
        assertThat(decoded.keys.first()).isEqualTo("com.example.app0")
        assertThat(utf8(RestrictionsJson.encodeBaseRestrictions(decoded))).isAtMost(restrictionsCap)
        assertThrows(IllegalArgumentException::class.java) {
            RestrictionsJson.decodeBaseRestrictions(legacyRaw, knownUrlListIds = emptySet(), strict = true)
        }
    }

    @Test
    fun decodeProfileRestrictions_lenientLegacyOverCapBlob_truncatesInsteadOfWiping() {
        val legacyRaw = RestrictionsJson.encodeProfileRestrictions(oversizedProfileRestrictions())
        assertThat(utf8(legacyRaw)).isGreaterThan(restrictionsCap)

        val decoded = RestrictionsJson.decodeProfileRestrictions(
            legacyRaw,
            knownUrlListIds = emptySet(),
            strict = false,
        )

        assertThat(decoded).isNotEmpty()
        assertThat(utf8(RestrictionsJson.encodeProfileRestrictions(decoded))).isAtMost(restrictionsCap)
    }

    @Test
    fun normalizeSettings_enforcesByteCapsAcrossUrlListsBaseAndProfiles() {
        val raw = DryToastSettings(
            baseProfile = BaseProfileSettings(appRestrictions = oversizedBaseRestrictions()),
            customProfiles = listOf(
                CustomProfile(id = "p1", name = "Work", appRestrictions = oversizedProfileRestrictions()),
            ),
            savedUrlLists = oversizedUrlLists(),
        )

        val normalized = SettingsNormalizer.normalizeSettings(raw)

        assertThat(utf8(RestrictionsJson.encodeUrlLists(normalized.savedUrlLists))).isAtMost(urlCap)
        assertThat(normalized.savedUrlLists).hasSize(5)
        assertThat(utf8(RestrictionsJson.encodeBaseRestrictions(normalized.baseProfile.appRestrictions)))
            .isAtMost(restrictionsCap)
        assertThat(normalized.baseProfile.appRestrictions).isNotEmpty()
        val profileRestrictions = normalized.customProfiles.single().appRestrictions
        assertThat(utf8(RestrictionsJson.encodeProfileRestrictions(profileRestrictions))).isAtMost(restrictionsCap)
        assertThat(profileRestrictions).isNotEmpty()
    }

    private fun oversizedUrlLists(): List<SavedUrlList> = (0 until 5).map { listIndex ->
        SavedUrlList(
            id = "l$listIndex",
            name = "List $listIndex",
            entries = (0 until AppRestrictionLimits.MAX_ENTRIES_PER_URL_LIST).map { entryIndex ->
                val prefix = "site-$listIndex-$entryIndex-"
                prefix + "a".repeat(ENTRY_CHARS - prefix.length - 4) + ".com"
            },
        )
    }

    private fun bigStringKeys(count: Int): Map<String, RestrictionValue> =
        (0 until count).associate { "key$it" to RestrictionValue.Str("v".repeat(4_000)) }

    private fun oversizedBaseRestrictions(): Map<String, Map<String, RestrictionValue>> =
        (0 until 24).associate { "com.example.app$it" to bigStringKeys(count = 4) }

    private fun oversizedProfileRestrictions(): Map<String, Map<String, RestrictionOverride>> =
        oversizedBaseRestrictions().mapValues { (_, keys) ->
            keys.mapValues { (_, value) -> RestrictionOverride.Set(value) }
        }

    private fun utf8(value: String): Int = value.toByteArray(Charsets.UTF_8).size

    private companion object {
        const val ENTRY_CHARS = 500
    }
}
