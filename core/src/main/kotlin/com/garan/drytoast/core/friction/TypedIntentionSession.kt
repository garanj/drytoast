package com.garan.drytoast.core.friction

import java.text.BreakIterator
import java.text.Normalizer
import java.util.Locale

/**
 * State machine for the Typed Intention anti-impulse friction checkpoint.
 *
 * Implements a mechanical "lock-tumbler" state operating on Unicode extended grapheme clusters:
 * - Case-insensitive grapheme-by-grapheme matching against NFC-normalized [targetPhrase].
 * - Correct keystrokes / committed graphemes advance the matched prefix without splitting surrogate
 *   pairs, combining diacritics, or ZWJ emoji sequences.
 * - Incorrect keystrokes are rejected (lock tumbler remains locked), signaling resistance.
 * - Backspace steps back one full grapheme cluster atomically.
 * - Double-space period insertion is sanitized.
 */
class TypedIntentionSession(targetPhrase: String, initialMatchedCount: Int = 0) {
    val targetPhrase: String = Normalizer.normalize(targetPhrase, Normalizer.Form.NFC)

    init {
        require(this.targetPhrase.isNotBlank()) { "Target phrase cannot be blank" }
    }

    private val graphemeBoundaries: IntArray = computeGraphemeBoundaries(this.targetPhrase)
    private var matchedGraphemeIndex: Int = findBoundaryIndexAtOrBefore(
        graphemeBoundaries,
        initialMatchedCount.coerceIn(0, this.targetPhrase.length),
    )
    private var pendingHighSurrogate: Char? = null

    val totalGraphemeCount: Int
        get() = graphemeBoundaries.size - 1

    val matchedGraphemeCount: Int
        get() = matchedGraphemeIndex

    val matchedCount: Int
        get() = graphemeBoundaries[matchedGraphemeIndex]

    val isComplete: Boolean
        get() = matchedGraphemeIndex >= totalGraphemeCount

    val matchedText: String
        get() = targetPhrase.substring(0, matchedCount)

    val remainingText: String
        get() = targetPhrase.substring(matchedCount)

    /**
     * Returns the next expected grapheme cluster, or `null` when [isComplete] is `true`.
     */
    fun peekNextGrapheme(): String? {
        if (isComplete) return null
        val start = graphemeBoundaries[matchedGraphemeIndex]
        val end = graphemeBoundaries[matchedGraphemeIndex + 1]
        return targetPhrase.substring(start, end)
    }

    /**
     * Checks whether [grapheme] matches the next expected grapheme without mutating session state.
     */
    fun wouldMatchGrapheme(grapheme: String): Boolean {
        val expected = peekNextGrapheme() ?: return true
        if (grapheme.isEmpty()) return false
        if (expected == " " && grapheme == ".") return true
        val normTyped = stripVariationSelectors(Normalizer.normalize(grapheme, Normalizer.Form.NFC))
            .lowercase(Locale.ROOT)
        val normExpected = stripVariationSelectors(expected)
            .lowercase(Locale.ROOT)
        return normTyped == normExpected
    }

    /**
     * Attempts to consume one Unicode grapheme cluster typed or committed by the user.
     */
    fun typeGrapheme(grapheme: String): MatchResult {
        pendingHighSurrogate = null
        if (isComplete) return MatchResult.Completed
        return if (wouldMatchGrapheme(grapheme)) {
            matchedGraphemeIndex++
            if (isComplete) MatchResult.Completed else MatchResult.Matched
        } else {
            MatchResult.Mismatch
        }
    }

    /**
     * Attempts to consume the next UTF-16 character typed by the user (preserving surrogate-pair
     * buffering when callers feed UTF-16 code units one at a time).
     */
    fun typeChar(char: Char): MatchResult {
        if (isComplete) return MatchResult.Completed

        val high = pendingHighSurrogate
        if (high != null) {
            pendingHighSurrogate = null
            if (char.isLowSurrogate()) {
                return typeGrapheme(String(charArrayOf(high, char)))
            }
        }

        if (char.isHighSurrogate()) {
            val expected = peekNextGrapheme()
            return if (expected != null && expected.isNotEmpty() && expected[0] == char) {
                pendingHighSurrogate = char
                MatchResult.Matched
            } else {
                MatchResult.Mismatch
            }
        }

        return typeGrapheme(char.toString())
    }

    /**
     * Steps back one full grapheme cluster if possible.
     * @return true if a grapheme was undone, false if already at beginning.
     */
    fun backspace(): Boolean {
        pendingHighSurrogate = null
        if (matchedGraphemeIndex > 0) {
            matchedGraphemeIndex--
            return true
        }
        return false
    }

    sealed interface MatchResult {
        data object Matched : MatchResult
        data object Completed : MatchResult
        data object Mismatch : MatchResult
    }

    companion object {
        private const val ZERO_WIDTH_JOINER = 0x200D
        private const val VARIATION_SELECTOR_15 = 0xFE0E
        private const val VARIATION_SELECTOR_16 = 0xFE0F
        private const val EMOJI_MODIFIER_START = 0x1F3FB
        private const val EMOJI_MODIFIER_END = 0x1F3FF

        /**
         * Splits [text] into NFC-normalized Unicode extended grapheme clusters consistently across
         * JDK 17+, JDK 21+, and Android ICU runtimes.
         */
        fun splitGraphemes(text: String): List<String> {
            if (text.isEmpty()) return emptyList()
            val normalized = Normalizer.normalize(text, Normalizer.Form.NFC)
            val boundaries = computeGraphemeBoundaries(normalized)
            return List(boundaries.size - 1) { idx ->
                normalized.substring(boundaries[idx], boundaries[idx + 1])
            }
        }

        private fun computeGraphemeBoundaries(text: String): IntArray {
            if (text.isEmpty()) return intArrayOf(0)
            val iterator = BreakIterator.getCharacterInstance(Locale.ROOT)
            iterator.setText(text)
            val boundaries = IntArray(text.length + 1)
            var size = 0
            boundaries[size++] = 0
            var next = iterator.next()
            while (next != BreakIterator.DONE) {
                if (next == text.length || !shouldCoalesceGraphemeBoundary(text, next)) {
                    boundaries[size++] = next
                }
                next = iterator.next()
            }
            if (boundaries[size - 1] != text.length) {
                boundaries[size++] = text.length
            }
            return boundaries.copyOf(size)
        }

        private fun shouldCoalesceGraphemeBoundary(text: String, boundary: Int): Boolean {
            if (boundary <= 0 || boundary >= text.length) return false
            if (Character.isHighSurrogate(text[boundary - 1]) && Character.isLowSurrogate(text[boundary])) {
                return true
            }
            val prevCp = Character.codePointBefore(text, boundary)
            if (prevCp == ZERO_WIDTH_JOINER) return true

            val nextCp = Character.codePointAt(text, boundary)
            if (nextCp == ZERO_WIDTH_JOINER ||
                nextCp == VARIATION_SELECTOR_15 ||
                nextCp == VARIATION_SELECTOR_16 ||
                nextCp in EMOJI_MODIFIER_START..EMOJI_MODIFIER_END
            ) {
                return true
            }
            return when (Character.getType(nextCp)) {
                Character.NON_SPACING_MARK.toInt(),
                Character.COMBINING_SPACING_MARK.toInt(),
                Character.ENCLOSING_MARK.toInt(),
                -> true
                else -> false
            }
        }

        private fun findBoundaryIndexAtOrBefore(boundaries: IntArray, charOffset: Int): Int {
            var idx = 0
            for (i in boundaries.indices) {
                if (boundaries[i] <= charOffset) {
                    idx = i
                } else {
                    break
                }
            }
            return idx
        }

        private fun stripVariationSelectors(value: String): String {
            var hasSelector = false
            for (i in value.indices) {
                val c = value[i].code
                if (c == VARIATION_SELECTOR_15 || c == VARIATION_SELECTOR_16) {
                    hasSelector = true
                    break
                }
            }
            if (!hasSelector) return value
            val sb = StringBuilder(value.length)
            for (i in value.indices) {
                val c = value[i].code
                if (c != VARIATION_SELECTOR_15 && c != VARIATION_SELECTOR_16) {
                    sb.append(value[i])
                }
            }
            return sb.toString()
        }
    }
}
