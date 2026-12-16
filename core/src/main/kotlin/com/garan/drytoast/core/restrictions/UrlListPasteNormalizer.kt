package com.garan.drytoast.core.restrictions

/**
 * Outcome of normalizing a bulk-pasted URL/domain list via [UrlListPasteNormalizer.normalize].
 *
 * @property entries Cleaned, de-duplicated, capped list of URL/domain patterns.
 * @property droppedDenylisted Count of entries dropped because they matched [AppRestrictionDenylist.isUrlEntryDenylisted].
 * @property droppedOverLimit Count of unique entries dropped after hitting [AppRestrictionLimits.MAX_ENTRIES_PER_URL_LIST].
 * @property fullUrlExamples Up to 3 pasted entries that include a scheme/path (e.g. `https://www.reddit.com/r/x`)
 *   so the UI can offer gentle guidance about bare domain patterns like `reddit.com`.
 */
data class UrlPasteResult(
    val entries: List<String>,
    val droppedDenylisted: Int = 0,
    val droppedOverLimit: Int = 0,
    val fullUrlExamples: List<String> = emptyList(),
)

/**
 * Pure-Kotlin normalizer for bulk-pasted URL / hosts-file / comma-separated domain lists.
 *
 * Processing pipeline:
 * 1. Strip UTF-8 BOM (`\uFEFF`) and normalize CRLF.
 * 2. Process line-by-line: drop blank lines and `#` comment lines, strip inline `#` comments,
 *    and strip leading `0.0.0.0` / `127.0.0.1` / `::1` hosts-file prefixes.
 * 3. Split remaining tokens on commas and whitespace, trim, drop empty tokens and entries
 *    exceeding [AppRestrictionLimits.MAX_URL_ENTRY_CHARS].
 * 4. Drop denylisted `chrome://` patterns ([AppRestrictionDenylist.isUrlEntryDenylisted]).
 * 5. De-duplicate preserving order and cap at [maxEntries] (default 1,000).
 * 6. Flag up to 3 full URLs (`http://` / `https://`) for optional UI guidance.
 */
object UrlListPasteNormalizer {

    private val HOSTS_PREFIX_REGEX = Regex("^(?:0\\.0\\.0\\.0|127\\.0\\.0\\.1|::1)\\s+")
    private val TOKEN_SPLIT_REGEX = Regex("[,\\s]+")
    private val SCHEME_PREFIX_REGEX = Regex("^https?://", RegexOption.IGNORE_CASE)

    fun normalize(raw: String, maxEntries: Int = AppRestrictionLimits.MAX_ENTRIES_PER_URL_LIST): UrlPasteResult {
        if (raw.isBlank()) return UrlPasteResult(entries = emptyList())

        val cleanedRaw = raw.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n')
        val seen = LinkedHashSet<String>()
        val entries = ArrayList<String>()
        val fullUrlExamples = ArrayList<String>(3)
        var droppedDenylisted = 0
        var droppedOverLimit = 0

        for (rawLine in cleanedRaw.lineSequence()) {
            val trimmedLine = rawLine.trim()
            if (trimmedLine.isEmpty() || trimmedLine.startsWith("#")) continue

            val withoutComment = stripInlineComment(trimmedLine).trim()
            if (withoutComment.isEmpty()) continue

            val withoutHostsPrefix = HOSTS_PREFIX_REGEX.replaceFirst(withoutComment, "").trim()
            if (withoutHostsPrefix.isEmpty()) continue

            for (rawToken in withoutHostsPrefix.split(TOKEN_SPLIT_REGEX)) {
                val token = rawToken.trim()
                if (token.isEmpty()) continue
                if (token.length > AppRestrictionLimits.MAX_URL_ENTRY_CHARS) continue

                if (AppRestrictionDenylist.isUrlEntryDenylisted(token)) {
                    droppedDenylisted++
                    continue
                }
                if (!seen.add(token)) continue

                if (entries.size >= maxEntries) {
                    droppedOverLimit++
                    continue
                }
                entries.add(token)
                if (fullUrlExamples.size < 3 && SCHEME_PREFIX_REGEX.containsMatchIn(token)) {
                    fullUrlExamples.add(token)
                }
            }
        }

        return UrlPasteResult(
            entries = entries,
            droppedDenylisted = droppedDenylisted,
            droppedOverLimit = droppedOverLimit,
            fullUrlExamples = fullUrlExamples,
        )
    }

    /**
     * Strips trailing `# comment` strictly when `#` is preceded by whitespace so URL fragments
     * (if any) are not truncated mid-token.
     */
    private fun stripInlineComment(line: String): String {
        for (i in 1 until line.length) {
            if (line[i] == '#' && line[i - 1].isWhitespace()) {
                return line.substring(0, i)
            }
        }
        return line
    }
}
