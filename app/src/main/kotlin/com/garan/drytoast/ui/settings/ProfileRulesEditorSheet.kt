package com.garan.drytoast.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.garan.drytoast.R
import com.garan.drytoast.core.model.CustomProfile
import com.garan.drytoast.core.model.LocationFix
import com.garan.drytoast.core.model.NfcTagRegistrationResult
import com.garan.drytoast.core.model.ProfileTrigger
import com.garan.drytoast.core.model.SavedTrigger
import com.garan.drytoast.core.model.ThemeTint
import com.garan.drytoast.core.model.TriggerRule
import com.garan.drytoast.core.port.HapticEngine
import java.util.UUID

/**
 * Material 3 [ModalBottomSheet] for editing a [CustomProfile]'s name and its `AND` / `OR`
 * [TriggerRule] activation conditions, with inline trigger creation and editing via [TriggerEditorSheet].
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
fun ProfileRulesEditorSheet(
    initialName: String,
    initialRules: List<TriggerRule>,
    isNewProfile: Boolean,
    savedTriggers: List<SavedTrigger>,
    currentLocation: LocationFix?,
    hapticEngine: HapticEngine,
    onUseCurrentLocation: ((onLocationResolved: (LocationFix) -> Unit) -> Unit)?,
    onOpenMapApp: (LocationFix?) -> Unit,
    onSaveTrigger: (SavedTrigger) -> Unit,
    onSaveProfileRules: (name: String, rules: List<TriggerRule>, themeTintOverride: ThemeTint?) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    initialThemeTintOverride: ThemeTint? = null,
    onRegisterNfcScanListener: (((String) -> Unit)?) -> Unit = {},
    onRegisterNfcRegistrationListener: (((NfcTagRegistrationResult) -> Unit)?) -> Unit = {},
    reservedBreakGlassTagUid: String? = null,
) {
    val sheetState = rememberRestorableModalBottomSheetState()
    var profileName by rememberSaveable { mutableStateOf(initialName) }
    var rules by rememberSaveable(stateSaver = TriggerRuleListSaver) { mutableStateOf(initialRules) }
    var selectedTintOverrideName by rememberSaveable { mutableStateOf(initialThemeTintOverride?.name) }
    val selectedTintOverride = selectedTintOverrideName?.let { raw ->
        runCatching { ThemeTint.valueOf(raw) }.getOrNull()
    }

    var sessionTriggers by remember { mutableStateOf<Map<String, SavedTrigger>>(emptyMap()) }
    val triggersById = remember(savedTriggers, sessionTriggers) {
        val map = LinkedHashMap<String, SavedTrigger>()
        savedTriggers.forEach { map[it.id] = it }
        sessionTriggers.forEach { (k, v) -> map[k] = v }
        map
    }

    var attachTarget by rememberSaveable(stateSaver = TriggerAttachTargetSaver) {
        mutableStateOf(null)
    }
    var isCreatingTriggerForTarget by rememberSaveable(stateSaver = TriggerAttachTargetSaver) {
        mutableStateOf(null)
    }
    var editingInlineTriggerId by rememberSaveable { mutableStateOf<String?>(null) }
    val editingInlineTrigger = editingInlineTriggerId?.let { id -> triggersById[id] }

    fun attachTriggerIdToTarget(triggerId: String, target: TriggerAttachTarget) {
        rules = when (target) {
            is TriggerAttachTarget.NewOrRule -> {
                rules + TriggerRule(listOf(triggerId))
            }
            is TriggerAttachTarget.AndInRule -> {
                rules.mapIndexed { idx, rule ->
                    if (idx == target.ruleIndex && triggerId !in rule.triggerIds) {
                        TriggerRule(rule.triggerIds + triggerId)
                    } else {
                        rule
                    }
                }
            }
        }
    }

    fun targetRuleAlreadyHasNfc(target: TriggerAttachTarget): Boolean = when (target) {
        is TriggerAttachTarget.NewOrRule -> false
        is TriggerAttachTarget.AndInRule -> {
            val existingIds = rules.getOrNull(target.ruleIndex)?.triggerIds.orEmpty()
            existingIds.any { id -> triggersById[id]?.trigger is ProfileTrigger.Nfc }
        }
    }

    fun availableTriggersForTarget(target: TriggerAttachTarget): List<SavedTrigger> {
        val ruleAlreadyHasNfc = targetRuleAlreadyHasNfc(target)
        val existingIdsInRule = when (target) {
            is TriggerAttachTarget.AndInRule -> rules.getOrNull(target.ruleIndex)?.triggerIds?.toSet().orEmpty()
            is TriggerAttachTarget.NewOrRule -> emptySet()
        }
        return triggersById.values.filter { candidate ->
            candidate.id !in existingIdsInRule &&
                !(ruleAlreadyHasNfc && candidate.trigger is ProfileTrigger.Nfc)
        }
    }

    fun requestAttach(target: TriggerAttachTarget) {
        val candidates = availableTriggersForTarget(target)
        if (candidates.isEmpty()) {
            isCreatingTriggerForTarget = target
        } else {
            attachTarget = target
        }
    }

    val defaultProfileName = stringResource(R.string.profile_editor_default_name)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
        modifier = modifier.semantics { testTagsAsResourceId = true },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
        ) {
            Text(
                text = stringResource(
                    if (isNewProfile) R.string.profile_editor_new_title else R.string.profile_editor_edit_title,
                ),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )

            Spacer(modifier = Modifier.height(16.dp))

            OutlinedTextField(
                value = profileName,
                onValueChange = { profileName = it },
                label = { Text(stringResource(R.string.profile_editor_name_label)) },
                placeholder = { Text(stringResource(R.string.profile_editor_name_placeholder)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Words,
                    imeAction = ImeAction.Done,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(ProfilesTestTags.PROFILE_EDITOR_NAME_INPUT),
            )

            Spacer(modifier = Modifier.height(20.dp))

            Text(
                text = stringResource(R.string.profile_editor_section_activate_when),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(modifier = Modifier.height(8.dp))

            if (rules.isEmpty()) {
                Text(
                    text = stringResource(R.string.profile_editor_no_triggers_attached),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 8.dp),
                )

                OutlinedButton(
                    onClick = {
                        hapticEngine.rotaryDetent()
                        requestAttach(TriggerAttachTarget.NewOrRule)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag(ProfilesTestTags.PROFILE_EDITOR_ADD_FIRST_TRIGGER),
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
                        text = stringResource(R.string.profiles_action_add_trigger),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            } else {
                rules.forEachIndexed { ruleIndex, rule ->
                    ProfileRuleCard(
                        ruleIndex = ruleIndex,
                        rule = rule,
                        triggersById = triggersById,
                        currentLocation = currentLocation,
                        onRemoveTriggerFromRule = { triggerId ->
                            hapticEngine.rotaryDetent()
                            val remaining = rule.triggerIds.filterNot { it == triggerId }
                            rules = if (remaining.isEmpty()) {
                                rules.filterIndexed { idx, _ -> idx != ruleIndex }
                            } else {
                                rules.mapIndexed { idx, r ->
                                    if (idx == ruleIndex) TriggerRule(remaining) else r
                                }
                            }
                        },
                        onEditInlineTrigger = { triggerId -> editingInlineTriggerId = triggerId },
                        onAddAndTrigger = {
                            hapticEngine.rotaryDetent()
                            requestAttach(TriggerAttachTarget.AndInRule(ruleIndex))
                        },
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                OutlinedButton(
                    onClick = {
                        hapticEngine.rotaryDetent()
                        requestAttach(TriggerAttachTarget.NewOrRule)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag(ProfilesTestTags.PROFILE_EDITOR_ADD_OR_RULE),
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
                        text = stringResource(R.string.profile_editor_add_or_condition),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            Text(
                text = stringResource(R.string.profile_tint_override_label),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(8.dp))
            ThemeTintSwatchRow(
                selectedTint = selectedTintOverride,
                darkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f,
                includeInherit = true,
                onSelectTint = { tint ->
                    hapticEngine.rotaryDetent()
                    selectedTintOverrideName = tint?.name
                },
            )

            Spacer(modifier = Modifier.height(20.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag(ProfilesTestTags.PROFILE_EDITOR_CANCEL_BUTTON),
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
                Spacer(modifier = Modifier.width(8.dp))
                Button(
                    onClick = {
                        val fallbackName = rules.firstOrNull()?.triggerIds?.firstOrNull()
                            ?.let { triggersById[it]?.name }
                            ?: defaultProfileName
                        val resolvedName = profileName.trim().ifBlank { fallbackName }
                        onSaveProfileRules(resolvedName, rules, selectedTintOverride)
                    },
                    shape = RoundedCornerShape(4.dp),
                    modifier = Modifier.testTag(ProfilesTestTags.PROFILE_EDITOR_SAVE_BUTTON),
                ) {
                    Text(
                        text = stringResource(if (isNewProfile) R.string.action_create else R.string.action_save),
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }

    attachTarget?.let { target ->
        ExistingTriggerPickerSheet(
            target = target,
            availableExisting = availableTriggersForTarget(target),
            currentLocation = currentLocation,
            onSelectExisting = { existing ->
                hapticEngine.rotaryDetent()
                attachTriggerIdToTarget(existing.id, target)
                attachTarget = null
            },
            onCreateNew = {
                hapticEngine.rotaryDetent()
                attachTarget = null
                isCreatingTriggerForTarget = target
            },
            onDismiss = { attachTarget = null },
        )
    }

    isCreatingTriggerForTarget?.let { target ->
        TriggerEditorSheet(
            initialName = profileName.trim(),
            isNewTrigger = true,
            currentLocation = currentLocation,
            onUseCurrentLocation = onUseCurrentLocation,
            onOpenMapApp = onOpenMapApp,
            onRegisterNfcScanListener = onRegisterNfcScanListener,
            onRegisterNfcRegistrationListener = onRegisterNfcRegistrationListener,
            allowNfcTriggerType = !targetRuleAlreadyHasNfc(target),
            reservedBreakGlassTagUid = reservedBreakGlassTagUid,
            hapticEngine = hapticEngine,
            onSaveTrigger = { triggerName, profileTrigger ->
                val created = SavedTrigger(
                    id = UUID.randomUUID().toString(),
                    name = triggerName,
                    trigger = profileTrigger,
                )
                sessionTriggers = sessionTriggers + (created.id to created)
                onSaveTrigger(created)
                attachTriggerIdToTarget(created.id, target)
                isCreatingTriggerForTarget = null
            },
            onDismiss = { isCreatingTriggerForTarget = null },
        )
    }

    editingInlineTrigger?.let { existing ->
        TriggerEditorSheet(
            initialName = existing.name,
            initialTrigger = existing.trigger,
            isNewTrigger = false,
            currentLocation = currentLocation,
            onUseCurrentLocation = onUseCurrentLocation,
            onOpenMapApp = onOpenMapApp,
            onRegisterNfcScanListener = onRegisterNfcScanListener,
            onRegisterNfcRegistrationListener = onRegisterNfcRegistrationListener,
            reservedBreakGlassTagUid = reservedBreakGlassTagUid,
            hapticEngine = hapticEngine,
            onSaveTrigger = { updatedName, updatedTrigger ->
                val updated = existing.copy(
                    name = updatedName,
                    trigger = updatedTrigger,
                )
                sessionTriggers = sessionTriggers + (updated.id to updated)
                onSaveTrigger(updated)
                editingInlineTriggerId = null
            },
            onDismiss = { editingInlineTriggerId = null },
        )
    }
}
