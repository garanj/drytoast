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
import org.junit.Test

class AppRestrictionResolverTest {

    private val chrome = "com.android.chrome"
    private val edge = "com.microsoft.emmx"
    private val dialer = "com.google.android.dialer"

    private val socialList = SavedUrlList("social", "Social", listOf("reddit.com", "x.com", "instagram.com"))
    private val newsList = SavedUrlList("news", "News", listOf("news.ycombinator.com", "reddit.com"))
    private val wikiList = SavedUrlList("wiki", "Reference", listOf("wikipedia.org"))

    @Test
    fun baseDefaultsAndTopWinsCascade_supportsInheritSetAndClear() {
        val base = mapOf(
            chrome to mapOf(
                "IncognitoModeAvailability" to RestrictionValue.IntVal(1),
                "DownloadRestrictions" to RestrictionValue.IntVal(3),
                "AllowDinosaurEasterEgg" to RestrictionValue.Bool(false),
            ),
        )
        val highProfile = ActiveProfileRestrictions(
            profileId = "work",
            defaultRule = ProfileDefaultRule.FALLTHROUGH,
            appRestrictions = mapOf(
                chrome to mapOf(
                    "DownloadRestrictions" to RestrictionOverride.Set(RestrictionValue.IntVal(0)),
                    "AllowDinosaurEasterEgg" to RestrictionOverride.Clear,
                ),
            ),
        )
        val lowProfile = ActiveProfileRestrictions(
            profileId = "evening",
            defaultRule = ProfileDefaultRule.FALLTHROUGH,
            appRestrictions = mapOf(
                chrome to mapOf(
                    "DownloadRestrictions" to RestrictionOverride.Set(RestrictionValue.IntVal(2)),
                    "ForceGoogleSafeSearch" to RestrictionOverride.Set(RestrictionValue.Bool(true)),
                ),
            ),
        )

        val resolved = AppRestrictionResolver.resolve(
            baseRestrictions = base,
            activeProfiles = listOf(highProfile, lowProfile),
            savedUrlLists = emptyList(),
            breakGlassActive = false,
            dialerPackageName = dialer,
        )

        assertThat(resolved.byPackage[chrome]).containsExactly(
            "IncognitoModeAvailability",
            ResolvedRestrictionValue.IntVal(1),
            "DownloadRestrictions",
            ResolvedRestrictionValue.IntVal(0),
            "ForceGoogleSafeSearch",
            ResolvedRestrictionValue.Bool(true),
        )
    }

    @Test
    fun d1_coupledUrlPair_topProfileSettingOnlyBlocklistDoesNotInheritBaseAllowlist() {
        // P0-6 regression: Base blocks * and allows wikipedia.org.
        // Focus sets ONLY URLBlocklist = socialList. Base's URLAllowlist must NOT leak through!
        val base = mapOf(
            chrome to mapOf(
                AppRestrictionDenylist.URL_BLOCKLIST_KEY to RestrictionValue.UrlListRefs(blockAll = true),
                AppRestrictionDenylist.URL_ALLOWLIST_KEY to RestrictionValue.UrlListRefs(listIds = listOf(wikiList.id)),
            ),
        )
        val focus = ActiveProfileRestrictions(
            profileId = "focus",
            defaultRule = ProfileDefaultRule.FALLTHROUGH,
            appRestrictions = mapOf(
                chrome to mapOf(
                    AppRestrictionDenylist.URL_BLOCKLIST_KEY to RestrictionOverride.Set(
                        RestrictionValue.UrlListRefs(listIds = listOf(socialList.id)),
                    ),
                ),
            ),
        )

        val resolved = AppRestrictionResolver.resolve(
            baseRestrictions = base,
            activeProfiles = listOf(focus),
            savedUrlLists = listOf(socialList, wikiList),
            breakGlassActive = false,
        )

        val chromeBundle = resolved.byPackage[chrome]!!
        assertThat(chromeBundle[AppRestrictionDenylist.URL_BLOCKLIST_KEY])
            .isEqualTo(ResolvedRestrictionValue.Str("""["instagram.com","reddit.com","x.com"]"""))
        assertThat(chromeBundle).doesNotContainKey(AppRestrictionDenylist.URL_ALLOWLIST_KEY)
    }

    @Test
    fun d2_allowAllDefaultRuleLiftsUnspecifiedKeys_whileBlockAllAndGuardAllDoNot() {
        val base = mapOf(
            chrome to mapOf(
                "IncognitoModeAvailability" to RestrictionValue.IntVal(1),
                AppRestrictionDenylist.URL_BLOCKLIST_KEY to
                    RestrictionValue.UrlListRefs(listIds = listOf(socialList.id)),
            ),
        )

        // ALLOW_ALL clears everything not explicitly set on that profile
        val weekendAllowAll = ActiveProfileRestrictions(
            profileId = "weekend",
            defaultRule = ProfileDefaultRule.ALLOW_ALL,
            appRestrictions = mapOf(
                chrome to mapOf(
                    "AllowDinosaurEasterEgg" to RestrictionOverride.Set(RestrictionValue.Bool(true)),
                ),
            ),
        )
        val afterAllowAll = AppRestrictionResolver.resolve(
            baseRestrictions = base,
            activeProfiles = listOf(weekendAllowAll),
            savedUrlLists = listOf(socialList),
            breakGlassActive = false,
        )
        assertThat(afterAllowAll.byPackage[chrome]).containsExactly(
            "AllowDinosaurEasterEgg",
            ResolvedRestrictionValue.Bool(true),
        )

        // BLOCK_ALL and GUARD_ALL leave inherited restrictions intact
        for (rule in listOf(ProfileDefaultRule.BLOCK_ALL, ProfileDefaultRule.GUARD_ALL)) {
            val profile = ActiveProfileRestrictions(
                profileId = "strict",
                defaultRule = rule,
                appRestrictions = emptyMap(),
            )
            val resolved = AppRestrictionResolver.resolve(
                baseRestrictions = base,
                activeProfiles = listOf(profile),
                savedUrlLists = listOf(socialList),
                breakGlassActive = false,
            )
            assertThat(resolved.byPackage[chrome]).hasSize(2)
        }
    }

    @Test
    fun breakGlassActive_returnsEmptyMapWithoutFallingBackToBase() {
        val base = mapOf(
            chrome to mapOf(
                "IncognitoModeAvailability" to RestrictionValue.IntVal(1),
                AppRestrictionDenylist.URL_BLOCKLIST_KEY to RestrictionValue.UrlListRefs(blockAll = true),
            ),
        )

        val resolved = AppRestrictionResolver.resolve(
            baseRestrictions = base,
            activeProfiles = emptyList(),
            savedUrlLists = listOf(socialList),
            breakGlassActive = true,
        )

        assertThat(resolved.byPackage).isEmpty()
        assertThat(resolved.urlOverflows).isEmpty()
    }

    @Test
    fun urlListUnion_deduplicatesSortsPreservesWildcardAndReportsOverflowPast1000() {
        val bigListA = SavedUrlList("a", "A", (1..600).map { "site%04d.example".format(it) })
        val bigListB = SavedUrlList("b", "B", (501..1100).map { "site%04d.example".format(it) })

        val base = mapOf(
            chrome to mapOf(
                AppRestrictionDenylist.URL_BLOCKLIST_KEY to RestrictionValue.UrlListRefs(
                    listIds = listOf("a", "b"),
                    blockAll = true,
                ),
            ),
        )

        val resolved = AppRestrictionResolver.resolve(
            baseRestrictions = base,
            activeProfiles = emptyList(),
            savedUrlLists = listOf(bigListA, bigListB),
            breakGlassActive = false,
        )

        val encoded = (
            resolved.byPackage[chrome]!![AppRestrictionDenylist.URL_BLOCKLIST_KEY] as ResolvedRestrictionValue.Str
            ).value
        val parsed = Json.decodeFromString(ListSerializer(String.serializer()), encoded)
        assertThat(parsed).hasSize(AppRestrictionLimits.CHROMIUM_EFFECTIVE_URL_LIMIT)
        assertThat(parsed.first()).isEqualTo("*")
        assertThat(parsed[1]).isEqualTo("site0001.example")
        assertThat(resolved.urlOverflows).containsExactly(
            UrlUnionOverflow(
                packageName = chrome,
                restrictionKey = AppRestrictionDenylist.URL_BLOCKLIST_KEY,
                overflowCount = 101, // 1100 unique domains + "*" = 1101 -> 101 over 1000
            ),
        )
    }

    @Test
    fun emptyUrlListUnion_omitsKeyEntirely() {
        val emptyList = SavedUrlList("empty", "Empty", emptyList())
        val base = mapOf(
            chrome to mapOf(
                AppRestrictionDenylist.URL_BLOCKLIST_KEY to RestrictionValue.UrlListRefs(
                    listIds = listOf("empty", "dangling"),
                    blockAll = false,
                ),
            ),
        )

        val resolved = AppRestrictionResolver.resolve(
            baseRestrictions = base,
            activeProfiles = emptyList(),
            savedUrlLists = listOf(emptyList),
            breakGlassActive = false,
        )

        assertThat(resolved.byPackage).isEmpty()
    }

    @Test
    fun d4_denylistsBlockProtectedPackagesFootgunKeysAndChromeInternalUrls() {
        val poisonedList = SavedUrlList(
            id = "poison",
            name = "Poison",
            entries = listOf("chrome://policy", "chrome-extension://abc", "reddit.com"),
        )
        val base = mapOf(
            "com.garan.drytoast" to mapOf("Foo" to RestrictionValue.Bool(true)),
            dialer to mapOf("Foo" to RestrictionValue.Bool(true)),
            "com.google.android.gms" to mapOf("Foo" to RestrictionValue.Bool(true)),
            "com.android.vending" to mapOf("Foo" to RestrictionValue.Bool(true)),
            "com.custom.ime" to mapOf("Foo" to RestrictionValue.Bool(true)),
            edge to mapOf(
                "ProxyMode" to RestrictionValue.Str("direct"),
                "BrowserSignin" to RestrictionValue.IntVal(0),
                AppRestrictionDenylist.URL_BLOCKLIST_KEY to RestrictionValue.UrlListRefs(listIds = listOf("poison")),
            ),
        )

        val resolved = AppRestrictionResolver.resolve(
            baseRestrictions = base,
            activeProfiles = emptyList(),
            savedUrlLists = listOf(poisonedList),
            breakGlassActive = false,
            dialerPackageName = dialer,
            dynamicProtectedPackages = setOf("com.custom.ime"),
        )

        assertThat(resolved.byPackage.keys).containsExactly(edge)
        assertThat(resolved.byPackage[edge]).containsExactly(
            AppRestrictionDenylist.URL_BLOCKLIST_KEY,
            ResolvedRestrictionValue.Str("""["reddit.com"]"""),
        )
    }

    @Test
    fun d5_withoutUrlList_revertsEmptyNonBlockAllRefsToInheritOrNotSet() {
        val base = mapOf(
            chrome to mapOf(
                AppRestrictionDenylist.URL_BLOCKLIST_KEY to RestrictionValue.UrlListRefs(
                    listIds = listOf(socialList.id),
                    blockAll = false,
                ),
                AppRestrictionDenylist.URL_ALLOWLIST_KEY to RestrictionValue.UrlListRefs(
                    listIds = listOf(socialList.id, wikiList.id),
                    blockAll = false,
                ),
            ),
        )
        val updatedBase = AppRestrictionResolver.removeUrlListFromBase(base, socialList.id)
        assertThat(updatedBase[chrome]).containsExactly(
            AppRestrictionDenylist.URL_ALLOWLIST_KEY,
            RestrictionValue.UrlListRefs(listIds = listOf(wikiList.id), blockAll = false),
        )

        val profile = mapOf(
            chrome to mapOf(
                AppRestrictionDenylist.URL_BLOCKLIST_KEY to RestrictionOverride.Set(
                    RestrictionValue.UrlListRefs(listIds = listOf(socialList.id), blockAll = false),
                ),
                edge to RestrictionOverride.Set(
                    RestrictionValue.UrlListRefs(listIds = listOf(socialList.id), blockAll = true),
                ),
            ),
        )
        val updatedProfile = AppRestrictionResolver.removeUrlListFromProfile(profile, socialList.id)
        // Non-blockAll key removed (reverts to Inherit, NOT Clear); blockAll key preserved
        assertThat(updatedProfile[chrome]).containsExactly(
            edge,
            RestrictionOverride.Set(RestrictionValue.UrlListRefs(listIds = emptyList(), blockAll = true)),
        )
    }

    @Test
    fun resolve_ignoresNonUrlListRefsOnCoupledUrlKeys_cannotBypassDenylist() {
        val base = mapOf(
            chrome to mapOf(
                AppRestrictionDenylist.URL_BLOCKLIST_KEY to RestrictionValue.Str("""["chrome://settings"]"""),
                AppRestrictionDenylist.URL_ALLOWLIST_KEY to RestrictionValue.StrList(listOf("chrome://flags")),
            ),
        )
        val resolved = AppRestrictionResolver.resolve(
            baseRestrictions = base,
            activeProfiles = emptyList(),
            savedUrlLists = emptyList(),
            breakGlassActive = false,
        )
        assertThat(resolved.byPackage).isEmpty()
    }

    @Test
    fun removeUrlListFromProfile_whenBlocklistEmpties_dropsCoupledAllowlistSoBaseBlocklistStillApplies() {
        val baseList = SavedUrlList("base-social", "Base Social", listOf("reddit.com"))
        val profileBlockList = SavedUrlList("prof-block", "Temp Block", listOf("tiktok.com"))
        val profileAllowList = SavedUrlList("prof-allow", "Work Docs", listOf("docs.google.com"))

        val profileRestrictions = mapOf(
            chrome to mapOf(
                AppRestrictionDenylist.URL_BLOCKLIST_KEY to RestrictionOverride.Set(
                    RestrictionValue.UrlListRefs(listIds = listOf(profileBlockList.id), blockAll = false),
                ),
                AppRestrictionDenylist.URL_ALLOWLIST_KEY to RestrictionOverride.Set(
                    RestrictionValue.UrlListRefs(listIds = listOf(profileAllowList.id), blockAll = false),
                ),
                "IncognitoModeAvailability" to RestrictionOverride.Set(RestrictionValue.Choice("1")),
            ),
        )

        val updated = AppRestrictionResolver.removeUrlListFromProfile(profileRestrictions, profileBlockList.id)
        // Both URLBlocklist and orphaned URLAllowlist are dropped, while unrelated keys remain
        assertThat(updated[chrome]?.keys).containsExactly("IncognitoModeAvailability")

        // Resolving with Base's blocklist must NOT fail open
        val resolved = AppRestrictionResolver.resolve(
            baseRestrictions = mapOf(
                chrome to mapOf(
                    AppRestrictionDenylist.URL_BLOCKLIST_KEY to RestrictionValue.UrlListRefs(
                        listIds = listOf(baseList.id),
                        blockAll = false,
                    ),
                ),
            ),
            activeProfiles = listOf(
                ActiveProfileRestrictions(
                    profileId = "p1",
                    defaultRule = ProfileDefaultRule.FALLTHROUGH,
                    appRestrictions = updated,
                ),
            ),
            savedUrlLists = listOf(baseList, profileAllowList),
            breakGlassActive = false,
        )
        assertThat(resolved.byPackage[chrome]?.get(AppRestrictionDenylist.URL_BLOCKLIST_KEY))
            .isEqualTo(ResolvedRestrictionValue.Str("""["reddit.com"]"""))
        assertThat(resolved.byPackage[chrome]?.get("IncognitoModeAvailability"))
            .isEqualTo(ResolvedRestrictionValue.Str("1"))
    }
}
