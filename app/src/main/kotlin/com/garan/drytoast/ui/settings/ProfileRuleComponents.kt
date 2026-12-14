package com.garan.drytoast.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.garan.drytoast.R
import com.garan.drytoast.core.model.LocationFix
import com.garan.drytoast.core.model.ProfileTrigger
import com.garan.drytoast.core.model.SavedTrigger
import com.garan.drytoast.core.model.TriggerRule

internal sealed interface TriggerAttachTarget {
    data object NewOrRule : TriggerAttachTarget
    data class AndInRule(val ruleIndex: Int) : TriggerAttachTarget
}

internal val TriggerRuleListSaver: Saver<List<TriggerRule>, Any> = listSaver(
    save = { ruleList -> ruleList.map { ArrayList(it.triggerIds) } },
    restore = { saved -> saved.map { TriggerRule(it) } },
)

internal val TriggerAttachTargetSaver = Saver<TriggerAttachTarget?, Int>(
    save = { target ->
        when (target) {
            null -> -2
            is TriggerAttachTarget.NewOrRule -> -1
            is TriggerAttachTarget.AndInRule -> target.ruleIndex
        }
    },
    restore = { encoded ->
        when {
            encoded == -2 -> null
            encoded == -1 -> TriggerAttachTarget.NewOrRule
            encoded >= 0 -> TriggerAttachTarget.AndInRule(encoded)
            else -> null
        }
    },
)

@Composable
internal fun ProfileRuleCard(
    ruleIndex: Int,
    rule: TriggerRule,
    triggersById: Map<String, SavedTrigger>,
    currentLocation: LocationFix?,
    onRemoveTriggerFromRule: (triggerId: String) -> Unit,
    onEditInlineTrigger: (triggerId: String) -> Unit,
    onAddAndTrigger: () -> Unit,
) {
    val resources = LocalContext.current.resources
    if (ruleIndex > 0) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            HorizontalDivider(
                modifier = Modifier.weight(1f),
                color = MaterialTheme.colorScheme.outlineVariant,
                thickness = 1.dp,
            )
            Text(
                text = stringResource(R.string.profile_editor_operator_or),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            HorizontalDivider(
                modifier = Modifier.weight(1f),
                color = MaterialTheme.colorScheme.outlineVariant,
                thickness = 1.dp,
            )
        }
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(ProfilesTestTags.profileRuleCard(ruleIndex)),
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            rule.triggerIds.forEachIndexed { triggerIndex, triggerId ->
                if (triggerIndex > 0) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.profile_editor_operator_and),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        HorizontalDivider(
                            modifier = Modifier.weight(1f),
                            color = MaterialTheme.colorScheme.outlineVariant,
                            thickness = 0.5.dp,
                        )
                    }
                }

                val saved = triggersById[triggerId]
                val triggerName = saved?.name ?: triggerId
                val triggerDetail = saved?.let {
                    formatTriggerDetail(it.trigger, currentLocation, resources)
                } ?: stringResource(R.string.profile_editor_trigger_unavailable)

                ListItem(
                    leadingContent = {
                        Icon(
                            imageVector = when (saved?.trigger) {
                                is ProfileTrigger.Geo -> DryToastIcons.LocationOn
                                is ProfileTrigger.Nfc -> DryToastIcons.Nfc
                                is ProfileTrigger.Schedule, null -> DryToastIcons.Schedule
                            },
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                    },
                    headlineContent = {
                        Text(
                            text = triggerName,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                    },
                    supportingContent = {
                        Text(
                            text = triggerDetail,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                    trailingContent = {
                        IconButton(
                            onClick = { onRemoveTriggerFromRule(triggerId) },
                            modifier = Modifier.testTag(
                                ProfilesTestTags.profileRuleRemoveTrigger(ruleIndex, triggerId),
                            ),
                        ) {
                            Icon(
                                imageVector = DryToastIcons.Close,
                                contentDescription = stringResource(R.string.cd_remove_trigger_format, triggerName),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    },
                    colors = ListItemDefaults.colors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(ProfilesTestTags.profileRuleTriggerRow(ruleIndex, triggerId))
                        .clickable(enabled = saved != null) {
                            if (saved != null) {
                                onEditInlineTrigger(saved.id)
                            }
                        },
                )
            }

            HorizontalDivider(
                color = MaterialTheme.colorScheme.outlineVariant,
                thickness = 0.5.dp,
                modifier = Modifier.padding(horizontal = 16.dp),
            )

            TextButton(
                onClick = onAddAndTrigger,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp)
                    .testTag(ProfilesTestTags.profileRuleAddAnd(ruleIndex)),
            ) {
                Icon(
                    imageVector = DryToastIcons.Add,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.profile_editor_add_and_trigger),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
internal fun ExistingTriggerPickerSheet(
    target: TriggerAttachTarget,
    availableExisting: List<SavedTrigger>,
    currentLocation: LocationFix?,
    onSelectExisting: (SavedTrigger) -> Unit,
    onCreateNew: () -> Unit,
    onDismiss: () -> Unit,
) {
    val resources = LocalContext.current.resources
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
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
                text = stringResource(
                    when (target) {
                        is TriggerAttachTarget.AndInRule -> R.string.trigger_picker_add_and_title
                        is TriggerAttachTarget.NewOrRule -> R.string.profiles_action_add_trigger
                    },
                ),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )

            Spacer(modifier = Modifier.height(12.dp))

            availableExisting.forEach { existing ->
                ListItem(
                    leadingContent = {
                        Icon(
                            imageVector = when (existing.trigger) {
                                is ProfileTrigger.Schedule -> DryToastIcons.Schedule
                                is ProfileTrigger.Geo -> DryToastIcons.LocationOn
                                is ProfileTrigger.Nfc -> DryToastIcons.Nfc
                            },
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    },
                    headlineContent = {
                        Text(
                            text = existing.name,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium,
                        )
                    },
                    supportingContent = {
                        Text(
                            text = formatTriggerDetail(existing.trigger, currentLocation, resources),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                    colors = ListItemDefaults.colors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(ProfilesTestTags.triggerPickerItem(existing.id))
                        .clickable { onSelectExisting(existing) },
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            OutlinedButton(
                onClick = onCreateNew,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag(ProfilesTestTags.TRIGGER_PICKER_CREATE_NEW),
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
                    text = stringResource(R.string.trigger_picker_create_new),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}
