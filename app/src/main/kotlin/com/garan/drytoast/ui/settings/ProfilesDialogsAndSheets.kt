package com.garan.drytoast.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.garan.drytoast.R
import com.garan.drytoast.core.model.CustomProfile
import com.garan.drytoast.core.model.LocationFix
import com.garan.drytoast.core.model.NfcTagRegistrationResult
import com.garan.drytoast.core.model.ProfileTrigger
import com.garan.drytoast.core.model.SavedTrigger
import com.garan.drytoast.core.model.TriggerRule
import com.garan.drytoast.core.port.HapticEngine
import com.garan.drytoast.core.port.LocationTelemetry
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
internal fun ProfilesDialogsAndSheets(
    profiles: List<CustomProfile>,
    effectiveSavedTriggers: List<SavedTrigger>,
    editingProfile: CustomProfile?,
    onDismissEditProfile: () -> Unit,
    isCreatingNewProfile: Boolean,
    onDismissCreateProfile: () -> Unit,
    editingTrigger: SavedTrigger?,
    onDismissEditTrigger: () -> Unit,
    isCreatingNewStandaloneTrigger: Boolean,
    onDismissCreateStandaloneTrigger: () -> Unit,
    showExactAlarmPermissionSheet: Boolean,
    onDismissExactAlarmPermissionSheet: () -> Unit,
    onRequestExactAlarmPermission: () -> Unit,
    profilePendingDeletion: CustomProfile?,
    onDismissDeleteProfile: () -> Unit,
    onConfirmDeleteProfile: (String) -> Unit,
    triggerPendingDeletion: SavedTrigger?,
    onDismissDeleteTrigger: () -> Unit,
    onConfirmDeleteTrigger: (String) -> Unit,
    onSaveProfile: (CustomProfile) -> Unit,
    onPersistTrigger: (SavedTrigger) -> Unit,
    onCheckPermissionsForTriggers: (List<ProfileTrigger>) -> Unit,
    currentLocation: LocationFix?,
    hapticEngine: HapticEngine,
    onUseCurrentLocation: ((onLocationResolved: (LocationFix) -> Unit) -> Unit)?,
    onOpenMapApp: (LocationFix?) -> Unit,
    onRegisterNfcScanListener: (((String) -> Unit)?) -> Unit,
    onRegisterNfcRegistrationListener: (((NfcTagRegistrationResult) -> Unit)?) -> Unit,
    reservedBreakGlassTagUid: String? = null,
) {
    // Edit Existing Profile (Name + AND/OR Trigger Rules)
    editingProfile?.let { profile ->
        val seedRules = if (profile.activationRules.isNotEmpty()) {
            profile.activationRules
        } else if (profile.trigger != null) {
            listOf(TriggerRule(listOf("trigger-${profile.id}")))
        } else {
            emptyList()
        }
        ProfileRulesEditorSheet(
            initialName = profile.name,
            initialRules = seedRules,
            initialThemeTintOverride = profile.themeTintOverride,
            isNewProfile = false,
            savedTriggers = effectiveSavedTriggers,
            currentLocation = currentLocation,
            hapticEngine = hapticEngine,
            onUseCurrentLocation = onUseCurrentLocation,
            onOpenMapApp = onOpenMapApp,
            onRegisterNfcScanListener = onRegisterNfcScanListener,
            onRegisterNfcRegistrationListener = onRegisterNfcRegistrationListener,
            reservedBreakGlassTagUid = reservedBreakGlassTagUid,
            onSaveTrigger = { trigger ->
                onPersistTrigger(trigger)
                onCheckPermissionsForTriggers(listOf(trigger.trigger))
            },
            onSaveProfileRules = { updatedName, updatedRules, updatedTintOverride ->
                val updatedProfile = profile.copy(
                    name = updatedName,
                    activationRules = updatedRules,
                    trigger = null,
                    enabled = if (updatedRules.isEmpty()) false else profile.enabled,
                    themeTintOverride = updatedTintOverride,
                )
                onSaveProfile(updatedProfile)
                if (updatedProfile.enabled) {
                    val currentMap = effectiveSavedTriggers.associateBy { it.id }
                    onCheckPermissionsForTriggers(updatedProfile.resolvedTriggers(currentMap))
                }
                onDismissEditProfile()
            },
            onDismiss = onDismissEditProfile,
        )
    }

    // Create New Profile (Name + AND/OR Trigger Rules)
    if (isCreatingNewProfile) {
        ProfileRulesEditorSheet(
            initialName = "",
            initialRules = emptyList(),
            isNewProfile = true,
            savedTriggers = effectiveSavedTriggers,
            currentLocation = currentLocation,
            hapticEngine = hapticEngine,
            onUseCurrentLocation = onUseCurrentLocation,
            onOpenMapApp = onOpenMapApp,
            onRegisterNfcScanListener = onRegisterNfcScanListener,
            onRegisterNfcRegistrationListener = onRegisterNfcRegistrationListener,
            reservedBreakGlassTagUid = reservedBreakGlassTagUid,
            onSaveTrigger = { trigger ->
                onPersistTrigger(trigger)
                onCheckPermissionsForTriggers(listOf(trigger.trigger))
            },
            onSaveProfileRules = { name, rules, tintOverride ->
                val newProfile = CustomProfile(
                    id = UUID.randomUUID().toString(),
                    name = name,
                    priority = profiles.size,
                    enabled = rules.isNotEmpty(),
                    activationRules = rules,
                    trigger = null,
                    colorIndex = CustomProfile.nextColorIndex(profiles),
                    themeTintOverride = tintOverride,
                )
                onSaveProfile(newProfile)
                if (newProfile.enabled) {
                    val currentMap = effectiveSavedTriggers.associateBy { it.id }
                    onCheckPermissionsForTriggers(newProfile.resolvedTriggers(currentMap))
                }
                onDismissCreateProfile()
            },
            onDismiss = onDismissCreateProfile,
        )
    }

    // Edit Standalone Trigger Sheet
    editingTrigger?.let { target ->
        TriggerEditorSheet(
            initialName = target.name,
            initialTrigger = target.trigger,
            isNewTrigger = false,
            currentLocation = currentLocation,
            onUseCurrentLocation = onUseCurrentLocation,
            onOpenMapApp = onOpenMapApp,
            onRegisterNfcScanListener = onRegisterNfcScanListener,
            onRegisterNfcRegistrationListener = onRegisterNfcRegistrationListener,
            reservedBreakGlassTagUid = reservedBreakGlassTagUid,
            hapticEngine = hapticEngine,
            onSaveTrigger = { updatedName, updatedTrigger ->
                onPersistTrigger(
                    target.copy(
                        name = updatedName,
                        trigger = updatedTrigger,
                    ),
                )
                onCheckPermissionsForTriggers(listOf(updatedTrigger))
                onDismissEditTrigger()
            },
            onDismiss = onDismissEditTrigger,
        )
    }

    // Create New Standalone Trigger Sheet
    if (isCreatingNewStandaloneTrigger) {
        TriggerEditorSheet(
            initialName = "",
            isNewTrigger = true,
            currentLocation = currentLocation,
            onUseCurrentLocation = onUseCurrentLocation,
            onOpenMapApp = onOpenMapApp,
            onRegisterNfcScanListener = onRegisterNfcScanListener,
            onRegisterNfcRegistrationListener = onRegisterNfcRegistrationListener,
            reservedBreakGlassTagUid = reservedBreakGlassTagUid,
            hapticEngine = hapticEngine,
            onSaveTrigger = { name, trigger ->
                val created = SavedTrigger(
                    id = UUID.randomUUID().toString(),
                    name = name,
                    trigger = trigger,
                )
                onPersistTrigger(created)
                onCheckPermissionsForTriggers(listOf(trigger))
                onDismissCreateStandaloneTrigger()
            },
            onDismiss = onDismissCreateStandaloneTrigger,
        )
    }

    if (showExactAlarmPermissionSheet) {
        ModalBottomSheet(
            onDismissRequest = onDismissExactAlarmPermissionSheet,
            sheetState = rememberRestorableModalBottomSheetState(),
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
            modifier = Modifier.semantics { testTagsAsResourceId = true },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 24.dp),
            ) {
                Text(
                    text = stringResource(R.string.exact_alarm_sheet_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.exact_alarm_sheet_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(20.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = onDismissExactAlarmPermissionSheet) {
                        Text(stringResource(R.string.action_not_now))
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = {
                            onDismissExactAlarmPermissionSheet()
                            onRequestExactAlarmPermission()
                        },
                        shape = RoundedCornerShape(4.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.action_open_system_settings),
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
    }

    profilePendingDeletion?.let { targetProfile ->
        AlertDialog(
            onDismissRequest = onDismissDeleteProfile,
            modifier = Modifier.semantics { testTagsAsResourceId = true },
            title = {
                Text(
                    text = stringResource(R.string.dialog_delete_profile_title),
                    style = MaterialTheme.typography.titleLarge,
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.dialog_delete_profile_body_format, targetProfile.name),
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        hapticEngine.rotaryDetent()
                        onConfirmDeleteProfile(targetProfile.id)
                        onDismissDeleteProfile()
                    },
                    modifier = Modifier.testTag(ProfilesTestTags.DELETE_CONFIRM_BUTTON),
                ) {
                    Text(
                        text = stringResource(R.string.action_delete),
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = onDismissDeleteProfile,
                    modifier = Modifier.testTag(ProfilesTestTags.DELETE_CANCEL_BUTTON),
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    triggerPendingDeletion?.let { targetTrigger ->
        val referencingProfiles = profiles.filter { profile ->
            targetTrigger.id in profile.referencedTriggerIds ||
                (profile.activationRules.isEmpty() && "trigger-${profile.id}" == targetTrigger.id)
        }
        val warningText = if (referencingProfiles.isEmpty()) {
            stringResource(R.string.dialog_delete_trigger_unused_body_format, targetTrigger.name)
        } else {
            val names = referencingProfiles.joinToString(", ") { "“${it.name}”" }
            stringResource(R.string.dialog_delete_trigger_used_body_format, targetTrigger.name, names)
        }
        AlertDialog(
            onDismissRequest = onDismissDeleteTrigger,
            modifier = Modifier.semantics { testTagsAsResourceId = true },
            title = {
                Text(
                    text = stringResource(R.string.dialog_delete_trigger_title),
                    style = MaterialTheme.typography.titleLarge,
                )
            },
            text = {
                Text(
                    text = warningText,
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        hapticEngine.rotaryDetent()
                        onConfirmDeleteTrigger(targetTrigger.id)
                        onDismissDeleteTrigger()
                    },
                    modifier = Modifier.testTag(ProfilesTestTags.DELETE_CONFIRM_BUTTON),
                ) {
                    Text(
                        text = stringResource(R.string.action_delete),
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = onDismissDeleteTrigger,
                    modifier = Modifier.testTag(ProfilesTestTags.DELETE_CANCEL_BUTTON),
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

@Composable
internal fun EmptyProfilesNotice() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 48.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = stringResource(R.string.profiles_empty_notice),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
internal fun EmptyTriggersNotice() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 48.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = stringResource(R.string.triggers_empty_notice),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
internal fun AddEntityOutlinedButton(label: String, testTag: String, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .testTag(testTag),
        shape = RoundedCornerShape(4.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Icon(
            imageVector = DryToastIcons.Add,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
internal fun LocationTelemetryFooterText(locationTelemetry: LocationTelemetry) {
    val resources = LocalContext.current.resources
    Text(
        text = formatLocationTelemetryFooter(locationTelemetry, resources),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
    )
}
