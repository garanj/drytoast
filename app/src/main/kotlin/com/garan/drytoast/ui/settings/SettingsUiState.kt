package com.garan.drytoast.ui.settings

import androidx.compose.runtime.Immutable
import com.garan.drytoast.core.backup.ConfigImportError
import com.garan.drytoast.core.model.AppShortcut
import com.garan.drytoast.core.model.BaseProfileSettings
import com.garan.drytoast.core.model.CustomProfile
import com.garan.drytoast.core.model.GeneralSettings
import com.garan.drytoast.core.model.InstalledApp
import com.garan.drytoast.core.model.SavedTrigger
import com.garan.drytoast.core.model.SavedUrlList
import com.garan.drytoast.core.port.ManagedAppSchemaSummary
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf

sealed interface ConfigImportOutcome {
    data class Success(val stagedForReboot: Boolean) : ConfigImportOutcome
    data object PassphraseRequired : ConfigImportOutcome
    data object ConfirmV1Overwrite : ConfigImportOutcome
    data object SettingsLocked : ConfigImportOutcome
    data class Error(val reason: ConfigImportError, val detail: String) : ConfigImportOutcome
}

@Immutable
data class SettingsUiState(
    val general: GeneralSettings = GeneralSettings(),
    val baseProfile: BaseProfileSettings = BaseProfileSettings(),
    val customProfiles: ImmutableList<CustomProfile> = persistentListOf(),
    val savedTriggers: ImmutableList<SavedTrigger> = persistentListOf(),
    val savedUrlLists: ImmutableList<SavedUrlList> = persistentListOf(),
    val availableApps: ImmutableList<InstalledApp> = persistentListOf(),
    val availableShortcuts: ImmutableList<AppShortcut> = persistentListOf(),
    val managedApps: ImmutableList<ManagedAppSchemaSummary> = persistentListOf(),
    val isLoadingManagedApps: Boolean = false,
    val defaultDialerPackage: String = "",
    val isLoading: Boolean = true,
    val isSettingsLoaded: Boolean = false,
    val hasPendingRebootChanges: Boolean = false,
    val isRequireRebootActiveOnLive: Boolean = false,
    val isSettingsLocked: Boolean = false,
    val showRoleRequiredWarning: Boolean = false,
    val isHardenedModeActive: Boolean = false,
    val breakGlassUntilEpochMillis: Long? = null,
    val showImportPassphraseSheet: Boolean = false,
    val hasImportPassphraseError: Boolean = false,
    val isImportWorking: Boolean = false,
    val showImportV1WarningDialog: Boolean = false,
)
