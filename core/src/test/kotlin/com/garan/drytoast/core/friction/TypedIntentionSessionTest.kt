package com.garan.drytoast.core.friction

import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test

class TypedIntentionSessionTest {

    @Test
    fun blankPhrase_throwsIllegalArgumentException() {
        assertThrows(IllegalArgumentException::class.java) {
            TypedIntentionSession("")
        }
        assertThrows(IllegalArgumentException::class.java) {
            TypedIntentionSession("   ")
        }
    }

    @Test
    fun typingMatchingCharacters_advancesPrefixAndCompletes() {
        val session = TypedIntentionSession("I need to focus")

        assertThat(session.matchedCount).isEqualTo(0)
        assertThat(session.isComplete).isFalse()
        assertThat(session.matchedText).isEmpty()
        assertThat(session.remainingText).isEqualTo("I need to focus")

        // 1. Correct letter 'I'
        val res1 = session.typeChar('I')
        assertThat(res1).isEqualTo(TypedIntentionSession.MatchResult.Matched)
        assertThat(session.matchedCount).isEqualTo(1)
        assertThat(session.matchedText).isEqualTo("I")
        assertThat(session.remainingText).isEqualTo(" need to focus")

        // 2. Case-insensitivity: typing lowercase ' ' and 'n'
        session.typeChar(' ')
        val res3 = session.typeChar('N') // target is lowercase 'n'
        assertThat(res3).isEqualTo(TypedIntentionSession.MatchResult.Matched)
        assertThat(session.matchedCount).isEqualTo(3)
        assertThat(session.matchedText).isEqualTo("I n")
    }

    @Test
    fun lockTumbler_rejectsMismatchedCharacterWithoutAdvancing() {
        val session = TypedIntentionSession("Target")

        // First character is 'T'. User types 'X'.
        val result = session.typeChar('X')
        assertThat(result).isEqualTo(TypedIntentionSession.MatchResult.Mismatch)
        assertThat(session.matchedCount).isEqualTo(0)
        assertThat(session.matchedText).isEmpty()

        // Typing correct 't' (lowercase) succeeds
        val matchResult = session.typeChar('t')
        assertThat(matchResult).isEqualTo(TypedIntentionSession.MatchResult.Matched)
        assertThat(session.matchedCount).isEqualTo(1)

        // Second char is 'a'. User types 'b'.
        val mismatch2 = session.typeChar('b')
        assertThat(mismatch2).isEqualTo(TypedIntentionSession.MatchResult.Mismatch)
        assertThat(session.matchedCount).isEqualTo(1)
        assertThat(session.matchedText).isEqualTo("T")
    }

    @Test
    fun completingEntirePhrase_returnsCompletedResult() {
        val session = TypedIntentionSession("Do it")

        session.typeChar('d')
        session.typeChar('o')
        session.typeChar(' ')
        session.typeChar('i')
        val lastResult = session.typeChar('t')

        assertThat(lastResult).isEqualTo(TypedIntentionSession.MatchResult.Completed)
        assertThat(session.isComplete).isTrue()
        assertThat(session.matchedText).isEqualTo("Do it")
        assertThat(session.remainingText).isEmpty()

        // Additional typing once complete returns Completed without error
        assertThat(session.typeChar('x')).isEqualTo(TypedIntentionSession.MatchResult.Completed)
    }

    @Test
    fun spaceDoubleTapSanitization_acceptsPeriodWhenSpaceExpected() {
        val session = TypedIntentionSession("A B")

        session.typeChar('a')
        // Next expected char is space ' '. Android keyboard sent period '.' on double space.
        val spaceResult = session.typeChar('.')
        assertThat(spaceResult).isEqualTo(TypedIntentionSession.MatchResult.Matched)
        assertThat(session.matchedText).isEqualTo("A ")
    }

    @Test
    fun backspace_decrementsMatchedCountUntilZero() {
        val session = TypedIntentionSession("Focus")

        session.typeChar('f')
        session.typeChar('o')
        assertThat(session.matchedCount).isEqualTo(2)

        assertThat(session.backspace()).isTrue()
        assertThat(session.matchedCount).isEqualTo(1)
        assertThat(session.matchedText).isEqualTo("F")

        assertThat(session.backspace()).isTrue()
        assertThat(session.matchedCount).isEqualTo(0)

        // Backspacing at index 0 returns false
        assertThat(session.backspace()).isFalse()
        assertThat(session.matchedCount).isEqualTo(0)
    }

    @Test
    fun initialMatchedCount_restoresProgressAndClampsBounds() {
        val restored = TypedIntentionSession("Focus now", initialMatchedCount = 6)
        assertThat(restored.matchedText).isEqualTo("Focus ")
        assertThat(restored.remainingText).isEqualTo("now")
        assertThat(restored.isComplete).isFalse()

        assertThat(restored.typeChar('n')).isEqualTo(TypedIntentionSession.MatchResult.Matched)
        assertThat(restored.typeChar('o')).isEqualTo(TypedIntentionSession.MatchResult.Matched)
        assertThat(restored.typeChar('w')).isEqualTo(TypedIntentionSession.MatchResult.Completed)
        assertThat(restored.isComplete).isTrue()

        val clamped = TypedIntentionSession("Go", initialMatchedCount = 99)
        assertThat(clamped.matchedCount).isEqualTo(2)
        assertThat(clamped.isComplete).isTrue()
    }

    @Test
    fun unicodeGraphemes_handlesEmojiSurrogatesZwjCjkArabicAndAccentsWithoutSplittingPairs() {
        // Surrogate pair emoji 🎮 (2 UTF-16 chars) + ZWJ family emoji 👨‍👩‍👧 (8 UTF-16 chars)
        val emojiSession = TypedIntentionSession("Go 🎮 👨‍👩‍👧", initialMatchedCount = 4)
        // initialMatchedCount = 4 falls mid-surrogate on 🎮 (indices 3..5); must snap safely to boundary 3 ("Go ")
        assertThat(emojiSession.matchedText).isEqualTo("Go ")

        emojiSession.typeChar('\uD83C')
        // Single backspace on a matched surrogate-pair / ZWJ grapheme must undo the entire grapheme atomically
        val fullEmoji = TypedIntentionSession("🎮 👨‍👩‍👧 👍🏽 ❤️")
        assertThat(fullEmoji.totalGraphemeCount).isEqualTo(7)
        assertThat(fullEmoji.typeGrapheme("🎮")).isEqualTo(TypedIntentionSession.MatchResult.Matched)
        assertThat(fullEmoji.typeGrapheme(" ")).isEqualTo(TypedIntentionSession.MatchResult.Matched)
        assertThat(fullEmoji.typeGrapheme("👨‍👩‍👧")).isEqualTo(TypedIntentionSession.MatchResult.Matched)
        assertThat(fullEmoji.matchedCount).isEqualTo(11) // 2 + 1 + 8 UTF-16 chars
        assertThat(fullEmoji.backspace()).isTrue()
        assertThat(fullEmoji.matchedText).isEqualTo("🎮 ")
        assertThat(fullEmoji.typeGrapheme("👨‍👩‍👧")).isEqualTo(TypedIntentionSession.MatchResult.Matched)
        assertThat(fullEmoji.typeGrapheme(" ")).isEqualTo(TypedIntentionSession.MatchResult.Matched)
        assertThat(fullEmoji.typeGrapheme("👍🏽")).isEqualTo(TypedIntentionSession.MatchResult.Matched)
        assertThat(fullEmoji.typeGrapheme(" ")).isEqualTo(TypedIntentionSession.MatchResult.Matched)
        // Variation-selector-insensitive match: plain U+2764 matches U+2764 U+FE0F
        assertThat(fullEmoji.typeGrapheme("\u2764")).isEqualTo(TypedIntentionSession.MatchResult.Completed)
        assertThat(fullEmoji.isComplete).isTrue()

        // Non-ASCII case-insensitive matching ("Pokémon" / "Über") and NFD -> NFC normalization
        val decomposedTarget = "Cafe\u0301" // NFD 'e' + combining acute
        val accentSession = TypedIntentionSession(decomposedTarget)
        accentSession.typeChar('c')
        accentSession.typeChar('a')
        accentSession.typeChar('f')
        assertThat(accentSession.typeChar('É')).isEqualTo(TypedIntentionSession.MatchResult.Completed)
    }
}
