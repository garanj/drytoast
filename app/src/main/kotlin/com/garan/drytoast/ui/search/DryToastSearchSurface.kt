package com.garan.drytoast.ui.search

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.ScrollAxisRange
import androidx.compose.ui.semantics.scrollBy
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.verticalScrollAxisRange
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.garan.drytoast.R
import com.garan.drytoast.core.model.AppAccessState
import com.garan.drytoast.core.port.HapticEngine
import com.garan.drytoast.core.port.NoOpHapticEngine
import com.garan.drytoast.core.search.MatchType
import com.garan.drytoast.core.search.SearchItem
import com.garan.drytoast.core.search.SearchResult
import com.garan.drytoast.ui.home.LocalHomeAppearance
import com.garan.drytoast.ui.home.LocalHomeCanvasCompact
import com.garan.drytoast.ui.home.LocalHomeLandscapeSplitPane
import com.garan.drytoast.ui.motion.DryToastMotion
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop

const val SEARCH_PLACEHOLDER_TEST_TAG = "search_input_placeholder"
const val SEARCH_INPUT_TEST_TAG = "search_input_field"
const val SEARCH_RESULTS_LIST_TEST_TAG = "search_results_list"
const val QUICK_ACTIONS_LIST_TEST_TAG = "home_quick_actions_list"

internal val SearchKeyboardOptions = KeyboardOptions(
    capitalization = KeyboardCapitalization.None,
    autoCorrectEnabled = false,
    keyboardType = KeyboardType.Text,
    imeAction = ImeAction.Go,
)

/**
 * Mechanical, typographic search surface for Dry Toast.
 * Features monospaced tabular numerals, real-time filtering, friction indicators,
 * and adaptive vertical rhythm on compact-height / landscape viewports.
 */
@Composable
fun DryToastSearchSurface(
    query: String,
    onQueryChange: (String) -> Unit,
    results: ImmutableList<SearchResult>,
    onItemClick: (SearchItem) -> Unit,
    modifier: Modifier = Modifier,
    placeholderText: String = stringResource(R.string.search_placeholder),
    idlePlaceholderText: String = stringResource(R.string.search_placeholder_idle),
    isSearchActive: Boolean = query.isNotEmpty(),
    onActivateSearch: () -> Unit = {},
    onItemLongClick: ((SearchItem) -> Unit)? = null,
    hapticEngine: HapticEngine = NoOpHapticEngine,
    listState: LazyListState = rememberLazyListState(),
    quickActions: ImmutableList<QuickActionUiItem> = persistentListOf(),
    onQuickActionClick: (QuickActionUiItem) -> Unit = {},
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background),
    ) {
        DryToastSearchInputBar(
            query = query,
            onQueryChange = onQueryChange,
            results = results,
            onItemClick = onItemClick,
            placeholderText = placeholderText,
            idlePlaceholderText = idlePlaceholderText,
            isSearchActive = isSearchActive,
            onActivateSearch = onActivateSearch,
            hapticEngine = hapticEngine,
        )

        DryToastSearchListPane(
            query = query,
            results = results,
            onItemClick = onItemClick,
            onItemLongClick = onItemLongClick,
            hapticEngine = hapticEngine,
            listState = listState,
            quickActions = quickActions,
            onQuickActionClick = onQuickActionClick,
        )
    }
}

@Composable
internal fun DryToastSearchInputBar(
    query: String,
    onQueryChange: (String) -> Unit,
    results: ImmutableList<SearchResult>,
    onItemClick: (SearchItem) -> Unit,
    modifier: Modifier = Modifier,
    placeholderText: String = stringResource(R.string.search_placeholder),
    idlePlaceholderText: String = stringResource(R.string.search_placeholder_idle),
    isSearchActive: Boolean = query.isNotEmpty(),
    onActivateSearch: () -> Unit = {},
    hapticEngine: HapticEngine = NoOpHapticEngine,
) {
    val isCompact = LocalHomeCanvasCompact.current
    val appearance = LocalHomeAppearance.current
    val colorScheme = MaterialTheme.colorScheme
    val onSurfaceColor = colorScheme.onSurface
    val onSurfaceVariantColor = colorScheme.onSurfaceVariant
    val cursorBrush = remember(onSurfaceColor) { SolidColor(onSurfaceColor) }
    val layoutDirection = LocalLayoutDirection.current
    val inputTextAlign = if (layoutDirection == LayoutDirection.Rtl) TextAlign.Right else TextAlign.Left
    val idlePlaceholderAlign = appearance.toTextAlign(layoutDirection)
    val idleBoxAlignment = when (appearance.alignment) {
        com.garan.drytoast.core.model.HomeTextAlignment.START -> Alignment.CenterStart
        com.garan.drytoast.core.model.HomeTextAlignment.CENTER -> Alignment.Center
        com.garan.drytoast.core.model.HomeTextAlignment.END -> Alignment.CenterEnd
    }
    val baseBodyLarge = MaterialTheme.typography.bodyLarge
    val placeholderTextStyle = remember(baseBodyLarge, appearance.typeface, idlePlaceholderAlign) {
        appearance.applyToHeaderStyle(baseBodyLarge).copy(
            textDirection = TextDirection.Content,
            textAlign = idlePlaceholderAlign,
        )
    }
    val activePlaceholderTextStyle = remember(baseBodyLarge, appearance.typeface, inputTextAlign) {
        appearance.applyToHeaderStyle(baseBodyLarge).copy(
            textDirection = TextDirection.Content,
            textAlign = inputTextAlign,
        )
    }
    val inputTextStyle = remember(baseBodyLarge, appearance.typeface, inputTextAlign, onSurfaceColor) {
        appearance.applyToHeaderStyle(baseBodyLarge).copy(
            color = onSurfaceColor,
            textDirection = TextDirection.ContentOrLtr,
            textAlign = inputTextAlign,
        )
    }

    Column(modifier = modifier.fillMaxWidth()) {
        // Search Input Box with Optical Transition (>= 48dp touch bounds in both states)
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.CenterStart,
        ) {
            val active = isSearchActive || query.isNotEmpty()
            AnimatedContent(
                targetState = active,
                transitionSpec = {
                    fadeIn(
                        animationSpec = DryToastMotion.opticalTween(DryToastMotion.SHUTTER_OPEN_DURATION_MS),
                    ) togetherWith
                        fadeOut(animationSpec = DryToastMotion.opticalTween(DryToastMotion.SHUTTER_CLOSE_DURATION_MS))
                },
                label = "SearchInputShutterWipe",
            ) { isInputActive ->
                if (!isInputActive) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag(SEARCH_PLACEHOLDER_TEST_TAG)
                            .clickable(role = Role.Button, onClick = onActivateSearch),
                        contentAlignment = idleBoxAlignment,
                    ) {
                        Text(
                            text = idlePlaceholderText,
                            style = placeholderTextStyle,
                            color = onSurfaceVariantColor,
                        )
                    }
                } else {
                    val focusRequester = remember { FocusRequester() }
                    val keyboardController = LocalSoftwareKeyboardController.current
                    LaunchedEffect(Unit) {
                        focusRequester.requestFocus()
                        keyboardController?.show()
                    }

                    var textFieldValueState by remember {
                        mutableStateOf(
                            TextFieldValue(
                                text = query,
                                selection = TextRange(query.length),
                            ),
                        )
                    }
                    var lastTextValue by remember { mutableStateOf(query) }
                    if (query != lastTextValue) {
                        lastTextValue = query
                        textFieldValueState = TextFieldValue(
                            text = query,
                            selection = TextRange(query.length),
                        )
                    }
                    val textFieldValue = textFieldValueState.copy(text = query)

                    BasicTextField(
                        value = textFieldValue,
                        onValueChange = { newValue ->
                            textFieldValueState = newValue
                            if (newValue.text != lastTextValue) {
                                lastTextValue = newValue.text
                                onQueryChange(newValue.text)
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag(SEARCH_INPUT_TEST_TAG)
                            .focusRequester(focusRequester),
                        textStyle = inputTextStyle,
                        cursorBrush = cursorBrush,
                        singleLine = true,
                        keyboardOptions = SearchKeyboardOptions,
                        keyboardActions = KeyboardActions(
                            onGo = {
                                val topResult = results.firstOrNull()
                                if (topResult != null) {
                                    val item = topResult.item
                                    // Reverse Search Drag: Guarded apps & shortcuts require full exact match on IME Go
                                    val isGuarded =
                                        (item is SearchItem.App && item.accessState is AppAccessState.Guarded) ||
                                            (item is SearchItem.Shortcut && item.accessState is AppAccessState.Guarded)
                                    val canQuickLaunch = !isGuarded || topResult.matchType == MatchType.EXACT
                                    if (canQuickLaunch) {
                                        onItemClick(item)
                                    } else {
                                        hapticEngine.resistanceDetent()
                                    }
                                }
                            },
                        ),
                        decorationBox = { innerTextField ->
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 48.dp),
                                contentAlignment = Alignment.CenterStart,
                            ) {
                                if (query.isEmpty()) {
                                    Text(
                                        text = placeholderText,
                                        style = activePlaceholderTextStyle,
                                        color = onSurfaceVariantColor,
                                    )
                                }
                                innerTextField()
                            }
                        },
                    )
                }
            }
        }

        // Hairline Shutter Wipe (1dp rule anchors active search transitions; optional on ambient home)
        if (appearance.showDividers || isSearchActive || query.isNotEmpty()) {
            Spacer(modifier = Modifier.height(if (isCompact) 0.dp else 2.dp))
            HorizontalDivider(
                modifier = Modifier.fillMaxWidth(),
                thickness = 1.dp,
                color = colorScheme.outlineVariant,
            )
        }
    }
}

@Composable
internal fun DryToastSearchListPane(
    query: String,
    results: ImmutableList<SearchResult>,
    onItemClick: (SearchItem) -> Unit,
    modifier: Modifier = Modifier,
    isSearchActive: Boolean = query.isNotEmpty(),
    onItemLongClick: ((SearchItem) -> Unit)? = null,
    hapticEngine: HapticEngine = NoOpHapticEngine,
    listState: LazyListState = rememberLazyListState(),
    quickActions: ImmutableList<QuickActionUiItem> = persistentListOf(),
    onQuickActionClick: (QuickActionUiItem) -> Unit = {},
) {
    val isCompact = LocalHomeCanvasCompact.current
    val isLandscapeSplit = LocalHomeLandscapeSplitPane.current
    val appearance = LocalHomeAppearance.current
    val onSurfaceVariantColor = MaterialTheme.colorScheme.onSurfaceVariant
    val baseLabelSmall = MaterialTheme.typography.labelSmall
    val emptyStateTextStyle = remember(baseLabelSmall, appearance.typeface) {
        appearance.applyToHeaderStyle(baseLabelSmall).copy(
            letterSpacing = 1.5.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }

    val showQuickActions = !isSearchActive && query.isBlank() && quickActions.isNotEmpty()
    val anchorQuickActions = showQuickActions && !isLandscapeSplit
    Column(
        modifier = if (anchorQuickActions) modifier.fillMaxSize() else modifier.fillMaxWidth(),
        verticalArrangement = if (anchorQuickActions) appearance.toVerticalArrangement() else Arrangement.Top,
    ) {
        // Quick Actions (visible strictly when ambient home is at rest, preventing jump when IME opens)
        AnimatedVisibility(
            visible = showQuickActions,
            enter = DryToastMotion.ResultRevealEnter,
            exit = DryToastMotion.ResultRevealExit,
        ) {
            val quickActionsScrollState = rememberScrollState()
            val canScrollQuickActions =
                quickActionsScrollState.canScrollForward || quickActionsScrollState.canScrollBackward
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(
                        state = quickActionsScrollState,
                        enabled = canScrollQuickActions,
                    )
                    .then(
                        if (!canScrollQuickActions) {
                            Modifier.semantics {
                                verticalScrollAxisRange = ScrollAxisRange(
                                    value = { 0f },
                                    maxValue = { 0f },
                                )
                                scrollBy { _, _ -> false }
                            }
                        } else {
                            Modifier
                        },
                    )
                    .padding(
                        top = if (isLandscapeSplit) {
                            0.dp
                        } else if (isCompact) {
                            6.dp
                        } else {
                            12.dp
                        },
                    )
                    .testTag(QUICK_ACTIONS_LIST_TEST_TAG),
                verticalArrangement = Arrangement.spacedBy(if (isLandscapeSplit) 0.dp else 4.dp),
            ) {
                quickActions.forEach { item ->
                    QuickActionRow(
                        item = item,
                        onClick = { onQuickActionClick(item) },
                        onLongClick = if (onItemLongClick != null) {
                            { onItemLongClick(SearchItem.App(item.component, item.label, item.accessState)) }
                        } else {
                            null
                        },
                        compact = isCompact,
                    )
                }
            }
        }

        // Results or Empty Feedback with Decelerating Optical Revealing
        AnimatedVisibility(
            visible = query.isNotBlank(),
            enter = DryToastMotion.ResultRevealEnter,
            exit = DryToastMotion.ResultRevealExit,
        ) {
            Column(
                modifier = if (isLandscapeSplit) {
                    Modifier.fillMaxSize()
                } else {
                    Modifier.fillMaxWidth()
                },
                verticalArrangement = Arrangement.Top,
            ) {
                Spacer(
                    modifier = Modifier.height(
                        if (isLandscapeSplit) {
                            4.dp
                        } else if (isCompact) {
                            2.dp
                        } else {
                            12.dp
                        },
                    ),
                )

                if (results.isEmpty()) {
                    Text(
                        text = stringResource(R.string.search_no_matching_apps),
                        style = emptyStateTextStyle,
                        color = onSurfaceVariantColor,
                        modifier = Modifier.padding(vertical = if (isCompact) 8.dp else 12.dp),
                    )
                } else {
                    val topResultKey = results.firstOrNull()?.item?.key
                    LaunchedEffect(query, topResultKey) {
                        listState.scrollToItem(0)
                    }

                    LaunchedEffect(listState) {
                        snapshotFlow { listState.firstVisibleItemIndex }
                            .drop(1)
                            .distinctUntilChanged()
                            .collect {
                                if (listState.isScrollInProgress) {
                                    hapticEngine.rotaryDetent()
                                }
                            }
                    }

                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag(SEARCH_RESULTS_LIST_TEST_TAG),
                        verticalArrangement = Arrangement.spacedBy(if (isCompact) 0.dp else 4.dp),
                    ) {
                        items(
                            items = results,
                            key = { result -> result.item.key },
                        ) { result ->
                            val item = result.item
                            SearchResultRow(
                                result = result,
                                onClick = { onItemClick(item) },
                                onLongClick = if (
                                    (item is SearchItem.App || item is SearchItem.Shortcut) &&
                                    onItemLongClick != null
                                ) {
                                    { onItemLongClick(item) }
                                } else {
                                    null
                                },
                                compact = isCompact,
                                modifier = Modifier.animateItem(
                                    fadeInSpec = DryToastMotion.opticalTween(
                                        DryToastMotion.RESULT_REVEAL_DURATION_MS,
                                    ),
                                    fadeOutSpec = DryToastMotion.opticalTween(
                                        DryToastMotion.SHUTTER_CLOSE_DURATION_MS,
                                    ),
                                    placementSpec = DryToastMotion.opticalTween(
                                        DryToastMotion.RESULT_REVEAL_DURATION_MS,
                                    ),
                                ),
                            )
                        }
                    }
                }
            }
        }
    }
}
