package com.garan.drytoast.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.garan.drytoast.R
import com.garan.drytoast.core.model.AppRestrictionDefinition
import com.garan.drytoast.core.model.AppRestrictionType
import com.garan.drytoast.core.model.ProfileDefaultRule
import com.garan.drytoast.core.model.RestrictionOverride
import com.garan.drytoast.core.model.RestrictionValue
import com.garan.drytoast.core.model.SavedUrlList
import com.garan.drytoast.core.restrictions.AppRestrictionDenylist
import com.garan.drytoast.core.restrictions.AppRestrictionLimits
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList

enum class RestrictionFilter {
    COMMON,
    SET,
    ALL,
}

private enum class RestrictionEditMode {
    INHERIT_OR_UNSET,
    SET,
    CLEAR,
}

@Composable
internal fun AppRestrictionEditorRoute(
    profileId: String?,
    packageName: String,
    appLabel: String,
    settingsUiState: SettingsUiState,
    settingsViewModel: SettingsViewModel,
    onNavigateToUrlLists: () -> Unit,
    onBack: () -> Unit,
) {
    var definitions by remember(packageName) {
        mutableStateOf<ImmutableList<AppRestrictionDefinition>>(persistentListOf())
    }
    var isLoading by remember(packageName) { mutableStateOf(true) }

    LaunchedEffect(packageName) {
        isLoading = true
        definitions = settingsViewModel.loadRestrictionsForPackage(packageName).toImmutableList()
        isLoading = false
    }

    val targetProfile = profileId?.let { id ->
        settingsUiState.customProfiles.firstOrNull { it.id == id }
    }
    val baseValues = settingsUiState.baseProfile.appRestrictions[packageName].orEmpty()
    val profileOverrides = targetProfile?.appRestrictions?.get(packageName).orEmpty()

    AppRestrictionEditorScreen(
        appLabel = appLabel.ifBlank { packageName },
        packageName = packageName,
        definitions = definitions,
        baseValues = baseValues,
        profileOverrides = profileOverrides,
        savedUrlLists = settingsUiState.savedUrlLists,
        isCustomProfile = targetProfile != null,
        customProfileName = targetProfile?.name,
        profileDefaultRule = targetProfile?.defaultRule ?: ProfileDefaultRule.FALLTHROUGH,
        isLoading = isLoading,
        onUpdateBaseValue = { key, value ->
            settingsViewModel.updateBaseAppRestriction(packageName, key, value)
        },
        onUpdateProfileOverride = { key, override ->
            targetProfile?.let { profile ->
                settingsViewModel.updateCustomProfileAppRestriction(profile.id, packageName, key, override)
            }
        },
        onNavigateToUrlLists = onNavigateToUrlLists,
        onBack = onBack,
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
fun AppRestrictionEditorScreen(
    appLabel: String,
    packageName: String,
    definitions: ImmutableList<AppRestrictionDefinition>,
    baseValues: Map<String, RestrictionValue>,
    profileOverrides: Map<String, RestrictionOverride>,
    savedUrlLists: ImmutableList<SavedUrlList>,
    onUpdateBaseValue: (key: String, value: RestrictionValue?) -> Unit,
    onUpdateProfileOverride: (key: String, override: RestrictionOverride?) -> Unit,
    onNavigateToUrlLists: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    isCustomProfile: Boolean = false,
    customProfileName: String? = null,
    profileDefaultRule: ProfileDefaultRule = ProfileDefaultRule.FALLTHROUGH,
    isLoading: Boolean = false,
) {
    BackHandler(onBack = onBack)

    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    val commonDefs = remember(definitions) {
        definitions.filter { it.key in AppRestrictionDenylist.COMMON_RESTRICTION_KEY_SET }
    }
    val setDefs = remember(definitions, baseValues, profileOverrides, isCustomProfile) {
        definitions.filter { def ->
            if (isCustomProfile) def.key in profileOverrides else def.key in baseValues
        }
    }

    var selectedFilter by rememberSaveable(packageName) {
        mutableStateOf(RestrictionFilter.COMMON)
    }
    LaunchedEffect(definitions.size, commonDefs.size) {
        if (definitions.isNotEmpty() && commonDefs.isEmpty() && selectedFilter == RestrictionFilter.COMMON) {
            selectedFilter = RestrictionFilter.ALL
        }
    }

    val filteredDefs = remember(selectedFilter, commonDefs, setDefs, definitions) {
        when (selectedFilter) {
            RestrictionFilter.COMMON -> commonDefs
            RestrictionFilter.SET -> setDefs
            RestrictionFilter.ALL -> definitions
        }
    }

    var choicePickerKey by rememberSaveable { mutableStateOf<String?>(null) }
    var multiSelectPickerKey by rememberSaveable { mutableStateOf<String?>(null) }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .semantics { testTagsAsResourceId = true }
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = SETTINGS_MEDIUM_MAX_WIDTH)
                        .fillMaxWidth(),
                ) {
                    TopAppBar(
                        title = {
                            Column {
                                Text(
                                    text = appLabel,
                                    style = MaterialTheme.typography.titleLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (customProfileName != null) {
                                    Text(
                                        text = customProfileName,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        },
                        navigationIcon = {
                            IconButton(onClick = onBack) {
                                Icon(
                                    imageVector = DryToastIcons.ArrowBack,
                                    contentDescription = stringResource(R.string.action_go_back),
                                )
                            }
                        },
                        scrollBehavior = scrollBehavior,
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = MaterialTheme.colorScheme.surface,
                            scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        ),
                    )

                    RestrictionFilterBar(
                        selected = selectedFilter,
                        commonCount = commonDefs.size,
                        setCount = setDefs.size,
                        allCount = definitions.size,
                        onSelect = { selectedFilter = it },
                    )
                }
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant,
                    thickness = 1.dp,
                )
            }
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { innerPadding ->
        SettingsContentFrame {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .consumeWindowInsets(innerPadding)
                    .testTag(RestrictionsTestTags.EDITOR_LIST),
                contentPadding = innerPadding,
            ) {
                if (isCustomProfile && profileDefaultRule == ProfileDefaultRule.ALLOW_ALL) {
                    item(key = "allow_all_notice") {
                        ListItem(
                            headlineContent = {
                                Text(
                                    text = stringResource(R.string.restrictions_allow_all_notice),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            },
                            colors = ListItemDefaults.colors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag(RestrictionsTestTags.EDITOR_ALLOW_ALL_NOTICE),
                        )
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant,
                            thickness = 1.dp,
                        )
                    }
                }

                if (isLoading) {
                    item(key = "loading") {
                        Spacer(modifier = Modifier.fillParentMaxWidth().height(1.dp))
                    }
                } else if (filteredDefs.isEmpty()) {
                    item(key = "empty") {
                        Box(
                            modifier = Modifier
                                .fillParentMaxWidth()
                                .padding(horizontal = 24.dp, vertical = 64.dp)
                                .testTag(RestrictionsTestTags.EDITOR_EMPTY),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = stringResource(R.string.restrictions_empty_filter),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                } else {
                    items(filteredDefs, key = { it.key }) { def ->
                        RestrictionEditorRow(
                            definition = def,
                            baseValue = baseValues[def.key],
                            profileOverride = profileOverrides[def.key],
                            savedUrlLists = savedUrlLists,
                            isCustomProfile = isCustomProfile,
                            onUpdateBaseValue = { value -> onUpdateBaseValue(def.key, value) },
                            onUpdateProfileOverride = { override -> onUpdateProfileOverride(def.key, override) },
                            onOpenChoicePicker = { choicePickerKey = def.key },
                            onOpenMultiSelectPicker = { multiSelectPickerKey = def.key },
                            onNavigateToUrlLists = onNavigateToUrlLists,
                        )
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant,
                            thickness = 1.dp,
                        )
                    }
                }
            }
        }
    }

    val activeChoiceDef = choicePickerKey?.let { key -> definitions.firstOrNull { it.key == key } }
    if (activeChoiceDef != null) {
        val currentVal = resolveCurrentEditorValue(
            def = activeChoiceDef,
            baseValue = baseValues[activeChoiceDef.key],
            profileOverride = profileOverrides[activeChoiceDef.key],
            isCustomProfile = isCustomProfile,
        ) as? RestrictionValue.Choice
        ChoicePickerSheet(
            definition = activeChoiceDef,
            selectedValue = currentVal?.value,
            onSelect = { chosen ->
                val v = RestrictionValue.Choice(chosen)
                if (isCustomProfile) {
                    onUpdateProfileOverride(activeChoiceDef.key, RestrictionOverride.Set(v))
                } else {
                    onUpdateBaseValue(activeChoiceDef.key, v)
                }
                choicePickerKey = null
            },
            onDismiss = { choicePickerKey = null },
        )
    }

    val activeMultiDef = multiSelectPickerKey?.let { key -> definitions.firstOrNull { it.key == key } }
    if (activeMultiDef != null) {
        val currentVal = resolveCurrentEditorValue(
            def = activeMultiDef,
            baseValue = baseValues[activeMultiDef.key],
            profileOverride = profileOverrides[activeMultiDef.key],
            isCustomProfile = isCustomProfile,
        ) as? RestrictionValue.StrList
        MultiSelectPickerSheet(
            definition = activeMultiDef,
            selectedValues = currentVal?.values.orEmpty(),
            onUpdateValues = { updated ->
                val v = RestrictionValue.StrList(updated)
                if (isCustomProfile) {
                    onUpdateProfileOverride(activeMultiDef.key, RestrictionOverride.Set(v))
                } else {
                    onUpdateBaseValue(activeMultiDef.key, v)
                }
            },
            onDismiss = { multiSelectPickerKey = null },
        )
    }
}

@Composable
private fun RestrictionFilterBar(
    selected: RestrictionFilter,
    commonCount: Int,
    setCount: Int,
    allCount: Int,
    onSelect: (RestrictionFilter) -> Unit,
) {
    val chips = listOf(
        Triple(
            RestrictionFilter.COMMON,
            stringResource(R.string.restrictions_filter_common, commonCount),
            RestrictionsTestTags.EDITOR_FILTER_COMMON,
        ),
        Triple(
            RestrictionFilter.SET,
            stringResource(R.string.restrictions_filter_set, setCount),
            RestrictionsTestTags.EDITOR_FILTER_SET,
        ),
        Triple(
            RestrictionFilter.ALL,
            stringResource(R.string.restrictions_filter_all, allCount),
            RestrictionsTestTags.EDITOR_FILTER_ALL,
        ),
    )
    LazyRow(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items(chips, key = { it.first.name }) { (filter, label, tag) ->
            val isSelected = selected == filter
            FilterChip(
                selected = isSelected,
                onClick = { onSelect(filter) },
                label = {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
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
                    selected = isSelected,
                    borderColor = MaterialTheme.colorScheme.outlineVariant,
                    selectedBorderColor = MaterialTheme.colorScheme.primary,
                ),
                modifier = Modifier.testTag(tag),
            )
        }
    }
}

@Composable
private fun RestrictionEditorRow(
    definition: AppRestrictionDefinition,
    baseValue: RestrictionValue?,
    profileOverride: RestrictionOverride?,
    savedUrlLists: List<SavedUrlList>,
    isCustomProfile: Boolean,
    onUpdateBaseValue: (RestrictionValue?) -> Unit,
    onUpdateProfileOverride: (RestrictionOverride?) -> Unit,
    onOpenChoicePicker: () -> Unit,
    onOpenMultiSelectPicker: () -> Unit,
    onNavigateToUrlLists: () -> Unit,
) {
    val editMode = if (isCustomProfile) {
        when (profileOverride) {
            null -> RestrictionEditMode.INHERIT_OR_UNSET
            is RestrictionOverride.Set -> RestrictionEditMode.SET
            is RestrictionOverride.Clear -> RestrictionEditMode.CLEAR
        }
    } else {
        if (baseValue != null) RestrictionEditMode.SET else RestrictionEditMode.INHERIT_OR_UNSET
    }

    val activeValue: RestrictionValue? = if (isCustomProfile) {
        (profileOverride as? RestrictionOverride.Set)?.value
    } else {
        baseValue
    }

    fun emitValue(value: RestrictionValue) {
        if (isCustomProfile) {
            onUpdateProfileOverride(RestrictionOverride.Set(value))
        } else {
            onUpdateBaseValue(value)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .testTag(RestrictionsTestTags.restrictionRow(definition.key)),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = definition.title.ifBlank { definition.key },
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        if (definition.description.isNotBlank()) {
            Text(
                text = definition.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (isCustomProfile) {
            val baseSummary = if (baseValue != null) {
                stringResource(R.string.restrictions_base_value_format, formatRestrictionSummary(baseValue, definition))
            } else {
                stringResource(R.string.restrictions_base_unset)
            }
            Text(
                text = baseSummary,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        val modes = if (isCustomProfile) {
            listOf(RestrictionEditMode.INHERIT_OR_UNSET, RestrictionEditMode.SET, RestrictionEditMode.CLEAR)
        } else {
            listOf(RestrictionEditMode.INHERIT_OR_UNSET, RestrictionEditMode.SET)
        }
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            modes.forEachIndexed { index, mode ->
                val label = when (mode) {
                    RestrictionEditMode.INHERIT_OR_UNSET -> stringResource(
                        if (isCustomProfile) R.string.restrictions_mode_inherit else R.string.restrictions_mode_not_set,
                    )
                    RestrictionEditMode.SET -> stringResource(R.string.restrictions_mode_set)
                    RestrictionEditMode.CLEAR -> stringResource(R.string.restrictions_mode_clear)
                }
                SegmentedButton(
                    selected = editMode == mode,
                    onClick = {
                        when (mode) {
                            RestrictionEditMode.INHERIT_OR_UNSET -> {
                                if (isCustomProfile) onUpdateProfileOverride(null) else onUpdateBaseValue(null)
                            }
                            RestrictionEditMode.SET -> {
                                if (activeValue == null) {
                                    emitValue(defaultValueFor(definition, baseValue))
                                }
                            }
                            RestrictionEditMode.CLEAR -> {
                                onUpdateProfileOverride(RestrictionOverride.Clear)
                            }
                        }
                    },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = modes.size),
                    modifier = Modifier.testTag(RestrictionsTestTags.restrictionModeOption(definition.key, mode.name)),
                ) {
                    Text(text = label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        if (editMode == RestrictionEditMode.SET && activeValue != null) {
            if (AppRestrictionDenylist.isUrlListKey(definition.key)) {
                val urlRefs = activeValue as? RestrictionValue.UrlListRefs ?: RestrictionValue.UrlListRefs()
                UrlRestrictionEditorContent(
                    restrictionKey = definition.key,
                    currentValue = urlRefs,
                    savedUrlLists = savedUrlLists,
                    onValueChange = { emitValue(it) },
                    onNavigateToUrlLists = onNavigateToUrlLists,
                )
            } else {
                StandardRestrictionValueEditor(
                    definition = definition,
                    value = activeValue,
                    onValueChange = ::emitValue,
                    onOpenChoicePicker = onOpenChoicePicker,
                    onOpenMultiSelectPicker = onOpenMultiSelectPicker,
                )
            }
        }
    }
}

@Composable
private fun StandardRestrictionValueEditor(
    definition: AppRestrictionDefinition,
    value: RestrictionValue,
    onValueChange: (RestrictionValue) -> Unit,
    onOpenChoicePicker: () -> Unit,
    onOpenMultiSelectPicker: () -> Unit,
) {
    when (definition.type) {
        AppRestrictionType.BOOLEAN -> {
            val checked = (value as? RestrictionValue.Bool)?.value ?: false
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(
                        if (checked) R.string.restrictions_boolean_on else R.string.restrictions_boolean_off,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Switch(
                    checked = checked,
                    onCheckedChange = { onValueChange(RestrictionValue.Bool(it)) },
                    modifier = Modifier.testTag(RestrictionsTestTags.restrictionBoolSwitch(definition.key)),
                )
            }
        }
        AppRestrictionType.INTEGER -> {
            val intVal = (value as? RestrictionValue.IntVal)?.value ?: 0
            var draft by remember(definition.key, intVal) { mutableStateOf(intVal.toString()) }
            OutlinedTextField(
                value = draft,
                onValueChange = { text ->
                    draft = text
                    text.trim().toIntOrNull()?.let { parsed ->
                        onValueChange(RestrictionValue.IntVal(parsed))
                    }
                },
                placeholder = { Text(text = stringResource(R.string.restrictions_integer_placeholder)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(RestrictionsTestTags.restrictionTextInput(definition.key)),
            )
        }
        AppRestrictionType.STRING -> {
            val strVal = (value as? RestrictionValue.Str)?.value.orEmpty()
            OutlinedTextField(
                value = strVal,
                onValueChange = { text ->
                    if (text.length <= AppRestrictionLimits.MAX_STRING_VALUE_CHARS) {
                        onValueChange(RestrictionValue.Str(text))
                    }
                },
                placeholder = { Text(text = stringResource(R.string.restrictions_value_placeholder)) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(RestrictionsTestTags.restrictionTextInput(definition.key)),
            )
        }
        AppRestrictionType.CHOICE -> {
            val chosen = (value as? RestrictionValue.Choice)?.value.orEmpty()
            val idx = definition.choiceValues.indexOf(chosen)
            val label = definition.choiceEntries.getOrNull(idx)
                ?: chosen.ifBlank { stringResource(R.string.restrictions_choice_select) }
            OutlinedButton(
                onClick = onOpenChoicePicker,
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag(RestrictionsTestTags.restrictionPickerTrigger(definition.key)),
            ) {
                Text(text = label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        AppRestrictionType.MULTI_SELECT -> {
            val selected = (value as? RestrictionValue.StrList)?.values.orEmpty()
            val label = if (selected.isEmpty()) {
                stringResource(R.string.restrictions_multi_select_none)
            } else {
                stringResource(R.string.restrictions_multi_select_count_format, selected.size)
            }
            OutlinedButton(
                onClick = onOpenMultiSelectPicker,
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag(RestrictionsTestTags.restrictionPickerTrigger(definition.key)),
            ) {
                Text(text = label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
private fun ChoicePickerSheet(
    definition: AppRestrictionDefinition,
    selectedValue: String?,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberRestorableModalBottomSheetState()
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier
            .semantics { testTagsAsResourceId = true }
            .testTag(RestrictionsTestTags.EDITOR_CHOICE_SHEET),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp),
        ) {
            Text(
                text = definition.title.ifBlank { definition.key },
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            )
            definition.choiceValues.forEachIndexed { idx, optionValue ->
                val optionLabel = definition.choiceEntries.getOrNull(idx) ?: optionValue
                ListItem(
                    headlineContent = { Text(text = optionLabel) },
                    leadingContent = {
                        RadioButton(
                            selected = selectedValue == optionValue,
                            onClick = null,
                        )
                    },
                    colors = ListItemDefaults.colors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(RestrictionsTestTags.restrictionPickerOption(optionValue))
                        .clickable { onSelect(optionValue) },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
private fun MultiSelectPickerSheet(
    definition: AppRestrictionDefinition,
    selectedValues: List<String>,
    onUpdateValues: (List<String>) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberRestorableModalBottomSheetState()
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier
            .semantics { testTagsAsResourceId = true }
            .testTag(RestrictionsTestTags.EDITOR_MULTI_SELECT_SHEET),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp),
        ) {
            Text(
                text = definition.title.ifBlank { definition.key },
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            )
            definition.choiceValues.forEachIndexed { idx, optionValue ->
                val optionLabel = definition.choiceEntries.getOrNull(idx) ?: optionValue
                val isChecked = optionValue in selectedValues
                ListItem(
                    headlineContent = { Text(text = optionLabel) },
                    leadingContent = {
                        Checkbox(
                            checked = isChecked,
                            onCheckedChange = null,
                        )
                    },
                    colors = ListItemDefaults.colors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(RestrictionsTestTags.restrictionPickerOption(optionValue))
                        .clickable {
                            val next = if (isChecked) {
                                selectedValues.filterNot { it == optionValue }
                            } else {
                                selectedValues + optionValue
                            }
                            onUpdateValues(next)
                        },
                )
            }
        }
    }
}

private fun resolveCurrentEditorValue(
    def: AppRestrictionDefinition,
    baseValue: RestrictionValue?,
    profileOverride: RestrictionOverride?,
    isCustomProfile: Boolean,
): RestrictionValue? = if (isCustomProfile) {
    (profileOverride as? RestrictionOverride.Set)?.value
} else {
    baseValue
}

private fun defaultValueFor(def: AppRestrictionDefinition, baseFallback: RestrictionValue?): RestrictionValue {
    if (baseFallback != null) return baseFallback
    if (AppRestrictionDenylist.isUrlListKey(def.key)) return RestrictionValue.UrlListRefs()
    return when (def.type) {
        AppRestrictionType.BOOLEAN -> RestrictionValue.Bool(false)
        AppRestrictionType.INTEGER -> RestrictionValue.IntVal(0)
        AppRestrictionType.STRING -> RestrictionValue.Str("")
        AppRestrictionType.CHOICE -> RestrictionValue.Choice(def.choiceValues.firstOrNull().orEmpty())
        AppRestrictionType.MULTI_SELECT -> RestrictionValue.StrList(emptyList())
    }
}

private fun formatRestrictionSummary(value: RestrictionValue, def: AppRestrictionDefinition): String = when (value) {
    is RestrictionValue.Bool -> if (value.value) "true" else "false"
    is RestrictionValue.IntVal -> value.value.toString()
    is RestrictionValue.Str -> value.value.ifBlank { "\"\"" }
    is RestrictionValue.Choice -> {
        val idx = def.choiceValues.indexOf(value.value)
        def.choiceEntries.getOrNull(idx) ?: value.value
    }
    is RestrictionValue.StrList -> value.values.joinToString(", ").ifBlank { "[]" }
    is RestrictionValue.UrlListRefs -> buildList {
        if (value.blockAll) add("*")
        if (value.listIds.isNotEmpty()) add("${value.listIds.size} list(s)")
    }.joinToString(" + ").ifBlank { "empty" }
}
