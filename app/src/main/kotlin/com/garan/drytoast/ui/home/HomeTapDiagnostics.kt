package com.garan.drytoast.ui.home

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.core.content.pm.PackageInfoCompat
import com.garan.drytoast.R

internal const val DIAGNOSTIC_TAP_REQUIRED_COUNT = 10
internal const val DIAGNOSTIC_TAP_MAX_INTERVAL_MS = 3_000L
internal const val DIAGNOSTIC_MAX_SHORT_TAP_DURATION_MS = 500L

private const val DEFAULT_VERSION_NAME = "0.1.0"
private const val DEFAULT_VERSION_CODE = 1L

internal data class AppBuildVersionInfo(val versionName: String, val versionCode: Long)

/**
 * Tracks consecutive short taps on the bare ambient Home canvas and triggers when
 * [requiredTaps] clean taps occur with no more than [maxIntervalMillis] between consecutive taps.
 */
internal class HomeTapDiagnosticTracker(
    private val requiredTaps: Int = DIAGNOSTIC_TAP_REQUIRED_COUNT,
    private val maxIntervalMillis: Long = DIAGNOSTIC_TAP_MAX_INTERVAL_MS,
) {
    var currentStreak: Int = 0
        private set

    private var lastTapUptimeMillis: Long = -1L

    fun recordTap(uptimeMillis: Long): Boolean {
        val elapsed = uptimeMillis - lastTapUptimeMillis
        currentStreak = if (currentStreak == 0 || elapsed < 0L || elapsed > maxIntervalMillis) {
            1
        } else {
            currentStreak + 1
        }
        lastTapUptimeMillis = uptimeMillis
        if (currentStreak >= requiredTaps) {
            reset()
            return true
        }
        return false
    }

    fun reset() {
        currentStreak = 0
        lastTapUptimeMillis = -1L
    }
}

internal fun resolveAppBuildVersionInfo(context: Context): AppBuildVersionInfo = runCatching {
    val packageInfo = context.packageManager.getPackageInfo(context.packageName, 0)
    val rawCode = PackageInfoCompat.getLongVersionCode(packageInfo)
    val rawName = packageInfo.versionName?.takeIf { it.isNotBlank() }
    AppBuildVersionInfo(
        versionName = rawName ?: DEFAULT_VERSION_NAME,
        versionCode = if (rawCode > 0L || rawName != null) rawCode else DEFAULT_VERSION_CODE,
    )
}.getOrDefault(
    AppBuildVersionInfo(
        versionName = DEFAULT_VERSION_NAME,
        versionCode = DEFAULT_VERSION_CODE,
    ),
)

internal fun formatHomeDiagnosticToastMessage(context: Context, isHardenedModeActive: Boolean): String {
    val versionInfo = resolveAppBuildVersionInfo(context)
    val hardenedStatus = context.getString(
        if (isHardenedModeActive) {
            R.string.hardened_mode_diagnostic_active
        } else {
            R.string.hardened_mode_diagnostic_inactive
        },
    )
    return context.getString(
        R.string.toast_home_diagnostics_format,
        versionInfo.versionName,
        versionInfo.versionCode,
        hardenedStatus,
    )
}

internal fun showHomeDiagnosticToast(context: Context, isHardenedModeActive: Boolean) {
    val message = formatHomeDiagnosticToastMessage(
        context = context,
        isHardenedModeActive = isHardenedModeActive,
    )
    Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
}

/**
 * Observes pointer gestures on [PointerEventPass.Final] without consuming any event:
 * - Increments [tracker] strictly on clean, single-pointer, unconsumed short taps on bare canvas.
 * - Immediately resets [tracker] if any child control or sibling gesture consumes the event,
 *   if movement exceeds touch slop, if hold duration reaches [maxShortTapDurationMillis], or if
 *   multi-touch occurs.
 */
internal fun Modifier.detectBareCanvasDiagnosticTaps(
    enabled: Boolean,
    tracker: HomeTapDiagnosticTracker,
    maxShortTapDurationMillis: Long = DIAGNOSTIC_MAX_SHORT_TAP_DURATION_MS,
    onTriggered: () -> Unit,
): Modifier = if (!enabled) {
    this
} else {
    pointerInput(tracker, maxShortTapDurationMillis) {
        val touchSlop = viewConfiguration.touchSlop
        awaitEachGesture {
            val firstEvent = awaitPointerEvent(PointerEventPass.Final)
            if (firstEvent.changes.size != 1) {
                tracker.reset()
                waitUntilAllPointersUp()
                return@awaitEachGesture
            }
            val down = firstEvent.changes.first()
            if (!down.pressed) {
                return@awaitEachGesture
            }
            val pointerId = down.id
            val downPosition = down.position
            val downUptimeMillis = down.uptimeMillis
            var invalidated = down.isConsumed

            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Final)
                if (event.changes.size > 1) {
                    invalidated = true
                }
                val change = event.changes.firstOrNull { it.id == pointerId }
                if (change == null) {
                    invalidated = true
                    if (event.changes.none { it.pressed }) {
                        tracker.reset()
                        break
                    }
                    continue
                }
                if (change.isConsumed) {
                    invalidated = true
                }
                if ((change.position - downPosition).getDistance() > touchSlop) {
                    invalidated = true
                }
                if (change.uptimeMillis - downUptimeMillis >= maxShortTapDurationMillis) {
                    invalidated = true
                }
                if (!change.pressed) {
                    if (event.changes.any { it.pressed }) {
                        invalidated = true
                        waitUntilAllPointersUp()
                    }
                    val durationMs = change.uptimeMillis - downUptimeMillis
                    if (!invalidated &&
                        change.changedToUp() &&
                        durationMs in 0L until maxShortTapDurationMillis
                    ) {
                        if (tracker.recordTap(change.uptimeMillis)) {
                            onTriggered()
                        }
                    } else {
                        tracker.reset()
                    }
                    break
                }
            }
        }
    }
}

private suspend fun AwaitPointerEventScope.waitUntilAllPointersUp() {
    while (true) {
        val event = awaitPointerEvent(PointerEventPass.Final)
        if (event.changes.none { it.pressed }) {
            break
        }
    }
}
