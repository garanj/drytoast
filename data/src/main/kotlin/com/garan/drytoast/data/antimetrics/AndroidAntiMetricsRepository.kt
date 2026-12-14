package com.garan.drytoast.data.antimetrics

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.garan.drytoast.core.model.AntiMetrics
import com.garan.drytoast.core.port.AntiMetricsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Android implementation of [AntiMetricsRepository].
 * Backed by lightweight SharedPreferences for instantaneous Frame 0 read availability without coroutine lag.
 *
 * Power Efficiency Guarantee:
 * - Listens exclusively to OS display pipeline events (ACTION_SCREEN_OFF, ACTION_USER_PRESENT, ACTION_DATE_CHANGED).
 * - Zero background polling, zero WakeLocks, zero AlarmManager wakeups.
 * - While the device sleeps, CPU usage is 0%.
 */
class AndroidAntiMetricsRepository(
    context: Context,
    private val zoneIdProvider: () -> ZoneId = { ZoneId.systemDefault() },
    private val elapsedRealtimeProvider: () -> Long = { SystemClock.elapsedRealtime() },
    registerSystemReceiver: Boolean = true,
    private val onScreenOffListener: (() -> Unit)? = null,
    private val onUnlockListener: (() -> Unit)? = null,
    private val onScreenOnListener: (() -> Unit)? = null,
) : AntiMetricsRepository {

    private val appContext = context.applicationContext ?: context
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val lock = Any()

    @Volatile
    private var registeredReceiver: BroadcastReceiver? = null

    private val _metrics = MutableStateFlow(loadInitialMetrics())
    override val metrics: StateFlow<AntiMetrics> = _metrics.asStateFlow()

    init {
        if (registerSystemReceiver) {
            synchronized(lock) {
                val filter = IntentFilter().apply {
                    addAction(Intent.ACTION_SCREEN_OFF)
                    addAction(Intent.ACTION_SCREEN_ON)
                    addAction(Intent.ACTION_USER_PRESENT)
                    addAction(Intent.ACTION_DATE_CHANGED)
                    addAction(Intent.ACTION_TIME_CHANGED)
                    addAction(Intent.ACTION_TIMEZONE_CHANGED)
                }
                val receiver = object : BroadcastReceiver() {
                    override fun onReceive(c: Context?, intent: Intent?) {
                        when (intent?.action) {
                            Intent.ACTION_SCREEN_OFF -> onScreenOff()
                            Intent.ACTION_SCREEN_ON -> onScreenOnListener?.invoke()
                            Intent.ACTION_USER_PRESENT -> onUnlock()
                            Intent.ACTION_DATE_CHANGED,
                            Intent.ACTION_TIME_CHANGED,
                            Intent.ACTION_TIMEZONE_CHANGED,
                            -> refreshForCurrentDate()
                        }
                    }
                }
                // All 6 actions in `filter` are kernel-enforced AOSP `<protected-broadcast>`s (unspoofable
                // by third-party apps). `RECEIVER_EXPORTED` is required on Android 14+ because
                // `ACTION_USER_PRESENT` is broadcast by `com.android.systemui` (an app-range UID, not
                // `SYSTEM_UID = 1000`), which `BroadcastQueue` silently drops under `RECEIVER_NOT_EXPORTED`.
                ContextCompat.registerReceiver(
                    appContext,
                    receiver,
                    filter,
                    ContextCompat.RECEIVER_EXPORTED,
                )
                registeredReceiver = receiver
            }
        }
    }

    /**
     * Clears persisted and in-memory anti-metrics state atomically for test isolation.
     */
    fun clearForTesting() {
        synchronized(lock) {
            prefs.edit().clear().commit()
            _metrics.value = AntiMetrics(restDurationMs = null, unlockCount = 0)
        }
    }

    /**
     * Unregisters this repository instance's [BroadcastReceiver] idempotently.
     */
    fun unregister() {
        synchronized(lock) {
            registeredReceiver?.let { receiver ->
                try {
                    appContext.unregisterReceiver(receiver)
                } catch (_: IllegalArgumentException) {
                    // Already unregistered
                }
                registeredReceiver = null
            }
        }
    }

    private fun loadInitialMetrics(): AntiMetrics = synchronized(lock) {
        val storedDate = prefs.getString(KEY_LAST_UNLOCK_DATE, null)
        val todayDate = LocalDate.now(zoneIdProvider()).toString()
        val count = if (storedDate == todayDate) {
            prefs.getInt(KEY_UNLOCK_COUNT, 0)
        } else {
            0
        }
        val lastRest = if (prefs.contains(KEY_LAST_REST_DURATION)) {
            prefs.getLong(KEY_LAST_REST_DURATION, 0L)
        } else {
            null
        }
        AntiMetrics(
            restDurationMs = lastRest,
            unlockCount = count,
        )
    }

    override fun onScreenOff(timestampMs: Long) {
        synchronized(lock) {
            prefs.edit()
                .putLong(KEY_SCREEN_OFF_TIMESTAMP, timestampMs)
                .putLong(KEY_SCREEN_OFF_ELAPSED, elapsedRealtimeProvider())
                .apply()
        }
        onScreenOffListener?.invoke()
    }

    override fun onUnlock(timestampMs: Long) {
        synchronized(lock) {
            val lastScreenOff = prefs.getLong(KEY_SCREEN_OFF_TIMESTAMP, -1L)
            val lastElapsedOff = prefs.getLong(KEY_SCREEN_OFF_ELAPSED, -1L)
            val lastUnlockTimestamp = prefs.getLong(KEY_LAST_UNLOCK_TIMESTAMP, 0L)
            val lastUnlockElapsed = prefs.getLong(KEY_LAST_UNLOCK_ELAPSED, -1L)
            val currentElapsed = elapsedRealtimeProvider()

            // If no intervening screen-off occurred and this broadcast arrived within the monotonic
            // debounce window, ignore it (e.g. Pixel two-stage biometric dismiss pipeline).
            if (lastScreenOff == -1L &&
                isDuplicateUnlockWithinDebounceWindow(
                    currentElapsed = currentElapsed,
                    lastUnlockElapsed = lastUnlockElapsed,
                    timestampMs = timestampMs,
                    lastUnlockTimestamp = lastUnlockTimestamp,
                )
            ) {
                return
            }

            val restDurationMs = when {
                lastScreenOff > 0L && timestampMs >= lastScreenOff -> timestampMs - lastScreenOff
                lastScreenOff > 0L && lastElapsedOff > 0L && currentElapsed >= lastElapsedOff ->
                    currentElapsed - lastElapsedOff
                else -> _metrics.value.restDurationMs
            }

            val todayDate = Instant.ofEpochMilli(timestampMs).atZone(zoneIdProvider()).toLocalDate().toString()
            val storedDate = prefs.getString(KEY_LAST_UNLOCK_DATE, null)
            val currentCount = prefs.getInt(KEY_UNLOCK_COUNT, 0)

            val newCount = if (storedDate == todayDate) {
                currentCount + 1
            } else {
                1
            }

            val editor = prefs.edit()
                .putString(KEY_LAST_UNLOCK_DATE, todayDate)
                .putLong(KEY_LAST_UNLOCK_TIMESTAMP, timestampMs)
                .putLong(KEY_LAST_UNLOCK_ELAPSED, currentElapsed)
                .putInt(KEY_UNLOCK_COUNT, newCount)
                .remove(KEY_SCREEN_OFF_TIMESTAMP)
                .remove(KEY_SCREEN_OFF_ELAPSED)

            if (restDurationMs != null) {
                editor.putLong(KEY_LAST_REST_DURATION, restDurationMs)
            }
            editor.apply()

            _metrics.value = AntiMetrics(
                restDurationMs = restDurationMs,
                unlockCount = newCount,
            )
        }
        onUnlockListener?.invoke()
    }

    private fun isDuplicateUnlockWithinDebounceWindow(
        currentElapsed: Long,
        lastUnlockElapsed: Long,
        timestampMs: Long,
        lastUnlockTimestamp: Long,
    ): Boolean = when {
        lastUnlockElapsed >= 0L && currentElapsed > lastUnlockElapsed ->
            (currentElapsed - lastUnlockElapsed) < DEBOUNCE_WINDOW_MS
        lastUnlockElapsed >= 0L && currentElapsed == lastUnlockElapsed && lastUnlockTimestamp > 0L ->
            (timestampMs - lastUnlockTimestamp) in 0 until DEBOUNCE_WINDOW_MS
        else -> false
    }

    override fun refreshForCurrentDate(timestampMs: Long) {
        synchronized(lock) {
            val todayDate = Instant.ofEpochMilli(timestampMs).atZone(zoneIdProvider()).toLocalDate().toString()
            val storedDate = prefs.getString(KEY_LAST_UNLOCK_DATE, null)
            if (storedDate != null && storedDate != todayDate) {
                prefs.edit()
                    .putString(KEY_LAST_UNLOCK_DATE, todayDate)
                    .putInt(KEY_UNLOCK_COUNT, 0)
                    .apply()
                _metrics.value = _metrics.value.copy(unlockCount = 0)
            }
        }
    }

    companion object {
        private const val PREFS_NAME = "dry_toast_anti_metrics"
        private const val KEY_SCREEN_OFF_TIMESTAMP = "key_screen_off_timestamp"
        private const val KEY_SCREEN_OFF_ELAPSED = "key_screen_off_elapsed"
        private const val KEY_LAST_UNLOCK_DATE = "key_last_unlock_date"
        private const val KEY_LAST_UNLOCK_TIMESTAMP = "key_last_unlock_timestamp"
        private const val KEY_LAST_UNLOCK_ELAPSED = "key_last_unlock_elapsed"
        private const val KEY_UNLOCK_COUNT = "key_unlock_count"
        private const val KEY_LAST_REST_DURATION = "key_last_rest_duration"

        /**
         * Window in milliseconds within which duplicate [Intent.ACTION_USER_PRESENT] broadcasts
         * (such as Pixel's two-stage biometric dismiss pipeline) are ignored.
         */
        const val DEBOUNCE_WINDOW_MS = 2000L
    }
}
