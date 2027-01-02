package com.garan.drytoast.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.garan.drytoast.core.backup.ConfigBackupCodec
import com.garan.drytoast.core.backup.ConfigImportError
import com.garan.drytoast.core.backup.ConfigImportResult
import com.garan.drytoast.core.model.AppAssignment
import com.garan.drytoast.core.model.AppRestrictionDefinition
import com.garan.drytoast.core.model.BarcodeSymbology
import com.garan.drytoast.core.model.BarcodeTagHasher
import com.garan.drytoast.core.model.BarcodeTagValidationResult
import com.garan.drytoast.core.model.BarcodeTagValidator
import com.garan.drytoast.core.model.BaseProfileSettings
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.FrictionChoice
import com.garan.drytoast.core.model.HomeTextAlignment
import com.garan.drytoast.core.model.HomeTextScale
import com.garan.drytoast.core.model.HomeTextWeight
import com.garan.drytoast.core.model.HomeTypeface
import com.garan.drytoast.core.model.HomeVerticalAnchor
import com.garan.drytoast.core.model.InstalledApp
import com.garan.drytoast.core.model.RegisteredTag
import com.garan.drytoast.core.model.RestrictionOverride
import com.garan.drytoast.core.model.RestrictionValue
import com.garan.drytoast.core.model.SavedTrigger
import com.garan.drytoast.core.model.SavedUrlList
import com.garan.drytoast.core.model.StagedSettingsSnapshot
import com.garan.drytoast.core.model.ThemeMode
import com.garan.drytoast.core.model.ThemeTint
import com.garan.drytoast.core.port.AppAccessController
import com.garan.drytoast.core.port.AppRestrictionSchemaSource
import com.garan.drytoast.core.port.NoOpAppAccessController
import com.garan.drytoast.core.port.NoOpAppRestrictionSchemaSource
import com.garan.drytoast.core.port.PackageIndexSource
import com.garan.drytoast.core.port.SettingsRepository
import com.garan.drytoast.core.settings.SettingsNormalizer
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

class SettingsViewModel(
    private val packageIndexSource: PackageIndexSource,
    private val settingsRepository: SettingsRepository,
    private val dialerPackageResolver: () -> String,
    private val appAccessController: AppAccessController = NoOpAppAccessController,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val configBackupCodec: ConfigBackupCodec = ConfigBackupCodec(),
    private val onConfigurationImported: suspend () -> Unit = {},
    private val appRestrictionSchemaSource: AppRestrictionSchemaSource = NoOpAppRestrictionSchemaSource,
    private val nowEpochMillisProvider: () -> Long = System::currentTimeMillis,
) : ViewModel() {

    private sealed interface PendingExportRequest {
        data object Plaintext : PendingExportRequest
        data class Encrypted(val passphrase: String) : PendingExportRequest
    }

    private val _uiState = MutableStateFlow(
        SettingsUiState(defaultDialerPackage = dialerPackageResolver()),
    )
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    private val isIndexLoaded = AtomicBoolean(false)
    private val pendingExportRequest = AtomicReference<PendingExportRequest?>(null)
    private val pendingEncryptedImportJson = AtomicReference<String?>(null)
    private val pendingV1ImportSnapshot = AtomicReference<StagedSettingsSnapshot?>(null)

    @Volatile
    private var loadJob: Job? = null

    @Volatile
    private var managedAppsLoadJob: Job? = null

    @Volatile
    private var packageObserverJob: Job? = null

    @Volatile
    private var onboardingCompletedOverride: Boolean? = null

    @Volatile
    internal var isClearedForTesting: Boolean = false
        private set

    init {
        viewModelScope.launch(ioDispatcher) {
            settingsRepository.observeSettings().collect { settings ->
                val editable = settings.editableSnapshot
                val overrideVal = onboardingCompletedOverride
                if (overrideVal != null && editable.general.hasCompletedOnboarding == overrideVal) {
                    onboardingCompletedOverride = null
                }
                val resolvedGeneral = onboardingCompletedOverride?.let {
                    editable.general.copy(hasCompletedOnboarding = it)
                } ?: editable.general
                _uiState.update { current ->
                    current.copy(
                        general = resolvedGeneral,
                        baseProfile = editable.baseProfile,
                        customProfiles = editable.customProfiles.toImmutableList(),
                        savedTriggers = editable.savedTriggers.toImmutableList(),
                        savedUrlLists = editable.savedUrlLists.toImmutableList(),
                        isSettingsLoaded = true,
                        hasPendingRebootChanges = settings.hasPendingRebootChanges,
                        isRequireRebootActiveOnLive = settings.general.requireRebootForSettingsChange,
                        isSettingsLocked = settings.isEffectivelySettingsLocked(nowEpochMillisProvider()),
                        breakGlassUntilEpochMillis = settings.breakGlassUntilEpochMillis,
                    )
                }
            }
        }
        viewModelScope.launch(ioDispatcher) {
            appAccessController.isDeviceOwnerFlow.collect { active ->
                _uiState.update { current ->
                    current.copy(isHardenedModeActive = active)
                }
            }
        }
    }

    fun refreshHardenedModeStatus() {
        appAccessController.isDeviceOwner()
    }

    @Volatile
    private var lastObservedLocaleTags: String? = null

    fun onLocaleChanged(localeTags: String) {
        if (localeTags.isBlank()) return
        val previous = lastObservedLocaleTags
        lastObservedLocaleTags = localeTags
        if (previous == localeTags || !isIndexLoaded.get()) return
        loadJob?.cancel()
        loadJob = viewModelScope.launch(ioDispatcher) {
            refreshLoadedAppsSnapshot()
        }
    }

    /**
     * Lazily resolves installed applications when entering Settings or Configuration screens,
     * and keeps the list refreshed while Settings remains open.
     * Preserves low ambient memory footprint (< 25 MB PSS) on the home canvas.
     */
    fun ensureLoaded() {
        if (!isIndexLoaded.compareAndSet(false, true)) return
        loadJob = viewModelScope.launch(ioDispatcher) {
            refreshLoadedAppsSnapshot()
        }
        packageObserverJob = viewModelScope.launch(ioDispatcher) {
            packageIndexSource.observePackageChanges().collect {
                if (isIndexLoaded.get()) {
                    refreshLoadedAppsSnapshot()
                }
            }
        }
    }

    private suspend fun refreshLoadedAppsSnapshot() {
        val dialerPkg = dialerPackageResolver()
        val apps = packageIndexSource.getInstalledApps()
            .filterNot { it.component.packageName == dialerPkg }
            .sortedBy { it.label.lowercase() }
        val shortcuts = packageIndexSource.getStaticShortcuts()
            .filterNot { it.parentComponent.packageName == dialerPkg }

        if (isIndexLoaded.get()) {
            _uiState.update {
                it.copy(
                    availableApps = apps.toImmutableList(),
                    availableShortcuts = shortcuts.toImmutableList(),
                    defaultDialerPackage = dialerPkg,
                    isLoading = false,
                )
            }
        }
    }

    /**
     * Releases the resolved [InstalledApp] list when returning to the Home canvas so Settings
     * metadata does not remain resident in memory while idle.
     */
    fun releaseLoadedApps() {
        managedAppsLoadJob?.cancel()
        managedAppsLoadJob = null
        if (!isIndexLoaded.compareAndSet(true, false)) {
            _uiState.update {
                it.copy(
                    managedApps = persistentListOf(),
                    isLoadingManagedApps = false,
                )
            }
            return
        }
        loadJob?.cancel()
        loadJob = null
        packageObserverJob?.cancel()
        packageObserverJob = null
        _uiState.update {
            it.copy(
                availableApps = persistentListOf(),
                availableShortcuts = persistentListOf(),
                managedApps = persistentListOf(),
                isLoadingManagedApps = false,
                isLoading = true,
            )
        }
    }

    fun loadManagedApps() {
        managedAppsLoadJob?.cancel()
        _uiState.update { it.copy(isLoadingManagedApps = true) }
        managedAppsLoadJob = viewModelScope.launch(ioDispatcher) {
            val apps = appRestrictionSchemaSource.getManagedApps()
            _uiState.update {
                it.copy(
                    managedApps = apps.toImmutableList(),
                    isLoadingManagedApps = false,
                )
            }
        }
    }

    suspend fun loadRestrictionsForPackage(packageName: String): List<AppRestrictionDefinition> =
        withContext(ioDispatcher) {
            appRestrictionSchemaSource.getRestrictionsForPackage(packageName)
        }

    fun updateShowUnlocks(show: Boolean) {
        viewModelScope.launch(ioDispatcher) {
            settingsRepository.transformGeneralSettings { it.copy(showUnlocks = show) }
        }
    }

    fun updateThemeMode(themeMode: ThemeMode) {
        viewModelScope.launch(ioDispatcher) {
            settingsRepository.setThemeMode(themeMode)
        }
    }

    fun updateThemeTint(themeTint: ThemeTint) {
        viewModelScope.launch(ioDispatcher) {
            settingsRepository.transformGeneralSettings { it.copy(themeTint = themeTint) }
        }
    }

    fun updateHomeTextAlignment(alignment: HomeTextAlignment) {
        viewModelScope.launch(ioDispatcher) {
            settingsRepository.transformGeneralSettings { it.copy(homeTextAlignment = alignment) }
        }
    }

    fun updateHomeVerticalAnchor(anchor: HomeVerticalAnchor) {
        viewModelScope.launch(ioDispatcher) {
            settingsRepository.transformGeneralSettings { it.copy(homeVerticalAnchor = anchor) }
        }
    }

    fun updateHomeTextScale(scale: HomeTextScale) {
        viewModelScope.launch(ioDispatcher) {
            settingsRepository.transformGeneralSettings { it.copy(homeTextScale = scale) }
        }
    }

    fun updateHomeTypeface(typeface: HomeTypeface) {
        viewModelScope.launch(ioDispatcher) {
            settingsRepository.transformGeneralSettings { it.copy(homeTypeface = typeface) }
        }
    }

    fun updateHomeTextWeight(weight: HomeTextWeight) {
        viewModelScope.launch(ioDispatcher) {
            settingsRepository.transformGeneralSettings { it.copy(homeTextWeight = weight) }
        }
    }

    fun updateHomeTextItalic(italic: Boolean) {
        viewModelScope.launch(ioDispatcher) {
            settingsRepository.transformGeneralSettings { it.copy(homeTextItalic = italic) }
        }
    }

    fun updateShowQuickActionNumbers(show: Boolean) {
        viewModelScope.launch(ioDispatcher) {
            settingsRepository.transformGeneralSettings { it.copy(showQuickActionNumbers = show) }
        }
    }

    fun updateShowHomeDividers(show: Boolean) {
        viewModelScope.launch(ioDispatcher) {
            settingsRepository.transformGeneralSettings { it.copy(showHomeDividers = show) }
        }
    }

    fun resetAppearance() {
        viewModelScope.launch(ioDispatcher) {
            settingsRepository.transformGeneralSettings { it.withDefaultAppearance() }
        }
    }

    fun updateShowRest(show: Boolean) {
        viewModelScope.launch(ioDispatcher) {
            settingsRepository.transformGeneralSettings { it.copy(showRest = show) }
        }
    }

    fun updateShowDialerIcon(show: Boolean) {
        viewModelScope.launch(ioDispatcher) {
            settingsRepository.transformGeneralSettings { it.copy(showDialerIcon = show) }
        }
    }

    fun updateShowHelpIcon(show: Boolean) {
        viewModelScope.launch(ioDispatcher) {
            settingsRepository.transformGeneralSettings { it.copy(showHelpIcon = show) }
        }
    }

    fun updateShowSettingsIcon(show: Boolean) {
        viewModelScope.launch(ioDispatcher) {
            settingsRepository.transformGeneralSettings { it.copy(showSettingsIcon = show) }
        }
    }

    fun updateBarcodeScanButtonVisibility(visibility: com.garan.drytoast.core.model.BarcodeScanButtonVisibility) {
        viewModelScope.launch(ioDispatcher) {
            settingsRepository.transformGeneralSettings { it.copy(barcodeScanButtonVisibility = visibility) }
        }
    }

    fun updateShowAppShortcutsInSearch(show: Boolean) {
        viewModelScope.launch(ioDispatcher) {
            settingsRepository.transformGeneralSettings { it.copy(showAppShortcutsInSearch = show) }
        }
    }

    fun updateRequireFullTyping(requireFull: Boolean) {
        viewModelScope.launch(ioDispatcher) {
            settingsRepository.transformGeneralSettings { it.copy(requireFullTypingOfGuardedApps = requireFull) }
        }
    }

    fun updateRequireRebootForSettingsChange(requireReboot: Boolean) {
        viewModelScope.launch(ioDispatcher) {
            settingsRepository.transformGeneralSettings { it.copy(requireRebootForSettingsChange = requireReboot) }
        }
    }

    fun updateGuardedSessionGraceMinutes(minutes: Int) {
        viewModelScope.launch(ioDispatcher) {
            settingsRepository.transformGeneralSettings { it.copy(guardedSessionGraceMinutes = minutes) }
        }
    }

    fun updateBlockNewAppInstalls(block: Boolean) {
        viewModelScope.launch(ioDispatcher) {
            settingsRepository.transformGeneralSettings { it.copy(blockNewAppInstalls = block) }
            appAccessController.enforceHardenedSelfProtection()
        }
    }

    fun updateHardenedLockScreenText(ownerName: String, lockScreenInfo: String) {
        viewModelScope.launch(ioDispatcher) {
            settingsRepository.transformGeneralSettings { current ->
                current.copy(
                    hardenedOwnerName = ownerName.trim().ifEmpty {
                        com.garan.drytoast.core.model.GeneralSettings.DEFAULT_HARDENED_OWNER_NAME
                    },
                    hardenedLockScreenInfo = lockScreenInfo.trim(),
                )
            }
            appAccessController.enforceHardenedSelfProtection()
        }
    }

    fun updateBreakGlassTagUid(uid: String?) {
        val normalized = uid?.let(com.garan.drytoast.core.model.NfcTagEntry::normalizeUid)?.takeIf {
            it.isNotBlank()
        }
        viewModelScope.launch(ioDispatcher) {
            settingsRepository.transformGeneralSettings { it.copy(breakGlassTagUid = normalized) }
        }
    }

    fun updateBreakGlassBarcodeTag(barcodeTag: com.garan.drytoast.core.model.RegisteredTag.Barcode?) {
        if (_uiState.value.isSettingsLocked) return
        viewModelScope.launch(ioDispatcher) {
            if (settingsRepository.getSettings().isEffectivelySettingsLocked(System.currentTimeMillis())) {
                return@launch
            }
            settingsRepository.transformGeneralSettings {
                it.copy(breakGlassBarcodeTag = barcodeTag)
            }
            if (appAccessController.isDeviceOwner()) {
                appAccessController.enforceHardenedSelfProtection()
            }
        }
    }

    fun updateBreakGlassDurationMinutes(minutes: Int) {
        viewModelScope.launch(ioDispatcher) {
            settingsRepository.transformGeneralSettings { it.copy(breakGlassDurationMinutes = minutes) }
        }
    }

    fun endBreakGlassEarly() {
        viewModelScope.launch(ioDispatcher) {
            settingsRepository.updateBreakGlassUntil(null)
            com.garan.drytoast.schedule.ScheduleTransitionNotifier.notifyTransition()
        }
    }

    fun updateCustomProfileDefaultRule(
        profileId: String,
        defaultRule: com.garan.drytoast.core.model.ProfileDefaultRule,
    ) {
        viewModelScope.launch(ioDispatcher) {
            settingsRepository.transformCustomProfile(profileId) { existing ->
                if (existing.defaultRule == defaultRule) existing else existing.copy(defaultRule = defaultRule)
            }
        }
    }

    fun discardPendingChanges() {
        viewModelScope.launch(ioDispatcher) {
            settingsRepository.discardPendingChanges()
        }
    }

    fun setShowRoleRequiredWarning(show: Boolean) {
        if (_uiState.value.showRoleRequiredWarning == show) return
        _uiState.update { current ->
            current.copy(showRoleRequiredWarning = show)
        }
    }

    fun completeOnboarding() {
        val currentState = _uiState.value
        if (currentState.isSettingsLoaded &&
            currentState.general.hasCompletedOnboarding &&
            onboardingCompletedOverride == null
        ) {
            return
        }
        val nowMillis = System.currentTimeMillis()
        onboardingCompletedOverride = true
        _uiState.update { current ->
            current.copy(
                general = current.general.copy(
                    hasCompletedOnboarding = true,
                    onboardingCompletedAtEpochMillis =
                    current.general.onboardingCompletedAtEpochMillis ?: nowMillis,
                ),
                showRoleRequiredWarning = false,
            )
        }
        viewModelScope.launch(ioDispatcher) {
            settingsRepository.setHasCompletedOnboarding(
                completed = true,
                completedAtEpochMillis = nowMillis,
            )
        }
    }

    fun resetOnboarding() {
        val currentState = _uiState.value
        if (currentState.isSettingsLoaded &&
            !currentState.general.hasCompletedOnboarding &&
            onboardingCompletedOverride == null
        ) {
            return
        }
        onboardingCompletedOverride = false
        _uiState.update { current ->
            current.copy(general = current.general.copy(hasCompletedOnboarding = false))
        }
        viewModelScope.launch(ioDispatcher) {
            settingsRepository.setHasCompletedOnboarding(false)
        }
    }

    fun updateDefaultFriction(friction: FrictionChoice) {
        viewModelScope.launch(ioDispatcher) {
            settingsRepository.transformBaseProfile { it.copy(defaultFriction = friction) }
        }
    }

    fun addQuickAction(app: InstalledApp) {
        viewModelScope.launch(ioDispatcher) {
            settingsRepository.transformBaseProfile { current ->
                if (current.quickActions.size < BaseProfileSettings.MAX_QUICK_ACTIONS &&
                    current.quickActions.none { it.quickActionKey == app.quickActionKey }
                ) {
                    current.copy(quickActions = current.quickActions + app)
                } else {
                    current
                }
            }
        }
    }

    fun removeQuickAction(component: ComponentKey) {
        viewModelScope.launch(ioDispatcher) {
            settingsRepository.transformBaseProfile { current ->
                val withoutPlainApp = current.quickActions.filterNot {
                    !it.isShortcut && it.component == component
                }
                val updated = if (withoutPlainApp.size != current.quickActions.size) {
                    withoutPlainApp
                } else {
                    current.quickActions.filterNot { it.component == component }
                }
                current.copy(quickActions = updated)
            }
        }
    }

    fun removeQuickActionItem(item: InstalledApp) {
        viewModelScope.launch(ioDispatcher) {
            settingsRepository.transformBaseProfile { current ->
                current.copy(
                    quickActions = current.quickActions.filterNot { it.quickActionKey == item.quickActionKey },
                )
            }
        }
    }

    fun moveQuickActionUp(item: InstalledApp) {
        viewModelScope.launch(ioDispatcher) {
            settingsRepository.moveQuickAction(item.quickActionKey, offset = -1)
        }
    }

    fun moveQuickActionDown(item: InstalledApp) {
        viewModelScope.launch(ioDispatcher) {
            settingsRepository.moveQuickAction(item.quickActionKey, offset = 1)
        }
    }

    fun setQuickActions(quickActions: List<InstalledApp>) {
        viewModelScope.launch(ioDispatcher) {
            settingsRepository.setQuickActions(quickActions)
        }
    }

    fun reorderQuickActions(reordered: List<InstalledApp>) {
        if (reordered.size > BaseProfileSettings.MAX_QUICK_ACTIONS) return
        setQuickActions(reordered)
    }

    fun saveAppAssignments(assignments: Map<ComponentKey, AppAssignment>) {
        viewModelScope.launch(ioDispatcher) {
            settingsRepository.transformBaseProfile { it.copy(appAssignments = assignments) }
        }
    }

    fun updateAppAssignment(
        component: ComponentKey,
        assignment: AppAssignment?,
        supersededComponents: Set<ComponentKey> = emptySet(),
    ) {
        viewModelScope.launch(ioDispatcher) {
            settingsRepository.updateBaseAppAssignment(component, assignment, supersededComponents)
        }
    }

    fun saveCustomProfile(profile: com.garan.drytoast.core.model.CustomProfile) {
        viewModelScope.launch(ioDispatcher) {
            settingsRepository.saveCustomProfile(profile)
        }
    }

    fun deleteCustomProfile(profileId: String) {
        viewModelScope.launch(ioDispatcher) {
            settingsRepository.deleteCustomProfile(profileId)
        }
    }

    fun reorderCustomProfiles(profiles: List<com.garan.drytoast.core.model.CustomProfile>) {
        viewModelScope.launch(ioDispatcher) {
            val updated = profiles.mapIndexed { index, profile ->
                profile.copy(priority = index)
            }
            settingsRepository.updateCustomProfiles(updated)
        }
    }

    fun saveCustomProfileAppAssignments(profileId: String, assignments: Map<ComponentKey, AppAssignment>) {
        viewModelScope.launch(ioDispatcher) {
            settingsRepository.transformCustomProfile(profileId) { target ->
                target.copy(appAssignments = assignments)
            }
        }
    }

    fun updateCustomProfileAppAssignment(
        profileId: String,
        component: ComponentKey,
        assignment: AppAssignment?,
        supersededComponents: Set<ComponentKey> = emptySet(),
    ) {
        viewModelScope.launch(ioDispatcher) {
            settingsRepository.updateCustomProfileAppAssignment(
                profileId = profileId,
                component = component,
                assignment = assignment,
                supersededComponents = supersededComponents,
            )
        }
    }

    fun saveTrigger(trigger: SavedTrigger) {
        viewModelScope.launch(ioDispatcher) {
            settingsRepository.saveTrigger(trigger)
            if (appAccessController.isDeviceOwner()) {
                appAccessController.enforceHardenedSelfProtection()
            }
        }
    }

    fun deleteTrigger(triggerId: String) {
        viewModelScope.launch(ioDispatcher) {
            settingsRepository.deleteTrigger(triggerId)
            if (appAccessController.isDeviceOwner()) {
                appAccessController.enforceHardenedSelfProtection()
            }
        }
    }

    fun saveUrlList(list: SavedUrlList) {
        viewModelScope.launch(ioDispatcher) {
            settingsRepository.saveUrlList(list)
        }
    }

    fun deleteUrlList(urlListId: String) {
        viewModelScope.launch(ioDispatcher) {
            settingsRepository.deleteUrlList(urlListId)
        }
    }

    /**
     * Runs PBKDF2-HMAC-SHA256 barcode collision verification and new tag derivation off the Main
     * thread on [ioDispatcher] so multi-tag collision checks never drop UI frames.
     */
    suspend fun validateAndCreateBarcodeTag(
        rawPayload: String,
        symbology: BarcodeSymbology,
        reservedBreakGlassBarcode: RegisteredTag.Barcode? = null,
        reservedProfileBarcodes: List<RegisteredTag.Barcode> = emptyList(),
    ): Pair<BarcodeTagValidationResult, RegisteredTag.Barcode?> = withContext(ioDispatcher) {
        val validation = BarcodeTagValidator.validateForRegistration(
            rawPayload = rawPayload,
            symbology = symbology,
            reservedBreakGlassBarcode = reservedBreakGlassBarcode,
            reservedProfileBarcodes = reservedProfileBarcodes,
        )
        val created = if (validation is BarcodeTagValidationResult.Valid) {
            BarcodeTagHasher.createRegisteredBarcode(
                rawPayload = rawPayload,
                symbology = symbology,
            )
        } else {
            null
        }
        validation to created
    }

    fun updateBaseAppRestriction(packageName: String, key: String, value: RestrictionValue?) {
        viewModelScope.launch(ioDispatcher) {
            settingsRepository.transformBaseProfile { current ->
                val pkgMap = current.appRestrictions[packageName].orEmpty()
                val updatedPkgMap = if (value == null) pkgMap - key else pkgMap + (key to value)
                val updatedAll = if (updatedPkgMap.isEmpty()) {
                    current.appRestrictions - packageName
                } else {
                    current.appRestrictions + (packageName to updatedPkgMap)
                }
                if (updatedAll == current.appRestrictions) {
                    current
                } else {
                    current.copy(appRestrictions = updatedAll)
                }
            }
        }
    }

    fun updateCustomProfileAppRestriction(
        profileId: String,
        packageName: String,
        key: String,
        override: RestrictionOverride?,
    ) {
        viewModelScope.launch(ioDispatcher) {
            settingsRepository.transformCustomProfile(profileId) { current ->
                val pkgMap = current.appRestrictions[packageName].orEmpty()
                val updatedPkgMap = if (override == null) pkgMap - key else pkgMap + (key to override)
                val updatedAll = if (updatedPkgMap.isEmpty()) {
                    current.appRestrictions - packageName
                } else {
                    current.appRestrictions + (packageName to updatedPkgMap)
                }
                if (updatedAll == current.appRestrictions) {
                    current
                } else {
                    current.copy(appRestrictions = updatedAll)
                }
            }
        }
    }

    /**
     * Stages a pending SAF export request inside the [ViewModel] so `densityDpi` or `fontScale`
     * Activity recreation while Android's system file picker is open never drops an encryption
     * passphrase and silently writes plaintext.
     */
    fun stageExportRequest(passphrase: String?) {
        val normalized = passphrase?.takeIf { it.isNotEmpty() }
        pendingExportRequest.set(
            if (normalized != null) {
                PendingExportRequest.Encrypted(normalized)
            } else {
                PendingExportRequest.Plaintext
            },
        )
    }

    fun cancelPendingExportRequest() {
        pendingExportRequest.set(null)
    }

    /**
     * Atomically consumes the staged export request and encodes the configuration JSON, or returns
     * `null` (fail-closed) if no export request is staged (e.g., after background process death).
     */
    suspend fun consumePendingExportJson(): String? {
        val request = pendingExportRequest.getAndSet(null) ?: return null
        return when (request) {
            is PendingExportRequest.Plaintext -> exportConfigurationJson(passphrase = null)
            is PendingExportRequest.Encrypted -> exportConfigurationJson(passphrase = request.passphrase)
        }
    }

    /**
     * Serializes the currently editable configuration snapshot to JSON (encrypted when
     * [passphrase] is non-empty, plaintext otherwise).
     */
    suspend fun exportConfigurationJson(passphrase: String?): String = withContext(ioDispatcher) {
        val snapshot = SettingsNormalizer.sanitizeSnapshotForExport(
            settingsRepository.getSettings().editableSnapshot,
        )
        configBackupCodec.encode(snapshot, passphrase?.takeIf { it.isNotEmpty() })
    }

    /**
     * Evaluates a newly picked backup JSON payload; if encrypted, retains the payload in the
     * [ViewModel] across Activity recreation and opens the passphrase bottom sheet.
     */
    suspend fun handlePickedImportJson(rawJson: String): ConfigImportOutcome {
        val outcome = importConfigurationJson(rawJson, passphrase = null)
        if (outcome is ConfigImportOutcome.PassphraseRequired) {
            pendingEncryptedImportJson.set(rawJson)
            _uiState.update { current ->
                current.copy(
                    showImportPassphraseSheet = true,
                    hasImportPassphraseError = false,
                    isImportWorking = false,
                )
            }
        } else {
            pendingEncryptedImportJson.set(null)
            _uiState.update { current ->
                current.copy(
                    showImportPassphraseSheet = false,
                    hasImportPassphraseError = false,
                    isImportWorking = false,
                )
            }
        }
        return outcome
    }

    /**
     * Decrypts and imports the pending encrypted JSON payload stored in this [ViewModel],
     * returning `null` if no encrypted payload is awaiting a passphrase.
     */
    suspend fun submitPendingImportPassphrase(passphrase: String): ConfigImportOutcome? {
        val rawJson = pendingEncryptedImportJson.get() ?: return null
        _uiState.update { current ->
            current.copy(isImportWorking = true, hasImportPassphraseError = false)
        }
        return try {
            val outcome = importConfigurationJson(rawJson, passphrase)
            when (outcome) {
                is ConfigImportOutcome.PassphraseRequired -> {
                    _uiState.update { current ->
                        current.copy(
                            showImportPassphraseSheet = true,
                            hasImportPassphraseError = true,
                            isImportWorking = false,
                        )
                    }
                }
                is ConfigImportOutcome.Error -> {
                    if (outcome.reason == ConfigImportError.INVALID_PASSPHRASE_OR_TAMPERED) {
                        _uiState.update { current ->
                            current.copy(
                                showImportPassphraseSheet = true,
                                hasImportPassphraseError = true,
                                isImportWorking = false,
                            )
                        }
                    } else {
                        pendingEncryptedImportJson.set(null)
                        _uiState.update { current ->
                            current.copy(
                                showImportPassphraseSheet = false,
                                hasImportPassphraseError = false,
                                isImportWorking = false,
                            )
                        }
                    }
                }
                is ConfigImportOutcome.Success,
                is ConfigImportOutcome.ConfirmV1Overwrite,
                is ConfigImportOutcome.SettingsLocked,
                -> {
                    pendingEncryptedImportJson.set(null)
                    _uiState.update { current ->
                        current.copy(
                            showImportPassphraseSheet = false,
                            hasImportPassphraseError = false,
                            isImportWorking = false,
                        )
                    }
                }
            }
            outcome
        } catch (t: Throwable) {
            _uiState.update { current -> current.copy(isImportWorking = false) }
            throw t
        }
    }

    fun dismissImportPassphraseSheet() {
        pendingEncryptedImportJson.set(null)
        _uiState.update { current ->
            current.copy(
                showImportPassphraseSheet = false,
                hasImportPassphraseError = false,
                isImportWorking = false,
            )
        }
    }

    suspend fun confirmPendingV1Import(): ConfigImportOutcome? {
        val snapshot = pendingV1ImportSnapshot.getAndSet(null) ?: return null
        _uiState.update { current -> current.copy(showImportV1WarningDialog = false) }
        return applyImportedSnapshot(snapshot)
    }

    fun dismissPendingV1Import() {
        pendingV1ImportSnapshot.set(null)
        _uiState.update { current -> current.copy(showImportV1WarningDialog = false) }
    }

    override fun onCleared() {
        isClearedForTesting = true
        releaseLoadedApps()
        pendingExportRequest.set(null)
        pendingEncryptedImportJson.set(null)
        pendingV1ImportSnapshot.set(null)
        super.onCleared()
    }

    /**
     * Decodes and imports a Dry Toast JSON backup string.
     *
     * Respects Settings Lock and Reboot-to-Apply. When importing a v1 backup over existing
     * Managed App Restrictions or URL lists (D3), pauses and emits
     * [ConfigImportOutcome.ConfirmV1Overwrite] until confirmed via [confirmPendingV1Import].
     */
    suspend fun importConfigurationJson(rawJson: String, passphrase: String? = null): ConfigImportOutcome =
        withContext(ioDispatcher) {
            val current = settingsRepository.getSettings()
            if (current.isEffectivelySettingsLocked(System.currentTimeMillis())) {
                return@withContext ConfigImportOutcome.SettingsLocked
            }
            when (val decoded = configBackupCodec.decode(rawJson, passphrase)) {
                is ConfigImportResult.PassphraseRequired -> ConfigImportOutcome.PassphraseRequired
                is ConfigImportResult.Error -> ConfigImportOutcome.Error(decoded.reason, decoded.detail)
                is ConfigImportResult.Success -> {
                    val editable = current.editableSnapshot
                    val hasExistingRestrictions = editable.savedUrlLists.isNotEmpty() ||
                        editable.baseProfile.appRestrictions.isNotEmpty() ||
                        editable.customProfiles.any { it.appRestrictions.isNotEmpty() }
                    if (decoded.sourceVersion < 2 && hasExistingRestrictions) {
                        pendingV1ImportSnapshot.set(decoded.snapshot)
                        _uiState.update { it.copy(showImportV1WarningDialog = true) }
                        ConfigImportOutcome.ConfirmV1Overwrite
                    } else {
                        applyImportedSnapshot(decoded.snapshot)
                    }
                }
            }
        }

    private suspend fun applyImportedSnapshot(snapshot: StagedSettingsSnapshot): ConfigImportOutcome =
        withContext(ioDispatcher) {
            val applied = settingsRepository.importConfiguration(snapshot)
            if (!applied) {
                ConfigImportOutcome.SettingsLocked
            } else {
                val updated = settingsRepository.getSettings()
                onConfigurationImported()
                ConfigImportOutcome.Success(stagedForReboot = updated.hasPendingRebootChanges)
            }
        }
}
