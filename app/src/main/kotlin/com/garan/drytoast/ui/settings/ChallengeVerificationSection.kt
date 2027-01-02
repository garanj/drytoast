package com.garan.drytoast.ui.settings

import android.app.Activity
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.app.MultiWindowModeChangedInfo
import androidx.core.app.OnMultiWindowModeChangedProvider
import androidx.core.util.Consumer
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.garan.drytoast.R
import com.garan.drytoast.core.security.ChallengeResponseVerifier
import com.garan.drytoast.core.security.VerificationDomain
import com.garan.drytoast.ui.util.ImeUtils.findActivity

internal const val MAX_CHALLENGE_FAILED_ATTEMPTS = 3

@Composable
internal fun ChallengeVerificationSection(
    domain: VerificationDomain,
    confirmButtonText: String,
    confirmButtonTestTag: String,
    cancelButtonTestTag: String,
    onVerified: () -> Unit,
    onCancel: () -> Unit,
    initialChallenge: String? = null,
    nowEpochMillisProvider: () -> Long = System::currentTimeMillis,
    isMultiWindowOverride: Boolean? = null,
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val lifecycleOwner = LocalLifecycleOwner.current
    val windowInfo = LocalWindowInfo.current
    val keypadFocusRequester = remember { FocusRequester() }

    val isMultiWindow = rememberIsInMultiWindowMode(
        activity = activity,
        override = isMultiWindowOverride,
    )

    var challenge by rememberSaveable(initialChallenge) {
        mutableStateOf(initialChallenge ?: ChallengeResponseVerifier.generateChallenge())
    }
    var lastVisibleChallenge by rememberSaveable(initialChallenge) {
        mutableStateOf(challenge)
    }
    var enteredCode by rememberSaveable { mutableStateOf("") }
    var hasError by rememberSaveable { mutableStateOf(false) }
    var failedAttempts by rememberSaveable { mutableIntStateOf(0) }
    var lastObservedMultiWindow by rememberSaveable { mutableStateOf(isMultiWindow) }
    var hadWindowFocus by remember { mutableStateOf(false) }

    val rotateChallenge: () -> Unit = {
        var next = ChallengeResponseVerifier.generateChallenge(previousChallenge = challenge)
        while (next == lastVisibleChallenge) {
            next = ChallengeResponseVerifier.generateChallenge(previousChallenge = challenge)
        }
        challenge = next
        if (!isMultiWindow) {
            lastVisibleChallenge = next
        }
        enteredCode = ""
        hasError = false
        failedAttempts = 0
    }

    val appendDigit: (Int) -> Unit = { digit ->
        if (enteredCode.length < ChallengeResponseVerifier.RESPONSE_CODE_LENGTH) {
            enteredCode += digit.toString()
            hasError = false
        }
    }

    val submitVerification: () -> Unit = {
        if (enteredCode.length == ChallengeResponseVerifier.RESPONSE_CODE_LENGTH) {
            val valid = ChallengeResponseVerifier.verify(
                domain = domain,
                challenge = challenge,
                responseCode = enteredCode,
                nowEpochMillis = nowEpochMillisProvider(),
            )
            if (valid) {
                failedAttempts = 0
                onVerified()
            } else {
                val nextFailures = failedAttempts + 1
                if (nextFailures >= MAX_CHALLENGE_FAILED_ATTEMPTS) {
                    rotateChallenge()
                    hasError = true
                } else {
                    failedAttempts = nextFailures
                    hasError = true
                    enteredCode = ""
                }
            }
        }
    }

    LaunchedEffect(isMultiWindow) {
        if (lastObservedMultiWindow != isMultiWindow) {
            lastObservedMultiWindow = isMultiWindow
            rotateChallenge()
        }
        if (!isMultiWindow) {
            lastVisibleChallenge = challenge
            runCatching { keypadFocusRequester.requestFocus() }
        }
    }

    DisposableEffect(lifecycleOwner, activity) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE && activity?.isChangingConfigurations != true) {
                rotateChallenge()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val isWindowFocused = windowInfo.isWindowFocused
    LaunchedEffect(isWindowFocused) {
        if (isWindowFocused) {
            hadWindowFocus = true
        } else if (hadWindowFocus && activity?.isChangingConfigurations != true) {
            hadWindowFocus = false
            rotateChallenge()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(HardenedModeTestTags.CHALLENGE_SECTION)
            .onPreviewKeyEvent { keyEvent ->
                if (isMultiWindow || keyEvent.type != KeyEventType.KeyDown) {
                    return@onPreviewKeyEvent false
                }
                val digit = keyToDigit(keyEvent.key)
                when {
                    digit != null -> {
                        appendDigit(digit)
                        true
                    }
                    keyEvent.key == Key.Backspace -> {
                        if (enteredCode.isNotEmpty()) {
                            enteredCode = enteredCode.dropLast(1)
                            hasError = false
                        }
                        true
                    }
                    keyEvent.key == Key.Delete -> {
                        enteredCode = ""
                        hasError = false
                        true
                    }
                    keyEvent.key == Key.Escape && enteredCode.isNotEmpty() -> {
                        enteredCode = ""
                        hasError = false
                        true
                    }
                    (keyEvent.key == Key.Enter || keyEvent.key == Key.NumPadEnter) &&
                        enteredCode.length == ChallengeResponseVerifier.RESPONSE_CODE_LENGTH -> {
                        submitVerification()
                        true
                    }
                    else -> false
                }
            },
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .focusRequester(keypadFocusRequester)
                .focusable(),
        )
        if (isMultiWindow) {
            Text(
                text = stringResource(R.string.challenge_multi_window_blocked),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.testTag(HardenedModeTestTags.CHALLENGE_MULTI_WINDOW_NOTICE),
            )
        } else {
            Text(
                text = stringResource(R.string.challenge_code_supporting),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(2.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.weight(0.42f),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.challenge_code_label),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = challenge,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.testTag(HardenedModeTestTags.CHALLENGE_CODE_VALUE),
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(2.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.weight(0.58f),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.challenge_response_label),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        val formattedResponse = buildString {
                            for (i in 0 until ChallengeResponseVerifier.RESPONSE_CODE_LENGTH) {
                                if (i > 0) append(' ')
                                append(if (i < enteredCode.length) enteredCode[i] else '·')
                            }
                        }
                        Text(
                            text = formattedResponse,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.testTag(HardenedModeTestTags.RESPONSE_CODE_DISPLAY),
                        )
                    }
                }
            }

            if (hasError) {
                Text(
                    text = stringResource(R.string.challenge_error_invalid_code),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag(HardenedModeTestTags.CHALLENGE_ERROR_TEXT),
                )
            }

            val digitRows = listOf(
                listOf(1, 2, 3),
                listOf(4, 5, 6),
                listOf(7, 8, 9),
            )
            for (rowDigits in digitRows) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    for (digit in rowDigits) {
                        OutlinedButton(
                            onClick = { appendDigit(digit) },
                            shape = RoundedCornerShape(2.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag(HardenedModeTestTags.keypadDigitTag(digit)),
                        ) {
                            Text(
                                text = digit.toString(),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                OutlinedButton(
                    onClick = {
                        enteredCode = ""
                        hasError = false
                    },
                    shape = RoundedCornerShape(2.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag(HardenedModeTestTags.KEYPAD_CLEAR),
                ) {
                    Text(
                        text = stringResource(R.string.challenge_keypad_clear),
                        style = MaterialTheme.typography.labelLarge,
                    )
                }

                OutlinedButton(
                    onClick = { appendDigit(0) },
                    shape = RoundedCornerShape(2.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag(HardenedModeTestTags.keypadDigitTag(0)),
                ) {
                    Text(
                        text = "0",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }

                OutlinedButton(
                    onClick = {
                        if (enteredCode.isNotEmpty()) {
                            enteredCode = enteredCode.dropLast(1)
                            hasError = false
                        }
                    },
                    shape = RoundedCornerShape(2.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag(HardenedModeTestTags.KEYPAD_BACKSPACE),
                ) {
                    Text(
                        text = stringResource(R.string.challenge_keypad_backspace),
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
        }

        if (!isMultiWindow && androidx.compose.ui.platform.LocalDensity.current.fontScale >= 1.25f) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = submitVerification,
                    enabled = enteredCode.length == ChallengeResponseVerifier.RESPONSE_CODE_LENGTH,
                    shape = RoundedCornerShape(2.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag(confirmButtonTestTag),
                ) {
                    Text(
                        text = confirmButtonText,
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
                OutlinedButton(
                    onClick = onCancel,
                    shape = RoundedCornerShape(2.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag(cancelButtonTestTag),
                ) {
                    Text(
                        text = stringResource(R.string.action_cancel),
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onCancel,
                    shape = RoundedCornerShape(2.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                    modifier = Modifier
                        .weight(if (isMultiWindow) 1f else 0.35f)
                        .heightIn(min = 48.dp)
                        .testTag(cancelButtonTestTag),
                ) {
                    Text(
                        text = stringResource(R.string.action_cancel),
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                }

                if (!isMultiWindow) {
                    Button(
                        onClick = submitVerification,
                        enabled = enteredCode.length == ChallengeResponseVerifier.RESPONSE_CODE_LENGTH,
                        shape = RoundedCornerShape(2.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                        modifier = Modifier
                            .weight(0.65f)
                            .heightIn(min = 48.dp)
                            .testTag(confirmButtonTestTag),
                    ) {
                        Text(
                            text = confirmButtonText,
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun rememberIsInMultiWindowMode(activity: Activity?, override: Boolean?): Boolean {
    var inMultiWindow by remember(activity) {
        mutableStateOf(activity?.isInMultiWindowMode == true)
    }
    DisposableEffect(activity) {
        val provider = activity as? OnMultiWindowModeChangedProvider
        if (provider == null) {
            onDispose {}
        } else {
            inMultiWindow = activity.isInMultiWindowMode
            val listener = Consumer<MultiWindowModeChangedInfo> { info ->
                inMultiWindow = info.isInMultiWindowMode
            }
            provider.addOnMultiWindowModeChangedListener(listener)
            onDispose {
                provider.removeOnMultiWindowModeChangedListener(listener)
            }
        }
    }
    return override ?: inMultiWindow
}

internal fun keyToDigit(key: Key): Int? = when (key) {
    Key.Zero, Key.NumPad0 -> 0
    Key.One, Key.NumPad1 -> 1
    Key.Two, Key.NumPad2 -> 2
    Key.Three, Key.NumPad3 -> 3
    Key.Four, Key.NumPad4 -> 4
    Key.Five, Key.NumPad5 -> 5
    Key.Six, Key.NumPad6 -> 6
    Key.Seven, Key.NumPad7 -> 7
    Key.Eight, Key.NumPad8 -> 8
    Key.Nine, Key.NumPad9 -> 9
    else -> null
}
