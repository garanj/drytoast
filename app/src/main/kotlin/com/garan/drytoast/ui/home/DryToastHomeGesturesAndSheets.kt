package com.garan.drytoast.ui.home

import android.content.res.Resources
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.garan.drytoast.R
import com.garan.drytoast.core.model.AntiMetrics
import com.garan.drytoast.core.model.ProfileCapability
import com.garan.drytoast.core.model.ProfileCapabilityIssue
import kotlinx.collections.immutable.ImmutableList
import kotlin.math.abs

internal object LocalizedAntiMetricsFormatter {

    fun formatRestDuration(resources: Resources, durationMs: Long): String {
        val clamped = durationMs.coerceAtLeast(0L)
        if (clamped < 60_000L) {
            return resources.getString(R.string.status_rest_under_1m)
        }
        val totalMinutes = clamped / 60_000L
        val hours = totalMinutes / 60L
        val minutes = totalMinutes % 60L
        val days = hours / 24L
        val remainingHours = hours % 24L

        return when {
            days > 0 -> if (remainingHours > 0) {
                resources.getString(R.string.status_rest_days_hours_format, days, remainingHours)
            } else {
                resources.getString(R.string.status_rest_days_format, days)
            }
            hours > 0 -> if (minutes > 0) {
                resources.getString(R.string.status_rest_hours_minutes_format, hours, minutes)
            } else {
                resources.getString(R.string.status_rest_hours_format, hours)
            }
            else -> resources.getString(R.string.status_rest_minutes_format, minutes)
        }
    }

    fun formatUnlocks(resources: Resources, count: Int): String = when (count) {
        1 -> resources.getString(R.string.status_unlocks_one)
        else -> resources.getString(R.string.status_unlocks_format, count)
    }

    fun formatStatus(
        resources: Resources,
        metrics: AntiMetrics,
        showUnlocks: Boolean = true,
        showRest: Boolean = true,
    ): String {
        val restPart = if (showRest) metrics.restDurationMs?.let { formatRestDuration(resources, it) } else null
        val unlockPart = if (showUnlocks) formatUnlocks(resources, metrics.unlockCount) else null
        return when {
            restPart != null && unlockPart != null -> "$restPart  ·  $unlockPart"
            restPart != null -> restPart
            unlockPart != null -> unlockPart
            else -> ""
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
internal fun CapabilityFaultBottomSheet(
    issues: ImmutableList<ProfileCapabilityIssue>,
    onGrantPermission: (ProfileCapability) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val primaryCapability = issues.firstOrNull()?.missingCapabilities?.firstOrNull()
        ?: ProfileCapability.EXACT_ALARM

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
        modifier = Modifier.semantics { testTagsAsResourceId = true },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 24.dp)
                .padding(bottom = 24.dp)
                .testTag(CAPABILITY_FAULT_SHEET_TEST_TAG),
        ) {
            Text(
                text = stringResource(R.string.capability_fault_sheet_title),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.capability_fault_sheet_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(12.dp))

            val exactAlarmLabel = stringResource(R.string.capability_fault_exact_alarm)
            val backgroundLocationLabel = stringResource(R.string.capability_fault_background_location)
            val nfcHardwareLabel = stringResource(R.string.capability_fault_nfc_hardware)
            val cameraAccessLabel = stringResource(R.string.capability_fault_camera_access)

            issues.forEach { issue ->
                val issueCapability = issue.missingCapabilities.firstOrNull() ?: primaryCapability
                ListItem(
                    leadingContent = {
                        ActiveProfileSquareBadge(profile = issue.profile)
                    },
                    headlineContent = {
                        Text(
                            text = issue.profile.name,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    },
                    supportingContent = {
                        Text(
                            text = issue.missingCapabilities.joinToString(", ") { cap ->
                                when (cap) {
                                    ProfileCapability.EXACT_ALARM -> exactAlarmLabel
                                    ProfileCapability.BACKGROUND_LOCATION -> backgroundLocationLabel
                                    ProfileCapability.NFC_HARDWARE_ENABLED -> nfcHardwareLabel
                                    ProfileCapability.CAMERA_ACCESS -> cameraAccessLabel
                                }
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.clickable { onGrantPermission(issueCapability) },
                )
            }

            Spacer(modifier = Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            ) {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag(CAPABILITY_FAULT_DISMISS_BUTTON_TEST_TAG),
                ) {
                    Text(stringResource(R.string.action_dismiss))
                }
                Button(
                    onClick = { onGrantPermission(primaryCapability) },
                    modifier = Modifier.testTag(CAPABILITY_FAULT_GRANT_BUTTON_TEST_TAG),
                ) {
                    Text(stringResource(R.string.action_grant_permission))
                }
            }
        }
    }
}

/**
 * Self-contained custom long-press modifier that waits [longPressTimeoutMillis] before invoking
 * [onLongClick] without mutating [androidx.compose.ui.platform.LocalViewConfiguration] on the
 * layout hierarchy. Keeps [onLongClick] via [rememberUpdatedState] so recompositions (such as
 * minute clock ticks) never cancel an in-progress hold.
 */
@Composable
internal fun Modifier.customLongClickable(
    longPressTimeoutMillis: Long = SETTINGS_LONG_PRESS_TIMEOUT_MS,
    onLongClickLabel: String? = null,
    onLongClick: () -> Unit,
): Modifier {
    val latestOnLongClick by rememberUpdatedState(onLongClick)
    return this
        .semantics {
            onLongClick(label = onLongClickLabel) {
                latestOnLongClick()
                true
            }
        }
        .pointerInput(longPressTimeoutMillis) {
            awaitEachGesture {
                val down = awaitFirstDown()
                val touchSlop = viewConfiguration.touchSlop
                val releasedOrCancelledEarly = withTimeoutOrNull(longPressTimeoutMillis) {
                    while (true) {
                        val event = awaitPointerEvent()
                        if (event.changes.none { it.pressed }) {
                            return@withTimeoutOrNull true
                        }
                        if (event.changes.any { it.isConsumed }) {
                            return@withTimeoutOrNull true
                        }
                        val activeChange = event.changes.firstOrNull { it.id == down.id } ?: event.changes.first()
                        if ((activeChange.position - down.position).getDistance() > touchSlop) {
                            return@withTimeoutOrNull true
                        }
                    }
                    @Suppress("UNREACHABLE_CODE")
                    true
                }
                if (releasedOrCancelledEarly == null) {
                    latestOnLongClick()
                    do {
                        val event = awaitPointerEvent()
                        event.changes.forEach { it.consume() }
                    } while (event.changes.any { it.pressed })
                }
            }
        }
}

/**
 * Detects an upward vertical swipe anywhere on the home canvas to activate search.
 *
 * Yields cleanly to child taps, long presses, and scrollable children by leaving the
 * initial down event unconsumed and aborting if a child consumes vertical drag movement.
 */
internal fun Modifier.swipeUpToOpenSearch(
    enabled: Boolean,
    drytoast: Dp = SWIPE_UP_SEARCH_drytoast,
    onSwipeUp: () -> Unit,
): Modifier = if (!enabled) {
    this
} else {
    pointerInput(drytoast) {
        val dryToastPx = drytoast.toPx()
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            var triggered = false
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) break
                if (triggered) {
                    change.consume()
                    continue
                }
                if (change.isConsumed) {
                    break
                }
                val dx = change.position.x - down.position.x
                val dy = change.position.y - down.position.y
                if (dy <= -dryToastPx && abs(dy) > abs(dx)) {
                    change.consume()
                    triggered = true
                    onSwipeUp()
                }
            }
        }
    }
}

@Composable
internal fun ActiveFrictionCheckpointHost(
    activeFriction: com.garan.drytoast.ui.search.ActiveFrictionGate,
    hapticEngine: com.garan.drytoast.core.port.HapticEngine,
    onConfirmOpen: () -> Unit,
    onDismiss: () -> Unit,
) {
    when (val policy = activeFriction.policy) {
        is com.garan.drytoast.core.model.FrictionPolicy.DragSort -> {
            com.garan.drytoast.ui.friction.DragSortSurface(
                pairCount = policy.pairCount,
                onConfirmOpen = onConfirmOpen,
                onDismiss = onDismiss,
                hapticEngine = hapticEngine,
            )
        }
        is com.garan.drytoast.core.model.FrictionPolicy.TimedDelay -> {
            com.garan.drytoast.ui.friction.CaretTracingSurface(
                totalDurationMs = policy.seconds * 1000L,
                onConfirmOpen = onConfirmOpen,
                onDismiss = onDismiss,
                hapticEngine = hapticEngine,
            )
        }
        is com.garan.drytoast.core.model.FrictionPolicy.TypedIntention,
        is com.garan.drytoast.core.model.FrictionPolicy.SessionBudget,
        -> {
            com.garan.drytoast.ui.friction.TypedIntentionSurface(
                appLabel = activeFriction.app.label,
                onConfirmOpen = onConfirmOpen,
                onDismiss = onDismiss,
                hapticEngine = hapticEngine,
            )
        }
    }
}

@Composable
internal fun ConfirmBlackWallpaperDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = stringResource(R.string.dialog_black_wallpaper_title)) },
        text = { Text(text = stringResource(R.string.dialog_black_wallpaper_message)) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(text = stringResource(R.string.action_apply))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(R.string.action_cancel))
            }
        },
    )
}
