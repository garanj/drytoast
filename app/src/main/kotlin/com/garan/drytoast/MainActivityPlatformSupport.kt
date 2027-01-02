package com.garan.drytoast

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import com.garan.drytoast.core.model.LocationFix
import com.garan.drytoast.schedule.ScheduleTransitionNotifier
import com.garan.drytoast.ui.launcher.ExternalIntentGatekeeper
import com.garan.drytoast.ui.launcher.ExternalLaunchOutcome
import com.garan.drytoast.ui.search.SearchViewModel
import com.garan.drytoast.ui.settings.FeedbackEmailIntentFactory
import kotlinx.coroutines.launch

internal fun createSearchViewModelFactory(
    container: DryToastAppContainer,
    appContext: Context,
    hasCameraHardware: Boolean,
): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T = SearchViewModel(
        packageIndexSource = container.packageIndexSource,
        hapticEngine = container.hapticEngine,
        dialerPackageResolver = container.dialerPackageResolver,
        actions = buildLauncherActions(appContext, hasCameraHardware),
        settingsRepository = container.settingsRepository,
        clockSource = container.activeClockSource,
        scheduleAlarmScheduler = container.scheduleAlarmScheduler,
        capabilityChecker = container.capabilityChecker,
        locationSource = container.locationSource,
        nfcReaderSource = container.nfcReaderSource,
        appAccessController = container.appAccessController,
        nowEpochMillisProvider = container.activeNowEpochMillisProvider,
        runtimeCoordinator = container.profileRuntimeCoordinator,
        starterProfileLabelsProvider = container::resolveStarterProfileLabels,
    ) as T
}

internal fun MainActivity.openGatedExternalMapApp(
    container: DryToastAppContainer,
    center: LocationFix?,
    isPackageBlocked: (String) -> Boolean,
    launchPreservingGrace: (Intent) -> Boolean,
) {
    val uri = if (center != null) {
        "geo:${center.latitude},${center.longitude}?q=${center.latitude},${center.longitude}"
    } else {
        "geo:0,0"
    }
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(uri)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    ExternalIntentGatekeeper.launchIfAllowed(
        context = this,
        intent = intent,
        isPackageBlocked = isPackageBlocked,
        onBlocked = container.hapticEngine::resistanceDetent,
        starter = launchPreservingGrace,
    )
}

internal fun MainActivity.launchGatedFeedbackEmail(
    container: DryToastAppContainer,
    isPackageBlocked: (String) -> Boolean,
) {
    container.hapticEngine.rotaryDetent()
    val outcome = ExternalIntentGatekeeper.launchIfAllowed(
        context = this,
        intent = FeedbackEmailIntentFactory.createFeedbackEmailIntent(this),
        isPackageBlocked = isPackageBlocked,
        onBlocked = container.hapticEngine::resistanceDetent,
    )
    if (outcome == ExternalLaunchOutcome.NO_HANDLER) {
        Toast.makeText(this, getString(R.string.toast_no_email_app), Toast.LENGTH_SHORT).show()
    }
}

internal fun MainActivity.confirmDisableHardenedModeAction(
    container: DryToastAppContainer,
    onCompletePopBackStack: () -> Unit,
) {
    lifecycleScope.launch {
        container.appAccessController.deactivateHardenedMode()
        container.appAccessController.isDeviceOwner()
        activeSettingsViewModelOrNull?.refreshHardenedModeStatus()
        ScheduleTransitionNotifier.notifyTransition()
        container.hapticEngine.targetSnap()
        Toast.makeText(
            this@confirmDisableHardenedModeAction,
            getString(R.string.toast_hardened_mode_disabled),
            Toast.LENGTH_SHORT,
        ).show()
        onCompletePopBackStack()
    }
}

internal fun MainActivity.confirmSetSettingsLockedAction(
    container: DryToastAppContainer,
    locked: Boolean,
    onCompletePopBackStack: () -> Unit,
) {
    lifecycleScope.launch {
        container.settingsRepository.setSettingsLocked(locked)
        container.hapticEngine.targetSnap()
        val toastRes = if (locked) R.string.toast_settings_lock_enabled else R.string.toast_settings_lock_disabled
        Toast.makeText(this@confirmSetSettingsLockedAction, getString(toastRes), Toast.LENGTH_SHORT).show()
        onCompletePopBackStack()
    }
}
