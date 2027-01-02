package com.garan.drytoast.ui.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.garan.drytoast.R
import com.garan.drytoast.barcode.BarcodeScannerIcons
import com.garan.drytoast.core.model.CustomProfile
import com.garan.drytoast.ui.settings.DryToastIcons
import com.garan.drytoast.ui.theme.profileBaseColor
import kotlinx.collections.immutable.ImmutableList

internal val SizerReferenceProfile = CustomProfile(id = "__sizer__", name = "M", colorIndex = 0)

@Composable
internal fun StandardHomeHeader(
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
    val horizontalAlignment = appearance.toHorizontalAlignment()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(HOME_HEADER_STANDARD_TEST_TAG),
        horizontalAlignment = horizontalAlignment,
    ) {
        Spacer(modifier = Modifier.height(12.dp))

        // Digital clock with tabular figures and zero padding
        val baseDisplayLarge = MaterialTheme.typography.displayLarge
        val clockTextStyle = remember(baseDisplayLarge, appearance.typeface, appearance.textWeight) {
            appearance.applyToClockStyle(baseDisplayLarge)
        }
        Text(
            text = displayTime,
            style = clockTextStyle,
            color = MaterialTheme.colorScheme.onBackground,
        )

        Spacer(modifier = Modifier.height(6.dp))

        // Ambient calendar date
        val baseHeadlineSmall = MaterialTheme.typography.headlineSmall
        val dateTextStyle = remember(baseHeadlineSmall, appearance.typeface, appearance.textWeight) {
            appearance.applyToDateStyle(baseHeadlineSmall).copy(textDirection = TextDirection.Content)
        }
        Text(
            text = displayDate,
            style = dateTextStyle,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        if (appearance.showDividers) {
            Spacer(modifier = Modifier.height(16.dp))

            // 1dp Hairline separator
            HorizontalDivider(
                modifier = Modifier.fillMaxWidth(),
                thickness = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant,
            )
        }

        val showStatusRow = upperStatusText.isNotBlank() || activeProfiles.isNotEmpty() || hasCapabilityIssues
        if (showStatusRow) {
            Spacer(modifier = Modifier.height(12.dp))

            // Ambient status readout + right-justified active profile & capability fault square indicators.
            // Uses Layout to measure an unplaced reference badge when no badges are active so the row's
            // vertical height never shifts when badges appear/disappear (at any font scale).
            Layout(
                modifier = Modifier.fillMaxWidth(),
                content = {
                    Text(
                        text = upperStatusText,
                        style = statusTextStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                val badgesPlaceable = measurables[1].measure(constraints.copy(minWidth = 0))
                val sizerHeight = if (badgesPlaceable.width == 0) {
                    measurables[2].measure(Constraints()).height
                } else {
                    0
                }
                val textMaxWidth = (constraints.maxWidth - badgesPlaceable.width).coerceAtLeast(0)
                val textPlaceable = measurables[0].measure(
                    constraints.copy(minWidth = 0, maxWidth = textMaxWidth),
                )

                val rowHeight = maxOf(textPlaceable.height, badgesPlaceable.height, sizerHeight)
                val textX = if (badgesPlaceable.width == 0) {
                    when (appearance.alignment) {
                        com.garan.drytoast.core.model.HomeTextAlignment.START -> 0
                        com.garan.drytoast.core.model.HomeTextAlignment.CENTER ->
                            ((constraints.maxWidth - textPlaceable.width) / 2).coerceAtLeast(0)
                        com.garan.drytoast.core.model.HomeTextAlignment.END ->
                            (constraints.maxWidth - textPlaceable.width).coerceAtLeast(0)
                    }
                } else {
                    0
                }
                layout(constraints.maxWidth, rowHeight) {
                    textPlaceable.placeRelative(
                        x = textX,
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

@Composable
internal fun CompactHomeHeader(
    displayTime: String,
    displayDate: String,
    upperStatusText: String,
    statusTextStyle: TextStyle,
    activeProfiles: ImmutableList<CustomProfile>,
    hasCapabilityIssues: Boolean,
    onCapabilityFaultClick: () -> Unit,
    isUltraCompact: Boolean,
    onActiveProfilesBadgeClick: (() -> Unit)? = null,
) {
    val appearance = LocalHomeAppearance.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(HOME_HEADER_COMPACT_TEST_TAG),
    ) {
        Layout(
            modifier = Modifier.fillMaxWidth(),
            content = {
                val baseHeadlineMedium = MaterialTheme.typography.headlineMedium
                val compactTimeStyle = remember(baseHeadlineMedium, appearance.typeface, appearance.textWeight) {
                    appearance.applyToClockStyle(baseHeadlineMedium)
                }
                Text(
                    text = displayTime,
                    style = compactTimeStyle,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                )
                val baseBodyMedium = MaterialTheme.typography.bodyMedium
                val compactDateStyle = remember(baseBodyMedium, appearance.typeface, appearance.textWeight) {
                    appearance.applyToDateStyle(baseBodyMedium).copy(textDirection = TextDirection.Content)
                }
                Text(
                    text = displayDate,
                    style = compactDateStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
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
            val looseConstraints = constraints.copy(minWidth = 0, minHeight = 0)
            val badgesPlaceable = measurables[3].measure(looseConstraints)
            val sizerHeight = if (badgesPlaceable.width == 0) {
                measurables[4].measure(Constraints()).height
            } else {
                0
            }

            val timeGapPx = 10.dp.roundToPx()
            val sectionGapPx = 12.dp.roundToPx()
            val badgeGapPx = if (badgesPlaceable.width > 0) 8.dp.roundToPx() else 0

            val maxTimeWidth = (constraints.maxWidth - badgesPlaceable.width - badgeGapPx)
                .coerceAtLeast(0)
            val timePlaceable = measurables[0].measure(looseConstraints.copy(maxWidth = maxTimeWidth))

            val remainingAfterTimeAndBadges = (
                constraints.maxWidth -
                    timePlaceable.width -
                    badgesPlaceable.width -
                    badgeGapPx -
                    sectionGapPx
                ).coerceAtLeast(0)

            val omitDateForNarrowColumn = constraints.maxWidth < 400.dp.roundToPx()
            val statusNaturalMax = if (omitDateForNarrowColumn) {
                remainingAfterTimeAndBadges
            } else {
                (remainingAfterTimeAndBadges - timeGapPx).coerceAtLeast(0)
            }
            val statusCap = if (!omitDateForNarrowColumn && constraints.maxWidth < 520.dp.roundToPx()) {
                statusNaturalMax / 2
            } else {
                statusNaturalMax
            }
            val statusPlaceable = measurables[2].measure(looseConstraints.copy(maxWidth = statusCap))

            val dateMaxWidth = if (omitDateForNarrowColumn) {
                0
            } else {
                (
                    remainingAfterTimeAndBadges -
                        statusPlaceable.width -
                        timeGapPx
                    ).coerceAtLeast(0)
            }
            val datePlaceable = measurables[1].measure(looseConstraints.copy(maxWidth = dateMaxWidth))

            val rowHeight = maxOf(
                timePlaceable.height,
                datePlaceable.height,
                statusPlaceable.height,
                badgesPlaceable.height,
                sizerHeight,
            )

            layout(constraints.maxWidth, rowHeight) {
                timePlaceable.placeRelative(
                    x = 0,
                    y = Alignment.CenterVertically.align(timePlaceable.height, rowHeight),
                )
                if (datePlaceable.width > 0) {
                    datePlaceable.placeRelative(
                        x = timePlaceable.width + timeGapPx,
                        y = Alignment.CenterVertically.align(datePlaceable.height, rowHeight),
                    )
                }
                val rightClusterWidth = statusPlaceable.width + badgeGapPx + badgesPlaceable.width
                val rightClusterStart = (constraints.maxWidth - rightClusterWidth).coerceAtLeast(0)
                if (statusPlaceable.width > 0) {
                    statusPlaceable.placeRelative(
                        x = rightClusterStart,
                        y = Alignment.CenterVertically.align(statusPlaceable.height, rowHeight),
                    )
                }
                if (badgesPlaceable.width > 0) {
                    badgesPlaceable.placeRelative(
                        x = constraints.maxWidth - badgesPlaceable.width,
                        y = Alignment.CenterVertically.align(badgesPlaceable.height, rowHeight),
                    )
                }
            }
        }

        if (appearance.showDividers) {
            Spacer(modifier = Modifier.height(if (isUltraCompact) 4.dp else 6.dp))

            HorizontalDivider(
                modifier = Modifier.fillMaxWidth(),
                thickness = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant,
            )
        }
    }
}

@Composable
internal fun ProfileAndFaultBadgeCluster(
    activeProfiles: ImmutableList<CustomProfile>,
    hasCapabilityIssues: Boolean,
    onCapabilityFaultClick: () -> Unit,
    onActiveProfilesBadgeClick: (() -> Unit)? = null,
) {
    if (onActiveProfilesBadgeClick != null && activeProfiles.isNotEmpty()) {
        val cdTapToScan = stringResource(R.string.cd_active_profiles_tap_to_scan)
        Row(
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (hasCapabilityIssues) {
                CapabilityFaultSquareBadge(onClick = onCapabilityFaultClick)
                Spacer(modifier = Modifier.width(28.dp))
            }
            Box(
                modifier = Modifier.height(22.dp),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .requiredHeight(48.dp)
                        .defaultMinSize(minWidth = 48.dp)
                        .testTag(HOME_ACTIVE_PROFILES_CLUSTER_TEST_TAG)
                        .clickable(role = Role.Button, onClick = onActiveProfilesBadgeClick)
                        .semantics { contentDescription = cdTapToScan },
                ) {
                    activeProfiles.forEach { profile ->
                        ActiveProfileSquareBadge(profile = profile)
                    }
                }
            }
        }
    } else {
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (hasCapabilityIssues) {
                CapabilityFaultSquareBadge(onClick = onCapabilityFaultClick)
            }
            activeProfiles.forEach { profile ->
                ActiveProfileSquareBadge(profile = profile)
            }
        }
    }
}

@Composable
internal fun HomeCanvasFooterBar(
    showDialerIcon: Boolean,
    onDialerClick: () -> Unit,
    showHelpIcon: Boolean,
    onHelpClick: () -> Unit,
    showSettingsIcon: Boolean = false,
    onSettingsClick: () -> Unit = {},
    showScanIcon: Boolean = false,
    onScanClick: () -> Unit = {},
    dialerAlignment: Alignment = Alignment.Center,
) {
    val effectiveDialerAlignment = if (showSettingsIcon) Alignment.Center else dialerAlignment
    if (!showScanIcon) {
        Box(modifier = Modifier.fillMaxWidth()) {
            if (showSettingsIcon) {
                HomeSettingsButton(
                    onClick = onSettingsClick,
                    modifier = Modifier.align(Alignment.CenterStart),
                )
            }
            if (showDialerIcon) {
                HomeDialerButton(
                    onClick = onDialerClick,
                    modifier = Modifier.align(effectiveDialerAlignment),
                )
            }
            if (showHelpIcon) {
                HomeHelpButton(
                    onClick = onHelpClick,
                    modifier = Modifier.align(Alignment.CenterEnd),
                )
            }
        }
    } else {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val rightSlotWidth = if (showHelpIcon) 96.dp else 48.dp
            val minWidthForAnchoredDialer = if (effectiveDialerAlignment == Alignment.Center) {
                (rightSlotWidth + 24.dp) * 2
            } else {
                48.dp + rightSlotWidth
            }
            if (!showDialerIcon || maxWidth >= minWidthForAnchoredDialer) {
                if (showSettingsIcon) {
                    HomeSettingsButton(
                        onClick = onSettingsClick,
                        modifier = Modifier.align(Alignment.CenterStart),
                    )
                }
                if (showDialerIcon) {
                    HomeDialerButton(
                        onClick = onDialerClick,
                        modifier = Modifier.align(effectiveDialerAlignment),
                    )
                }
                Row(
                    modifier = Modifier.align(Alignment.CenterEnd),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    HomeScanButton(onClick = onScanClick)
                    if (showHelpIcon) {
                        HomeHelpButton(onClick = onHelpClick)
                    }
                }
            } else {
                val visibleCount = (if (showSettingsIcon) 1 else 0) +
                    (if (showDialerIcon) 1 else 0) +
                    1 +
                    (if (showHelpIcon) 1 else 0)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = if (visibleCount > 1) Arrangement.SpaceBetween else Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (showSettingsIcon) {
                        HomeSettingsButton(onClick = onSettingsClick)
                    }
                    if (showDialerIcon) {
                        HomeDialerButton(onClick = onDialerClick)
                    }
                    HomeScanButton(onClick = onScanClick)
                    if (showHelpIcon) {
                        HomeHelpButton(onClick = onHelpClick)
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeScanButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    IconButton(
        onClick = onClick,
        modifier = modifier.testTag(HOME_SCAN_BUTTON_TEST_TAG),
    ) {
        Icon(
            imageVector = BarcodeScannerIcons.BarcodeScan,
            contentDescription = stringResource(R.string.cd_scan_tag),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
private fun HomeSettingsButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    IconButton(
        onClick = onClick,
        modifier = modifier.testTag(HOME_SETTINGS_BUTTON_TEST_TAG),
    ) {
        Icon(
            imageVector = DryToastIcons.Settings,
            contentDescription = stringResource(R.string.cd_open_settings),
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
private fun HomeDialerButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    IconButton(
        onClick = onClick,
        modifier = modifier.testTag(HOME_DIALER_BUTTON_TEST_TAG),
    ) {
        Icon(
            imageVector = DryToastIcons.Dialpad,
            contentDescription = stringResource(R.string.cd_open_dialer),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun HomeHelpButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    IconButton(
        onClick = onClick,
        modifier = modifier.testTag(HOME_HELP_BUTTON_TEST_TAG),
    ) {
        Icon(
            imageVector = DryToastIcons.HelpOutline,
            contentDescription = stringResource(R.string.cd_open_help),
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
            modifier = Modifier.size(20.dp),
        )
    }
}

/**
 * Compact square indicator displaying the single starting letter of an active [CustomProfile]
 * with a dark-tinted translucent background derived from the profile's assigned color.
 */
@Composable
internal fun ActiveProfileSquareBadge(profile: CustomProfile, modifier: Modifier = Modifier) {
    val baseColor = profileBaseColor(profile.colorIndex)
    val badgeFill = baseColor.copy(alpha = 0.24f)
        .compositeOver(MaterialTheme.colorScheme.surfaceContainerLow)
    val badgeBorder = baseColor.copy(alpha = 0.65f)
        .compositeOver(MaterialTheme.colorScheme.outlineVariant)

    val cdActiveProfile = stringResource(R.string.cd_active_profile, profile.name)
    Surface(
        modifier = modifier
            .size(22.dp)
            .semantics {
                contentDescription = cdActiveProfile
            },
        shape = RoundedCornerShape(3.dp),
        color = badgeFill,
        border = BorderStroke(1.dp, badgeBorder),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = profile.initialLetter,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

/**
 * Compact square fault indicator (`[!]`) shown in the status bar cluster when one or more
 * enabled profiles are missing required OS permissions or hardware capabilities.
 */
@Composable
internal fun CapabilityFaultSquareBadge(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val cdMissingPermissions = stringResource(R.string.cd_missing_profile_permissions)
    Box(
        modifier = modifier.size(22.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .requiredSize(48.dp)
                .testTag(HOME_CAPABILITY_FAULT_BADGE_TEST_TAG)
                .clickable(role = Role.Button, onClick = onClick)
                .semantics {
                    contentDescription = cdMissingPermissions
                },
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                modifier = Modifier.size(22.dp),
                shape = RoundedCornerShape(3.dp),
                color = MaterialTheme.colorScheme.errorContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = "!",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
            }
        }
    }
}
