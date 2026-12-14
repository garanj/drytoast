package com.garan.drytoast.ui.friction

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import com.garan.drytoast.core.port.HapticEngine
import com.garan.drytoast.ui.theme.DryToastTheme
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class TypedIntentionSurfaceTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun displaysHeaderAndTargetPhraseWithGoBackButton() {
        var dismissed = false
        var confirmed = false

        composeTestRule.setContent {
            DryToastTheme {
                TypedIntentionSurface(
                    appLabel = "YouTube",
                    overridePhrase = "I need to complete a task",
                    onConfirmOpen = { confirmed = true },
                    onDismiss = { dismissed = true },
                )
            }
        }

        composeTestRule.onNodeWithText("TYPED INTENTION").assertIsDisplayed()
        composeTestRule.onNodeWithText("I need to complete a task").assertIsDisplayed()
        composeTestRule.onNodeWithText("Go back").assertIsDisplayed()

        // Clicking "Go back" triggers onDismiss
        composeTestRule.onNodeWithText("Go back").performClick()
        assertThat(dismissed).isTrue()
        assertThat(confirmed).isFalse()
    }

    @Test
    fun typingWrongLetter_triggersResistanceDetentAndDoesNotAdvance() {
        val haptic = TestHapticEngine()

        composeTestRule.setContent {
            DryToastTheme {
                TypedIntentionSurface(
                    appLabel = "YouTube",
                    overridePhrase = "Focus now",
                    onConfirmOpen = {},
                    onDismiss = {},
                    hapticEngine = haptic,
                )
            }
        }

        // Expected first letter is 'F'. User types 'Z'.
        composeTestRule.onNode(hasSetTextAction()).performTextInput("Z")
        composeTestRule.waitForIdle()

        assertThat(haptic.resistanceDetentCount).isEqualTo(1)
        assertThat(haptic.targetSnapCount).isEqualTo(0)
        composeTestRule.onNodeWithText("Go back").assertIsDisplayed()
    }

    @Test
    fun typingFullPhrase_morphsButtonToOpen_andClickingOpenTriggersConfirm() {
        val haptic = TestHapticEngine()
        var confirmed = false

        composeTestRule.setContent {
            DryToastTheme {
                TypedIntentionSurface(
                    appLabel = "YouTube",
                    overridePhrase = "Go",
                    onConfirmOpen = { confirmed = true },
                    onDismiss = {},
                    hapticEngine = haptic,
                )
            }
        }

        // Type 'g' and 'o'
        composeTestRule.onNode(hasSetTextAction()).performTextInput("g")
        composeTestRule.waitForIdle()
        assertThat(haptic.targetSnapCount).isEqualTo(0)

        composeTestRule.onNode(hasSetTextAction()).performTextInput("o")
        composeTestRule.waitForIdle()

        // Phrase complete -> target snap fired, button is "Open"
        assertThat(haptic.targetSnapCount).isEqualTo(1)
        composeTestRule.onNodeWithText("Open").assertIsDisplayed()

        // Clicking "Open" confirms launch
        composeTestRule.onNodeWithText("Open").performClick()
        assertThat(confirmed).isTrue()
    }

    @Test
    fun bulkClipboardPaste_isRejectedWithResistanceDetent() {
        val haptic = TestHapticEngine()

        composeTestRule.setContent {
            DryToastTheme {
                TypedIntentionSurface(
                    appLabel = "YouTube",
                    overridePhrase = "Focus now",
                    onConfirmOpen = {},
                    onDismiss = {},
                    hapticEngine = haptic,
                )
            }
        }

        // Pasting > 2 characters at once is rejected as a bulk paste bypass attempt
        composeTestRule.onNode(hasSetTextAction()).performTextInput("Focus")
        composeTestRule.waitForIdle()

        assertThat(haptic.resistanceDetentCount).isEqualTo(1)
        assertThat(haptic.targetSnapCount).isEqualTo(0)
        composeTestRule.onNodeWithText("Go back").assertIsDisplayed()
    }

    @Test
    fun twoCharImeCommit_advancesBothCharactersCleanly() {
        val haptic = TestHapticEngine()

        composeTestRule.setContent {
            DryToastTheme {
                TypedIntentionSurface(
                    appLabel = "YouTube",
                    overridePhrase = "Go",
                    onConfirmOpen = {},
                    onDismiss = {},
                    hapticEngine = haptic,
                )
            }
        }

        // 2-character IME commit (e.g. fast double-tap or auto-space + letter)
        composeTestRule.onNode(hasSetTextAction()).performTextInput("Go")
        composeTestRule.waitForIdle()

        assertThat(haptic.resistanceDetentCount).isEqualTo(0)
        assertThat(haptic.targetSnapCount).isEqualTo(1)
        composeTestRule.onNodeWithText("Open").assertIsDisplayed()
    }

    @Test
    fun midPhraseTyping_survivesStateRestorationWithSameRandomPhraseAndMatchedProgress() {
        var confirmed = false
        val restorationTester = StateRestorationTester(composeTestRule)

        restorationTester.setContent {
            DryToastTheme {
                TypedIntentionSurface(
                    appLabel = "Signal",
                    onConfirmOpen = { confirmed = true },
                    onDismiss = {},
                )
            }
        }

        // Capture the randomly selected target phrase
        val initialPhrase = composeTestRule.onNodeWithTag("typed_intention_phrase")
            .fetchSemanticsNode()
            .config[SemanticsProperties.Text]
            .first()
            .text
        assertThat(initialPhrase.length).isGreaterThan(6)

        val firstHalf = initialPhrase.substring(0, 6)
        val secondHalf = initialPhrase.substring(6)

        for (ch in firstHalf) {
            composeTestRule.onNode(hasSetTextAction()).performTextInput(ch.toString())
            composeTestRule.waitForIdle()
        }
        composeTestRule.onNodeWithText("Go back").assertIsDisplayed()

        // Simulate foldable cover <-> inner densityDpi recreation
        restorationTester.emulateSavedInstanceStateRestore()

        // Same random phrase must remain displayed
        val restoredPhrase = composeTestRule.onNodeWithTag("typed_intention_phrase")
            .fetchSemanticsNode()
            .config[SemanticsProperties.Text]
            .first()
            .text
        assertThat(restoredPhrase).isEqualTo(initialPhrase)

        // Typing only the remaining characters completes the phrase and unlocks "Open"
        for (ch in secondHalf) {
            composeTestRule.onNode(hasSetTextAction()).performTextInput(ch.toString())
            composeTestRule.waitForIdle()
        }

        composeTestRule.onNodeWithText("Open").assertIsDisplayed().performClick()
        assertThat(confirmed).isTrue()
    }

    @Test
    @Config(sdk = [34], qualifiers = "w1280dp-h800dp-mdpi")
    fun expandedTablet_constrainsPhraseColumnMaxWidthAndEnforces48dpActionButtonHeight() {
        composeTestRule.setContent {
            DryToastTheme {
                TypedIntentionSurface(
                    appLabel = "YouTube",
                    overridePhrase = "I am opening YouTube intentionally",
                    onConfirmOpen = {},
                    onDismiss = {},
                )
            }
        }
        composeTestRule.waitForIdle()

        val density = composeTestRule.density
        val phraseBounds = composeTestRule.onNodeWithTag("typed_intention_content_column")
            .fetchSemanticsNode()
            .boundsInRoot
        val maxContentWidthPx = with(density) { 600.dp.toPx() } + 1f
        assertThat(phraseBounds.width).isAtMost(maxContentWidthPx)

        val actionTouchBounds = composeTestRule.onNodeWithTag("typed_intention_action_button")
            .fetchSemanticsNode()
            .touchBoundsInRoot
        val minTouchPx = with(density) { 48.dp.toPx() } - 0.5f
        assertThat(actionTouchBounds.height).isAtLeast(minTouchPx)
        assertThat(actionTouchBounds.width).isAtLeast(minTouchPx)
    }

    @Test
    fun nonAsciiAppLabels_supportsCjkImeCompositionArabicAccentsAndEmoji_withNonPasswordTalkBackSemantics() {
        assertThat(typedIntentionKeyboardOptions(isComplete = false).keyboardType)
            .isEqualTo(androidx.compose.ui.text.input.KeyboardType.Text)
        assertThat(typedIntentionKeyboardOptions(isComplete = false).autoCorrectEnabled).isFalse()

        val haptic = TestHapticEngine()
        var confirmed = false

        // 1. Verify TalkBack semantics (NO Password property; announces phrase + progress) & ZWJ Emoji + CJK + Accents
        val phrase = "Open 微信 🎮 👨‍👩‍👧 Pokémon واتساب"
        composeTestRule.setContent {
            DryToastTheme {
                TypedIntentionSurface(
                    appLabel = "微信",
                    overridePhrase = phrase,
                    onConfirmOpen = { confirmed = true },
                    onDismiss = {},
                    hapticEngine = haptic,
                )
            }
        }
        composeTestRule.waitForIdle()

        val inputNode = composeTestRule.onNodeWithTag("typed_intention_input").fetchSemanticsNode()
        assertThat(SemanticsProperties.Password in inputNode.config).isFalse()
        assertThat(inputNode.config[SemanticsProperties.ContentDescription].joinToString())
            .contains(phrase)
        assertThat(inputNode.config[SemanticsProperties.StateDescription]).contains("0 of ")

        // Type "Open "
        for (ch in listOf("O", "p", "e", "n", " ")) {
            composeTestRule.onNodeWithTag("typed_intention_input").performTextInput(ch)
        }
        composeTestRule.waitForIdle()
        assertThat(haptic.resistanceDetentCount).isEqualTo(0)

        // Commit 2-char CJK word "微信", surrogate-pair "🎮", and 8-char ZWJ family emoji "👨‍👩‍👧"
        composeTestRule.onNodeWithTag("typed_intention_input").performTextInput("微信")
        composeTestRule.onNodeWithTag("typed_intention_input").performTextInput(" ")
        composeTestRule.onNodeWithTag("typed_intention_input").performTextInput("🎮")
        composeTestRule.onNodeWithTag("typed_intention_input").performTextInput(" ")
        composeTestRule.onNodeWithTag("typed_intention_input").performTextInput("👨‍👩‍👧")
        composeTestRule.onNodeWithTag("typed_intention_input").performTextInput(" ")
        composeTestRule.waitForIdle()
        assertThat(haptic.resistanceDetentCount).isEqualTo(0)

        // Type accented Latin "Pokémon " + Arabic "واتساب"
        for (ch in listOf("P", "o", "k", "é", "m", "o", "n", " ", "و", "ا", "ت", "س", "ا", "ب")) {
            composeTestRule.onNodeWithTag("typed_intention_input").performTextInput(ch)
        }
        composeTestRule.waitForIdle()

        assertThat(haptic.resistanceDetentCount).isEqualTo(0)
        assertThat(haptic.targetSnapCount).isEqualTo(1)
        val completedNode = composeTestRule.onNodeWithTag("typed_intention_input").fetchSemanticsNode()
        assertThat(completedNode.config[SemanticsProperties.StateDescription]).isEqualTo("Phrase complete")
        composeTestRule.onNodeWithText("Open").assertIsDisplayed().performClick()
        assertThat(confirmed).isTrue()
    }

    @Test
    fun imeComposition_supportsPinyinRomajiAndHangulWithoutResistance_whileRejectingMultiWordPaste() {
        val haptic = TestHapticEngine()
        var completed = false
        val session = com.garan.drytoast.core.friction.TypedIntentionSession("微信 カメラ 한")
        var tfv = androidx.compose.ui.text.input.TextFieldValue("")

        // 1. Pinyin composition "w" -> "wei" -> "weixin" with active composition span -> commit "微信"
        for (pinyin in listOf("w", "wei", "weixin")) {
            tfv = processTypedIntentionInput(
                previousValue = tfv,
                newValue = androidx.compose.ui.text.input.TextFieldValue(
                    text = pinyin,
                    selection = androidx.compose.ui.text.TextRange(pinyin.length),
                    composition = androidx.compose.ui.text.TextRange(0, pinyin.length),
                ),
                session = session,
                hapticEngine = haptic,
                onCompleted = { completed = true },
            )
            assertThat(haptic.resistanceDetentCount).isEqualTo(0)
            assertThat(tfv.text).isEqualTo(pinyin)
            assertThat(session.matchedCount).isEqualTo(0)
        }
        tfv = processTypedIntentionInput(
            previousValue = tfv,
            newValue = androidx.compose.ui.text.input.TextFieldValue(
                text = "微信",
                selection = androidx.compose.ui.text.TextRange(2),
                composition = null,
            ),
            session = session,
            hapticEngine = haptic,
            onCompleted = { completed = true },
        )
        assertThat(session.matchedText).isEqualTo("微信")
        assertThat(haptic.resistanceDetentCount).isEqualTo(0)

        // Space
        tfv = processTypedIntentionInput(
            previousValue = tfv,
            newValue = androidx.compose.ui.text.input.TextFieldValue("微信 ", androidx.compose.ui.text.TextRange(3)),
            session = session,
            hapticEngine = haptic,
            onCompleted = { completed = true },
        )

        // 2. Japanese Romaji -> 3-grapheme Katakana commit "カメラ"
        tfv = processTypedIntentionInput(
            previousValue = tfv,
            newValue = androidx.compose.ui.text.input.TextFieldValue(
                text = "微信 kamera",
                selection = androidx.compose.ui.text.TextRange(9),
                composition = androidx.compose.ui.text.TextRange(3, 9),
            ),
            session = session,
            hapticEngine = haptic,
            onCompleted = { completed = true },
        )
        // Multi-word paste even during active composition MUST still be rejected!
        tfv = processTypedIntentionInput(
            previousValue = tfv,
            newValue = androidx.compose.ui.text.input.TextFieldValue(
                text = "微信 カメラ 한",
                selection = androidx.compose.ui.text.TextRange(8),
                composition = null,
            ),
            session = session,
            hapticEngine = haptic,
            onCompleted = { completed = true },
        )
        assertThat(haptic.resistanceDetentCount).isEqualTo(1)
        assertThat(session.matchedText).isEqualTo("微信 ")

        // Re-compose Romaji and commit single-token 3-grapheme "カメラ" -> succeeds!
        tfv = processTypedIntentionInput(
            previousValue = tfv,
            newValue = androidx.compose.ui.text.input.TextFieldValue(
                text = "微信 kamera",
                selection = androidx.compose.ui.text.TextRange(9),
                composition = androidx.compose.ui.text.TextRange(3, 9),
            ),
            session = session,
            hapticEngine = haptic,
            onCompleted = { completed = true },
        )
        tfv = processTypedIntentionInput(
            previousValue = tfv,
            newValue = androidx.compose.ui.text.input.TextFieldValue(
                text = "微信 カメラ",
                selection = androidx.compose.ui.text.TextRange(6),
                composition = null,
            ),
            session = session,
            hapticEngine = haptic,
            onCompleted = { completed = true },
        )
        assertThat(session.matchedText).isEqualTo("微信 カメラ")
        assertThat(haptic.resistanceDetentCount).isEqualTo(1)

        // Space + Korean Hangul Jamo in-place composition "ㅎ" -> "하" -> "한"
        tfv = processTypedIntentionInput(
            previousValue = tfv,
            newValue = androidx.compose.ui.text.input.TextFieldValue("微信 カメラ ", androidx.compose.ui.text.TextRange(7)),
            session = session,
            hapticEngine = haptic,
            onCompleted = { completed = true },
        )
        for (jamo in listOf("ㅎ", "하")) {
            tfv = processTypedIntentionInput(
                previousValue = tfv,
                newValue = androidx.compose.ui.text.input.TextFieldValue(
                    text = "微信 カメラ $jamo",
                    selection = androidx.compose.ui.text.TextRange(8),
                    composition = androidx.compose.ui.text.TextRange(7, 8),
                ),
                session = session,
                hapticEngine = haptic,
                onCompleted = { completed = true },
            )
            assertThat(haptic.resistanceDetentCount).isEqualTo(1)
        }
        tfv = processTypedIntentionInput(
            previousValue = tfv,
            newValue = androidx.compose.ui.text.input.TextFieldValue(
                text = "微信 カメラ 한",
                selection = androidx.compose.ui.text.TextRange(8),
                composition = androidx.compose.ui.text.TextRange(7, 8),
            ),
            session = session,
            hapticEngine = haptic,
            onCompleted = { completed = true },
        )
        assertThat(session.isComplete).isTrue()
        assertThat(completed).isTrue()
        assertThat(haptic.targetSnapCount).isEqualTo(1)
    }

    @Test
    fun nfdDecomposedAppLabel_completesAndUnlocksOpenButtonAndSurvivesStateRestoration() {
        val haptic = TestHapticEngine()
        var confirmed = false
        val restorationTester = StateRestorationTester(composeTestRule)
        // NFD decomposed "Poke\u0301mon" (UTF-16 length = 8; NFC "Pok\u00e9mon" length = 7)
        val nfdLabel = "Poke\u0301mon"
        val nfdPhrase = "Open $nfdLabel"

        restorationTester.setContent {
            DryToastTheme {
                TypedIntentionSurface(
                    appLabel = nfdLabel,
                    overridePhrase = nfdPhrase,
                    onConfirmOpen = { confirmed = true },
                    onDismiss = {},
                    hapticEngine = haptic,
                )
            }
        }

        // Type each NFC grapheme one by one (as standard Android keyboards emit precomposed 'é')
        for (grapheme in listOf("O", "p", "e", "n", " ", "P", "o", "k", "\u00e9", "m", "o", "n")) {
            composeTestRule.onNode(hasSetTextAction()).performTextInput(grapheme)
            composeTestRule.waitForIdle()
        }

        assertThat(haptic.targetSnapCount).isEqualTo(1)
        composeTestRule.onNodeWithText("Open").assertIsDisplayed()
        val stateDesc = composeTestRule.onNodeWithTag("typed_intention_input")
            .fetchSemanticsNode()
            .config[SemanticsProperties.StateDescription]
        assertThat(stateDesc).isEqualTo("Phrase complete")

        // Verify completion also survives saved-instance-state restoration without reverting to "Go back"
        restorationTester.emulateSavedInstanceStateRestore()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Open").assertIsDisplayed().performClick()
        assertThat(confirmed).isTrue()
    }

    private class TestHapticEngine : HapticEngine {
        var rotaryDetentCount = 0
            private set
        var targetSnapCount = 0
            private set
        var resistanceDetentCount = 0
            private set
        var relaySnapCount = 0
            private set

        override fun rotaryDetent() {
            rotaryDetentCount++
        }

        override fun targetSnap() {
            targetSnapCount++
        }

        override fun resistanceDetent() {
            resistanceDetentCount++
        }

        override fun relaySnap() {
            relaySnapCount++
        }
    }
}
