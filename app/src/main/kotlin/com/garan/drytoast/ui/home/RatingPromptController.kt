package com.garan.drytoast.ui.home

import android.content.Context
import android.os.Build
import com.garan.drytoast.core.model.HomeSetupPromptResolver
import com.garan.drytoast.core.model.RatingPromptReducer
import com.garan.drytoast.core.model.RatingPromptState
import com.garan.drytoast.core.port.SettingsRepository
import com.garan.drytoast.ui.settings.PlayStoreIntentFactory
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId

data class InstallMetadata(val isPlayStoreInstall: Boolean, val firstInstallTimeMillis: Long)

/**
 * Process-scoped controller for the discreet Day-7 Home footer rating callout.
 *
 * Hot-path invariant on `MainActivity.onResume()`:
 * - Short-circuits synchronously in memory when [cachedPermanentlyDone] is `true` OR when
 *   `nowMillis < cachedNextMidnightMillis` (0 allocations, 0 Binder IPC, 0 DataStore I/O on 99.9%
 *   of Home presses).
 * - When `!isDefaultHome`, skips incrementing WITHOUT locking [cachedNextMidnightMillis] so
 *   granting `ROLE_HOME` later the same day still registers cleanly.
 * - Computes next midnight via `ZonedDateTime` (DST 23h/25h safe).
 */
class RatingPromptController(
    private val settingsRepository: SettingsRepository,
    private val isDefaultLauncherProvider: () -> Boolean,
    private val installMetadataProvider: () -> InstallMetadata,
    private val scope: CoroutineScope,
    private val isHardenedModeProvider: () -> Boolean = { false },
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val nowEpochMillisProvider: () -> Long = System::currentTimeMillis,
    private val zoneIdProvider: () -> ZoneId = ZoneId::systemDefault,
) {
    private val _calloutCopyVariant = MutableStateFlow<Int?>(null)
    val calloutCopyVariant: StateFlow<Int?> = _calloutCopyVariant.asStateFlow()

    @Volatile
    private var cachedPermanentlyDone: Boolean = false

    @Volatile
    private var cachedNextMidnightMillis: Long = Long.MIN_VALUE

    @Volatile
    private var cachedInstallMetadata: InstallMetadata? = null

    /**
     * Zero-IPC hot-path entry point called from `MainActivity.onResume()`.
     */
    fun onHomeResumed() {
        if (cachedPermanentlyDone) return
        val nowMillis = nowEpochMillisProvider()
        if (nowMillis < cachedNextMidnightMillis) return
        scope.launch(ioDispatcher) {
            reconcileOnHomeResumed(nowMillis)
        }
    }

    internal suspend fun reconcileOnHomeResumed(nowMillis: Long = nowEpochMillisProvider()) {
        if (cachedPermanentlyDone) return
        if (nowMillis < cachedNextMidnightMillis) return

        val installMeta = getOrLoadInstallMetadata()
        if (!installMeta.isPlayStoreInstall) {
            cachedPermanentlyDone = true
            _calloutCopyVariant.value = null
            return
        }

        if (!isDefaultLauncherProvider()) {
            // Do not lock cachedNextMidnightMillis: user may grant ROLE_HOME later today.
            _calloutCopyVariant.value = null
            return
        }

        val zone = zoneIdProvider()
        val todayLocalDate = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        val todayEpochDay = todayLocalDate.toEpochDay()
        val nextMidnightMillis = todayLocalDate.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val firstInstallEpochDay = if (installMeta.firstInstallTimeMillis > 0L) {
            Instant.ofEpochMilli(installMeta.firstInstallTimeMillis).atZone(zone).toLocalDate().toEpochDay()
        } else {
            RatingPromptState.NO_EPOCH_DAY
        }

        val currentSettings = settingsRepository.getSettings()
        val isSetupPromptActive = HomeSetupPromptResolver.resolve(
            settings = currentSettings,
            isHardenedModeActive = isHardenedModeProvider(),
            nowEpochMillis = nowMillis,
        ) != null

        var updatedState = currentSettings.ratingPromptState
        val candidate = RatingPromptReducer.onHomeResume(
            state = currentSettings.ratingPromptState,
            todayEpochDay = todayEpochDay,
            firstInstallEpochDay = firstInstallEpochDay,
            isPlayStoreInstall = true,
            isDefaultHome = true,
            isSetupPromptActive = isSetupPromptActive,
        )
        if (candidate != currentSettings.ratingPromptState) {
            settingsRepository.transformRatingPromptState { latest ->
                RatingPromptReducer.onHomeResume(
                    state = latest,
                    todayEpochDay = todayEpochDay,
                    firstInstallEpochDay = firstInstallEpochDay,
                    isPlayStoreInstall = true,
                    isDefaultHome = true,
                    isSetupPromptActive = isSetupPromptActive,
                ).also { updatedState = it }
            }
        }

        if (updatedState.permanentlyDone) {
            cachedPermanentlyDone = true
            _calloutCopyVariant.value = null
        } else {
            // Only lock midnight if setup prompt is NOT blocking display; if user dismisses
            // HomeNextStepCallout today we want refreshAfterSetupPromptDismissed() to reveal it.
            if (!isSetupPromptActive) {
                cachedNextMidnightMillis = nextMidnightMillis
            }
            _calloutCopyVariant.value = if (RatingPromptReducer.shouldShow(
                    state = updatedState,
                    firstInstallEpochDay = firstInstallEpochDay,
                    isPlayStoreInstall = true,
                    isDefaultHome = true,
                    isSetupPromptActive = isSetupPromptActive,
                )
            ) {
                RatingPromptReducer.copyVariantIndex(todayEpochDay)
            } else {
                null
            }
        }
    }

    /**
     * Re-evaluates eligibility immediately if the Day-0 setup prompt was just dismissed today.
     */
    fun onSetupPromptDismissed() {
        if (cachedPermanentlyDone) return
        cachedNextMidnightMillis = Long.MIN_VALUE
        onHomeResumed()
    }

    fun markDismissedOrRated() {
        cachedPermanentlyDone = true
        _calloutCopyVariant.value = null
        scope.launch(ioDispatcher) {
            markDoneSuspending()
        }
    }

    internal suspend fun markDoneSuspending() {
        cachedPermanentlyDone = true
        _calloutCopyVariant.value = null
        withContext(ioDispatcher) {
            settingsRepository.transformRatingPromptState(RatingPromptReducer::markDone)
        }
    }

    private fun getOrLoadInstallMetadata(): InstallMetadata {
        cachedInstallMetadata?.let { return it }
        val loaded = installMetadataProvider()
        cachedInstallMetadata = loaded
        return loaded
    }

    companion object {
        internal fun readInstallMetadata(context: Context): InstallMetadata = runCatching {
            val pm = context.packageManager
            val pkg = context.packageName
            val installer = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                pm.getInstallSourceInfo(pkg).installingPackageName
            } else {
                @Suppress("DEPRECATION")
                pm.getInstallerPackageName(pkg)
            }
            val firstInstallTime = pm.getPackageInfo(pkg, 0).firstInstallTime
            InstallMetadata(
                isPlayStoreInstall = installer == PlayStoreIntentFactory.PLAY_STORE_PACKAGE,
                firstInstallTimeMillis = firstInstallTime,
            )
        }.getOrDefault(InstallMetadata(isPlayStoreInstall = false, firstInstallTimeMillis = 0L))
    }
}
