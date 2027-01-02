package com.garan.drytoast.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.garan.drytoast.R
import com.garan.drytoast.core.model.CustomProfile
import com.garan.drytoast.core.model.GeneralSettings
import com.garan.drytoast.core.model.HomeTextAlignment
import com.garan.drytoast.core.model.HomeTextScale
import com.garan.drytoast.core.model.HomeTextWeight
import com.garan.drytoast.core.model.HomeTypeface
import com.garan.drytoast.core.model.HomeVerticalAnchor
import com.garan.drytoast.core.model.ThemeMode
import com.garan.drytoast.core.model.ThemeTint
import com.garan.drytoast.ui.theme.tintSwatchColors

@Composable
internal fun themeTintLabel(tint: ThemeTint): String = when (tint) {
    ThemeTint.NEUTRAL -> stringResource(R.string.tint_neutral)
    ThemeTint.TOAST -> stringResource(R.string.tint_toast)
    ThemeTint.AQUA -> stringResource(R.string.tint_aqua)
    ThemeTint.SAGE -> stringResource(R.string.tint_sage)
    ThemeTint.AMBER -> stringResource(R.string.tint_amber)
    ThemeTint.DUSK -> stringResource(R.string.tint_dusk)
}

@Composable
internal fun homeTypefaceLabel(typeface: HomeTypeface): String = when (typeface) {
    HomeTypeface.SANS -> stringResource(R.string.typeface_sans)
    HomeTypeface.MONO -> stringResource(R.string.typeface_mono)
    HomeTypeface.SERIF -> stringResource(R.string.typeface_serif)
}

@Composable
internal fun homeAlignmentLabel(alignment: HomeTextAlignment): String = when (alignment) {
    HomeTextAlignment.START -> stringResource(R.string.alignment_start)
    HomeTextAlignment.CENTER -> stringResource(R.string.alignment_center)
    HomeTextAlignment.END -> stringResource(R.string.alignment_end)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ColourControlDeck(
    selectedMode: ThemeMode,
    selectedTint: ThemeTint,
    previewDarkTheme: Boolean,
    overridingProfile: CustomProfile?,
    onSelectMode: (ThemeMode) -> Unit,
    onSelectTint: (ThemeTint) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = stringResource(R.string.appearance_section_theme_mode),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val modes = ThemeMode.entries
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            modes.forEachIndexed { index, mode ->
                val label = when (mode) {
                    ThemeMode.DARK -> stringResource(R.string.theme_mode_dark)
                    ThemeMode.LIGHT -> stringResource(R.string.theme_mode_light)
                    ThemeMode.SYSTEM -> stringResource(R.string.theme_mode_system)
                }
                SegmentedButton(
                    selected = selectedMode == mode,
                    onClick = { onSelectMode(mode) },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = modes.size),
                    icon = {},
                    modifier = Modifier.testTag(AppearanceEditorTestTags.themeModeButton(mode)),
                ) {
                    Text(text = label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = stringResource(R.string.appearance_section_tint),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        ThemeTintSwatchRow(
            selectedTint = selectedTint,
            darkTheme = previewDarkTheme,
            includeInherit = false,
            onSelectTint = { tint -> if (tint != null) onSelectTint(tint) },
        )
    }

    val overrideTint = overridingProfile?.themeTintOverride
    if (overridingProfile != null && overrideTint != null) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag(AppearanceEditorTestTags.ACTIVE_OVERRIDE_BANNER),
        ) {
            Text(
                text = stringResource(
                    R.string.appearance_active_profile_override_banner,
                    overridingProfile.name,
                    themeTintLabel(overrideTint),
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            )
        }
    }

    HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)

    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = stringResource(R.string.appearance_profile_override_hint_title),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = stringResource(R.string.appearance_profile_override_hint_body),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * Reusable accessible horizontal row of circular [ThemeTint] swatches.
 * Used in both [AppearanceEditorScreen] and [ProfileRulesEditorSheet].
 */
@Composable
internal fun ThemeTintSwatchRow(
    selectedTint: ThemeTint?,
    darkTheme: Boolean,
    includeInherit: Boolean,
    onSelectTint: (ThemeTint?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val entries: List<ThemeTint?> = remember(includeInherit) {
        if (includeInherit) listOf(null) + ThemeTint.entries else ThemeTint.entries
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        entries.forEach { tint ->
            val isSelected = selectedTint == tint
            val label = if (tint == null) stringResource(R.string.tint_inherit) else themeTintLabel(tint)
            val (groundColor, inkColor) = if (tint == null) {
                MaterialTheme.colorScheme.surfaceContainerHigh to MaterialTheme.colorScheme.onSurfaceVariant
            } else {
                tintSwatchColors(tint, darkTheme)
            }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .semantics { selected = isSelected }
                    .testTag(AppearanceEditorTestTags.tintSwatch(tint))
                    .clickable(role = Role.RadioButton) { onSelectTint(tint) }
                    .padding(horizontal = 4.dp, vertical = 4.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .then(
                            if (isSelected) {
                                Modifier.border(2.dp, MaterialTheme.colorScheme.primary, CircleShape)
                            } else {
                                Modifier
                            },
                        )
                        .padding(4.dp)
                        .clip(CircleShape)
                        .background(groundColor)
                        .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(12.dp)
                            .clip(CircleShape)
                            .background(inkColor),
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TypeAndLayoutControlDeck(
    general: GeneralSettings,
    onUpdateAlignment: (HomeTextAlignment) -> Unit,
    onUpdateVerticalAnchor: (HomeVerticalAnchor) -> Unit,
    onUpdateTextScale: (HomeTextScale) -> Unit,
    onUpdateTypeface: (HomeTypeface) -> Unit,
    onUpdateTextWeight: (HomeTextWeight) -> Unit,
    onUpdateItalic: (Boolean) -> Unit,
    onUpdateShowQuickActionNumbers: (Boolean) -> Unit,
    onUpdateShowHomeDividers: (Boolean) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = stringResource(R.string.appearance_section_alignment),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val alignments = HomeTextAlignment.entries
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            alignments.forEachIndexed { index, alignment ->
                SegmentedButton(
                    selected = general.homeTextAlignment == alignment,
                    onClick = { onUpdateAlignment(alignment) },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = alignments.size),
                    icon = {},
                    modifier = Modifier.testTag(AppearanceEditorTestTags.alignmentButton(alignment)),
                ) {
                    Text(text = homeAlignmentLabel(alignment), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = stringResource(R.string.appearance_section_anchor),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val anchors = HomeVerticalAnchor.entries
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            anchors.forEachIndexed { index, anchor ->
                val label = when (anchor) {
                    HomeVerticalAnchor.TOP -> stringResource(R.string.anchor_top)
                    HomeVerticalAnchor.CENTER -> stringResource(R.string.anchor_center)
                    HomeVerticalAnchor.BOTTOM -> stringResource(R.string.anchor_bottom)
                }
                SegmentedButton(
                    selected = general.homeVerticalAnchor == anchor,
                    onClick = { onUpdateVerticalAnchor(anchor) },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = anchors.size),
                    icon = {},
                    modifier = Modifier.testTag(AppearanceEditorTestTags.anchorButton(anchor)),
                ) {
                    Text(text = label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = stringResource(R.string.appearance_section_scale),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val scales = HomeTextScale.entries
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            scales.forEachIndexed { index, scale ->
                val label = when (scale) {
                    HomeTextScale.SMALL -> stringResource(R.string.scale_small)
                    HomeTextScale.MEDIUM -> stringResource(R.string.scale_medium)
                    HomeTextScale.LARGE -> stringResource(R.string.scale_large)
                    HomeTextScale.EXTRA_LARGE -> stringResource(R.string.scale_extra_large)
                }
                SegmentedButton(
                    selected = general.homeTextScale == scale,
                    onClick = { onUpdateTextScale(scale) },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = scales.size),
                    icon = {},
                    modifier = Modifier.testTag(AppearanceEditorTestTags.scaleButton(scale)),
                ) {
                    Text(text = label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = stringResource(R.string.appearance_section_typeface),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val typefaces = HomeTypeface.entries
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            typefaces.forEachIndexed { index, typeface ->
                val family = when (typeface) {
                    HomeTypeface.SANS -> FontFamily.SansSerif
                    HomeTypeface.MONO -> FontFamily.Monospace
                    HomeTypeface.SERIF -> FontFamily.Serif
                }
                SegmentedButton(
                    selected = general.homeTypeface == typeface,
                    onClick = { onUpdateTypeface(typeface) },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = typefaces.size),
                    icon = {},
                    modifier = Modifier.testTag(AppearanceEditorTestTags.typefaceButton(typeface)),
                ) {
                    Text(
                        text = homeTypefaceLabel(typeface),
                        fontFamily = family,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        val weights = HomeTextWeight.entries

        @Composable
        fun WeightSegmentedRow(rowModifier: Modifier) {
            SingleChoiceSegmentedButtonRow(modifier = rowModifier) {
                weights.forEachIndexed { index, weight ->
                    val label = when (weight) {
                        HomeTextWeight.LIGHT -> stringResource(R.string.weight_light)
                        HomeTextWeight.REGULAR -> stringResource(R.string.weight_regular)
                        HomeTextWeight.BOLD -> stringResource(R.string.weight_bold)
                    }
                    SegmentedButton(
                        selected = general.homeTextWeight == weight,
                        onClick = { onUpdateTextWeight(weight) },
                        shape = SegmentedButtonDefaults.itemShape(index = index, count = weights.size),
                        icon = {},
                        modifier = Modifier.testTag(AppearanceEditorTestTags.weightButton(weight)),
                    ) {
                        Text(text = label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }

        @Composable
        fun ItalicFilterChip() {
            FilterChip(
                selected = general.homeTextItalic,
                onClick = { onUpdateItalic(!general.homeTextItalic) },
                label = {
                    Text(
                        text = stringResource(R.string.style_italic),
                        fontStyle = FontStyle.Italic,
                    )
                },
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag(AppearanceEditorTestTags.ITALIC_CHIP),
            )
        }

        if (LocalDensity.current.fontScale >= 1.15f) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                WeightSegmentedRow(Modifier.fillMaxWidth())
                ItalicFilterChip()
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                WeightSegmentedRow(Modifier.weight(1f))
                ItalicFilterChip()
            }
        }
    }

    ListItem(
        headlineContent = {
            Text(
                text = stringResource(R.string.appearance_show_quick_action_numbers),
                style = MaterialTheme.typography.bodyLarge,
            )
        },
        supportingContent = {
            Text(
                text = stringResource(R.string.appearance_show_quick_action_numbers_summary),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        trailingContent = {
            Switch(
                checked = general.showQuickActionNumbers,
                onCheckedChange = onUpdateShowQuickActionNumbers,
                modifier = Modifier.testTag(AppearanceEditorTestTags.SHOW_NUMBERS_TOGGLE),
            )
        },
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.background),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Switch) {
                onUpdateShowQuickActionNumbers(!general.showQuickActionNumbers)
            },
    )

    ListItem(
        headlineContent = {
            Text(
                text = stringResource(R.string.appearance_show_home_dividers),
                style = MaterialTheme.typography.bodyLarge,
            )
        },
        supportingContent = {
            Text(
                text = stringResource(R.string.appearance_show_home_dividers_summary),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        trailingContent = {
            Switch(
                checked = general.showHomeDividers,
                onCheckedChange = onUpdateShowHomeDividers,
                modifier = Modifier.testTag(AppearanceEditorTestTags.SHOW_DIVIDERS_TOGGLE),
            )
        },
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.background),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Switch) {
                onUpdateShowHomeDividers(!general.showHomeDividers)
            },
    )
}
