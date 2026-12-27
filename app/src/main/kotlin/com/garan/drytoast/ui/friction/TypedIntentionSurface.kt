package com.garan.drytoast.ui.friction

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.garan.drytoast.R
import com.garan.drytoast.core.friction.TypedIntentionSession
import com.garan.drytoast.core.port.HapticEngine
import com.garan.drytoast.core.port.NoOpHapticEngine
import com.garan.drytoast.ui.motion.DryToastMotion
import com.garan.drytoast.ui.util.ImeUtils
import com.garan.drytoast.ui.util.ImeUtils.findActivity
import kotlin.random.Random

private val MAX_TYPED_INTENTION_WIDTH = 600.dp
private const val MAX_COMPOSED_TOKEN_GRAPHEMES = 8

private val TypedIntentionKeyboardOptions = KeyboardOptions(
    capitalization = KeyboardCapitalization.None,
    autoCorrectEnabled = false,
    keyboardType = KeyboardType.Text,
    imeAction = ImeAction.None,
)

internal fun typedIntentionKeyboardOptions(): KeyboardOptions = TypedIntentionKeyboardOptions

internal fun processTypedIntentionInput(
    previousValue: TextFieldValue,
    newValue: TextFieldValue,
    session: TypedIntentionSession,
    hapticEngine: HapticEngine,
    onCompleted: () -> Unit,
): TextFieldValue {
    if (session.isComplete) {
        val done = session.matchedText
        return TextFieldValue(text = done, selection = TextRange(done.length))
    }

    val hadActiveComposition = previousValue.composition != null
    val locked = session.matchedText
    val newText = newValue.text

    if (newText.length < locked.length) {
        while (session.matchedCount > newText.length) {
            if (!session.backspace()) break
        }
        val afterBackspace = session.matchedText
        return TextFieldValue(
            text = afterBackspace,
            selection = TextRange(afterBackspace.length),
        )
    }

    val tail = if (newText.startsWith(locked)) {
        newText.substring(locked.length)
    } else {
        val commonLen = locked.commonPrefixWith(newText).length
        newText.substring(commonLen)
    }

    if (tail.isEmpty()) {
        return TextFieldValue(
            text = locked,
            selection = TextRange(locked.length),
        )
    }

    val graphemes = TypedIntentionSession.splitGraphemes(tail)
    val isSingleTokenImeCompositionOrCommit =
        (hadActiveComposition || newValue.composition != null) && tail.none { it.isWhitespace() }
    val maxAllowedGraphemes = if (isSingleTokenImeCompositionOrCommit) MAX_COMPOSED_TOKEN_GRAPHEMES else 2

    if (graphemes.size > maxAllowedGraphemes) {
        // Reject multi-word or bulk clipboard paste bypass attempts
        hapticEngine.resistanceDetent()
        return TextFieldValue(
            text = locked,
            selection = TextRange(locked.length),
        )
    }

    val nextExpected = session.peekNextGrapheme()
    val isExpectedNonAscii = nextExpected != null && nextExpected.any { it >= '\u0080' }
    if (newValue.composition != null &&
        isExpectedNonAscii &&
        graphemes.isNotEmpty() &&
        !session.wouldMatchGrapheme(graphemes.first())
    ) {
        // Preserve in-flight IME composition (Pinyin, Romaji->Kana, Hangul Jamo, dead-key accents)
        // until the composed candidate matches or is committed.
        val composedText = locked + tail
        val compStart = (newValue.composition?.start ?: locked.length).coerceIn(locked.length, composedText.length)
        val compEnd = (newValue.composition?.end ?: composedText.length).coerceIn(compStart, composedText.length)
        return TextFieldValue(
            text = composedText,
            selection = TextRange(composedText.length),
            composition = if (compStart <
                compEnd
            ) {
                TextRange(compStart, compEnd)
            } else {
                TextRange(locked.length, composedText.length)
            },
        )
    }

    for (grapheme in graphemes) {
        when (session.typeGrapheme(grapheme)) {
            TypedIntentionSession.MatchResult.Matched -> Unit
            TypedIntentionSession.MatchResult.Completed -> {
                hapticEngine.targetSnap()
                onCompleted()
                break
            }
            TypedIntentionSession.MatchResult.Mismatch -> {
                hapticEngine.resistanceDetent()
                break
            }
        }
    }

    val currentMatched = session.matchedText
    val preservedComposition = newValue.composition?.takeIf {
        !session.isComplete &&
            it.start >= 0 &&
            it.end <= currentMatched.length &&
            it.start < it.end
    }
    return TextFieldValue(
        text = currentMatched,
        selection = TextRange(currentMatched.length),
        composition = preservedComposition,
    )
}

/**
 * Full-screen Typed Intention anti-impulse checkpoint for guarded applications.
 *
 * Implements the mechanical lock-tumbler sensory contract:
 * - Plain black surface with edge-to-edge drawing and keyboard insets padding.
 * - Target phrase displayed in [SubtleGray], with matched characters illuminating to [PureWhite].
 * - Wrong characters are rejected with a firm resistance detent haptic without polluting the display.
 * - "Go back" button morphs into "Open" with a target snap when the phrase is complete.
 */
@Composable
fun TypedIntentionSurface(
    appLabel: String,
    onConfirmOpen: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    hapticEngine: HapticEngine = NoOpHapticEngine,
    overridePhrase: String? = null,
    embedded: Boolean = false,
) {
    BackHandler(enabled = !embedded) {
        onDismiss()
    }

    val context = LocalContext.current
    val targetPhrase = rememberSaveable(appLabel, overridePhrase) {
        if (overridePhrase != null) {
            overridePhrase
        } else {
            val phrases = context.resources.getStringArray(R.array.typed_intention_phrases)
            val selected = phrases[Random.nextInt(phrases.size)]
            if (selected.contains("%s")) {
                String.format(selected, appLabel)
            } else {
                selected
            }
        }
    }

    var matchedCount by rememberSaveable(targetPhrase) { mutableIntStateOf(0) }
    val session = remember(targetPhrase) {
        TypedIntentionSession(targetPhrase = targetPhrase, initialMatchedCount = matchedCount)
    }
    val isComplete = matchedCount >= session.targetPhrase.length && session.isComplete

    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val compactHeight = !embedded && LocalConfiguration.current.screenHeightDp < 440
    val focusRequester = remember { FocusRequester() }
    val currentIsComplete by rememberUpdatedState(isComplete)
    val currentEmbedded by rememberUpdatedState(embedded)

    fun dismissCompletedIme() {
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
        context.findActivity()?.let(ImeUtils::dismissIme)
    }

    LaunchedEffect(embedded, isComplete) {
        if (!embedded) {
            if (isComplete) {
                dismissCompletedIme()
            } else {
                focusRequester.requestFocus()
            }
        }
    }

    var textFieldValue by remember(session) {
        mutableStateOf(
            TextFieldValue(
                text = session.matchedText,
                selection = TextRange(session.matchedText.length),
            ),
        )
    }

    val baseLabelSmall = MaterialTheme.typography.labelSmall
    val headerStyle = remember(baseLabelSmall) {
        baseLabelSmall.copy(
            letterSpacing = 1.5.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }

    val colorScheme = MaterialTheme.colorScheme
    val onSurfaceColor = colorScheme.onSurface
    val onSurfaceVariantColor = colorScheme.onSurfaceVariant

    val containerModifier = if (embedded) {
        modifier
            .fillMaxWidth()
            .background(colorScheme.background)
            .pointerInput(Unit) {
                detectTapGestures {
                    if (!currentIsComplete) {
                        focusRequester.requestFocus()
                    }
                }
            }
            .padding(horizontal = 16.dp, vertical = 20.dp)
    } else {
        modifier
            .fillMaxSize()
            .background(colorScheme.background)
            .safeDrawingPadding()
            .imePadding()
            .pointerInput(Unit) {
                detectTapGestures {
                    if (!currentIsComplete) {
                        focusRequester.requestFocus()
                        if (!currentEmbedded) {
                            keyboardController?.show()
                        }
                    }
                }
            }
            .padding(horizontal = 24.dp, vertical = if (compactHeight) 8.dp else 24.dp)
    }

    val columnModifier = if (embedded) {
        Modifier
            .widthIn(max = MAX_TYPED_INTENTION_WIDTH)
            .fillMaxWidth()
    } else {
        Modifier
            .widthIn(max = MAX_TYPED_INTENTION_WIDTH)
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
    }

    Box(
        modifier = containerModifier,
        contentAlignment = if (embedded) Alignment.CenterStart else Alignment.Center,
    ) {
        Column(
            modifier = columnModifier.testTag("typed_intention_content_column"),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = stringResource(R.string.friction_typed_intention_header),
                style = headerStyle,
                color = onSurfaceVariantColor,
            )

            Spacer(modifier = Modifier.height(if (compactHeight) 6.dp else 16.dp))

            // Dual-tone illuminated phrase: matched text is onSurface, remaining is onSurfaceVariant
            val annotatedPhrase =
                remember(matchedCount, session.targetPhrase, onSurfaceColor, onSurfaceVariantColor) {
                    buildAnnotatedString {
                        withStyle(SpanStyle(color = onSurfaceColor)) {
                            append(session.matchedText)
                        }
                        withStyle(SpanStyle(color = onSurfaceVariantColor)) {
                            append(session.remainingText)
                        }
                    }
                }

            Text(
                text = annotatedPhrase,
                style = MaterialTheme.typography.headlineMedium,
                lineHeight = 36.sp,
                modifier = Modifier.testTag("typed_intention_phrase"),
            )

            Spacer(modifier = Modifier.height(if (compactHeight) 8.dp else 22.dp))

            // Action Button: "Go back" (SubtleGray) morphs into "Open" (PureWhite) with >= 48dp touch bounds
            AnimatedContent(
                targetState = isComplete,
                transitionSpec = {
                    fadeIn(
                        animationSpec = DryToastMotion.opticalTween(DryToastMotion.SHUTTER_OPEN_DURATION_MS),
                    ) togetherWith
                        fadeOut(animationSpec = DryToastMotion.opticalTween(DryToastMotion.SHUTTER_CLOSE_DURATION_MS))
                },
                label = "ActionButtonTransition",
            ) { complete ->
                Box(
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .testTag("typed_intention_action_button")
                        .clickable(role = Role.Button) {
                            if (complete) {
                                onConfirmOpen()
                            } else {
                                onDismiss()
                            }
                        },
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Text(
                        text = stringResource(if (complete) R.string.action_open else R.string.action_go_back),
                        style = MaterialTheme.typography.titleMedium,
                        color = if (complete) onSurfaceColor else onSurfaceVariantColor,
                    )
                }
            }
        }

        val matchedGraphemes = remember(matchedCount, session) { session.matchedGraphemeCount }
        val inputLabel = stringResource(R.string.friction_typed_intention_input_label, session.targetPhrase)
        val progressDescription = if (isComplete) {
            stringResource(R.string.friction_typed_intention_complete)
        } else {
            stringResource(
                R.string.friction_typed_intention_progress,
                matchedGraphemes,
                session.totalGraphemeCount,
            )
        }

        // Invisible text field capturing keyboard strokes with suggestions disabled and non-password semantics
        BasicTextField(
            value = textFieldValue,
            onValueChange = { newValue ->
                textFieldValue = processTypedIntentionInput(
                    previousValue = textFieldValue,
                    newValue = newValue,
                    session = session,
                    hapticEngine = hapticEngine,
                    onCompleted = {
                        if (!embedded) {
                            dismissCompletedIme()
                        }
                    },
                )
                matchedCount = session.matchedCount
            },
            readOnly = isComplete,
            modifier = Modifier
                .align(Alignment.TopStart)
                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                .fillMaxWidth()
                .height(48.dp)
                .alpha(0f)
                .semantics {
                    contentDescription = inputLabel
                    stateDescription = progressDescription
                }
                .testTag("typed_intention_input")
                .focusProperties {
                    canFocus = !isComplete
                }
                .focusRequester(focusRequester),
            keyboardOptions = typedIntentionKeyboardOptions(),
        )
    }
}
