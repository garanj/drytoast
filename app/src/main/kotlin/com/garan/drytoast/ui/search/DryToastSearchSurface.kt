package com.garan.drytoast.ui.search

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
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
import com.garan.drytoast.ui.home.LocalHomeCanvasCompact
import com.garan.drytoast.ui.motion.DryToastMotion
import com.garan.drytoast.ui.settings.DryToastIcons
import kotlinx.collections.immutable.ImmutableList
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import java.util.Locale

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
    isSearchActive: Boolean = query.isNotEmpty(),
    onActivateSearch: () -> Unit = {},
    onItemLongClick: ((SearchItem) -> Unit)? = null,
    hapticEngine: HapticEngine = NoOpHapticEngine,
    listState: LazyListState = rememberLazyListState(),
    quickActions: ImmutableList<QuickActionUiItem> = kotlinx.collections.immutable.persistentListOf(),
    onQuickActionClick: (QuickActionUiItem) -> Unit = {},
) {
    val isCompact = LocalHomeCanvasCompact.current
    val colorScheme = MaterialTheme.colorScheme
    val onSurfaceColor = colorScheme.onSurface
    val onSurfaceVariantColor = colorScheme.onSurfaceVariant
    val cursorBrush = remember(onSurfaceColor) { SolidColor(onSurfaceColor) }
    val layoutDirection = LocalLayoutDirection.current
    val inputTextAlign = if (layoutDirection == LayoutDirection.Rtl) TextAlign.Right else TextAlign.Left
    val baseBodyLarge = MaterialTheme.typography.bodyLarge
    val placeholderTextStyle = remember(baseBodyLarge) {
        baseBodyLarge.copy(textDirection = TextDirection.Content)
    }
    val inputTextStyle = remember(baseBodyLarge, inputTextAlign, onSurfaceColor) {
        baseBodyLarge.copy(
            color = onSurfaceColor,
            textDirection = TextDirection.ContentOrLtr,
            textAlign = inputTextAlign,
        )
    }
    val baseLabelSmall = MaterialTheme.typography.labelSmall
    val emptyStateTextStyle = remember(baseLabelSmall) {
        baseLabelSmall.copy(
            letterSpacing = 1.5.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(colorScheme.background),
    ) {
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
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        Text(
                            text = placeholderText,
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
                                    // Reverse Search Drag: Guarded apps require full exact match on IME Go
                                    val canQuickLaunch = item !is SearchItem.App ||
                                        item.accessState !is AppAccessState.Guarded ||
                                        topResult.matchType == MatchType.EXACT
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
                                        style = placeholderTextStyle,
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

        Spacer(modifier = Modifier.height(if (isCompact) 0.dp else 2.dp))

        // Hairline Shutter Wipe (1dp rule anchors transitions)
        HorizontalDivider(
            modifier = Modifier.fillMaxWidth(),
            thickness = 1.dp,
            color = colorScheme.outlineVariant,
        )

        // Quick Actions (visible strictly when search query is blank)
        AnimatedVisibility(
            visible = query.isBlank() && quickActions.isNotEmpty(),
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
                    .padding(top = if (isCompact) 6.dp else 12.dp)
                    .testTag(QUICK_ACTIONS_LIST_TEST_TAG),
                verticalArrangement = Arrangement.spacedBy(4.dp),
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
            Column(modifier = Modifier.fillMaxWidth()) {
                Spacer(modifier = Modifier.height(if (isCompact) 2.dp else 12.dp))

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
                                onLongClick = if (item is SearchItem.App && onItemLongClick != null) {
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SearchResultRow(
    result: SearchResult,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val baseLabelSmall = MaterialTheme.typography.labelSmall
    val badgeTextStyle = remember(baseLabelSmall) {
        baseLabelSmall.copy(
            letterSpacing = 1.2.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }

    val rowModifier = if (compact) {
        modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            )
            .padding(vertical = 8.dp)
    } else {
        modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            )
            .padding(vertical = 12.dp)
    }

    val baseTitleMedium = MaterialTheme.typography.titleMedium
    val labelTextStyle = remember(baseTitleMedium) {
        baseTitleMedium.copy(textDirection = TextDirection.Content)
    }

    val colorScheme = MaterialTheme.colorScheme
    val item = result.item
    val isGuardedApp = item is SearchItem.App && item.accessState is AppAccessState.Guarded
    val hasTrailingBadge = isGuardedApp || item is SearchItem.Action
    val useStackedLargeFontLayout = LocalDensity.current.fontScale >= 1.35f && hasTrailingBadge

    @Composable
    fun LeadingAndTitle(labelModifier: Modifier) {
        Row(
            modifier = labelModifier,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (item is SearchItem.Action) {
                Icon(
                    imageVector = DryToastIcons.CommandPrompt,
                    contentDescription = null,
                    tint = colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .size(16.dp)
                        .testTag("search_action_icon_${item.id}"),
                )
                Spacer(modifier = Modifier.width(8.dp))
            }
            Text(
                text = item.label,
                style = labelTextStyle,
                color = colorScheme.onSurface,
            )
        }
    }

    @Composable
    fun TrailingBadge() {
        when (item) {
            is SearchItem.App -> {
                if (item.accessState is AppAccessState.Guarded) {
                    Text(
                        text = stringResource(R.string.badge_guarded),
                        style = badgeTextStyle,
                        color = colorScheme.onSurfaceVariant,
                    )
                }
            }
            is SearchItem.Action -> {
                Box(
                    modifier = Modifier
                        .border(
                            width = 1.dp,
                            color = colorScheme.outlineVariant,
                            shape = RoundedCornerShape(4.dp),
                        )
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                        .testTag("search_action_badge_${item.id}"),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(R.string.badge_action),
                        style = badgeTextStyle,
                        color = colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }

    if (useStackedLargeFontLayout) {
        Column(
            modifier = rowModifier,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            LeadingAndTitle(labelModifier = Modifier.fillMaxWidth())
            TrailingBadge()
        }
    } else {
        Row(
            modifier = rowModifier,
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LeadingAndTitle(labelModifier = Modifier.weight(1f))
            if (hasTrailingBadge) {
                Spacer(modifier = Modifier.width(12.dp))
                TrailingBadge()
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun QuickActionRow(
    item: QuickActionUiItem,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val layoutDirection = LocalLayoutDirection.current
    val labelTextAlign = if (layoutDirection == LayoutDirection.Rtl) TextAlign.Right else TextAlign.Left
    val baseHeadlineMedium = MaterialTheme.typography.headlineMedium
    val slotTextStyle = remember(baseHeadlineMedium) {
        baseHeadlineMedium.copy(textDirection = TextDirection.Ltr)
    }
    val labelTextStyle = remember(baseHeadlineMedium, labelTextAlign) {
        baseHeadlineMedium.copy(
            textDirection = TextDirection.Content,
            textAlign = labelTextAlign,
        )
    }
    val baseLabelMedium = MaterialTheme.typography.labelMedium
    val badgeTextStyle = remember(baseLabelMedium) {
        baseLabelMedium.copy(
            letterSpacing = 1.2.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }

    val isBlocked = item.accessState is AppAccessState.Blocked
    val isGuarded = item.accessState is AppAccessState.Guarded
    val textColor = if (isBlocked) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.onSurface
    val slotFormatted = String.format(Locale.ROOT, "%02d", item.slotNumber)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .testTag("quick_action_slot_${item.slotNumber}")
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            )
            .padding(vertical = if (compact) 10.dp else 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = slotFormatted,
            style = slotTextStyle,
            color = textColor,
            maxLines = 1,
        )

        Spacer(modifier = Modifier.width(18.dp))

        Text(
            text = item.label,
            style = labelTextStyle,
            color = textColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )

        if (isGuarded) {
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = stringResource(R.string.badge_guarded),
                style = badgeTextStyle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
