package com.garan.drytoast.data.settings

import android.content.Context
import android.content.SharedPreferences
import android.provider.Settings
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStore
import com.garan.drytoast.core.model.BaseProfileSettings
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.CustomProfile
import com.garan.drytoast.core.model.DryToastSettings
import com.garan.drytoast.core.model.GeneralSettings
import com.garan.drytoast.core.model.NfcDailyUsage
import com.garan.drytoast.core.model.NfcLatchState
import com.garan.drytoast.core.model.RatingPromptState
import com.garan.drytoast.core.model.SavedTrigger
import com.garan.drytoast.core.model.SavedUrlList
import com.garan.drytoast.core.model.StagedSettingsSnapshot
import com.garan.drytoast.core.model.ThemeMode
import com.garan.drytoast.core.onboarding.StarterProfileLabels
import com.garan.drytoast.core.port.ClockSource
import com.garan.drytoast.core.port.SettingsRepository
import com.garan.drytoast.core.port.SystemClockSource
import com.garan.drytoast.core.settings.PersistedSettingsState
import com.garan.drytoast.core.settings.SettingsStateReducer
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import java.io.IOException

internal fun settingsCorruptionHandler(): ReplaceFileCorruptionHandler<Preferences> =
    ReplaceFileCorruptionHandler { emptyPreferences() }

val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "dry_toast_settings",
    corruptionHandler = settingsCorruptionHandler(),
)

/**
 * Android DataStore adapter implementing [SettingsRepository] by delegating all normalization,
 * migration, and reboot-staging state transitions to [SettingsStateReducer].
 */
class AndroidSettingsRepository(
    private val dataStore: DataStore<Preferences>,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val bootCountProvider: () -> Int? = { null },
    private val startupThemePrefs: SharedPreferences? = null,
    private val clockSource: ClockSource = SystemClockSource,
    private val nowEpochMillisProvider: () -> Long = System::currentTimeMillis,
) : SettingsRepository {

    constructor(
        context: Context,
        ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
        clockSource: ClockSource = SystemClockSource,
        nowEpochMillisProvider: () -> Long = System::currentTimeMillis,
    ) : this(
        dataStore = (context.applicationContext ?: context).settingsDataStore,
        ioDispatcher = ioDispatcher,
        bootCountProvider = {
            val appContext = context.applicationContext ?: context
            runCatching {
                Settings.Global.getInt(appContext.contentResolver, Settings.Global.BOOT_COUNT)
            }.getOrNull()
        },
        startupThemePrefs = (context.applicationContext ?: context).getSharedPreferences(
            STARTUP_THEME_PREFS_NAME,
            Context.MODE_PRIVATE,
        ),
        clockSource = clockSource,
        nowEpochMillisProvider = nowEpochMillisProvider,
    )

    private data class SessionGraceState(val active: Boolean = false, val triggerIds: Set<String> = emptySet())

    private val mapper = DataStoreSettingsMapper()
    private val settingsSessionGraceFlow = MutableStateFlow(SessionGraceState())

    override val isSettingsSessionGraceActive: Boolean
        get() = settingsSessionGraceFlow.value.active

    override fun setSettingsSessionGraceActive(active: Boolean) {
        if (!active) {
            settingsSessionGraceFlow.value = SessionGraceState()
        } else if (!settingsSessionGraceFlow.value.active) {
            settingsSessionGraceFlow.value = SessionGraceState(active = true)
        }
    }

    private fun writeStartupThemeMode(themeMode: ThemeMode) {
        startupThemePrefs?.edit()?.putString(STARTUP_THEME_MODE_KEY, themeMode.name)?.apply()
    }

    private fun writeStartupOnboardingCompleted(completed: Boolean) {
        startupThemePrefs?.edit()?.putBoolean(STARTUP_ONBOARDING_COMPLETED_KEY, completed)?.apply()
    }

    override fun observeSettings(): Flow<DryToastSettings> = combine(
        dataStore.data.catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        },
        settingsSessionGraceFlow,
    ) { prefs, graceState ->
        val resolved = SettingsStateReducer.resolveForRead(
            state = mapper.readPersistedState(prefs),
            currentBootCount = bootCountProvider(),
            now = clockSource.now(),
            nowEpochMillis = nowEpochMillisProvider(),
        )
        if (graceState.active && !resolved.isSettingsLocked) {
            resolved.copy(
                isSettingsSessionGraceActive = true,
                settingsSessionGraceTriggerIds = graceState.triggerIds,
            )
        } else {
            resolved
        }
    }
        .distinctUntilChanged()
        .flowOn(ioDispatcher)

    override suspend fun getSettings(): DryToastSettings = withContext(ioDispatcher) {
        observeSettings().first()
    }

    override suspend fun updateGeneralSettings(general: GeneralSettings) {
        transformGeneralSettings { general }
    }

    override suspend fun transformGeneralSettings(transform: (GeneralSettings) -> GeneralSettings) {
        withContext(ioDispatcher) {
            var appliedThemeMode: ThemeMode? = null
            editState { previous ->
                val nowMillis = nowEpochMillisProvider()
                val next = SettingsStateReducer.transformGeneralSettings(
                    state = previous,
                    currentBootCount = bootCountProvider(),
                    nowEpochMillis = nowMillis,
                    transform = transform,
                )
                if (!previous.settings.isEffectivelySettingsLocked(nowMillis)) {
                    appliedThemeMode = next.settings.general.themeMode
                }
                next
            }
            appliedThemeMode?.let(::writeStartupThemeMode)
        }
    }

    override suspend fun updateBaseProfile(baseProfile: BaseProfileSettings) {
        transformBaseProfile { baseProfile }
    }

    override suspend fun transformBaseProfile(transform: (BaseProfileSettings) -> BaseProfileSettings) {
        withContext(ioDispatcher) {
            editState { previous ->
                SettingsStateReducer.transformBaseProfile(
                    previous,
                    bootCountProvider(),
                    nowEpochMillisProvider(),
                    transform,
                )
            }
        }
    }

    override suspend fun setHasSeenFirstRunHint(hasSeen: Boolean) {
        withContext(ioDispatcher) {
            editState { previous ->
                SettingsStateReducer.setHasSeenFirstRunHint(previous, hasSeen)
            }
        }
    }

    override suspend fun setHasCompletedOnboarding(completed: Boolean) {
        setHasCompletedOnboarding(completed = completed, completedAtEpochMillis = null)
    }

    override suspend fun setHasCompletedOnboarding(completed: Boolean, completedAtEpochMillis: Long?) {
        withContext(ioDispatcher) {
            editState { previous ->
                SettingsStateReducer.setHasCompletedOnboarding(
                    state = previous,
                    completed = completed,
                    completedAtEpochMillis = completedAtEpochMillis,
                )
            }
            writeStartupOnboardingCompleted(completed)
        }
    }

    override suspend fun setHasDismissedHomeSetupPrompt(dismissed: Boolean) {
        withContext(ioDispatcher) {
            editState { previous ->
                SettingsStateReducer.setHasDismissedHomeSetupPrompt(previous, dismissed)
            }
        }
    }

    override suspend fun resetHomeSetupPromptWindow(nowEpochMillis: Long) {
        withContext(ioDispatcher) {
            editState { previous ->
                SettingsStateReducer.resetHomeSetupPromptWindow(previous, nowEpochMillis)
            }
        }
    }

    override suspend fun updateCustomProfiles(profiles: List<CustomProfile>) {
        withContext(ioDispatcher) {
            editState { previous ->
                SettingsStateReducer.updateCustomProfiles(
                    previous,
                    bootCountProvider(),
                    profiles,
                    clockSource.now(),
                    nowEpochMillisProvider(),
                )
            }
        }
    }

    override suspend fun seedStarterProfilesIfEmpty(labels: StarterProfileLabels) {
        withContext(ioDispatcher) {
            editState { previous ->
                SettingsStateReducer.seedStarterProfilesIfEmpty(
                    previous,
                    bootCountProvider(),
                    labels,
                    clockSource.now(),
                    nowEpochMillisProvider(),
                )
            }
        }
    }

    override suspend fun saveCustomProfile(profile: CustomProfile) {
        withContext(ioDispatcher) {
            editState { previous ->
                SettingsStateReducer.saveCustomProfile(
                    previous,
                    bootCountProvider(),
                    profile,
                    clockSource.now(),
                    nowEpochMillisProvider(),
                )
            }
        }
    }

    override suspend fun transformCustomProfile(profileId: String, transform: (CustomProfile) -> CustomProfile) {
        withContext(ioDispatcher) {
            editState { previous ->
                SettingsStateReducer.transformCustomProfile(
                    previous,
                    bootCountProvider(),
                    profileId,
                    clockSource.now(),
                    nowEpochMillisProvider(),
                    transform,
                )
            }
        }
    }

    override suspend fun deleteCustomProfile(profileId: String) {
        withContext(ioDispatcher) {
            editState { previous ->
                SettingsStateReducer.deleteCustomProfile(
                    previous,
                    bootCountProvider(),
                    profileId,
                    clockSource.now(),
                    nowEpochMillisProvider(),
                )
            }
        }
    }

    override suspend fun saveTrigger(trigger: SavedTrigger) {
        withContext(ioDispatcher) {
            editState { previous ->
                SettingsStateReducer.saveTrigger(
                    previous,
                    bootCountProvider(),
                    trigger,
                    clockSource.now(),
                    nowEpochMillisProvider(),
                )
            }
        }
    }

    override suspend fun deleteTrigger(triggerId: String) {
        withContext(ioDispatcher) {
            editState { previous ->
                SettingsStateReducer.deleteTrigger(
                    previous,
                    bootCountProvider(),
                    triggerId,
                    clockSource.now(),
                    nowEpochMillisProvider(),
                )
            }
        }
    }

    override suspend fun saveUrlList(list: SavedUrlList) {
        withContext(ioDispatcher) {
            editState { previous ->
                SettingsStateReducer.saveUrlList(previous, bootCountProvider(), list, nowEpochMillisProvider())
            }
        }
    }

    override suspend fun deleteUrlList(urlListId: String) {
        withContext(ioDispatcher) {
            editState { previous ->
                SettingsStateReducer.deleteUrlList(previous, bootCountProvider(), urlListId, nowEpochMillisProvider())
            }
        }
    }

    override suspend fun removeApps(keys: Set<ComponentKey>) {
        if (keys.isEmpty()) return
        withContext(ioDispatcher) {
            editState { previous ->
                SettingsStateReducer.removeApps(previous, bootCountProvider(), keys, nowEpochMillisProvider())
            }
        }
    }

    override suspend fun discardPendingChanges() {
        withContext(ioDispatcher) {
            editState(forceCleanOrphanShadowKeys = true) { previous ->
                SettingsStateReducer.discardPendingChanges(previous, nowEpochMillisProvider())
            }
        }
    }

    override suspend fun promotePendingSettingsOnBoot(): Boolean = withContext(ioDispatcher) {
        var promoted = false
        editState(forceCleanOrphanShadowKeys = true) { previous ->
            val (next, didPromote) = SettingsStateReducer.promotePendingSettingsOnBoot(
                previous,
                clockSource.now(),
                nowEpochMillisProvider(),
            )
            promoted = didPromote
            next
        }
        promoted
    }

    override suspend fun setSettingsLocked(locked: Boolean) {
        if (locked) {
            settingsSessionGraceFlow.value = SessionGraceState()
        }
        withContext(ioDispatcher) {
            editState { previous ->
                SettingsStateReducer.setSettingsLocked(
                    state = previous,
                    locked = locked,
                    currentBootCount = bootCountProvider(),
                    now = clockSource.now(),
                    nowEpochMillis = nowEpochMillisProvider(),
                )
            }
        }
    }

    override suspend fun updateDpcSuspendedPackages(packages: Set<String>) {
        withContext(ioDispatcher) {
            editState { previous ->
                SettingsStateReducer.updateDpcSuspendedPackages(previous, packages)
            }
        }
    }

    override suspend fun updateDpcRestrictedPackages(packages: Set<String>) {
        withContext(ioDispatcher) {
            editState { previous ->
                SettingsStateReducer.updateDpcRestrictedPackages(previous, packages)
            }
        }
    }

    override suspend fun transformRatingPromptState(transform: (RatingPromptState) -> RatingPromptState) {
        withContext(ioDispatcher) {
            editState { previous ->
                SettingsStateReducer.transformRatingPromptState(previous, transform)
            }
        }
    }

    override suspend fun updateNfcLatches(
        latches: Map<String, NfcLatchState>,
        dailyUsage: Map<String, NfcDailyUsage>?,
    ) {
        updateNfcLatches(latches = latches, dailyUsage = dailyUsage, autoLockHandledCycles = null)
    }

    override suspend fun updateNfcLatches(
        latches: Map<String, NfcLatchState>,
        dailyUsage: Map<String, NfcDailyUsage>?,
        autoLockHandledCycles: Map<String, String>?,
    ) {
        withContext(ioDispatcher) {
            editState { previous ->
                SettingsStateReducer.updateNfcLatches(
                    state = previous,
                    latches = latches,
                    dailyUsage = dailyUsage,
                    autoLockHandledCycles = autoLockHandledCycles,
                    now = clockSource.now(),
                    nowEpochMillis = nowEpochMillisProvider(),
                    currentBootCount = bootCountProvider(),
                )
            }
        }
    }

    override suspend fun updateBreakGlassUntil(untilEpochMillis: Long?) {
        withContext(ioDispatcher) {
            editState { previous ->
                SettingsStateReducer.updateBreakGlassUntil(
                    state = previous,
                    untilEpochMillis = untilEpochMillis,
                    currentBootCount = bootCountProvider(),
                    now = clockSource.now(),
                    nowEpochMillis = nowEpochMillisProvider(),
                )
            }
        }
    }

    override suspend fun importConfiguration(snapshot: StagedSettingsSnapshot): Boolean = withContext(ioDispatcher) {
        var applied = false
        var appliedThemeMode: ThemeMode? = null
        editState { previous ->
            val (next, didApply) = SettingsStateReducer.importConfiguration(
                state = previous,
                currentBootCount = bootCountProvider(),
                snapshot = snapshot,
                now = clockSource.now(),
                nowEpochMillis = nowEpochMillisProvider(),
            )
            applied = didApply
            if (didApply) {
                appliedThemeMode = next.settings.general.themeMode
            }
            next
        }
        appliedThemeMode?.let(::writeStartupThemeMode)
        applied
    }

    private suspend inline fun editState(
        forceCleanOrphanShadowKeys: Boolean = false,
        crossinline reduce: (PersistedSettingsState) -> PersistedSettingsState,
    ) {
        dataStore.edit { prefs: MutablePreferences ->
            val rawPrevious = mapper.readPersistedState(prefs)
            val graceSnapshot = settingsSessionGraceFlow.value
            val previous = if (graceSnapshot.active && !rawPrevious.settings.isSettingsLocked) {
                rawPrevious.copy(
                    settings = rawPrevious.settings.copy(
                        isSettingsSessionGraceActive = true,
                        settingsSessionGraceTriggerIds = graceSnapshot.triggerIds,
                    ),
                )
            } else {
                rawPrevious
            }
            val next = reduce(previous)
            if (next.settings.isSettingsLocked) {
                settingsSessionGraceFlow.value = SessionGraceState()
            } else if (settingsSessionGraceFlow.value.active &&
                next.settings.settingsSessionGraceTriggerIds != graceSnapshot.triggerIds
            ) {
                settingsSessionGraceFlow.value = SessionGraceState(
                    active = true,
                    triggerIds = next.settings.settingsSessionGraceTriggerIds,
                )
            }
            val nowMillis = nowEpochMillisProvider()
            mapper.writePersistedStateDiff(
                prefs = prefs,
                previous = previous,
                next = next,
                forceCleanOrphanShadowKeys = forceCleanOrphanShadowKeys &&
                    !previous.settings.isEffectivelySettingsLocked(nowMillis),
            )
        }
    }

    companion object {
        const val STARTUP_THEME_PREFS_NAME = "dry_toast_theme_startup"
        private const val STARTUP_THEME_MODE_KEY = "theme_mode"
        private const val STARTUP_ONBOARDING_COMPLETED_KEY = "onboarding_completed"

        /**
         * Synchronously reads the mirrored [ThemeMode] before `super.onCreate()` on cold start so
         * Frame-0 `enableEdgeToEdge` and window background match the persisted polarity without
         * blocking on DataStore or flashing the wrong color for a frame.
         */
        fun readStartupThemeMode(context: Context): ThemeMode {
            val appContext = context.applicationContext ?: context
            val raw = runCatching {
                appContext.getSharedPreferences(STARTUP_THEME_PREFS_NAME, Context.MODE_PRIVATE)
                    .getString(STARTUP_THEME_MODE_KEY, null)
            }.getOrNull()
            return raw?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: ThemeMode.DARK
        }

        /**
         * Synchronously reads the mirrored `hasCompletedOnboarding` flag on cold start so Home
         * Preview users never flash Onboarding Page 1 on Frame 0 while DataStore loads.
         */
        fun readStartupOnboardingCompleted(context: Context): Boolean {
            val appContext = context.applicationContext ?: context
            return runCatching {
                appContext.getSharedPreferences(STARTUP_THEME_PREFS_NAME, Context.MODE_PRIVATE)
                    .getBoolean(STARTUP_ONBOARDING_COMPLETED_KEY, false)
            }.getOrDefault(false)
        }
    }
}
