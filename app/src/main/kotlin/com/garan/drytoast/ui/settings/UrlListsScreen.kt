package com.garan.drytoast.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.garan.drytoast.R
import com.garan.drytoast.core.model.BaseProfileSettings
import com.garan.drytoast.core.model.CustomProfile
import com.garan.drytoast.core.model.RestrictionOverride
import com.garan.drytoast.core.model.RestrictionValue
import com.garan.drytoast.core.model.SavedUrlList
import com.garan.drytoast.core.restrictions.AppRestrictionLimits
import com.garan.drytoast.core.restrictions.UrlListPasteNormalizer
import kotlinx.collections.immutable.ImmutableList
import java.util.UUID

@Composable
internal fun UrlListsRoute(
    settingsUiState: SettingsUiState,
    settingsViewModel: SettingsViewModel,
    onBack: () -> Unit,
) {
    UrlListsScreen(
        urlLists = settingsUiState.savedUrlLists,
        baseProfile = settingsUiState.baseProfile,
        customProfiles = settingsUiState.customProfiles,
        onSaveUrlList = settingsViewModel::saveUrlList,
        onDeleteUrlList = settingsViewModel::deleteUrlList,
        onBack = onBack,
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
fun UrlListsScreen(
    urlLists: ImmutableList<SavedUrlList>,
    baseProfile: BaseProfileSettings,
    customProfiles: ImmutableList<CustomProfile>,
    onSaveUrlList: (SavedUrlList) -> Unit,
    onDeleteUrlList: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val hideBackArrow = LocalHideSettingsDetailBackArrow.current
    val isDefaultSettingsDetail = LocalIsDefaultSettingsDetail.current
    BackHandler(enabled = !isDefaultSettingsDetail, onBack = onBack)

    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    var editingListId by rememberSaveable { mutableStateOf<String?>(null) }
    var isCreatingNew by rememberSaveable { mutableStateOf(false) }
    var pendingDeleteListId by rememberSaveable { mutableStateOf<String?>(null) }

    val baseLabel = stringResource(R.string.url_lists_base_profile_label)
    val referencingScopeNamesByListId = remember(urlLists, baseProfile, customProfiles, baseLabel) {
        urlLists.associate { list ->
            list.id to findUrlListReferencingScopes(
                listId = list.id,
                baseProfile = baseProfile,
                customProfiles = customProfiles,
                baseLabel = baseLabel,
            )
        }
    }

    val canAddMore = urlLists.size < AppRestrictionLimits.MAX_URL_LISTS

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .semantics { testTagsAsResourceId = true }
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.url_lists_title),
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    if (!hideBackArrow) {
                        IconButton(onClick = onBack) {
                            Icon(
                                imageVector = DryToastIcons.ArrowBack,
                                contentDescription = stringResource(R.string.action_go_back),
                            )
                        }
                    }
                },
                actions = {
                    IconButton(
                        onClick = {
                            editingListId = null
                            isCreatingNew = true
                        },
                        enabled = canAddMore,
                        modifier = Modifier.testTag(RestrictionsTestTags.URL_LISTS_ADD_BUTTON),
                    ) {
                        Icon(
                            imageVector = DryToastIcons.Add,
                            contentDescription = stringResource(R.string.url_lists_add),
                        )
                    }
                },
                scrollBehavior = scrollBehavior,
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                ),
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { innerPadding ->
        SettingsContentFrame {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .consumeWindowInsets(innerPadding)
                    .testTag(RestrictionsTestTags.URL_LISTS_LIST),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = innerPadding.calculateTopPadding() + 12.dp,
                    bottom = innerPadding.calculateBottomPadding() + 24.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (urlLists.isEmpty()) {
                    item(key = "empty") {
                        Box(
                            modifier = Modifier
                                .fillParentMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 64.dp)
                                .testTag(RestrictionsTestTags.URL_LISTS_EMPTY),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.url_lists_empty_title),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    textAlign = TextAlign.Center,
                                )
                                Text(
                                    text = stringResource(R.string.url_lists_empty_body),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                    }
                } else {
                    items(urlLists, key = { it.id }) { list ->
                        val scopes = referencingScopeNamesByListId[list.id].orEmpty()
                        val entryCountLabel = if (list.entries.size == 1) {
                            stringResource(R.string.url_lists_entry_count_one)
                        } else {
                            stringResource(R.string.url_lists_entry_count_format, list.entries.size)
                        }
                        val usageLabel = if (scopes.isEmpty()) {
                            stringResource(R.string.url_lists_unused)
                        } else {
                            stringResource(R.string.url_lists_used_by_format, scopes.joinToString(", "))
                        }
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            ListItem(
                                headlineContent = {
                                    Text(
                                        text = list.name,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                },
                                supportingContent = {
                                    Column(modifier = Modifier.padding(top = 2.dp)) {
                                        Text(
                                            text = entryCountLabel,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                        Text(
                                            text = usageLabel,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                },
                                trailingContent = {
                                    IconButton(
                                        onClick = { pendingDeleteListId = list.id },
                                        modifier = Modifier.testTag(RestrictionsTestTags.urlListDelete(list.id)),
                                    ) {
                                        Icon(
                                            imageVector = DryToastIcons.Delete,
                                            contentDescription = stringResource(R.string.cd_delete_url_list),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                },
                                colors = ListItemDefaults.colors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag(RestrictionsTestTags.urlListCard(list.id))
                                    .clickable {
                                        isCreatingNew = false
                                        editingListId = list.id
                                    },
                            )
                        }
                    }
                }
            }
        }
    }

    val editingList = editingListId?.let { id -> urlLists.firstOrNull { it.id == id } }
    if (isCreatingNew || editingList != null) {
        UrlListEditorSheet(
            initialList = editingList,
            onSave = { saved ->
                onSaveUrlList(saved)
                isCreatingNew = false
                editingListId = null
            },
            onDismiss = {
                isCreatingNew = false
                editingListId = null
            },
        )
    }

    val pendingDeleteList = pendingDeleteListId?.let { id -> urlLists.firstOrNull { it.id == id } }
    if (pendingDeleteList != null) {
        val scopes = referencingScopeNamesByListId[pendingDeleteList.id].orEmpty()
        AlertDialog(
            onDismissRequest = { pendingDeleteListId = null },
            modifier = Modifier
                .semantics { testTagsAsResourceId = true }
                .testTag(RestrictionsTestTags.URL_LIST_DELETE_DIALOG),
            title = { Text(text = stringResource(R.string.url_list_delete_title)) },
            text = {
                Text(
                    text = if (scopes.isEmpty()) {
                        stringResource(R.string.url_list_delete_unused_body, pendingDeleteList.name)
                    } else {
                        stringResource(
                            R.string.url_list_delete_used_body,
                            pendingDeleteList.name,
                            scopes.joinToString(", "),
                        )
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteUrlList(pendingDeleteList.id)
                        pendingDeleteListId = null
                    },
                    modifier = Modifier.testTag(RestrictionsTestTags.URL_LIST_DELETE_CONFIRM),
                ) {
                    Text(text = stringResource(R.string.action_delete))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingDeleteListId = null },
                    modifier = Modifier.testTag(RestrictionsTestTags.URL_LIST_DELETE_CANCEL),
                ) {
                    Text(text = stringResource(R.string.action_cancel))
                }
            },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
private fun UrlListEditorSheet(initialList: SavedUrlList?, onSave: (SavedUrlList) -> Unit, onDismiss: () -> Unit) {
    val sheetState = rememberRestorableModalBottomSheetState()
    var name by rememberSaveable(initialList?.id) { mutableStateOf(initialList?.name.orEmpty()) }
    var rawEntries by rememberSaveable(initialList?.id) {
        mutableStateOf(initialList?.entries?.joinToString("\n").orEmpty())
    }
    val normalized = remember(rawEntries) { UrlListPasteNormalizer.normalize(rawEntries) }
    val canSave = name.trim().isNotEmpty()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier
            .semantics { testTagsAsResourceId = true }
            .testTag(RestrictionsTestTags.URL_LIST_EDITOR_SHEET),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(
                    if (initialList == null) {
                        R.string.url_list_editor_new_title
                    } else {
                        R.string.url_list_editor_edit_title
                    },
                ),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )

            OutlinedTextField(
                value = name,
                onValueChange = { if (it.length <= AppRestrictionLimits.MAX_NAME_CHARS) name = it },
                label = { Text(text = stringResource(R.string.url_list_editor_name_label)) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(RestrictionsTestTags.URL_LIST_EDITOR_NAME_INPUT),
            )

            OutlinedTextField(
                value = rawEntries,
                onValueChange = { rawEntries = it },
                label = { Text(text = stringResource(R.string.url_list_editor_entries_label)) },
                placeholder = { Text(text = stringResource(R.string.url_list_editor_entries_hint)) },
                minLines = 5,
                maxLines = 10,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(RestrictionsTestTags.URL_LIST_EDITOR_ENTRIES_INPUT),
            )

            Text(
                text = stringResource(R.string.url_list_editor_normalized_count_format, normalized.entries.size),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag(RestrictionsTestTags.URL_LIST_EDITOR_PREVIEW_COUNT),
            )

            if (normalized.droppedDenylisted > 0) {
                Text(
                    text = stringResource(
                        R.string.url_list_editor_dropped_denylisted_format,
                        normalized.droppedDenylisted,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag(RestrictionsTestTags.URL_LIST_EDITOR_DROPPED_DENYLISTED),
                )
            }

            if (normalized.droppedOverLimit > 0) {
                Text(
                    text = stringResource(
                        R.string.url_list_editor_dropped_over_limit_format,
                        normalized.droppedOverLimit,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag(RestrictionsTestTags.URL_LIST_EDITOR_DROPPED_OVER_LIMIT),
                )
            }

            if (normalized.fullUrlExamples.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.url_list_editor_full_url_tip),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag(RestrictionsTestTags.URL_LIST_EDITOR_FULL_URL_TIP),
                )
            }

            Spacer(modifier = Modifier.height(4.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag(RestrictionsTestTags.URL_LIST_EDITOR_CANCEL_BUTTON),
                ) {
                    Text(text = stringResource(R.string.action_cancel))
                }
                Button(
                    onClick = {
                        val trimmedName = name.trim()
                        if (trimmedName.isNotEmpty()) {
                            onSave(
                                SavedUrlList(
                                    id = initialList?.id ?: UUID.randomUUID().toString(),
                                    name = trimmedName,
                                    entries = normalized.entries,
                                ),
                            )
                        }
                    },
                    enabled = canSave,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag(RestrictionsTestTags.URL_LIST_EDITOR_SAVE_BUTTON),
                ) {
                    Text(text = stringResource(R.string.action_save))
                }
            }
        }
    }
}

internal fun findUrlListReferencingScopes(
    listId: String,
    baseProfile: BaseProfileSettings,
    customProfiles: List<CustomProfile>,
    baseLabel: String,
): List<String> = buildList {
    val usedInBase = baseProfile.appRestrictions.values.any { pkgMap ->
        pkgMap.values.any { value ->
            value is RestrictionValue.UrlListRefs && listId in value.listIds
        }
    }
    if (usedInBase) add(baseLabel)
    for (profile in customProfiles) {
        val usedInProfile = profile.appRestrictions.values.any { pkgMap ->
            pkgMap.values.any { override ->
                val v = (override as? RestrictionOverride.Set)?.value
                v is RestrictionValue.UrlListRefs && listId in v.listIds
            }
        }
        if (usedInProfile) add(profile.name)
    }
}
