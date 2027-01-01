package com.garan.drytoast.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.garan.drytoast.core.model.CustomProfile
import kotlinx.collections.immutable.ImmutableList

const val HOME_LANDSCAPE_SPLIT_ROOT_TEST_TAG = "home_landscape_split_root"
const val HOME_LANDSCAPE_LEFT_PANE_TEST_TAG = "home_landscape_left_pane"
const val HOME_LANDSCAPE_DIVIDER_TEST_TAG = "home_landscape_divider"
const val HOME_LANDSCAPE_RIGHT_PANE_TEST_TAG = "home_landscape_right_pane"

internal val LocalHomeLandscapeSplitPane = compositionLocalOf { false }

private val LANDSCAPE_SPLIT_MIN_SAFE_WIDTH = 520.dp
private val LANDSCAPE_SPLIT_MAX_SAFE_HEIGHT = 480.dp
private val LANDSCAPE_SPLIT_HIDE_HEADER_HEIGHT = 120.dp
private val LANDSCAPE_SPLIT_SINGLE_LINE_HEADER_HEIGHT = 260.dp

internal fun shouldUseLandscapeSplitHomeLayout(
    availableSafeWidth: Dp,
    availableSafeHeight: Dp,
    extraImeHeight: Dp = 0.dp,
    hasHorizontalTabletopFold: Boolean = false,
): Boolean {
    if (hasHorizontalTabletopFold) return false
    if (availableSafeWidth < LANDSCAPE_SPLIT_MIN_SAFE_WIDTH) return false
    val fullSafeHeightExcludingIme = availableSafeHeight + extraImeHeight.coerceAtLeast(0.dp)
    return fullSafeHeightExcludingIme < LANDSCAPE_SPLIT_MAX_SAFE_HEIGHT
}

/**
 * Adaptive two-pane mechanical instrument layout for compact-height wide viewports
 * (standard phones in landscape, both ambient and with IME open).
 *
 * - Start Pane (42%): Clock/date/status readout, search input bar, and Dialer + Help footer.
 * - Center Divider: Crisp `1.dp` `outlineVariant` vertical hairline.
 * - End Pane (58%): Dedicated full-height Quick Actions (`01`–`07`) or live Search Results.
 */
@Composable
internal fun HomeLandscapeSplitLayout(
    availableSafeHeight: Dp,
    displayTime: String,
    displayDate: String,
    upperStatusText: String,
    statusTextStyle: TextStyle,
    activeProfiles: ImmutableList<CustomProfile>,
    hasCapabilityIssues: Boolean,
    onCapabilityFaultClick: () -> Unit,
    showDialerIcon: Boolean,
    onDialerClick: () -> Unit,
    showHelpIcon: Boolean,
    onHelpClick: () -> Unit,
    primaryPaneContent: @Composable () -> Unit,
    secondaryPaneContent: (@Composable () -> Unit)?,
    modifier: Modifier = Modifier,
    showSettingsIcon: Boolean = false,
    onSettingsClick: () -> Unit = {},
    showScanIcon: Boolean = false,
    onScanClick: () -> Unit = {},
    onActiveProfilesBadgeClick: (() -> Unit)? = null,
    bottomBannerContent: (@Composable () -> Unit)? = null,
) {
    val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val hideHeaderForIme = availableSafeHeight < (LANDSCAPE_SPLIT_HIDE_HEADER_HEIGHT * fontScale)
    val useSingleLineHeader =
        !hideHeaderForIme && availableSafeHeight < (LANDSCAPE_SPLIT_SINGLE_LINE_HEADER_HEIGHT * fontScale)
    val leftVerticalPadding = if (availableSafeHeight < LANDSCAPE_SPLIT_SINGLE_LINE_HEADER_HEIGHT) {
        6.dp
    } else {
        12.dp
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .testTag(HOME_CANVAS_CONTENT_TEST_TAG),
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .testTag(HOME_LANDSCAPE_SPLIT_ROOT_TEST_TAG),
        ) {
            Column(
                modifier = Modifier
                    .weight(0.42f)
                    .fillMaxHeight()
                    .testTag(HOME_LANDSCAPE_LEFT_PANE_TEST_TAG)
                    .padding(vertical = leftVerticalPadding),
                verticalArrangement = Arrangement.Top,
            ) {
                Column(modifier = Modifier.padding(horizontal = 24.dp)) {
                    if (!hideHeaderForIme) {
                        if (useSingleLineHeader) {
                            CompactHomeHeader(
                                displayTime = displayTime,
                                displayDate = displayDate,
                                upperStatusText = upperStatusText,
                                statusTextStyle = statusTextStyle,
                                activeProfiles = activeProfiles,
                                hasCapabilityIssues = hasCapabilityIssues,
                                onCapabilityFaultClick = onCapabilityFaultClick,
                                isUltraCompact = availableSafeHeight < 160.dp,
                                onActiveProfilesBadgeClick = onActiveProfilesBadgeClick,
                            )
                        } else {
                            LandscapeSplitAmbientHeader(
                                displayTime = displayTime,
                                displayDate = displayDate,
                                upperStatusText = upperStatusText,
                                statusTextStyle = statusTextStyle,
                                activeProfiles = activeProfiles,
                                hasCapabilityIssues = hasCapabilityIssues,
                                onCapabilityFaultClick = onCapabilityFaultClick,
                                onActiveProfilesBadgeClick = onActiveProfilesBadgeClick,
                            )
                        }

                        Spacer(modifier = Modifier.height(if (useSingleLineHeader) 6.dp else 16.dp))
                    }

                    CompositionLocalProvider(
                        LocalHomeCanvasCompact provides true,
                        LocalHomeLandscapeSplitPane provides true,
                    ) {
                        primaryPaneContent()
                    }
                }

                Spacer(modifier = Modifier.weight(1f))

                if (showSettingsIcon || showDialerIcon || showScanIcon || showHelpIcon) {
                    Box(modifier = Modifier.padding(horizontal = if (showScanIcon) 12.dp else 24.dp)) {
                        HomeCanvasFooterBar(
                            showDialerIcon = showDialerIcon,
                            onDialerClick = onDialerClick,
                            showHelpIcon = showHelpIcon,
                            onHelpClick = onHelpClick,
                            showSettingsIcon = showSettingsIcon,
                            onSettingsClick = onSettingsClick,
                            showScanIcon = showScanIcon,
                            onScanClick = onScanClick,
                            dialerAlignment = Alignment.CenterStart,
                        )
                    }
                }
            }

            VerticalDivider(
                modifier = Modifier
                    .fillMaxHeight()
                    .testTag(HOME_LANDSCAPE_DIVIDER_TEST_TAG),
                thickness = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant,
            )

            Column(
                modifier = Modifier
                    .weight(0.58f)
                    .fillMaxHeight()
                    .testTag(HOME_LANDSCAPE_RIGHT_PANE_TEST_TAG)
                    .padding(horizontal = 24.dp),
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    CompositionLocalProvider(
                        LocalHomeCanvasCompact provides true,
                        LocalHomeLandscapeSplitPane provides true,
                    ) {
                        secondaryPaneContent?.invoke()
                    }
                }
                if (!hideHeaderForIme) {
                    bottomBannerContent?.invoke()
                }
            }
        }
    }
}

@Composable
private fun LandscapeSplitAmbientHeader(
    displayTime: String,
    displayDate: String,
    upperStatusText: String,
    statusTextStyle: TextStyle,
    activeProfiles: ImmutableList<CustomProfile>,
    hasCapabilityIssues: Boolean,
    onCapabilityFaultClick: () -> Unit,
    onActiveProfilesBadgeClick: (() -> Unit)? = null,
) {
    val appearance = LocalHomeAppearance.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(HOME_HEADER_COMPACT_TEST_TAG),
    ) {
        val baseDisplayMedium = MaterialTheme.typography.displayMedium
        val clockStyle = remember(baseDisplayMedium, appearance.typeface, appearance.textWeight) {
            appearance.applyToClockStyle(baseDisplayMedium)
        }
        Text(
            text = displayTime,
            style = clockStyle,
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 1,
        )

        Spacer(modifier = Modifier.height(4.dp))

        val baseTitleMedium = MaterialTheme.typography.titleMedium
        val dateTextStyle = remember(baseTitleMedium, appearance.typeface, appearance.textWeight) {
            appearance.applyToDateStyle(baseTitleMedium).copy(textDirection = TextDirection.Content)
        }
        Text(
            text = displayDate,
            style = dateTextStyle,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )

        if (appearance.showDividers) {
            Spacer(modifier = Modifier.height(12.dp))

            HorizontalDivider(
                modifier = Modifier.fillMaxWidth(),
                thickness = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant,
            )
        }

        val showStatusRow = upperStatusText.isNotBlank() || activeProfiles.isNotEmpty() || hasCapabilityIssues
        if (showStatusRow) {
            Spacer(modifier = Modifier.height(10.dp))

            Layout(
                modifier = Modifier.fillMaxWidth(),
                content = {
                    Text(
                        text = upperStatusText,
                        style = statusTextStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )

                    ProfileAndFaultBadgeCluster(
                        activeProfiles = activeProfiles,
                        hasCapabilityIssues = hasCapabilityIssues,
                        onCapabilityFaultClick = onCapabilityFaultClick,
                        onActiveProfilesBadgeClick = onActiveProfilesBadgeClick,
                    )

                    ActiveProfileSquareBadge(
                        profile = SizerReferenceProfile,
                        modifier = Modifier.clearAndSetSemantics {},
                    )
                },
            ) { measurables, constraints ->
                val badgesPlaceable = measurables[1].measure(constraints.copy(minWidth = 0, minHeight = 0))
                val sizerHeight = if (badgesPlaceable.width == 0) {
                    measurables[2].measure(Constraints()).height
                } else {
                    0
                }
                val badgeGapPx = if (badgesPlaceable.width > 0) 8.dp.roundToPx() else 0
                val textMaxWidth = (constraints.maxWidth - badgesPlaceable.width - badgeGapPx).coerceAtLeast(0)
                val textPlaceable = measurables[0].measure(
                    constraints.copy(minWidth = 0, minHeight = 0, maxWidth = textMaxWidth),
                )

                val rowHeight = maxOf(textPlaceable.height, badgesPlaceable.height, sizerHeight)
                layout(constraints.maxWidth, rowHeight) {
                    textPlaceable.placeRelative(
                        x = 0,
                        y = Alignment.CenterVertically.align(textPlaceable.height, rowHeight),
                    )
                    if (badgesPlaceable.width > 0) {
                        badgesPlaceable.placeRelative(
                            x = constraints.maxWidth - badgesPlaceable.width,
                            y = Alignment.CenterVertically.align(badgesPlaceable.height, rowHeight),
                        )
                    }
                }
            }
        }
    }
}
