package com.garan.drytoast.ui.search

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.garan.drytoast.R
import com.garan.drytoast.core.model.AppAccessState
import com.garan.drytoast.core.model.HomeTextAlignment
import com.garan.drytoast.core.search.SearchItem
import com.garan.drytoast.core.search.SearchResult
import com.garan.drytoast.ui.home.LocalHomeAppearance
import com.garan.drytoast.ui.home.LocalHomeLandscapeSplitPane
import com.garan.drytoast.ui.settings.DryToastIcons
import java.util.Locale
import androidx.compose.ui.text.intl.Locale as ComposeLocale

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

    val appearance = LocalHomeAppearance.current
    val baseTitleMedium = MaterialTheme.typography.titleMedium
    val primaryLabelTextStyle = remember(baseTitleMedium, appearance.typeface) {
        appearance.applyToHeaderStyle(baseTitleMedium).copy(textDirection = TextDirection.Content)
    }
    val baseBodyLarge = MaterialTheme.typography.bodyLarge
    val shortcutLabelTextStyle = remember(baseBodyLarge, appearance.typeface) {
        appearance.applyToHeaderStyle(baseBodyLarge).copy(textDirection = TextDirection.Content)
    }

    val colorScheme = MaterialTheme.colorScheme
    val item = result.item
    val isGuardedApp = item is SearchItem.App && item.accessState is AppAccessState.Guarded
    val hasTrailingBadge = isGuardedApp || item is SearchItem.Action || item is SearchItem.Shortcut
    val useStackedLargeFontLayout = LocalDensity.current.fontScale >= 1.35f && hasTrailingBadge

    @Composable
    fun LeadingAndTitle(labelModifier: Modifier) {
        Row(
            modifier = labelModifier,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            when (item) {
                is SearchItem.Action -> {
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
                is SearchItem.Shortcut -> {
                    val shortcutTagId = "${item.shortcut.parentComponent.packageName}_${item.shortcut.shortcutId}"
                    Icon(
                        imageVector = DryToastIcons.ShortcutArrow,
                        contentDescription = null,
                        tint = colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .size(16.dp)
                            .testTag("search_shortcut_icon_$shortcutTagId"),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                }
                is SearchItem.App -> Unit
            }
            Text(
                text = item.label,
                style = if (item is SearchItem.Shortcut) shortcutLabelTextStyle else primaryLabelTextStyle,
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
            is SearchItem.Shortcut -> {
                val shortcutTagId = "${item.shortcut.parentComponent.packageName}_${item.shortcut.shortcutId}"
                val parentUpper = item.shortcut.parentAppLabel.uppercase(ComposeLocale.current.platformLocale)
                val provenanceText = if (item.accessState is AppAccessState.Guarded) {
                    "$parentUpper · ${stringResource(R.string.badge_guarded)}"
                } else {
                    parentUpper
                }
                Text(
                    text = provenanceText,
                    style = badgeTextStyle,
                    color = colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("search_shortcut_badge_$shortcutTagId"),
                )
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
    val isLandscapeSplit = LocalHomeLandscapeSplitPane.current
    val appearance = LocalHomeAppearance.current
    val layoutDirection = LocalLayoutDirection.current
    val baseQuickActionStyle = if (isLandscapeSplit) {
        MaterialTheme.typography.titleLarge
    } else {
        MaterialTheme.typography.headlineMedium
    }
    val slotTextStyle = remember(baseQuickActionStyle, appearance) {
        appearance.applyToSlotNumberStyle(baseQuickActionStyle)
    }
    val labelTextStyle = remember(baseQuickActionStyle, appearance, layoutDirection) {
        appearance.applyToQuickActionStyle(baseQuickActionStyle, layoutDirection)
    }
    val baseLabelMedium = MaterialTheme.typography.labelMedium
    val badgeTextStyle = remember(baseLabelMedium) {
        baseLabelMedium.copy(
            letterSpacing = 1.2.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }

    val colorScheme = MaterialTheme.colorScheme
    val isBlocked = item.accessState is AppAccessState.Blocked
    val isGuarded = item.accessState is AppAccessState.Guarded
    val isShortcut = item.shortcutId != null
    val textColor = if (isBlocked) colorScheme.outline else colorScheme.onSurface
    val slotFormatted = String.format(Locale.ROOT, "%02d", item.slotNumber)
    val verticalPadding = when {
        isLandscapeSplit -> 8.dp
        compact -> 10.dp
        else -> 14.dp
    }
    val showNumbers = appearance.showQuickActionNumbers
    val isCentered = appearance.alignment == HomeTextAlignment.CENTER
    val isEndAligned = appearance.alignment == HomeTextAlignment.END

    val currentLocale = ComposeLocale.current.platformLocale
    val trailingText = when {
        isShortcut && isGuarded -> {
            val parentUpper = item.parentAppLabel.orEmpty().uppercase(currentLocale)
            "$parentUpper · ${stringResource(R.string.badge_guarded)}"
        }
        isShortcut -> item.parentAppLabel.orEmpty().uppercase(currentLocale)
        isGuarded -> stringResource(R.string.badge_guarded)
        else -> null
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .testTag("quick_action_slot_${item.slotNumber}")
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            )
            .padding(vertical = verticalPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = appearance.toHorizontalArrangement(),
    ) {
        if (isEndAligned && !trailingText.isNullOrBlank()) {
            Text(
                text = trailingText,
                style = badgeTextStyle,
                color = if (isBlocked) colorScheme.outline else colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
            Spacer(modifier = Modifier.width(12.dp))
        }

        if (showNumbers && !isEndAligned) {
            Text(
                text = slotFormatted,
                style = slotTextStyle,
                color = textColor,
                maxLines = 1,
            )
            Spacer(modifier = Modifier.width(if (isLandscapeSplit) 14.dp else 18.dp))
        }

        if (isShortcut) {
            Icon(
                imageVector = DryToastIcons.ShortcutArrow,
                contentDescription = null,
                tint = if (isBlocked) colorScheme.outline else colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .size(if (isLandscapeSplit) 16.dp else 18.dp)
                    .testTag("quick_action_shortcut_icon_${item.slotNumber}"),
            )
            Spacer(modifier = Modifier.width(8.dp))
        }

        Text(
            text = item.label,
            style = labelTextStyle,
            color = textColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = if (isCentered) Modifier.weight(1f, fill = false) else Modifier.weight(1f),
        )

        if (!isEndAligned && !trailingText.isNullOrBlank()) {
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = trailingText,
                style = badgeTextStyle,
                color = if (isBlocked) colorScheme.outline else colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }

        if (showNumbers && isEndAligned) {
            Spacer(modifier = Modifier.width(if (isLandscapeSplit) 14.dp else 18.dp))
            Text(
                text = slotFormatted,
                style = slotTextStyle,
                color = textColor,
                maxLines = 1,
            )
        }
    }
}
