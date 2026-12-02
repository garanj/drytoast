package com.garan.drytoast.core.search

import com.garan.drytoast.core.gatekeeper.IntentGatekeeper
import com.garan.drytoast.core.model.AppAccessState
import com.garan.drytoast.core.model.Profile

/**
 * Core search engine orchestrating fuzzy matching, profile visibility filtering,
 * shortcut actions, and anti-impulse reverse search drag logic.
 */
class SearchEngine(private val gatekeeper: IntentGatekeeper, private val matcher: FuzzyMatcher) {

    /**
     * Searches across visible applications and launcher actions.
     * Operates over pre-normalized candidate labels, avoiding per-candidate string allocations.
     */
    fun search(
        query: String,
        candidates: List<AppSearchCandidate>,
        actions: List<ActionCandidate>,
        profile: Profile,
        defaultDialerPackage: String,
        shortcuts: List<ShortcutSearchCandidate> = emptyList(),
    ): List<SearchResult> = searchTrimmed(query.trim(), candidates, actions, shortcuts, profile, defaultDialerPackage)

    private fun searchTrimmed(
        trimmed: String,
        candidates: List<AppSearchCandidate>,
        actions: List<ActionCandidate>,
        shortcuts: List<ShortcutSearchCandidate>,
        profile: Profile,
        defaultDialerPackage: String,
    ): List<SearchResult> {
        if (trimmed.isEmpty()) return emptyList()

        // Normalize query string ONCE per keystroke (zero allocations for lowercase ASCII)
        val normQuery = FuzzyMatcher.normalize(trimmed)
        if (normQuery.isEmpty()) return emptyList()
        var results: ArrayList<SearchResult>? = null

        // 1. Actions (require contiguous/word-boundary/acronym match; suppress scattered cross-word subsequences)
        for (i in actions.indices) {
            val action = actions[i]
            val keywordScore = matcher.matchNormalized(normQuery, action.normalizedKeyword)
            val labelScore = matcher.matchNormalized(normQuery, action.normalizedLabel)
            val score = maxOf(keywordScore, labelScore)

            if (score > FuzzyMatcher.SCORE_SUBSEQUENCE) {
                val matchType = matcher.getMatchType(score) ?: continue
                val list = results ?: ArrayList<SearchResult>(8).also { results = it }
                list.add(
                    SearchResult(
                        item = action.item,
                        score = score,
                        matchType = matchType,
                    ),
                )
            }
        }

        // 2. Apps
        if (profile.defaultAccess == AppAccessState.Blocked) {
            // Lockout / Bedtime fast-path: almost all apps are Blocked, so reject via Gatekeeper O(1) first
            for (i in candidates.indices) {
                val candidate = candidates[i]
                val access = gatekeeper.resolveAccess(
                    component = candidate.component,
                    profile = profile,
                    defaultDialerPackage = defaultDialerPackage,
                )
                if (access != AppAccessState.Blocked) {
                    val score = matcher.matchNormalized(normQuery, candidate.normalizedLabel)
                    if (score != FuzzyMatcher.NO_MATCH) {
                        val matchType = matcher.getMatchType(score) ?: continue
                        val list = results ?: ArrayList<SearchResult>(8).also { results = it }
                        list.add(
                            SearchResult(
                                item = candidate.itemFor(access),
                                score = score,
                                matchType = matchType,
                            ),
                        )
                    }
                }
            }
        } else {
            // Standard / Focus fast-path: fuzzy-match first, only lookup profile rules on matched candidates
            for (i in candidates.indices) {
                val candidate = candidates[i]
                val score = matcher.matchNormalized(normQuery, candidate.normalizedLabel)
                if (score != FuzzyMatcher.NO_MATCH) {
                    val access = gatekeeper.resolveAccess(
                        component = candidate.component,
                        profile = profile,
                        defaultDialerPackage = defaultDialerPackage,
                    )
                    if (access != AppAccessState.Blocked) {
                        val matchType = matcher.getMatchType(score) ?: continue
                        val list = results ?: ArrayList<SearchResult>(8).also { results = it }
                        list.add(
                            SearchResult(
                                item = candidate.itemFor(access),
                                score = score,
                                matchType = matchType,
                            ),
                        )
                    }
                }
            }
        }

        // 3. Static App Shortcuts (require query length >= 2; inherit parent app's Gatekeeper access)
        if (shortcuts.isNotEmpty() && normQuery.length >= 2) {
            val firstSpace = normQuery.indexOf(' ')
            var appQueryPart: CharSequence? = null
            var verbQueryPart: CharSequence? = null
            if (firstSpace > 0) {
                var verbStart = firstSpace + 1
                while (verbStart < normQuery.length && normQuery[verbStart] == ' ') {
                    verbStart++
                }
                if (verbStart < normQuery.length) {
                    appQueryPart = normQuery.subSequence(0, firstSpace)
                    verbQueryPart = normQuery.subSequence(verbStart, normQuery.length)
                }
            }

            if (profile.defaultAccess == AppAccessState.Blocked) {
                for (i in shortcuts.indices) {
                    val candidate = shortcuts[i]
                    val access = gatekeeper.resolveAccess(
                        component = candidate.shortcut.parentComponent,
                        profile = profile,
                        defaultDialerPackage = defaultDialerPackage,
                    )
                    if (access != AppAccessState.Blocked) {
                        val score = matchShortcutScore(normQuery, appQueryPart, verbQueryPart, candidate)
                        if (score > FuzzyMatcher.SCORE_SUBSEQUENCE) {
                            val matchType = matcher.getMatchType(score) ?: continue
                            val list = results ?: ArrayList<SearchResult>(8).also { results = it }
                            list.add(
                                SearchResult(
                                    item = candidate.itemFor(access),
                                    score = score,
                                    matchType = matchType,
                                ),
                            )
                        }
                    }
                }
            } else {
                for (i in shortcuts.indices) {
                    val candidate = shortcuts[i]
                    val score = matchShortcutScore(normQuery, appQueryPart, verbQueryPart, candidate)
                    if (score > FuzzyMatcher.SCORE_SUBSEQUENCE) {
                        val access = gatekeeper.resolveAccess(
                            component = candidate.shortcut.parentComponent,
                            profile = profile,
                            defaultDialerPackage = defaultDialerPackage,
                        )
                        if (access != AppAccessState.Blocked) {
                            val matchType = matcher.getMatchType(score) ?: continue
                            val list = results ?: ArrayList<SearchResult>(8).also { results = it }
                            list.add(
                                SearchResult(
                                    item = candidate.itemFor(access),
                                    score = score,
                                    matchType = matchType,
                                ),
                            )
                        }
                    }
                }
            }
        }

        val finalResults = results ?: return emptyList()
        if (finalResults.size > 1) {
            finalResults.sortWith(SCORE_COMPARATOR)
        }
        return finalResults
    }

    private fun matchShortcutScore(
        normQuery: String,
        appQueryPart: CharSequence?,
        verbQueryPart: CharSequence?,
        candidate: ShortcutSearchCandidate,
    ): Int {
        val directScore = matcher.matchNormalized(normQuery, candidate.normalizedLabel)
        if (directScore > FuzzyMatcher.SCORE_SUBSEQUENCE) {
            return directScore
        }
        if (appQueryPart != null && verbQueryPart != null) {
            val parentScore = matcher.matchNormalized(appQueryPart, candidate.normalizedParentLabel)
            if (parentScore > FuzzyMatcher.SCORE_SUBSEQUENCE) {
                val verbScore = matcher.matchNormalized(verbQueryPart, candidate.normalizedLabel)
                if (verbScore > FuzzyMatcher.SCORE_SUBSEQUENCE) {
                    return verbScore
                }
            }
        }
        return FuzzyMatcher.NO_MATCH
    }

    /**
     * Executes [search] and evaluates whether a single unique match is eligible for auto-launch,
     * enforcing the **Reverse Search Drag** invariant for guarded apps.
     */
    fun searchWithAutoLaunch(
        query: String,
        candidates: List<AppSearchCandidate>,
        actions: List<ActionCandidate>,
        profile: Profile,
        defaultDialerPackage: String,
        shortcuts: List<ShortcutSearchCandidate> = emptyList(),
    ): SearchResponse {
        val trimmed = query.trim()
        val results = searchTrimmed(trimmed, candidates, actions, shortcuts, profile, defaultDialerPackage)
        var autoLaunch: SearchItem? = null

        if (results.size == 1) {
            val single = results[0]
            when (val item = single.item) {
                is SearchItem.App -> {
                    when (item.accessState) {
                        is AppAccessState.Direct -> {
                            // Direct apps auto-launch on unique match with query length >= 2 or exact match
                            if (trimmed.length >= 2 || single.matchType == MatchType.EXACT) {
                                autoLaunch = item
                            }
                        }
                        is AppAccessState.Guarded -> {
                            // Reverse Search Drag: Guarded apps NEVER auto-launch on partial prefix.
                            // Requires deliberate full typed match.
                            if (single.matchType == MatchType.EXACT) {
                                autoLaunch = item
                            }
                        }
                        is AppAccessState.Blocked -> {
                            // Invariant: Blocked apps never appear in search results
                            autoLaunch = null
                        }
                    }
                }
                is SearchItem.Action -> {
                    if (single.matchType == MatchType.EXACT) {
                        autoLaunch = item
                    }
                }
                is SearchItem.Shortcut -> {
                    autoLaunch = null
                }
            }
        }

        return SearchResponse(results = results, autoLaunchCandidate = autoLaunch)
    }

    companion object {
        private val SCORE_COMPARATOR = Comparator<SearchResult> { a, b ->
            val tierDiff = matchSubTier(b.score).compareTo(matchSubTier(a.score))
            if (tierDiff != 0) {
                return@Comparator tierDiff
            }
            val kindDiff = itemKindOrder(a.item).compareTo(itemKindOrder(b.item))
            if (kindDiff != 0) {
                return@Comparator kindDiff
            }
            val scoreDiff = b.score.compareTo(a.score)
            if (scoreDiff != 0) {
                scoreDiff
            } else {
                val labelDiff = a.item.label.compareTo(b.item.label, ignoreCase = true)
                if (labelDiff != 0) {
                    labelDiff
                } else {
                    a.item.key.compareTo(b.item.key)
                }
            }
        }

        private fun matchSubTier(score: Int): Int = when {
            score >= FuzzyMatcher.SCORE_EXACT -> 6
            score >= FuzzyMatcher.SCORE_PREFIX_BASE - 10_000 -> 5
            score > FuzzyMatcher.SCORE_WORD_BOUNDARY - 1_000 -> 4
            score >= FuzzyMatcher.SCORE_WORD_BOUNDARY - 10_000 -> 3
            score >= FuzzyMatcher.SCORE_SUBSTRING_BASE - 10_000 -> 2
            score == FuzzyMatcher.SCORE_SUBSEQUENCE -> 1
            else -> 0
        }

        private fun itemKindOrder(item: SearchItem): Int = when (item) {
            is SearchItem.App -> 0
            is SearchItem.Action -> 1
            is SearchItem.Shortcut -> 2
        }
    }
}
