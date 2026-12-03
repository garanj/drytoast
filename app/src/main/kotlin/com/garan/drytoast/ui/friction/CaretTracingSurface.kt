package com.garan.drytoast.ui.friction

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.garan.drytoast.R
import com.garan.drytoast.core.port.HapticEngine
import com.garan.drytoast.core.port.NoOpHapticEngine
import com.garan.drytoast.ui.motion.DryToastMotion
import com.garan.drytoast.ui.theme.LocalToasterSceneColors
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.floor

private const val TICKS_PER_SLICE = 4 // 500ms escapement tick at 2s/slice
private const val SLICE_DROP_DURATION_MS = 120
private const val SLICE_POP_DURATION_MS = 110
private const val SLICE_RESET_DURATION_MS = 100

/**
 * Enforces a 1.0x time scale for intentional friction delays so that system-level
 * `animator_duration_scale = 0.0` (e.g. Battery Saver or Accessibility "Remove animations")
 * cannot bypass or fast-forward the checkpoint gate.
 */
private object UnscaledMotionDurationScale : MotionDurationScale {
    override val scaleFactor: Float get() = 1f
}

/**
 * Interactive Isometric 8-Slice Dualit Toaster friction checkpoint.
 *
 * Imposes an intentional hold-to-toast mechanical delay (default 16s = 8 slices × 2s):
 * - Idle (lever up): all 8 thick-cut tin-loaf slices rest up in their slots (dim, un-toasted).
 * - Hold lever down: lowers the lever and all 8 slices together so only their curved top crusts
 *   peek above the recessed slots; the rotary dial ticks clockwise (`clockworkTick` every 500ms)
 *   and every 2s the next slice springs up (`targetSnap`).
 * - Early release (< 16s): springs the lever and lowered slices back up and resets progress to 0.
 * - Completion (8 / 8 slices): fires `relaySnap`, snaps the lever up, and reveals "Open".
 *
 * All animation reads are deferred to the Draw phase inside [Modifier.drawWithCache] with
 * zero per-frame object allocations.
 *
 * @param onConfirmOpen Dispatched when all 8 slices pop and the user taps "Open".
 * @param onDismiss Dispatched when the user abandons the checkpoint.
 * @param hapticEngine Tactile feedback provider.
 * @param totalDurationMs Total hold duration across all 8 slices (default 16,000ms).
 * @param embedded When true, adapts sizing and disables BackHandler for Onboarding Page 3 preview.
 * @param onInteractionActiveChanged Notifies parent containers (e.g. Onboarding pager) while lever is held.
 */
@Composable
fun CaretTracingSurface(
    onConfirmOpen: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    hapticEngine: HapticEngine = NoOpHapticEngine,
    totalDurationMs: Long = 16_000L,
    embedded: Boolean = false,
    onInteractionActiveChanged: (Boolean) -> Unit = {},
) {
    BackHandler(enabled = !embedded, onBack = onDismiss)

    val currentHapticEngine by rememberUpdatedState(hapticEngine)
    val currentOnInteractionActiveChanged by rememberUpdatedState(onInteractionActiveChanged)

    var isHolding by remember { mutableStateOf(false) }
    var isAccessibleLatchActive by rememberSaveable { mutableStateOf(false) }
    var isComplete by rememberSaveable { mutableStateOf(false) }
    var lastObservedDurationMs by rememberSaveable { mutableLongStateOf(totalDurationMs) }
    var poppedCount by remember { mutableIntStateOf(if (isComplete) SLICE_COUNT else 0) }
    val effectiveHolding = isHolding || isAccessibleLatchActive

    // Continuous mechanical animation states read strictly inside draw phase
    val toastProgress = remember { Animatable(if (isComplete) SLICE_COUNT.toFloat() else 0f) }
    val leverProgress = remember { Animatable(0f) }
    val sliceOffsetsZ = remember { Array(SLICE_COUNT) { Animatable(0f) } }

    // Ensure parent pager / scroll container is always unlocked if composable is disposed mid-hold
    DisposableEffect(Unit) {
        onDispose {
            currentOnInteractionActiveChanged(false)
        }
    }

    // Reset full state only if totalDurationMs actually changes; preserve completed state across restoration
    LaunchedEffect(totalDurationMs) {
        if (lastObservedDurationMs != totalDurationMs) {
            lastObservedDurationMs = totalDurationMs
            isHolding = false
            isAccessibleLatchActive = false
            isComplete = false
            poppedCount = 0
            toastProgress.snapTo(0f)
            leverProgress.snapTo(0f)
            for (i in 0 until SLICE_COUNT) {
                sliceOffsetsZ[i].snapTo(0f)
            }
        } else if (isComplete) {
            poppedCount = SLICE_COUNT
            toastProgress.snapTo(SLICE_COUNT.toFloat())
            leverProgress.snapTo(0f)
            for (i in 0 until SLICE_COUNT) {
                sliceOffsetsZ[i].snapTo(0f)
            }
        }
    }

    // Active toasting sequence while lever is held down (via continuous touch or accessible latch)
    LaunchedEffect(effectiveHolding, totalDurationMs) {
        if (!effectiveHolding || isComplete) return@LaunchedEffect

        withContext(UnscaledMotionDurationScale) {
            currentHapticEngine.resistanceDetent()
            poppedCount = 0
            toastProgress.snapTo(0f)

            coroutineScope {
                // Lower carriage lever and all 8 slices together in mechanical lockstep
                launch {
                    leverProgress.animateTo(
                        targetValue = 1f,
                        animationSpec = DryToastMotion.opticalTween(SLICE_DROP_DURATION_MS),
                    )
                }
                for (i in 0 until SLICE_COUNT) {
                    launch {
                        sliceOffsetsZ[i].animateTo(
                            targetValue = SLICE_LOWERED_Z_OFFSET,
                            animationSpec = DryToastMotion.opticalTween(SLICE_DROP_DURATION_MS),
                        )
                    }
                }

                var lastPopped = 0
                var lastTick = 0

                toastProgress.animateTo(
                    targetValue = SLICE_COUNT.toFloat(),
                    animationSpec = tween(
                        durationMillis = totalDurationMs.coerceIn(1L, Int.MAX_VALUE.toLong()).toInt(),
                        easing = LinearEasing,
                    ),
                ) {
                    val v = value
                    val currentTick = floor(v * TICKS_PER_SLICE).toInt()
                    if (currentTick > lastTick) {
                        var shouldTick = false
                        for (tickStep in (lastTick + 1)..currentTick) {
                            if (tickStep % TICKS_PER_SLICE != 0 && tickStep < SLICE_COUNT * TICKS_PER_SLICE) {
                                shouldTick = true
                            }
                        }
                        if (shouldTick) {
                            currentHapticEngine.clockworkTick()
                        }
                        lastTick = currentTick
                    }

                    val newlyPopped = floor(v).toInt().coerceIn(0, SLICE_COUNT)
                    if (newlyPopped > lastPopped) {
                        for (idx in lastPopped until newlyPopped) {
                            if (idx < SLICE_COUNT - 1) {
                                launch {
                                    sliceOffsetsZ[idx].animateTo(
                                        targetValue = 0f,
                                        animationSpec = DryToastMotion.opticalTween(SLICE_POP_DURATION_MS),
                                    )
                                }
                                currentHapticEngine.targetSnap()
                            }
                        }
                        lastPopped = newlyPopped
                        poppedCount = newlyPopped
                    }
                }

                // All 8 slices reached: fire final relay snap and transition to completed state.
                // Completion spring-up of lever and final slice runs in LaunchedEffect(isComplete)
                // so flipping isHolding = false never cancels the in-flight spring animations.
                poppedCount = SLICE_COUNT
                currentHapticEngine.relaySnap()
                isComplete = true
                isHolding = false
                isAccessibleLatchActive = false
                currentOnInteractionActiveChanged(false)
            }
        }
    }

    // Completion spring-up: lever and final slice snap up without being cancelled by isHolding = false
    LaunchedEffect(isComplete) {
        if (!isComplete) return@LaunchedEffect
        coroutineScope {
            launch {
                leverProgress.animateTo(
                    targetValue = 0f,
                    animationSpec = DryToastMotion.opticalTween(SLICE_RESET_DURATION_MS),
                )
            }
            for (i in 0 until SLICE_COUNT) {
                if (sliceOffsetsZ[i].value != 0f) {
                    launch {
                        sliceOffsetsZ[i].animateTo(
                            targetValue = 0f,
                            animationSpec = DryToastMotion.opticalTween(SLICE_POP_DURATION_MS),
                        )
                    }
                }
            }
        }
    }

    // Early release: spring lever & lowered slices back up and reset timer to 0
    LaunchedEffect(effectiveHolding, isComplete) {
        if (effectiveHolding || isComplete) return@LaunchedEffect
        val hadProgress = toastProgress.value > 0f || leverProgress.value > 0f || poppedCount > 0
        if (!hadProgress) return@LaunchedEffect

        currentHapticEngine.rotaryDetent()
        poppedCount = 0

        coroutineScope {
            launch {
                toastProgress.animateTo(
                    targetValue = 0f,
                    animationSpec = DryToastMotion.opticalTween(SLICE_RESET_DURATION_MS),
                )
            }
            launch {
                leverProgress.animateTo(
                    targetValue = 0f,
                    animationSpec = DryToastMotion.opticalTween(SLICE_RESET_DURATION_MS),
                )
            }
            for (i in 0 until SLICE_COUNT) {
                launch {
                    sliceOffsetsZ[i].animateTo(
                        targetValue = 0f,
                        animationSpec = DryToastMotion.opticalTween(SLICE_RESET_DURATION_MS),
                    )
                }
            }
        }
    }

    val colorScheme = MaterialTheme.colorScheme
    val toasterColors = LocalToasterSceneColors.current
    val rootModifier = if (embedded) {
        modifier
            .fillMaxSize()
            .background(colorScheme.background)
            .testTag("caret_tracing_surface")
    } else {
        modifier
            .fillMaxSize()
            .background(colorScheme.background)
            .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout))
            .testTag("caret_tracing_surface")
    }

    val leverCd = stringResource(R.string.cd_toaster_lever)
    val latchActionLabel = stringResource(R.string.action_latch_toaster_lever)
    val releaseActionLabel = stringResource(R.string.action_release_toaster_lever)
    val idleHintText = stringResource(R.string.toaster_hint_idle)
    val stateDesc = when {
        isComplete -> stringResource(R.string.toaster_hint_ready, SLICE_COUNT)
        effectiveHolding -> stringResource(R.string.toaster_hint_holding, poppedCount, SLICE_COUNT)
        else -> idleHintText
    }
    val showIdleHint = !effectiveHolding && !isComplete

    fun toggleAccessibleLatch(): Boolean {
        if (isComplete) return false
        val nextLatch = !effectiveHolding
        isAccessibleLatchActive = nextLatch
        isHolding = false
        currentOnInteractionActiveChanged(nextLatch)
        return true
    }

    Column(modifier = rootModifier) {
        // Centered Isometric Dualit Toaster Stage — entire middle area acts as the hold-to-toast lever zone
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                .testTag("caret_tracing_lever")
                .semantics {
                    role = Role.Button
                    contentDescription = leverCd
                    liveRegion = LiveRegionMode.Polite
                    stateDescription = stateDesc
                    if (!isComplete) {
                        val actionLabel = if (effectiveHolding) releaseActionLabel else latchActionLabel
                        onClick(label = actionLabel) {
                            toggleAccessibleLatch()
                        }
                    }
                }
                .focusable()
                .onKeyEvent { keyEvent ->
                    if (!isComplete &&
                        keyEvent.type == KeyEventType.KeyUp &&
                        (
                            keyEvent.key == Key.Enter ||
                                keyEvent.key == Key.NumPadEnter ||
                                keyEvent.key == Key.Spacebar ||
                                keyEvent.key == Key.DirectionCenter
                            )
                    ) {
                        toggleAccessibleLatch()
                    } else {
                        false
                    }
                }
                .pointerInput(isComplete) {
                    if (isComplete) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        isAccessibleLatchActive = false
                        isHolding = true
                        currentOnInteractionActiveChanged(true)
                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id }
                                if (change == null || !change.pressed) {
                                    break
                                }
                                change.consume()
                            }
                        } finally {
                            isHolding = false
                            currentOnInteractionActiveChanged(false)
                        }
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            val canvasSide = if (embedded) {
                216.dp
            } else {
                val hintReserve = 28.dp
                val maxCanvasWidth = (maxWidth.coerceAtMost(420.dp) - 16.dp).coerceAtLeast(96.dp)
                val maxCanvasHeight = (maxHeight - hintReserve).coerceAtLeast(96.dp)
                minOf(maxCanvasWidth, maxCanvasHeight)
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(canvasSide)
                        .testTag("caret_tracing_canvas")
                        .drawWithCache {
                            if (size.width <= 0f || size.height <= 0f) {
                                return@drawWithCache onDrawBehind {}
                            }
                            val scene = CachedToasterScene(size.width, size.height)
                            onDrawBehind {
                                scene.drawScene(
                                    scope = this,
                                    poppedCount = poppedCount,
                                    dialFraction = toastProgress.value / SLICE_COUNT.toFloat(),
                                    leverFraction = leverProgress.value,
                                    isHolding = isHolding,
                                    sliceOffsetsZ = sliceOffsetsZ,
                                    colors = toasterColors,
                                )
                            }
                        },
                )

                if (!embedded) {
                    Spacer(modifier = Modifier.height(8.dp))
                }

                // Show only the idle "Hold lever down to toast" cue; keep space reserved so the toaster never jumps
                Text(
                    text = idleHintText,
                    style = MaterialTheme.typography.labelMedium,
                    color = colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .alpha(if (showIdleHint) 1f else 0f)
                        .testTag("caret_tracing_status_hint"),
                )
            }
        }

        // Bottom Action Button: "Go back" morphs into "Open" with >= 48dp touch target
        val compactHeight = !embedded && LocalConfiguration.current.screenHeightDp < 440
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = if (embedded) 16.dp else 24.dp,
                    vertical = when {
                        embedded -> 8.dp
                        compactHeight -> 8.dp
                        else -> 20.dp
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .widthIn(max = 420.dp)
                    .fillMaxWidth(),
                contentAlignment = Alignment.CenterStart,
            ) {
                AnimatedContent(
                    targetState = isComplete,
                    transitionSpec = {
                        fadeIn(
                            animationSpec = DryToastMotion.opticalTween(DryToastMotion.SHUTTER_OPEN_DURATION_MS),
                        ) togetherWith
                            fadeOut(
                                animationSpec = DryToastMotion.opticalTween(DryToastMotion.SHUTTER_CLOSE_DURATION_MS),
                            )
                    },
                    label = "CaretTracingActionButtonTransition",
                ) { complete ->
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            .testTag("caret_tracing_action_button")
                            .clickable(role = Role.Button) {
                                if (complete) {
                                    onConfirmOpen()
                                } else {
                                    onDismiss()
                                }
                            }
                            .padding(horizontal = 4.dp, vertical = 8.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        Text(
                            text = stringResource(if (complete) R.string.action_open else R.string.action_go_back),
                            style = MaterialTheme.typography.titleMedium,
                            color = if (complete) colorScheme.onSurface else colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}
