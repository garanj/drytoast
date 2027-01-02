package com.garan.drytoast.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.garan.drytoast.R
import com.garan.drytoast.core.model.AppRestrictionDefinition
import com.garan.drytoast.core.model.AppRestrictionType
import com.garan.drytoast.core.model.RestrictionOverride
import com.garan.drytoast.core.model.RestrictionValue
import com.garan.drytoast.core.model.SavedUrlList
import com.garan.drytoast.core.restrictions.AppRestrictionDenylist
import com.garan.drytoast.core.restrictions.AppRestrictionLimits
import kotlinx.coroutines.delay

internal const val RESTRICTION_TEXT_DEBOUNCE_MS = 350L

@Composable
internal fun StandardRestrictionValueEditor(
    definition: AppRestrictionDefinition,
    value: RestrictionValue,
    editorScopeKey: String,
    onValueChange: (RestrictionValue) -> Unit,
) {
    when (definition.type) {
        AppRestrictionType.BOOLEAN -> {
            val checked = (value as? RestrictionValue.Bool)?.value ?: false
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .toggleable(
                        value = checked,
                        role = Role.Switch,
                        onValueChange = { onValueChange(RestrictionValue.Bool(it)) },
                    )
                    .testTag(RestrictionsTestTags.restrictionBoolSwitch(definition.key)),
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
                    onCheckedChange = null,
                )
            }
        }
        AppRestrictionType.INTEGER -> {
            val intVal = (value as? RestrictionValue.IntVal)?.value ?: 0
            DebouncedIntegerRestrictionField(
                restrictionKey = definition.key,
                editorScopeKey = editorScopeKey,
                persistedValue = intVal,
                onCommit = { parsed -> onValueChange(RestrictionValue.IntVal(parsed)) },
            )
        }
        AppRestrictionType.STRING -> {
            val strVal = (value as? RestrictionValue.Str)?.value.orEmpty()
            DebouncedStringRestrictionField(
                restrictionKey = definition.key,
                editorScopeKey = editorScopeKey,
                persistedValue = strVal,
                onCommit = { committed -> onValueChange(RestrictionValue.Str(committed)) },
            )
        }
        AppRestrictionType.CHOICE -> {
            val chosen = (value as? RestrictionValue.Choice)?.value.orEmpty()
            Column(modifier = Modifier.fillMaxWidth()) {
                definition.choiceValues.forEachIndexed { idx, optionValue ->
                    val optionLabel = definition.choiceEntries.getOrNull(idx) ?: optionValue
                    val isSelected = chosen == optionValue
                    ListItem(
                        headlineContent = { Text(text = optionLabel) },
                        leadingContent = {
                            RadioButton(
                                selected = isSelected,
                                onClick = null,
                            )
                        },
                        colors = ListItemDefaults.colors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainer,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag(RestrictionsTestTags.restrictionPickerOption(optionValue))
                            .selectable(
                                selected = isSelected,
                                role = Role.RadioButton,
                                onClick = { onValueChange(RestrictionValue.Choice(optionValue)) },
                            ),
                    )
                }
            }
        }
        AppRestrictionType.MULTI_SELECT -> {
            val selected = (value as? RestrictionValue.StrList)?.values.orEmpty()
            Column(modifier = Modifier.fillMaxWidth()) {
                definition.choiceValues.forEachIndexed { idx, optionValue ->
                    val optionLabel = definition.choiceEntries.getOrNull(idx) ?: optionValue
                    val isChecked = optionValue in selected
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
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag(RestrictionsTestTags.restrictionPickerOption(optionValue))
                            .toggleable(
                                value = isChecked,
                                role = Role.Checkbox,
                                onValueChange = { checked ->
                                    val next = if (!checked) {
                                        selected.filterNot { it == optionValue }
                                    } else {
                                        selected + optionValue
                                    }
                                    onValueChange(RestrictionValue.StrList(next))
                                },
                            ),
                    )
                }
            }
        }
    }
}

@Composable
private fun DebouncedIntegerRestrictionField(
    restrictionKey: String,
    editorScopeKey: String,
    persistedValue: Int,
    onCommit: (Int) -> Unit,
) {
    var draft by remember(restrictionKey, editorScopeKey) { mutableStateOf(persistedValue.toString()) }
    var lastCommitted by remember(restrictionKey, editorScopeKey) { mutableStateOf(persistedValue) }
    var isFocused by remember(restrictionKey, editorScopeKey) { mutableStateOf(false) }
    val latestOnCommit by rememberUpdatedState(onCommit)
    val latestDraft by rememberUpdatedState(draft)

    LaunchedEffect(persistedValue, isFocused) {
        if (!isFocused && persistedValue != lastCommitted) {
            draft = persistedValue.toString()
            lastCommitted = persistedValue
        }
    }

    fun flushDraft() {
        val parsed = latestDraft.trim().toIntOrNull() ?: return
        if (parsed != lastCommitted) {
            lastCommitted = parsed
            latestOnCommit(parsed)
        }
    }

    LaunchedEffect(draft) {
        val parsed = draft.trim().toIntOrNull() ?: return@LaunchedEffect
        if (parsed != lastCommitted) {
            delay(RESTRICTION_TEXT_DEBOUNCE_MS)
            flushDraft()
        }
    }

    DisposableEffect(restrictionKey, editorScopeKey) {
        onDispose { flushDraft() }
    }

    OutlinedTextField(
        value = draft,
        onValueChange = { draft = it },
        placeholder = { Text(text = stringResource(R.string.restrictions_integer_placeholder)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier
            .fillMaxWidth()
            .onFocusChanged { focusState ->
                val wasFocused = isFocused
                isFocused = focusState.isFocused
                if (wasFocused && !focusState.isFocused) {
                    flushDraft()
                }
            }
            .testTag(RestrictionsTestTags.restrictionTextInput(restrictionKey)),
    )
}

@Composable
private fun DebouncedStringRestrictionField(
    restrictionKey: String,
    editorScopeKey: String,
    persistedValue: String,
    onCommit: (String) -> Unit,
) {
    var draft by remember(restrictionKey, editorScopeKey) { mutableStateOf(persistedValue) }
    var lastCommitted by remember(restrictionKey, editorScopeKey) { mutableStateOf(persistedValue) }
    var isFocused by remember(restrictionKey, editorScopeKey) { mutableStateOf(false) }
    val latestOnCommit by rememberUpdatedState(onCommit)
    val latestDraft by rememberUpdatedState(draft)

    LaunchedEffect(persistedValue, isFocused) {
        if (!isFocused && persistedValue != lastCommitted) {
            draft = persistedValue
            lastCommitted = persistedValue
        }
    }

    fun flushDraft() {
        if (latestDraft != lastCommitted) {
            lastCommitted = latestDraft
            latestOnCommit(latestDraft)
        }
    }

    LaunchedEffect(draft) {
        if (draft != lastCommitted) {
            delay(RESTRICTION_TEXT_DEBOUNCE_MS)
            flushDraft()
        }
    }

    DisposableEffect(restrictionKey, editorScopeKey) {
        onDispose { flushDraft() }
    }

    OutlinedTextField(
        value = draft,
        onValueChange = { text ->
            if (text.length <= AppRestrictionLimits.MAX_STRING_VALUE_CHARS) {
                draft = text
            }
        },
        placeholder = { Text(text = stringResource(R.string.restrictions_value_placeholder)) },
        singleLine = true,
        modifier = Modifier
            .fillMaxWidth()
            .onFocusChanged { focusState ->
                val wasFocused = isFocused
                isFocused = focusState.isFocused
                if (wasFocused && !focusState.isFocused) {
                    flushDraft()
                }
            }
            .testTag(RestrictionsTestTags.restrictionTextInput(restrictionKey)),
    )
}

private enum class RestrictionEditMode {
    INHERIT_OR_UNSET,
    SET,
    CLEAR,
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
internal fun RestrictionEditorSheet(
    definition: AppRestrictionDefinition,
    baseValue: RestrictionValue?,
    profileOverride: RestrictionOverride?,
    savedUrlLists: List<SavedUrlList>,
    isCustomProfile: Boolean,
    editorScopeKey: String,
    onUpdateBaseValue: (RestrictionValue?) -> Unit,
    onUpdateProfileOverride: (RestrictionOverride?) -> Unit,
    onNavigateToUrlLists: () -> Unit,
    onDismiss: () -> Unit,
) {
    val isUrlKey = AppRestrictionDenylist.isUrlListKey(definition.key)
    var draftUrlSetExpanded by rememberSaveable(editorScopeKey, definition.key) { mutableStateOf(false) }
    var isDescriptionExpanded by rememberSaveable(editorScopeKey, definition.key) { mutableStateOf(false) }
    var hasDescriptionOverflow by remember(editorScopeKey, definition.key) { mutableStateOf(false) }

    val activeValue: RestrictionValue? = if (isCustomProfile) {
        (profileOverride as? RestrictionOverride.Set)?.value
    } else {
        baseValue
    }

    val editMode = if (isCustomProfile) {
        when (profileOverride) {
            is RestrictionOverride.Set -> RestrictionEditMode.SET
            is RestrictionOverride.Clear -> RestrictionEditMode.CLEAR
            null -> if (isUrlKey && draftUrlSetExpanded) {
                RestrictionEditMode.SET
            } else {
                RestrictionEditMode.INHERIT_OR_UNSET
            }
        }
    } else {
        if (baseValue != null || (isUrlKey && draftUrlSetExpanded)) {
            RestrictionEditMode.SET
        } else {
            RestrictionEditMode.INHERIT_OR_UNSET
        }
    }

    fun emitValue(value: RestrictionValue) {
        if (isCustomProfile) {
            onUpdateProfileOverride(RestrictionOverride.Set(value))
        } else {
            onUpdateBaseValue(value)
        }
    }

    val sheetState = rememberRestorableModalBottomSheetState()
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier
            .semantics { testTagsAsResourceId = true }
            .testTag(RestrictionsTestTags.EDITOR_SHEET),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = definition.title.ifBlank { definition.key },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = definition.key,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (definition.description.isNotBlank()) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = definition.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = if (isDescriptionExpanded) Int.MAX_VALUE else 2,
                        overflow = TextOverflow.Ellipsis,
                        onTextLayout = { layoutResult ->
                            if (!isDescriptionExpanded) {
                                hasDescriptionOverflow = layoutResult.hasVisualOverflow ||
                                    (
                                        layoutResult.lineCount > 0 &&
                                            layoutResult.isLineEllipsized(layoutResult.lineCount - 1)
                                        )
                            }
                        },
                        modifier = Modifier.testTag(RestrictionsTestTags.EDITOR_DESCRIPTION_TEXT),
                    )
                    if (hasDescriptionOverflow || isDescriptionExpanded || definition.description.length > 120) {
                        TextButton(
                            onClick = { isDescriptionExpanded = !isDescriptionExpanded },
                            contentPadding = PaddingValues(horizontal = 0.dp, vertical = 4.dp),
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag(RestrictionsTestTags.EDITOR_DESCRIPTION_TOGGLE),
                        ) {
                            Text(
                                text = stringResource(
                                    if (isDescriptionExpanded) {
                                        R.string.restrictions_description_show_less
                                    } else {
                                        R.string.restrictions_description_show_more
                                    },
                                ),
                                style = MaterialTheme.typography.labelMedium,
                            )
                        }
                    }
                }
            }

            if (isCustomProfile) {
                val baseSummary = if (baseValue != null) {
                    stringResource(
                        R.string.restrictions_base_value_format,
                        formatRestrictionSummary(baseValue, definition),
                    )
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
            val segmentedColors = triggerEditorSegmentedButtonColors()
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                modes.forEachIndexed { index, mode ->
                    val label = when (mode) {
                        RestrictionEditMode.INHERIT_OR_UNSET -> stringResource(
                            if (isCustomProfile) {
                                R.string.restrictions_mode_inherit
                            } else {
                                R.string.restrictions_mode_not_set
                            },
                        )
                        RestrictionEditMode.SET -> stringResource(R.string.restrictions_mode_set)
                        RestrictionEditMode.CLEAR -> stringResource(R.string.restrictions_mode_clear)
                    }
                    SegmentedButton(
                        selected = editMode == mode,
                        onClick = {
                            when (mode) {
                                RestrictionEditMode.INHERIT_OR_UNSET -> {
                                    draftUrlSetExpanded = false
                                    if (isCustomProfile) onUpdateProfileOverride(null) else onUpdateBaseValue(null)
                                }
                                RestrictionEditMode.SET -> {
                                    if (activeValue == null) {
                                        val initial = defaultValueFor(definition, baseValue)
                                        if (initial is RestrictionValue.UrlListRefs &&
                                            initial.listIds.isEmpty() &&
                                            !initial.blockAll
                                        ) {
                                            draftUrlSetExpanded = true
                                        } else {
                                            emitValue(initial)
                                        }
                                    }
                                }
                                RestrictionEditMode.CLEAR -> {
                                    draftUrlSetExpanded = false
                                    onUpdateProfileOverride(RestrictionOverride.Clear)
                                }
                            }
                        },
                        shape = SegmentedButtonDefaults.itemShape(index = index, count = modes.size),
                        colors = segmentedColors,
                        icon = {},
                        modifier = Modifier.testTag(
                            RestrictionsTestTags.restrictionModeOption(definition.key, mode.name),
                        ),
                    ) {
                        Text(text = label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }

            if (editMode == RestrictionEditMode.SET) {
                if (isUrlKey) {
                    val urlRefs = activeValue as? RestrictionValue.UrlListRefs ?: RestrictionValue.UrlListRefs()
                    UrlRestrictionEditorContent(
                        restrictionKey = definition.key,
                        currentValue = urlRefs,
                        savedUrlLists = savedUrlLists,
                        onValueChange = { updated ->
                            if (updated.blockAll || updated.listIds.isNotEmpty()) {
                                emitValue(updated)
                            } else {
                                draftUrlSetExpanded = true
                                if (isCustomProfile) onUpdateProfileOverride(null) else onUpdateBaseValue(null)
                            }
                        },
                        onNavigateToUrlLists = onNavigateToUrlLists,
                    )
                } else if (activeValue != null) {
                    StandardRestrictionValueEditor(
                        definition = definition,
                        value = activeValue,
                        editorScopeKey = editorScopeKey,
                        onValueChange = ::emitValue,
                    )
                }
            }
        }
    }
}

internal fun resolveCurrentEditorValue(
    def: AppRestrictionDefinition,
    baseValue: RestrictionValue?,
    profileOverride: RestrictionOverride?,
    isCustomProfile: Boolean,
): RestrictionValue? = if (isCustomProfile) {
    (profileOverride as? RestrictionOverride.Set)?.value
} else {
    baseValue
}

internal fun defaultValueFor(def: AppRestrictionDefinition, baseFallback: RestrictionValue?): RestrictionValue {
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

@Composable
internal fun formatRestrictionSummary(value: RestrictionValue, def: AppRestrictionDefinition): String = when (value) {
    is RestrictionValue.Bool -> stringResource(
        if (value.value) R.string.restrictions_boolean_on else R.string.restrictions_boolean_off,
    )
    is RestrictionValue.IntVal -> value.value.toString()
    is RestrictionValue.Str -> value.value.ifBlank { "\"\"" }
    is RestrictionValue.Choice -> {
        val idx = def.choiceValues.indexOf(value.value)
        def.choiceEntries.getOrNull(idx) ?: value.value
    }
    is RestrictionValue.StrList -> value.values.joinToString(", ")
        .ifBlank { stringResource(R.string.restrictions_multi_select_none) }
    is RestrictionValue.UrlListRefs -> {
        val parts = buildList {
            if (value.blockAll) add(AppRestrictionDenylist.BLOCK_ALL_WILDCARD)
            when (value.listIds.size) {
                0 -> Unit
                1 -> add(stringResource(R.string.setting_url_lists_count_one))
                else -> add(stringResource(R.string.setting_url_lists_count_format, value.listIds.size))
            }
        }
        parts.joinToString(" + ").ifBlank { stringResource(R.string.restrictions_multi_select_none) }
    }
}
