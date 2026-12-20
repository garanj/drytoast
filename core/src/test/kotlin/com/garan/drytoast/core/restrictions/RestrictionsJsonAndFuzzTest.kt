package com.garan.drytoast.core.restrictions

import com.garan.drytoast.core.model.ProfileDefaultRule
import com.garan.drytoast.core.model.ResolvedRestrictionValue
import com.garan.drytoast.core.model.RestrictionOverride
import com.garan.drytoast.core.model.RestrictionValue
import com.garan.drytoast.core.model.SavedUrlList
import com.google.common.truth.Truth.assertThat
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import org.junit.Assert.assertThrows
import org.junit.Test
import kotlin.random.Random

class RestrictionsJsonAndFuzzTest {

    private val chrome = "com.android.chrome"

    @Test
    fun roundTripAllValueTypesAndOverrides() {
        val lists = listOf(
            SavedUrlList("social", "Social", listOf("reddit.com", "x.com")),
        )
        val base = mapOf(
            chrome to mapOf(
                "AllowDinosaurEasterEgg" to RestrictionValue.Bool(false),
                "IncognitoModeAvailability" to RestrictionValue.IntVal(1),
                "HomepageLocation" to RestrictionValue.Str("about:blank"),
                "SafeBrowsingProtectionLevel" to RestrictionValue.Choice("2"),
                "CustomMulti" to RestrictionValue.StrList(listOf("a", "b,c", "\"quoted\"")),
                AppRestrictionDenylist.URL_BLOCKLIST_KEY to RestrictionValue.UrlListRefs(
                    listIds = listOf("social"),
                    blockAll = true,
                ),
            ),
        )
        val profile = mapOf(
            chrome to mapOf(
                "AllowDinosaurEasterEgg" to RestrictionOverride.Clear,
                "IncognitoModeAvailability" to RestrictionOverride.Set(RestrictionValue.IntVal(0)),
            ),
        )

        val encodedLists = RestrictionsJson.encodeUrlLists(lists)
        val decodedLists = RestrictionsJson.decodeUrlLists(encodedLists, strict = true)
        assertThat(decodedLists).isEqualTo(lists)

        val encodedBase = RestrictionsJson.encodeBaseRestrictions(base)
        val decodedBase = RestrictionsJson.decodeBaseRestrictions(encodedBase, setOf("social"), strict = true)
        assertThat(decodedBase).isEqualTo(base)

        val encodedProfile = RestrictionsJson.encodeProfileRestrictions(profile)
        val decodedProfile = RestrictionsJson.decodeProfileRestrictions(encodedProfile, setOf("social"), strict = true)
        assertThat(decodedProfile).isEqualTo(profile)
    }

    @Test
    fun strictModeRejectsInvalidPayloads_whileLenientModeDropsSafelyWithoutThrowing() {
        val invalidCases = listOf(
            // Dangling list reference
            RestrictionsJson.encodeBaseRestrictions(
                mapOf(chrome to mapOf("URLBlocklist" to RestrictionValue.UrlListRefs(listIds = listOf("missing")))),
            ),
            // UrlListRefs on non-URL key
            RestrictionsJson.encodeBaseRestrictions(
                mapOf(chrome to mapOf("HomepageLocation" to RestrictionValue.UrlListRefs(listIds = listOf("social")))),
            ),
            // blockAll on URLAllowlist
            RestrictionsJson.encodeBaseRestrictions(
                mapOf(chrome to mapOf("URLAllowlist" to RestrictionValue.UrlListRefs(blockAll = true))),
            ),
            // Denylisted package
            RestrictionsJson.encodeBaseRestrictions(
                mapOf("com.google.android.gms" to mapOf("SomeKey" to RestrictionValue.Bool(true))),
            ),
            // Denylisted key
            RestrictionsJson.encodeBaseRestrictions(
                mapOf(chrome to mapOf("ProxyMode" to RestrictionValue.Str("direct"))),
            ),
            // Malformed JSON
            "{not valid json",
        )

        for (raw in invalidCases) {
            var threw = false
            try {
                RestrictionsJson.decodeBaseRestrictions(raw, knownUrlListIds = setOf("social"), strict = true)
            } catch (_: IllegalArgumentException) {
                threw = true
            }
            assertThat(threw).isTrue()

            // Lenient mode must never throw
            val lenient = RestrictionsJson.decodeBaseRestrictions(
                raw,
                knownUrlListIds = setOf("social"),
                strict = false,
            )
            assertThat(lenient).isEmpty()
        }
    }

    @Test
    fun strictModeRejectsDuplicateListIdsAndAggregateEntryOverflow() {
        val dupRaw = """[{"id":"a","name":"A","entries":["x.com"]},{"id":"a","name":"B","entries":["y.com"]}]"""
        var threwDup = false
        try {
            RestrictionsJson.decodeUrlLists(dupRaw, strict = true)
        } catch (_: IllegalArgumentException) {
            threwDup = true
        }
        assertThat(threwDup).isTrue()
        assertThat(RestrictionsJson.decodeUrlLists(dupRaw, strict = false)).hasSize(1)

        // 6 lists x 900 entries = 5400 > 5000 aggregate cap
        val overCapLists = (1..6).map { idx ->
            SavedUrlList("l$idx", "List $idx", (1..900).map { "s$idx-$it.example" })
        }
        val overCapRaw = RestrictionsJson.encodeUrlLists(overCapLists)
        var threwCap = false
        try {
            RestrictionsJson.decodeUrlLists(overCapRaw, strict = true)
        } catch (_: IllegalArgumentException) {
            threwCap = true
        }
        assertThat(threwCap).isTrue()
        val lenientLists = RestrictionsJson.decodeUrlLists(overCapRaw, strict = false)
        assertThat(lenientLists.sumOf { it.entries.size }).isAtMost(AppRestrictionLimits.MAX_TOTAL_URL_ENTRIES)
    }

    @Test
    fun seededFuzz_1000Cases_deterministicWithinCapsAndValidChromiumJson() {
        val rng = Random(299_001)
        val packages = listOf(
            "com.android.chrome",
            "com.microsoft.emmx",
            "org.mozilla.firefox",
            "com.google.android.gms",
            "com.garan.drytoast",
        )
        val trickyDomains = listOf(
            "reddit.com",
            "a,b.example",
            "quote\"site.example",
            "slash\\site.example",
            "münchen.de",
            "chrome://policy",
            "*",
            "youtube.com",
        )
        val stringListSerializer = ListSerializer(String.serializer())

        repeat(1_000) {
            val listCount = rng.nextInt(0, 5)
            val lists = (0 until listCount).map { i ->
                SavedUrlList(
                    id = "l$i",
                    name = "List $i",
                    entries = List(rng.nextInt(0, 8)) { trickyDomains[rng.nextInt(trickyDomains.size)] },
                )
            }
            val listIds = lists.map { it.id }

            fun randomValue(key: String): RestrictionValue = when {
                key in AppRestrictionDenylist.COUPLED_URL_KEYS -> RestrictionValue.UrlListRefs(
                    listIds = listIds.filter { rng.nextBoolean() },
                    blockAll = key == AppRestrictionDenylist.URL_BLOCKLIST_KEY && rng.nextBoolean(),
                )
                else -> when (rng.nextInt(5)) {
                    0 -> RestrictionValue.Bool(rng.nextBoolean())
                    1 -> RestrictionValue.IntVal(rng.nextInt(-10, 100))
                    2 -> RestrictionValue.Str(trickyDomains[rng.nextInt(trickyDomains.size)])
                    3 -> RestrictionValue.Choice("opt_${rng.nextInt(4)}")
                    else -> RestrictionValue.StrList(List(rng.nextInt(0, 4)) { "item_$it" })
                }
            }

            val keys = listOf("URLBlocklist", "URLAllowlist", "IncognitoModeAvailability", "ProxyMode", "CustomStr")
            val base = packages.associateWith {
                keys.filter { rng.nextInt(3) == 0 }.associateWith { k -> randomValue(k) }
            }.filterValues { it.isNotEmpty() }

            val profiles = List(rng.nextInt(0, 4)) { pIdx ->
                ActiveProfileRestrictions(
                    profileId = "p$pIdx",
                    defaultRule = ProfileDefaultRule.entries[rng.nextInt(ProfileDefaultRule.entries.size)],
                    appRestrictions = packages.associateWith {
                        keys.filter { rng.nextInt(4) == 0 }.associateWith { k ->
                            if (rng.nextBoolean()) {
                                RestrictionOverride.Set(randomValue(k))
                            } else {
                                RestrictionOverride.Clear
                            }
                        }
                    }.filterValues { it.isNotEmpty() },
                )
            }

            val breakGlass = rng.nextInt(10) == 0
            val first = AppRestrictionResolver.resolve(base, profiles, lists, breakGlassActive = breakGlass)
            val second = AppRestrictionResolver.resolve(base, profiles, lists, breakGlassActive = breakGlass)
            assertThat(first).isEqualTo(second)

            if (breakGlass) {
                assertThat(first.byPackage).isEmpty()
            }
            assertThat(first.byPackage.keys).doesNotContain("com.google.android.gms")
            assertThat(first.byPackage.keys).doesNotContain("com.garan.drytoast")

            for ((_, pkgMap) in first.byPackage) {
                assertThat(pkgMap.keys).doesNotContain("ProxyMode")
                for (urlKey in AppRestrictionDenylist.COUPLED_URL_KEYS) {
                    val value = pkgMap[urlKey] as? ResolvedRestrictionValue.Str ?: continue
                    val parsed = Json.decodeFromString(stringListSerializer, value.value)
                    assertThat(parsed).isNotEmpty()
                    assertThat(parsed.size).isAtMost(AppRestrictionLimits.CHROMIUM_EFFECTIVE_URL_LIMIT)
                    assertThat(parsed.none { AppRestrictionDenylist.isUrlEntryDenylisted(it) }).isTrue()
                }
            }
        }
    }

    @Test
    fun decodeRestrictions_rejectsNonUrlListRefsTypesOnCoupledUrlKeys() {
        val rawStrBypass =
            """{"com.android.chrome":{"URLBlocklist":{"type":"STR","strVal":"[\"chrome://settings\"]"}}}"""
        val rawStrListBypass =
            """{"com.android.chrome":{"URLAllowlist":{"type":"STR_LIST","strListVal":["chrome://flags"]}}}"""

        assertThrows(IllegalArgumentException::class.java) {
            RestrictionsJson.decodeBaseRestrictions(rawStrBypass, knownUrlListIds = emptySet(), strict = true)
        }
        assertThrows(IllegalArgumentException::class.java) {
            RestrictionsJson.decodeBaseRestrictions(rawStrListBypass, knownUrlListIds = emptySet(), strict = true)
        }
        assertThat(
            RestrictionsJson.decodeBaseRestrictions(rawStrBypass, knownUrlListIds = emptySet(), strict = false),
        ).isEmpty()
        assertThat(
            RestrictionsJson.decodeBaseRestrictions(rawStrListBypass, knownUrlListIds = emptySet(), strict = false),
        ).isEmpty()

        val rawProfileBypass =
            """{"com.android.chrome":{"URLBlocklist":{"mode":"SET","value":{"type":"STR","strVal":"[\"chrome://settings\"]"}}}}"""
        assertThrows(IllegalArgumentException::class.java) {
            RestrictionsJson.decodeProfileRestrictions(rawProfileBypass, knownUrlListIds = emptySet(), strict = true)
        }
        assertThat(
            RestrictionsJson.decodeProfileRestrictions(rawProfileBypass, knownUrlListIds = emptySet(), strict = false),
        ).isEmpty()
    }
}
