package com.garan.drytoast.core.restrictions

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class UrlListPasteNormalizerTest {

    @Test
    fun normalizesHostsPrefixesCommentsBomCrlfCommasDedupsAndFlagsFullUrls() {
        val raw = "\uFEFF# Social hosts list\r\n" +
            "0.0.0.0 reddit.com # inline comment\r\n" +
            "127.0.0.1 youtube.com, x.com\n" +
            "::1 instagram.com\n" +
            "reddit.com\n" +
            "https://www.tiktok.com/foryou\n" +
            "chrome://policy\n" +
            "chrome-extension://xyz\n" +
            "   \n"

        val result = UrlListPasteNormalizer.normalize(raw)

        assertThat(result.entries).containsExactly(
            "reddit.com",
            "youtube.com",
            "x.com",
            "instagram.com",
            "https://www.tiktok.com/foryou",
        ).inOrder()
        assertThat(result.droppedDenylisted).isEqualTo(2)
        assertThat(result.droppedOverLimit).isEqualTo(0)
        assertThat(result.fullUrlExamples).containsExactly("https://www.tiktok.com/foryou")
    }

    @Test
    fun capsEntriesAtLimitAndCountsOverflow() {
        val raw = (1..1050).joinToString("\n") { "domain$it.example" }
        val result = UrlListPasteNormalizer.normalize(raw)

        assertThat(result.entries).hasSize(AppRestrictionLimits.MAX_ENTRIES_PER_URL_LIST)
        assertThat(result.droppedOverLimit).isEqualTo(50)
    }

    @Test
    fun preservesUnicodeIdnDomainsAndDropsOversizedEntries() {
        val oversized = "a".repeat(AppRestrictionLimits.MAX_URL_ENTRY_CHARS + 1) + ".com"
        val result = UrlListPasteNormalizer.normalize("münchen.de\n$oversized\n例え.jp")

        assertThat(result.entries).containsExactly("münchen.de", "例え.jp").inOrder()
    }
}
