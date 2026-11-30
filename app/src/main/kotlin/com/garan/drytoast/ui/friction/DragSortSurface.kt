package com.garan.drytoast.ui.friction

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import com.garan.drytoast.R
import com.garan.drytoast.core.friction.DragSortSession
import com.garan.drytoast.core.friction.DropResult
import com.garan.drytoast.core.friction.Vector2D
import com.garan.drytoast.core.port.HapticEngine
import com.garan.drytoast.core.port.NoOpHapticEngine
import com.garan.drytoast.ui.motion.DryToastMotion
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlin.math.hypot
import kotlin.random.Random

private val MAX_PLAYFIELD_WIDTH = 560.dp
private val MAX_PLAYFIELD_HEIGHT = 680.dp

private val GLYPH_DRAWABLES = listOf(
    R.drawable.ic_glyph_toast,
    R.drawable.ic_glyph_plate,
    R.drawable.ic_glyph_jam_jar,
    R.drawable.ic_glyph_egg_cup,
    R.drawable.ic_glyph_knife,
    R.drawable.ic_glyph_mug,
)

private val GLYPH_NAME_STRINGS = listOf(
    R.string.glyph_name_toast,
    R.string.glyph_name_plate,
    R.string.glyph_name_jam_jar,
    R.string.glyph_name_egg_cup,
    R.string.glyph_name_knife,
    R.string.glyph_name_mug,
)

/**
 * Full-screen sensory Drag-to-Match Icon Sorting friction checkpoint.
 *
 * Uses a single unified [Canvas] for both rendering and pointer input hit-testing so that:
 * 1. Target silhouettes and draggable glyphs share an identical pixel coordinate space.
 * 2. Drag gestures trigger draw-phase invalidation only (zero recomposition, zero relayout at 120Hz).
 * 3. Removing matched pairs never shifts Composable slot tables or corrupts gesture state.
 *
 * @param onConfirmOpen Dispatched when all pairs have been matched and user taps "Open".
 * @param onDismiss Dispatched when the user abandons the checkpoint (back key or "Go back").
 * @param hapticEngine Tactile feedback provider.
 * @param pairCount Number of glyph pairs to match (default 6).
 * @param seed Optional random seed for deterministic layout (e.g. screenshot tests).
 */
@Composable
fun DragSortSurface(
    onConfirmOpen: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    hapticEngine: HapticEngine = NoOpHapticEngine,
    pairCount: Int = 6,
    seed: Long? = null,
    embedded: Boolean = false,
    onDragActiveChanged: (Boolean) -> Unit = {},
) {
    BackHandler(enabled = !embedded, onBack = onDismiss)

    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val windowLayoutInfoFlow = remember(context, activity) {
        if (activity != null) {
            WindowInfoTracker.getOrCreate(context).windowLayoutInfo(activity)
        } else {
            emptyFlow()
        }
    }
    val windowLayoutInfo by windowLayoutInfoFlow.collectAsStateWithLifecycle(initialValue = null)
    val separatingFold = remember(windowLayoutInfo) {
        windowLayoutInfo?.displayFeatures
            ?.filterIsInstance<FoldingFeature>()
            ?.firstOrNull { it.isSeparating }
    }

    val currentHapticEngine by rememberUpdatedState(hapticEngine)
    val currentOnDragActiveChanged by rememberUpdatedState(onDragActiveChanged)
    DisposableEffect(Unit) {
        onDispose {
            currentOnDragActiveChanged(false)
        }
    }
    val coroutineScope = rememberCoroutineScope()
    val targetPainters = rememberGlyphPainters()
    val draggablePainters = rememberGlyphPainters()
    val activePainters = rememberGlyphPainters()

    val effectiveSeed = rememberSaveable(seed) { seed ?: Random.Default.nextLong() }
    var completedPairIds by rememberSaveable(pairCount, effectiveSeed) {
        mutableStateOf(intArrayOf())
    }
    val isComplete = completedPairIds.size >= pairCount

    val colorScheme = MaterialTheme.colorScheme
    val onSurfaceColor = colorScheme.onSurface
    val onSurfaceVariantColor = colorScheme.onSurfaceVariant
    val targetColorFilter = remember(onSurfaceVariantColor) {
        ColorFilter.tint(onSurfaceVariantColor.copy(alpha = 0.45f))
    }
    val draggableColorFilter = remember(onSurfaceColor) {
        ColorFilter.tint(onSurfaceColor)
    }

    val rootModifier = if (embedded) {
        modifier
            .fillMaxSize()
            .background(colorScheme.background)
            .testTag("drag_sort_surface")
    } else {
        modifier
            .fillMaxSize()
            .background(colorScheme.background)
            .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout))
            .testTag("drag_sort_surface")
    }

    val density = LocalDensity.current
    var stageBoundsInWindow by remember { mutableStateOf<Rect?>(null) }
    val hingePlacement = remember(separatingFold, stageBoundsInWindow, density) {
        computeHingeSafePlacement(
            separatingFold = separatingFold,
            stageWindowBounds = stageBoundsInWindow,
            density = density,
        )
    }

    Column(modifier = rootModifier) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .onGloballyPositioned { coords ->
                    stageBoundsInWindow = coords.boundsInWindow()
                }
                .padding(hingePlacement.padding),
            contentAlignment = hingePlacement.alignment,
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .widthIn(max = MAX_PLAYFIELD_WIDTH)
                    .heightIn(max = MAX_PLAYFIELD_HEIGHT)
                    .fillMaxSize(),
            ) {
                val widthPx = constraints.maxWidth.toFloat().coerceAtLeast(100f)
                val heightPx = constraints.maxHeight.toFloat().coerceAtLeast(100f)

                val iconSizePx = with(density) { 40.dp.toPx() }
                val activeIconSizePx = with(density) { 46.dp.toPx() }
                val itemRadiusPx = with(density) { 28.dp.toPx() }
                val tolerancePx = with(density) { 28.dp.toPx() }
                val grabRadiusPx = with(density) { 36.dp.toPx() }

                val normalDrawSize = remember(iconSizePx) { Size(iconSizePx, iconSizePx) }
                val activeDrawSize = remember(activeIconSizePx) { Size(activeIconSizePx, activeIconSizePx) }

                val session = remember(widthPx, heightPx, pairCount, effectiveSeed) {
                    val random = Random(effectiveSeed)
                    val pairs = DragSortSession.generateLayout(
                        pairCount = pairCount,
                        containerWidth = widthPx,
                        containerHeight = heightPx,
                        itemRadius = itemRadiusPx,
                        minPairSeparation = widthPx * 0.45f,
                        random = random,
                    )
                    DragSortSession(
                        pairs = pairs,
                        initiallyCompletedIds = completedPairIds.toSet(),
                    )
                }

                // Synchronous center coordinates for each draggable glyph in Canvas pixel space.
                // Read only inside pointerInput and Canvas DrawScope to avoid recomposition during 120Hz drags.
                val currentPositions = remember(session) {
                    mutableStateListOf<Offset>().apply {
                        for (pair in session.pairs) {
                            add(Offset(pair.startPosition.x, pair.startPosition.y))
                        }
                    }
                }
                val snapBackJobs = remember(session) { arrayOfNulls<Job>(session.pairs.size) }
                var unmatchedIds by remember(session) { mutableStateOf(session.unmatchedIds.toSet()) }
                var activeDragId by remember(session) { mutableStateOf<Int?>(null) }

                val canvasCd = stringResource(R.string.cd_drag_sort_canvas)
                val matchNextLabel = stringResource(R.string.action_match_next_pair)
                val matchedCount = (pairCount - unmatchedIds.size).coerceIn(0, pairCount)
                val progressStateDesc = if (isComplete) {
                    stringResource(R.string.drag_sort_complete_state, pairCount)
                } else {
                    stringResource(R.string.drag_sort_progress_state, matchedCount, pairCount)
                }
                val matchGlyphLabels = GLYPH_NAME_STRINGS.map { nameRes ->
                    stringResource(R.string.action_match_glyph_format, stringResource(nameRes))
                }

                fun matchSinglePairForAccessibility(targetId: Int? = null): Boolean {
                    val pairId = targetId?.takeIf { it in unmatchedIds }
                        ?: session.pairs.firstOrNull { it.id in unmatchedIds }?.id
                        ?: return false
                    snapBackJobs[pairId]?.cancel()
                    val pair = session.pairs[pairId]
                    val exactTarget = Offset(pair.targetPosition.x, pair.targetPosition.y)
                    currentPositions[pairId] = exactTarget
                    val result = session.drop(
                        id = pairId,
                        dropPosition = Vector2D(exactTarget.x, exactTarget.y),
                        toleranceRadius = tolerancePx,
                    )
                    if (result is DropResult.Match) {
                        currentHapticEngine.relaySnap()
                        val remaining = session.unmatchedIds.toSet()
                        unmatchedIds = remaining
                        completedPairIds = session.pairs
                            .map { it.id }
                            .filterNot { it in remaining }
                            .toIntArray()
                        if (session.isComplete) {
                            currentHapticEngine.targetSnap()
                        }
                        return true
                    }
                    return false
                }

                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .testTag("drag_sort_canvas")
                        .semantics {
                            role = Role.Button
                            contentDescription = canvasCd
                            liveRegion = LiveRegionMode.Polite
                            stateDescription = progressStateDesc
                            if (!isComplete) {
                                onClick(label = matchNextLabel) {
                                    matchSinglePairForAccessibility()
                                }
                                customActions = session.pairs
                                    .filter { it.id in unmatchedIds }
                                    .map { pair ->
                                        CustomAccessibilityAction(
                                            label = matchGlyphLabels[pair.id % matchGlyphLabels.size],
                                        ) {
                                            matchSinglePairForAccessibility(pair.id)
                                        }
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
                                matchSinglePairForAccessibility()
                            } else {
                                false
                            }
                        }
                        .pointerInput(session, grabRadiusPx, tolerancePx) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)

                                // Find the closest unmatched draggable glyph within grabRadiusPx
                                var closestId: Int? = null
                                var closestDist = Float.MAX_VALUE
                                for (pair in session.pairs) {
                                    val id = pair.id
                                    if (id in unmatchedIds) {
                                        val pos = currentPositions[id]
                                        val dist = hypot(down.position.x - pos.x, down.position.y - pos.y)
                                        if (dist <= grabRadiusPx && dist < closestDist) {
                                            closestDist = dist
                                            closestId = id
                                        }
                                    }
                                }

                                val draggedId = closestId ?: return@awaitEachGesture
                                snapBackJobs[draggedId]?.cancel()
                                activeDragId = draggedId
                                currentOnDragActiveChanged(true)
                                currentHapticEngine.rotaryDetent()

                                val completedNormally = try {
                                    drag(down.id) { change ->
                                        val delta = change.positionChange()
                                        change.consume()
                                        val current = currentPositions[draggedId]
                                        currentPositions[draggedId] = Offset(
                                            x = (current.x + delta.x).coerceIn(0f, widthPx),
                                            y = (current.y + delta.y).coerceIn(0f, heightPx),
                                        )
                                    }
                                } finally {
                                    currentOnDragActiveChanged(false)
                                }

                                activeDragId = null
                                val dropPos = currentPositions[draggedId]
                                val pair = session.pairs[draggedId]

                                if (completedNormally) {
                                    val result = session.drop(
                                        id = draggedId,
                                        dropPosition = Vector2D(dropPos.x, dropPos.y),
                                        toleranceRadius = tolerancePx,
                                    )
                                    when (result) {
                                        is DropResult.Match -> {
                                            currentHapticEngine.relaySnap()
                                            val remaining = session.unmatchedIds.toSet()
                                            unmatchedIds = remaining
                                            completedPairIds = session.pairs
                                                .map { it.id }
                                                .filterNot { it in remaining }
                                                .toIntArray()
                                            if (session.isComplete) {
                                                currentHapticEngine.targetSnap()
                                            }
                                        }
                                        is DropResult.Mismatch -> {
                                            currentHapticEngine.resistanceDetent()
                                            val startOffset = dropPos
                                            val targetOffset = Offset(pair.startPosition.x, pair.startPosition.y)
                                            snapBackJobs[draggedId] = coroutineScope.launch {
                                                Animatable(0f).animateTo(
                                                    targetValue = 1f,
                                                    animationSpec = DryToastMotion.opticalTween(120),
                                                ) {
                                                    currentPositions[draggedId] = lerp(
                                                        start = startOffset,
                                                        stop = targetOffset,
                                                        fraction = value,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                } else {
                                    // Gesture cancelled: smoothly return to start position
                                    val startOffset = dropPos
                                    val targetOffset = Offset(pair.startPosition.x, pair.startPosition.y)
                                    snapBackJobs[draggedId] = coroutineScope.launch {
                                        Animatable(0f).animateTo(
                                            targetValue = 1f,
                                            animationSpec = DryToastMotion.opticalTween(120),
                                        ) {
                                            currentPositions[draggedId] = lerp(
                                                start = startOffset,
                                                stop = targetOffset,
                                                fraction = value,
                                            )
                                        }
                                    }
                                }
                            }
                        },
                ) {
                    val halfIconPx = iconSizePx * 0.5f
                    val halfActiveIconPx = activeIconSizePx * 0.5f

                    // 1. Fixed Target Silhouettes (Grey, isolated painter to prevent draw-size cross-talk)
                    for (pair in session.pairs) {
                        if (pair.id in unmatchedIds) {
                            val painter = targetPainters[pair.id % targetPainters.size]
                            translate(
                                left = pair.targetPosition.x - halfIconPx,
                                top = pair.targetPosition.y - halfIconPx,
                            ) {
                                with(painter) {
                                    draw(size = normalDrawSize, colorFilter = targetColorFilter)
                                }
                            }
                        }
                    }

                    // 2. Inactive Draggable Foreground Glyphs (White)
                    for (pair in session.pairs) {
                        val id = pair.id
                        if (id in unmatchedIds && id != activeDragId) {
                            val pos = currentPositions[id]
                            val painter = draggablePainters[id % draggablePainters.size]
                            translate(
                                left = pos.x - halfIconPx,
                                top = pos.y - halfIconPx,
                            ) {
                                with(painter) {
                                    draw(size = normalDrawSize, colorFilter = draggableColorFilter)
                                }
                            }
                        }
                    }

                    // 3. Actively Dragged Foreground Glyph (White, drawn on top in Z-order with dedicated active painter)
                    val activeId = activeDragId
                    if (activeId != null && activeId in unmatchedIds) {
                        val pos = currentPositions[activeId]
                        val painter = activePainters[activeId % activePainters.size]
                        translate(
                            left = pos.x - halfActiveIconPx,
                            top = pos.y - halfActiveIconPx,
                        ) {
                            with(painter) {
                                draw(size = activeDrawSize, colorFilter = draggableColorFilter)
                            }
                        }
                    }
                }
            }
        }

        // Bottom Action Button: "Go back" (SubtleGray) morphs into "Open" (PureWhite)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = if (embedded) 16.dp else 24.dp, vertical = if (embedded) 6.dp else 18.dp),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .widthIn(max = MAX_PLAYFIELD_WIDTH)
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
                    label = "ActionButtonTransition",
                ) { complete ->
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            .testTag("drag_sort_action_button")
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
        }
    }
}

private data class HingeSafePlacement(
    val padding: PaddingValues = PaddingValues(0.dp),
    val alignment: Alignment = Alignment.Center,
)

private fun computeHingeSafePlacement(
    separatingFold: FoldingFeature?,
    stageWindowBounds: Rect?,
    density: Density,
): HingeSafePlacement {
    if (separatingFold == null || stageWindowBounds == null) {
        return HingeSafePlacement()
    }
    val foldRect = separatingFold.bounds
    return with(density) {
        when (separatingFold.orientation) {
            FoldingFeature.Orientation.VERTICAL -> {
                val overlapsHorizontally =
                    foldRect.left < stageWindowBounds.right && foldRect.right > stageWindowBounds.left
                if (!overlapsHorizontally) {
                    HingeSafePlacement()
                } else {
                    val leftPaneWidth = (foldRect.left - stageWindowBounds.left).coerceAtLeast(0f)
                    val rightPaneWidth = (stageWindowBounds.right - foldRect.right).coerceAtLeast(0f)
                    if (leftPaneWidth >= rightPaneWidth) {
                        val endPadPx = (stageWindowBounds.right - foldRect.left).coerceAtLeast(0f)
                        HingeSafePlacement(
                            padding = PaddingValues(end = endPadPx.toDp()),
                            alignment = Alignment.CenterStart,
                        )
                    } else {
                        val startPadPx = (foldRect.right - stageWindowBounds.left).coerceAtLeast(0f)
                        HingeSafePlacement(
                            padding = PaddingValues(start = startPadPx.toDp()),
                            alignment = Alignment.CenterEnd,
                        )
                    }
                }
            }
            FoldingFeature.Orientation.HORIZONTAL -> {
                val overlapsVertically =
                    foldRect.top < stageWindowBounds.bottom && foldRect.bottom > stageWindowBounds.top
                if (!overlapsVertically) {
                    HingeSafePlacement()
                } else {
                    val topPaneHeight = (foldRect.top - stageWindowBounds.top).coerceAtLeast(0f)
                    val bottomPaneHeight = (stageWindowBounds.bottom - foldRect.bottom).coerceAtLeast(0f)
                    if (topPaneHeight >= bottomPaneHeight) {
                        val bottomPadPx = (stageWindowBounds.bottom - foldRect.top).coerceAtLeast(0f)
                        HingeSafePlacement(
                            padding = PaddingValues(bottom = bottomPadPx.toDp()),
                            alignment = Alignment.TopCenter,
                        )
                    } else {
                        val topPadPx = (foldRect.bottom - stageWindowBounds.top).coerceAtLeast(0f)
                        HingeSafePlacement(
                            padding = PaddingValues(top = topPadPx.toDp()),
                            alignment = Alignment.BottomCenter,
                        )
                    }
                }
            }
            else -> HingeSafePlacement()
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
private fun rememberGlyphPainters(): List<Painter> {
    val p0 = painterResource(id = GLYPH_DRAWABLES[0])
    val p1 = painterResource(id = GLYPH_DRAWABLES[1])
    val p2 = painterResource(id = GLYPH_DRAWABLES[2])
    val p3 = painterResource(id = GLYPH_DRAWABLES[3])
    val p4 = painterResource(id = GLYPH_DRAWABLES[4])
    val p5 = painterResource(id = GLYPH_DRAWABLES[5])
    return remember(p0, p1, p2, p3, p4, p5) {
        listOf(p0, p1, p2, p3, p4, p5)
    }
}
