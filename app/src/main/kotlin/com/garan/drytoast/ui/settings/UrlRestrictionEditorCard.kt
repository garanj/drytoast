package com.garan.drytoast.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.garan.drytoast.R
import com.garan.drytoast.core.model.RestrictionValue
import com.garan.drytoast.core.model.SavedUrlList
import com.garan.drytoast.core.restrictions.AppRestrictionDenylist
import com.garan.drytoast.core.restrictions.AppRestrictionLimits

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun UrlRestrictionEditorContent(
    restrictionKey: String,
    currentValue: RestrictionValue.UrlListRefs,
    savedUrlLists: List<SavedUrlList>,
    onValueChange: (RestrictionValue.UrlListRefs) -> Unit,
    onNavigateToUrlLists: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isBlocklist = restrictionKey == AppRestrictionDenylist.URL_BLOCKLIST_KEY
    val savedById = remember(savedUrlLists) { savedUrlLists.associateBy { it.id } }

    val effectiveCount = remember(currentValue, savedById, isBlocklist) {
        val unique = LinkedHashSet<String>()
        if (isBlocklist && currentValue.blockAll) {
            unique.add(AppRestrictionDenylist.BLOCK_ALL_WILDCARD)
        }
        for (id in currentValue.listIds) {
            savedById[id]?.entries?.forEach { entry ->
                if (!AppRestrictionDenylist.isUrlEntryDenylisted(entry)) {
                    unique.add(entry)
                }
            }
        }
        unique.size
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (isBlocklist) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .toggleable(
                        value = currentValue.blockAll,
                        role = Role.Switch,
                        onValueChange = { checked ->
                            onValueChange(currentValue.copy(blockAll = checked))
                        },
                    )
                    .testTag(RestrictionsTestTags.urlBlockAllSwitch(restrictionKey)),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.restrictions_url_block_all),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                Switch(
                    checked = currentValue.blockAll,
                    onCheckedChange = null,
                )
            }
        }

        Text(
            text = stringResource(R.string.restrictions_url_lists_label),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        if (savedUrlLists.isEmpty()) {
            Text(
                text = stringResource(R.string.restrictions_url_no_lists),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                for (list in savedUrlLists) {
                    val selected = list.id in currentValue.listIds
                    FilterChip(
                        selected = selected,
                        onClick = {
                            val updatedIds = if (selected) {
                                currentValue.listIds.filterNot { it == list.id }
                            } else {
                                currentValue.listIds + list.id
                            }
                            onValueChange(currentValue.copy(listIds = updatedIds))
                        },
                        label = {
                            Text(
                                text = "${list.name} (${list.entries.size})",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            )
                        },
                        shape = RoundedCornerShape(4.dp),
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainer,
                            labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = selected,
                            borderColor = MaterialTheme.colorScheme.outlineVariant,
                            selectedBorderColor = MaterialTheme.colorScheme.primary,
                        ),
                        modifier = Modifier.testTag(
                            RestrictionsTestTags.urlListAttachChip(restrictionKey, list.id),
                        ),
                    )
                }
            }
        }

        if (effectiveCount > 0) {
            Text(
                text = stringResource(R.string.restrictions_url_effective_count_format, effectiveCount),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (effectiveCount > AppRestrictionLimits.CHROMIUM_EFFECTIVE_URL_LIMIT) {
            Text(
                text = stringResource(R.string.restrictions_url_overflow_warning_format, effectiveCount),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.testTag(RestrictionsTestTags.urlOverflowWarning(restrictionKey)),
            )
        }

        TextButton(
            onClick = onNavigateToUrlLists,
            modifier = Modifier.testTag(RestrictionsTestTags.urlManageListsButton(restrictionKey)),
        ) {
            Text(text = stringResource(R.string.restrictions_url_manage_lists))
        }
    }
}
