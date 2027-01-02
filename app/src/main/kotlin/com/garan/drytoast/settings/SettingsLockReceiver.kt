package com.garan.drytoast.settings

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.garan.drytoast.DryToastAppContainer
import com.garan.drytoast.core.port.AppAccessController
import com.garan.drytoast.core.port.SettingsRepository
import com.garan.drytoast.schedule.ScheduleTransitionNotifier
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * BroadcastReceiver allowing power users to lock/unlock Dry Toast settings or manage
 * Hardened Mode (Device Owner) via ADB:
 *
 * - Lock Settings:
 *   `adb shell am broadcast -a com.garan.drytoast.action.LOCK_SETTINGS -n com.garan.drytoast/.settings.SettingsLockReceiver`
 * - Unlock Settings:
 *   `adb shell am broadcast -a com.garan.drytoast.action.UNLOCK_SETTINGS -n com.garan.drytoast/.settings.SettingsLockReceiver`
 * - Disable Hardened Mode (unsuspends all apps, clears self-protection locks, releases Device Owner):
 *   `adb shell am broadcast -a com.garan.drytoast.action.DISABLE_HARDENED_MODE -n com.garan.drytoast/.settings.SettingsLockReceiver`
 * - Sync Hardened Mode (re-applies self-protection and reconciles package suspension):
 *   `adb shell am broadcast -a com.garan.drytoast.action.SYNC_HARDENED_MODE -n com.garan.drytoast/.settings.SettingsLockReceiver`
 *
 * Protected in `AndroidManifest.xml` with `android.permission.DUMP` so `adb shell` (UID 2000)
 * is authorized while third-party apps cannot spoof the broadcast.
 */
class SettingsLockReceiver internal constructor(
    private val settingsRepositoryOverride: SettingsRepository?,
    private val appAccessControllerOverride: AppAccessController?,
    private val ioDispatcher: CoroutineDispatcher?,
) : BroadcastReceiver() {

    internal constructor(
        settingsRepositoryOverride: SettingsRepository?,
        ioDispatcher: CoroutineDispatcher,
    ) : this(
        settingsRepositoryOverride = settingsRepositoryOverride,
        appAccessControllerOverride = null,
        ioDispatcher = ioDispatcher,
    )

    constructor() : this(
        settingsRepositoryOverride = null,
        appAccessControllerOverride = null,
        ioDispatcher = null,
    )

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action !in HANDLED_ACTIONS) return

        val pendingResult = goAsync()
        val appContext = context.applicationContext ?: context
        val customDispatcher = ioDispatcher
        val container = if (
            customDispatcher == null ||
            settingsRepositoryOverride == null ||
            appAccessControllerOverride == null
        ) {
            DryToastAppContainer.from(appContext)
        } else {
            null
        }
        val targetScope = if (customDispatcher != null) {
            CoroutineScope(SupervisorJob() + customDispatcher)
        } else {
            checkNotNull(container).backgroundScope
        }
        val job = targetScope.launch {
            try {
                withTimeoutOrNull(DryToastAppContainer.RECEIVER_GO_ASYNC_TIMEOUT_MS) {
                    when (action) {
                        ACTION_LOCK_SETTINGS,
                        ACTION_UNLOCK_SETTINGS,
                        -> {
                            val targetLockState = (action == ACTION_LOCK_SETTINGS)
                            val repository = settingsRepositoryOverride
                                ?: checkNotNull(container).settingsRepository
                            repository.setSettingsLocked(targetLockState)
                            ScheduleTransitionNotifier.notifyTransition()
                        }
                        ACTION_DISABLE_HARDENED_MODE -> {
                            val controller = appAccessControllerOverride
                                ?: checkNotNull(container).appAccessController
                            controller.deactivateHardenedMode()
                            ScheduleTransitionNotifier.notifyTransition()
                        }
                        ACTION_SYNC_HARDENED_MODE -> {
                            val activeContainer = container ?: DryToastAppContainer.from(appContext)
                            val controller = appAccessControllerOverride ?: activeContainer.appAccessController
                            controller.enforceHardenedSelfProtection()
                            if (appAccessControllerOverride == null) {
                                activeContainer.reconcileDpcFromSettings(syncAlarms = true)
                            }
                            ScheduleTransitionNotifier.notifyTransition()
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Guard background broadcast scope from crashing process via UncaughtExceptionHandler
            } finally {
                runCatching { pendingResult?.finish() }
            }
        }
        if (customDispatcher == null && container != null) {
            container.lastBackgroundReconcileJobForTesting = job
        }
    }

    companion object {
        const val ACTION_LOCK_SETTINGS = "com.garan.drytoast.action.LOCK_SETTINGS"
        const val ACTION_UNLOCK_SETTINGS = "com.garan.drytoast.action.UNLOCK_SETTINGS"
        const val ACTION_DISABLE_HARDENED_MODE = "com.garan.drytoast.action.DISABLE_HARDENED_MODE"
        const val ACTION_SYNC_HARDENED_MODE = "com.garan.drytoast.action.SYNC_HARDENED_MODE"

        private val HANDLED_ACTIONS = setOf(
            ACTION_LOCK_SETTINGS,
            ACTION_UNLOCK_SETTINGS,
            ACTION_DISABLE_HARDENED_MODE,
            ACTION_SYNC_HARDENED_MODE,
        )
    }
}
