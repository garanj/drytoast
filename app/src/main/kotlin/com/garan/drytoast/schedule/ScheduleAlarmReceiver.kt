package com.garan.drytoast.schedule

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.location.LocationManager
import android.nfc.NfcAdapter
import com.garan.drytoast.DryToastAppContainer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * BroadcastReceiver handling custom profile schedule boundary alarms, system clock/timezone
 * changes, boot completion, and `SCHEDULE_EXACT_ALARM` permission state changes.
 *
 * On each trigger:
 * 1. Emits a transition signal on [ScheduleTransitionNotifier] so any live UI/ViewModel
 *    immediately re-evaluates the working set of apps and active profiles.
 * 2. Reconciles active profiles, prunes expired NFC/Break-Glass latches, updates DPC suspension,
 *    and schedules the next chronological boundary alarm under a bounded `goAsync()` timeout.
 */
class ScheduleAlarmReceiver internal constructor(private val containerOverride: DryToastAppContainer?) :
    BroadcastReceiver() {

    constructor() : this(null)

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action !in HANDLED_ACTIONS) return

        ScheduleTransitionNotifier.notifyTransition()

        val pendingResult = goAsync()
        val appContext = context.applicationContext ?: context
        val container = containerOverride ?: DryToastAppContainer.from(appContext)
        container.lastBackgroundReconcileJobForTesting = container.backgroundScope.launch {
            try {
                withTimeoutOrNull(DryToastAppContainer.RECEIVER_GO_ASYNC_TIMEOUT_MS) {
                    if (action == Intent.ACTION_BOOT_COMPLETED) {
                        container.reconcileDpcFromSettings(syncAlarms = false)
                        val promoted = container.settingsRepository.promotePendingSettingsOnBoot()
                        if (promoted) {
                            ScheduleTransitionNotifier.notifyTransition()
                        }
                    }
                    container.reconcileDpcFromSettings(syncAlarms = true)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Guard background broadcast scope from crashing process via UncaughtExceptionHandler
            } finally {
                runCatching { pendingResult?.finish() }
            }
        }
    }

    companion object {
        private val HANDLED_ACTIONS = setOf(
            AndroidScheduleAlarmScheduler.ACTION_SCHEDULE_TRANSITION_ALARM,
            AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED,
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            LocationManager.PROVIDERS_CHANGED_ACTION,
            LocationManager.MODE_CHANGED_ACTION,
            NfcAdapter.ACTION_ADAPTER_STATE_CHANGED,
        )
    }
}
