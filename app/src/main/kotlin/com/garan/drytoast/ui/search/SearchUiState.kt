package com.garan.drytoast.ui.search

import com.garan.drytoast.barcode.KeyholeLockSummary
import com.garan.drytoast.core.cascading.CascadingResolutionEngine
import com.garan.drytoast.core.model.AppAccessState
import com.garan.drytoast.core.model.AppShortcut
import com.garan.drytoast.core.model.BarcodeScanButtonVisibility
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.CustomProfile
import com.garan.drytoast.core.model.DryToastSettings
import com.garan.drytoast.core.model.FrictionPolicy
import com.garan.drytoast.core.model.GeneralSettings
import com.garan.drytoast.core.model.HomeSetupPromptKind
import com.garan.drytoast.core.model.HomeSetupPromptResolver
import com.garan.drytoast.core.model.InstalledApp
import com.garan.drytoast.core.model.ProfileCapabilityIssue
import com.garan.drytoast.core.model.ProfileTrigger
import com.garan.drytoast.core.model.RegisteredTag
import com.garan.drytoast.core.port.LaunchResult
import com.garan.drytoast.core.port.LocalDayTime
import com.garan.drytoast.core.port.PackageChangeEvent
import com.garan.drytoast.core.port.ProfileCapabilityChecker
import com.garan.drytoast.core.runtime.ProfileRuntimeSnapshot
import com.garan.drytoast.core.search.ActionCandidate
import com.garan.drytoast.core.search.AppSearchCandidate
import com.garan.drytoast.core.search.SearchEngine
import com.garan.drytoast.core.search.SearchItem
import com.garan.drytoast.core.search.SearchResult
import com.garan.drytoast.core.search.ShortcutSearchCandidate
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableSet
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.collections.immutable.toImmutableList
import kotlin.random.Random

data class ActiveFrictionGate(val app: SearchItem.App, val policy: FrictionPolicy, val shortcutId: String? = null)

data class QuickActionUiItem(
    val slotNumber: Int,
    val component: ComponentKey,
    val label: String,
    val accessState: AppAccessState,
    val shortcutId: String? = null,
    val parentAppLabel: String? = null,
)

data class SearchUiState(
    val query: String = "",
    val results: ImmutableList<SearchResult> = persistentListOf(),
    val isSearching: Boolean = false,
    val autoLaunchCandidate: SearchItem? = null,
    val activeFriction: ActiveFrictionGate? = null,
    val quickActions: ImmutableList<QuickActionUiItem> = persistentListOf(),
    val generalSettings: GeneralSettings = GeneralSettings(),
    val activeProfiles: ImmutableList<CustomProfile> = persistentListOf(),
    val capabilityIssues: ImmutableList<ProfileCapabilityIssue> = persistentListOf(),
    val breakGlassRemainingMinutes: Int = 0,
    val isSettingsLoaded: Boolean = false,
    val isSettingsLocked: Boolean = false,
    val hasEnabledBarcodeProfile: Boolean = false,
    val hasBreakGlassBarcodeTag: Boolean = false,
    val isLatchedByBarcodeTrigger: Boolean = false,
    val keyholeLockSummary: KeyholeLockSummary? = null,
    val showRoleRequiredWarning: Boolean = false,
    val homeSetupPrompt: HomeSetupPromptKind? = null,
    val onboardingAvailableApps: ImmutableList<InstalledApp> = persistentListOf(),
    val onboardingGamePackages: ImmutableSet<String> = persistentSetOf(),
    val onboardingSelectedQuickActions: ImmutableList<InstalledApp> = persistentListOf(),
    val onboardingSelectedGuardedComponents: ImmutableSet<ComponentKey> = persistentSetOf(),
    val hasInitializedOnboardingQuickActions: Boolean = false,
    val hasInitializedOnboardingGuarded: Boolean = false,
    val onboardingDialerPackage: String? = null,
) {
    val isBreakGlassActive: Boolean get() = breakGlassRemainingMinutes > 0

    fun shouldShowHomeScanButton(hasCameraHardware: Boolean): Boolean {
        if (!hasCameraHardware) return false
        return when (generalSettings.barcodeScanButtonVisibility) {
            BarcodeScanButtonVisibility.AUTO ->
                hasEnabledBarcodeProfile ||
                    (hasBreakGlassBarcodeTag && (activeProfiles.isNotEmpty() || isBreakGlassActive))
            BarcodeScanButtonVisibility.ALWAYS -> true
            BarcodeScanButtonVisibility.HIDDEN -> false
        }
    }
}

internal fun matchesFullShortcutTyping(rawQuery: String, item: SearchItem.Shortcut): Boolean {
    val query = rawQuery.trim()
    val label = item.shortcut.label.trim()
    val composite = "${item.shortcut.parentAppLabel.trim()} $label"
    return query.equals(label, ignoreCase = true) || query.equals(composite, ignoreCase = true)
}

internal fun isRemovedByPackageEvent(component: ComponentKey, event: PackageChangeEvent.Removed): Boolean {
    val isPkgLevel =
        event.isPackageRemoved &&
            event.component.activityName == PackageChangeEvent.Removed.PACKAGE_LEVEL_ACTIVITY
    return component == event.component ||
        (
            isPkgLevel &&
                component.packageName == event.component.packageName &&
                component.userSerial == event.component.userSerial
            )
}

internal fun updateCandidatesForPackageEvent(
    candidates: List<AppSearchCandidate>,
    event: PackageChangeEvent,
): List<AppSearchCandidate> = when (event) {
    is PackageChangeEvent.Added -> {
        candidates.filterNot { it.component == event.component } +
            AppSearchCandidate(event.app.component, event.app.label)
    }
    is PackageChangeEvent.Removed -> {
        candidates.filterNot { candidate -> isRemovedByPackageEvent(candidate.component, event) }
    }
    is PackageChangeEvent.Changed -> {
        candidates.filterNot { it.component == event.component } +
            AppSearchCandidate(event.app.component, event.app.label)
    }
}

internal fun updateShortcutsForPackageEvent(
    shortcutCandidates: List<ShortcutSearchCandidate>,
    updatedCandidates: List<AppSearchCandidate>,
    event: PackageChangeEvent,
    refreshedShortcuts: List<AppShortcut>?,
): List<ShortcutSearchCandidate> {
    if (refreshedShortcuts != null) {
        return refreshedShortcuts.map { ShortcutSearchCandidate(it) }
    }
    val removedEvent = event as PackageChangeEvent.Removed
    val remainingPkgUsers = updatedCandidates.mapTo(hashSetOf()) {
        it.component.packageName to it.component.userSerial
    }
    return shortcutCandidates.filter { candidate ->
        val parent = candidate.shortcut.parentComponent
        !isRemovedByPackageEvent(parent, removedEvent) &&
            (parent.packageName to parent.userSerial) in remainingPkgUsers
    }
}

internal fun resolveSnapshotComponentAccess(
    component: ComponentKey,
    snapshot: ProfileRuntimeSnapshot,
    cascadingEngine: CascadingResolutionEngine,
    now: LocalDayTime,
    nowMillis: Long,
    random: Random,
): AppAccessState {
    val dialerPkg = snapshot.defaultDialerPackage
    if (component.packageName.equals(dialerPkg, ignoreCase = true)) {
        return AppAccessState.Direct
    }
    if (snapshot.breakGlassActive) {
        return AppAccessState.Direct
    }
    val effectiveSettings = snapshot.settings
    return snapshot.workingSet.effectiveProfile.appRules[component]
        ?: cascadingEngine.resolveAppAccess(
            component = component,
            baseProfile = effectiveSettings.baseProfile,
            customProfiles = effectiveSettings.customProfiles,
            currentDay = now.dayOfWeek,
            currentTime = now.timeOfDay,
            isDefaultDialer = false,
            currentLocation = snapshot.currentLocation,
            previouslyActiveProfileIds = snapshot.previouslyActiveProfileIds,
            savedTriggers = effectiveSettings.savedTriggers,
            previouslyActiveTriggerIds = snapshot.previouslyActiveTriggerIds,
            nfcLatchStates = snapshot.activeNfcLatches,
            nowEpochMillis = nowMillis,
            random = random,
            isBreakGlassActive = snapshot.breakGlassActive,
        )
}

internal fun buildQuickActionUiItems(
    snapshot: ProfileRuntimeSnapshot,
    cascadingEngine: CascadingResolutionEngine,
    now: LocalDayTime,
    nowMillis: Long,
    random: Random,
): ImmutableList<QuickActionUiItem> = snapshot.settings.baseProfile.quickActions.mapIndexed { index, quickApp ->
    val comp = quickApp.component
    val access = resolveSnapshotComponentAccess(
        component = comp,
        snapshot = snapshot,
        cascadingEngine = cascadingEngine,
        now = now,
        nowMillis = nowMillis,
        random = random,
    )
    QuickActionUiItem(
        slotNumber = index + 1,
        component = comp,
        label = quickApp.label,
        accessState = access,
        shortcutId = quickApp.shortcutId,
        parentAppLabel = quickApp.parentAppLabel,
    )
}.toImmutableList()

internal fun reduceSnapshotToSearchUiState(
    current: SearchUiState,
    snapshot: ProfileRuntimeSnapshot,
    quickItems: ImmutableList<QuickActionUiItem>,
    capabilityIssues: ImmutableList<ProfileCapabilityIssue>,
    searchEngine: SearchEngine,
    snapshotCandidates: List<AppSearchCandidate>,
    currentActions: List<ActionCandidate>,
    snapshotShortcuts: List<ShortcutSearchCandidate>,
    cascadingEngine: CascadingResolutionEngine,
    now: LocalDayTime,
    nowMillis: Long,
    random: Random,
    resolvedGeneral: GeneralSettings = snapshot.settings.general,
    isHardenedModeActive: Boolean = false,
): Pair<SearchUiState, Boolean> {
    val effectiveSettings = snapshot.settings
    val workingSet = snapshot.workingSet
    val dialerPkg = snapshot.defaultDialerPackage
    val resolvedPrompt = HomeSetupPromptResolver.resolve(
        settings = effectiveSettings.copy(general = resolvedGeneral),
        isHardenedModeActive = isHardenedModeActive,
        nowEpochMillis = nowMillis,
    )
    val editableQuickActions = effectiveSettings.editableSnapshot.baseProfile.quickActions.toImmutableList()
    val currentGate = current.activeFriction
    val shouldDismissFriction = currentGate != null &&
        resolveSnapshotComponentAccess(
            component = currentGate.app.component,
            snapshot = snapshot,
            cascadingEngine = cascadingEngine,
            now = now,
            nowMillis = nowMillis,
            random = random,
        ) is AppAccessState.Blocked
    val nextFriction = if (shouldDismissFriction) null else currentGate

    val currentQuery = current.query
    val hasEnabledBarcodeProfile = resolveHasEnabledBarcodeProfile(effectiveSettings)
    val hasBreakGlassBarcodeTag = effectiveSettings.general.normalizedBreakGlassBarcodeTag() != null
    val isLatchedByBarcodeTrigger = resolveIsLatchedByBarcodeTrigger(effectiveSettings, snapshot)
    val keyholeLockSummary = resolveKeyholeLockSummary(effectiveSettings, snapshot, nowMillis)
    val nextState = if (currentQuery.isNotBlank()) {
        val response = searchEngine.searchWithAutoLaunch(
            query = currentQuery,
            candidates = snapshotCandidates,
            actions = currentActions,
            profile = workingSet.effectiveProfile,
            defaultDialerPackage = dialerPkg,
            shortcuts = snapshotShortcuts,
        )
        current.copy(
            generalSettings = resolvedGeneral,
            quickActions = quickItems,
            activeProfiles = workingSet.activeProfiles.toImmutableList(),
            capabilityIssues = capabilityIssues,
            breakGlassRemainingMinutes = snapshot.breakGlassRemainingMinutes,
            isSettingsLoaded = true,
            isSettingsLocked = effectiveSettings.isEffectivelySettingsLocked(nowMillis),
            hasEnabledBarcodeProfile = hasEnabledBarcodeProfile,
            hasBreakGlassBarcodeTag = hasBreakGlassBarcodeTag,
            isLatchedByBarcodeTrigger = isLatchedByBarcodeTrigger,
            keyholeLockSummary = keyholeLockSummary,
            activeFriction = nextFriction,
            homeSetupPrompt = resolvedPrompt,
            onboardingSelectedQuickActions = editableQuickActions,
            onboardingDialerPackage = dialerPkg,
            results = response.results.toImmutableList(),
            autoLaunchCandidate = response.autoLaunchCandidate,
        )
    } else {
        current.copy(
            generalSettings = resolvedGeneral,
            quickActions = quickItems,
            activeProfiles = workingSet.activeProfiles.toImmutableList(),
            capabilityIssues = capabilityIssues,
            breakGlassRemainingMinutes = snapshot.breakGlassRemainingMinutes,
            isSettingsLoaded = true,
            isSettingsLocked = effectiveSettings.isEffectivelySettingsLocked(nowMillis),
            hasEnabledBarcodeProfile = hasEnabledBarcodeProfile,
            hasBreakGlassBarcodeTag = hasBreakGlassBarcodeTag,
            isLatchedByBarcodeTrigger = isLatchedByBarcodeTrigger,
            keyholeLockSummary = keyholeLockSummary,
            activeFriction = nextFriction,
            homeSetupPrompt = resolvedPrompt,
            onboardingSelectedQuickActions = editableQuickActions,
            onboardingDialerPackage = dialerPkg,
            results = persistentListOf(),
            autoLaunchCandidate = null,
        )
    }
    return nextState to shouldDismissFriction
}

private fun resolveHasEnabledBarcodeProfile(settings: DryToastSettings): Boolean {
    val triggersById = settings.savedTriggersById
    return settings.customProfiles.any { profile ->
        profile.enabled &&
            profile.resolvedTriggers(triggersById).any {
                (it as? ProfileTrigger.Nfc)?.nfc?.hasBarcodeTags == true
            }
    }
}

private fun resolveIsLatchedByBarcodeTrigger(settings: DryToastSettings, snapshot: ProfileRuntimeSnapshot): Boolean {
    if (snapshot.activeNfcLatches.isEmpty()) return false
    val triggersById = settings.savedTriggersById
    return snapshot.workingSet.activeProfiles.any { profile ->
        profile.referencedTriggerIds.any { triggerId ->
            triggerId in snapshot.activeNfcLatches &&
                (triggersById[triggerId]?.trigger as? ProfileTrigger.Nfc)?.nfc?.hasBarcodeTags == true
        }
    }
}

internal fun resolveKeyholeLockSummary(
    settings: DryToastSettings,
    snapshot: ProfileRuntimeSnapshot,
    nowMillis: Long,
): KeyholeLockSummary? {
    if (settings.isSettingsLocked) return null
    if (!settings.isEffectivelySettingsLocked(nowMillis)) return null
    val graceIds = if (settings.isSettingsSessionGraceActive) settings.settingsSessionGraceTriggerIds else emptySet()
    val triggersById = settings.savedTriggersById
    val candidateProfiles = (
        snapshot.workingSet.activeProfiles + settings.customProfiles.filter { it.enabled }
        ).distinctBy { it.id }
    for (profile in candidateProfiles) {
        val candidateTriggerIds = if (profile.activationRules.isEmpty() && profile.trigger != null) {
            profile.referencedTriggerIds + "trigger-${profile.id}"
        } else {
            profile.referencedTriggerIds
        }
        for (triggerId in candidateTriggerIds) {
            if (triggerId in graceIds) continue
            val latch = snapshot.activeNfcLatches[triggerId] ?: settings.nfcLatches[triggerId] ?: continue
            if (latch.settingsLockCleared || !latch.isEnforcingProfile) continue
            val saved = triggersById[triggerId] ?: continue
            val nfc = (saved.trigger as? ProfileTrigger.Nfc)?.nfc ?: continue
            if (!nfc.lockSettingsWhileActive) continue
            val reconciled = latch.reconcileWith(nfc, nowMillis) ?: continue
            val displayTag = formatLatchTargetDisplay(nfc, reconciled.latchedByTagUid)
            return KeyholeLockSummary(
                profileName = profile.name,
                tagDisplaySummary = displayTag,
                hasNfcTags = nfc.hasNfcTags,
                hasBarcodeTags = nfc.hasBarcodeTags,
                expiresAtEpochMillis = reconciled.expiresAtEpochMillis,
            )
        }
    }
    return null
}

private fun formatLatchTargetDisplay(nfc: com.garan.drytoast.core.model.NfcTrigger, latchedKey: String?): String? {
    if (latchedKey != null && latchedKey.startsWith(RegisteredTag.BARCODE_TAG_ID_PREFIX)) {
        val targetId = latchedKey.removePrefix(RegisteredTag.BARCODE_TAG_ID_PREFIX)
        nfc.barcodeTags.firstOrNull { it.id == targetId }?.let { bc ->
            return if (bc.label.isNotBlank()) "'${bc.label}' (${bc.maskedTail})" else bc.maskedTail
        }
    }
    val firstBarcode = nfc.barcodeTags.firstOrNull()
    if (firstBarcode != null) {
        return if (firstBarcode.label.isNotBlank()) {
            "'${firstBarcode.label}' (${firstBarcode.maskedTail})"
        } else {
            firstBarcode.maskedTail
        }
    }
    val firstNfc = nfc.tags.firstOrNull()
    if (firstNfc != null) {
        return if (firstNfc.label.isNotBlank()) "'${firstNfc.label}'" else firstNfc.normalizedUid
    }
    return null
}

internal fun evaluateSearchItemLaunch(
    item: SearchItem,
    state: SearchUiState,
    resolveAccess: (ComponentKey) -> AppAccessState,
): Pair<LaunchResult, Boolean> = when (item) {
    is SearchItem.App -> {
        val result = when (val access = resolveAccess(item.component)) {
            is AppAccessState.Direct -> LaunchResult.Launched
            is AppAccessState.Guarded -> LaunchResult.FrictionRequired(access.policy)
            is AppAccessState.Blocked -> LaunchResult.Blocked
        }
        if (result is LaunchResult.FrictionRequired &&
            state.generalSettings.requireFullTypingOfGuardedApps &&
            !state.query.trim().equals(item.label.trim(), ignoreCase = true)
        ) {
            LaunchResult.Blocked to true
        } else {
            result to false
        }
    }
    is SearchItem.Action -> LaunchResult.Launched to false
    is SearchItem.Shortcut -> {
        val result = when (val access = resolveAccess(item.shortcut.parentComponent)) {
            is AppAccessState.Direct -> LaunchResult.Launched
            is AppAccessState.Guarded -> LaunchResult.FrictionRequired(access.policy)
            is AppAccessState.Blocked -> LaunchResult.Blocked
        }
        if (result is LaunchResult.FrictionRequired &&
            state.generalSettings.requireFullTypingOfGuardedApps &&
            !matchesFullShortcutTyping(state.query, item)
        ) {
            LaunchResult.Blocked to true
        } else {
            result to false
        }
    }
}

internal fun resolveCapabilityIssues(
    capabilityChecker: ProfileCapabilityChecker,
    snapshot: ProfileRuntimeSnapshot,
): ImmutableList<ProfileCapabilityIssue> = capabilityChecker
    .findCapabilityIssues(snapshot.settings.customProfiles, snapshot.settings.savedTriggers)
    .toImmutableList()
