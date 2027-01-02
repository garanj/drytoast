package com.garan.drytoast.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.garan.drytoast.R
import com.garan.drytoast.core.model.CustomProfile
import com.garan.drytoast.core.model.GeneralSettings
import com.garan.drytoast.core.model.HomeTextAlignment
import com.garan.drytoast.core.model.HomeTextScale
import com.garan.drytoast.core.model.HomeTextWeight
import com.garan.drytoast.core.model.HomeTypeface
import com.garan.drytoast.core.model.HomeVerticalAnchor
import com.garan.drytoast.core.model.InstalledApp
import com.garan.drytoast.core.model.ThemeMode
import com.garan.drytoast.core.model.ThemeTint
import com.garan.drytoast.core.port.HapticEngine
import com.garan.drytoast.core.port.NoOpHapticEngine
import com.garan.drytoast.ui.home.HomeAppearanceSpec
import com.garan.drytoast.ui.home.LocalHomeAppearance
import com.garan.drytoast.ui.motion.DryToastMotion
import com.garan.drytoast.ui.theme.DryToastTheme
import com.garan.drytoast.ui.theme.shouldUseDarkTheme
import java.util.Locale

object AppearanceEditorTestTags {
    const val SCREEN_ROOT = "appearance_editor_root"
    const val RESET_BUTTON = "appearance_reset_button"
    const val PREVIEW_STAGE = "appearance_live_preview"
    const val TAB_COLOUR = "appearance_tab_colour"
    const val TAB_TYPE_LAYOUT = "appearance_tab_type_layout"
    const val ITALIC_CHIP = "appearance_italic_chip"
    const val SHOW_NUMBERS_TOGGLE = "appearance_show_numbers_toggle"
    const val SHOW_DIVIDERS_TOGGLE = "appearance_show_dividers_toggle"
    const val ACTIVE_OVERRIDE_BANNER = "appearance_active_override_banner"

    fun themeModeButton(mode: ThemeMode): String = "appearance_mode_${mode.name.lowercase(Locale.ROOT)}"
    fun tintSwatch(tint: ThemeTint?): String =
        if (tint == null) "appearance_tint_inherit" else "appearance_tint_${tint.name.lowercase(Locale.ROOT)}"

    fun alignmentButton(alignment: HomeTextAlignment): String =
        "appearance_align_${alignment.name.lowercase(Locale.ROOT)}"

    fun anchorButton(anchor: HomeVerticalAnchor): String = "appearance_anchor_${anchor.name.lowercase(Locale.ROOT)}"

    fun scaleButton(scale: HomeTextScale): String = "appearance_scale_${scale.name.lowercase(Locale.ROOT)}"

    fun typefaceButton(typeface: HomeTypeface): String = "appearance_typeface_${typeface.name.lowercase(Locale.ROOT)}"

    fun weightButton(weight: HomeTextWeight): String = "appearance_weight_${weight.name.lowercase(Locale.ROOT)}"
}

@Composable
fun AppearanceEditorRoute(
    viewModel: SettingsViewModel,
    activeProfiles: List<CustomProfile>,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    hapticEngine: HapticEngine = NoOpHapticEngine,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val overridingProfile = remember(activeProfiles) {
        activeProfiles.sortedBy { it.priority }.firstOrNull { it.themeTintOverride != null }
    }
    AppearanceEditorScreen(
        general = uiState.general,
        quickActions = uiState.baseProfile.quickActions,
        overridingProfile = overridingProfile,
        onUpdateThemeMode = {
            hapticEngine.rotaryDetent()
            viewModel.updateThemeMode(it)
        },
        onUpdateThemeTint = {
            hapticEngine.rotaryDetent()
            viewModel.updateThemeTint(it)
        },
        onUpdateAlignment = {
            hapticEngine.rotaryDetent()
            viewModel.updateHomeTextAlignment(it)
        },
        onUpdateVerticalAnchor = {
            hapticEngine.rotaryDetent()
            viewModel.updateHomeVerticalAnchor(it)
        },
        onUpdateTextScale = {
            hapticEngine.rotaryDetent()
            viewModel.updateHomeTextScale(it)
        },
        onUpdateTypeface = {
            hapticEngine.rotaryDetent()
            viewModel.updateHomeTypeface(it)
        },
        onUpdateTextWeight = {
            hapticEngine.rotaryDetent()
            viewModel.updateHomeTextWeight(it)
        },
        onUpdateItalic = {
            hapticEngine.rotaryDetent()
            viewModel.updateHomeTextItalic(it)
        },
        onUpdateShowQuickActionNumbers = {
            hapticEngine.rotaryDetent()
            viewModel.updateShowQuickActionNumbers(it)
        },
        onUpdateShowHomeDividers = {
            hapticEngine.rotaryDetent()
            viewModel.updateShowHomeDividers(it)
        },
        onResetAppearance = {
            hapticEngine.rotaryDetent()
            viewModel.resetAppearance()
        },
        onBack = onBack,
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
fun AppearanceEditorScreen(
    general: GeneralSettings,
    quickActions: List<InstalledApp>,
    overridingProfile: CustomProfile? = null,
    onUpdateThemeMode: (ThemeMode) -> Unit,
    onUpdateThemeTint: (ThemeTint) -> Unit,
    onUpdateAlignment: (HomeTextAlignment) -> Unit,
    onUpdateVerticalAnchor: (HomeVerticalAnchor) -> Unit,
    onUpdateTextScale: (HomeTextScale) -> Unit,
    onUpdateTypeface: (HomeTypeface) -> Unit,
    onUpdateTextWeight: (HomeTextWeight) -> Unit,
    onUpdateItalic: (Boolean) -> Unit,
    onUpdateShowQuickActionNumbers: (Boolean) -> Unit,
    onUpdateShowHomeDividers: (Boolean) -> Unit = {},
    onResetAppearance: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val hideBackArrow = LocalHideSettingsDetailBackArrow.current
    BackHandler(enabled = !hideBackArrow, onBack = onBack)

    var selectedTabIndex by rememberSaveable { mutableIntStateOf(0) }
    val previewDarkTheme = shouldUseDarkTheme(general.themeMode)
    val previewAppearance = remember(general) { HomeAppearanceSpec.fromGeneralSettings(general) }
    val isDefaultAppearance = general == general.withDefaultAppearance()

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .semantics { testTagsAsResourceId = true }
            .testTag(AppearanceEditorTestTags.SCREEN_ROOT),
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.appearance_title),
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
                    TextButton(
                        onClick = onResetAppearance,
                        enabled = !isDefaultAppearance,
                        modifier = Modifier.testTag(AppearanceEditorTestTags.RESET_BUTTON),
                    ) {
                        Text(text = stringResource(R.string.appearance_action_reset))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                ),
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { innerPadding ->
        SettingsContentFrame {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .consumeWindowInsets(innerPadding),
            ) {
                // Top ~42%: Live Home Canvas Preview
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(0.42f)
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                        .padding(vertical = 12.dp, horizontal = 20.dp)
                        .testTag(AppearanceEditorTestTags.PREVIEW_STAGE),
                    contentAlignment = Alignment.Center,
                ) {
                    DryToastTheme(
                        darkTheme = previewDarkTheme,
                        themeTint = general.themeTint,
                        typeface = general.homeTypeface,
                    ) {
                        CompositionLocalProvider(LocalHomeAppearance provides previewAppearance) {
                            AppearanceLiveHomePreview(
                                quickActions = quickActions,
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .widthIn(max = 320.dp)
                                    .fillMaxWidth(),
                            )
                        }
                    }
                }

                HorizontalDivider(
                    thickness = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant,
                )

                // Compact 2-Tab Control Deck
                PrimaryTabRow(
                    selectedTabIndex = selectedTabIndex,
                    containerColor = MaterialTheme.colorScheme.background,
                    contentColor = MaterialTheme.colorScheme.onBackground,
                ) {
                    Tab(
                        selected = selectedTabIndex == 0,
                        onClick = { selectedTabIndex = 0 },
                        text = { Text(text = stringResource(R.string.appearance_tab_colour)) },
                        modifier = Modifier.testTag(AppearanceEditorTestTags.TAB_COLOUR),
                    )
                    Tab(
                        selected = selectedTabIndex == 1,
                        onClick = { selectedTabIndex = 1 },
                        text = { Text(text = stringResource(R.string.appearance_tab_type_layout)) },
                        modifier = Modifier.testTag(AppearanceEditorTestTags.TAB_TYPE_LAYOUT),
                    )
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(0.58f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    if (selectedTabIndex == 0) {
                        ColourControlDeck(
                            selectedMode = general.themeMode,
                            selectedTint = general.themeTint,
                            previewDarkTheme = previewDarkTheme,
                            overridingProfile = overridingProfile,
                            onSelectMode = onUpdateThemeMode,
                            onSelectTint = onUpdateThemeTint,
                        )
                    } else {
                        TypeAndLayoutControlDeck(
                            general = general,
                            onUpdateAlignment = onUpdateAlignment,
                            onUpdateVerticalAnchor = onUpdateVerticalAnchor,
                            onUpdateTextScale = onUpdateTextScale,
                            onUpdateTypeface = onUpdateTypeface,
                            onUpdateTextWeight = onUpdateTextWeight,
                            onUpdateItalic = onUpdateItalic,
                            onUpdateShowQuickActionNumbers = onUpdateShowQuickActionNumbers,
                            onUpdateShowHomeDividers = onUpdateShowHomeDividers,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AppearanceLiveHomePreview(quickActions: List<InstalledApp>, modifier: Modifier = Modifier) {
    val appearance = LocalHomeAppearance.current
    val layoutDirection = LocalLayoutDirection.current
    val bgColor by animateColorAsState(
        targetValue = MaterialTheme.colorScheme.background,
        animationSpec = DryToastMotion.opticalTween(DryToastMotion.SHUTTER_OPEN_DURATION_MS),
        label = "PreviewBgColor",
    )
    val inkColor by animateColorAsState(
        targetValue = MaterialTheme.colorScheme.onBackground,
        animationSpec = DryToastMotion.opticalTween(DryToastMotion.SHUTTER_OPEN_DURATION_MS),
        label = "PreviewInkColor",
    )
    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant
    val outlineColor = MaterialTheme.colorScheme.outlineVariant

    val sampleNames = listOf(
        stringResource(R.string.appearance_preview_sample_messages),
        stringResource(R.string.appearance_preview_sample_calendar),
        stringResource(R.string.appearance_preview_sample_notes),
    )
    val previewLabels = remember(quickActions, sampleNames) {
        if (quickActions.isNotEmpty()) {
            quickActions.take(3).map { it.label }
        } else {
            sampleNames
        }
    }

    val clockStyle = appearance.applyToClockStyle(MaterialTheme.typography.titleLarge)
    val dateStyle = appearance.applyToDateStyle(MaterialTheme.typography.labelSmall)
    val itemStyle = appearance.applyToQuickActionStyle(MaterialTheme.typography.bodySmall, layoutDirection)
    val slotStyle = appearance.applyToSlotNumberStyle(MaterialTheme.typography.bodySmall)
    val isEndAligned = appearance.alignment == HomeTextAlignment.END

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = bgColor,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = appearance.toHorizontalAlignment(),
            ) {
                Text(
                    text = "14:20",
                    style = clockStyle,
                    color = inkColor,
                    maxLines = 1,
                )
                val sampleLocale = androidx.compose.ui.platform.LocalLocale.current.platformLocale
                val sampleDateText = remember(sampleLocale) {
                    com.garan.drytoast.ui.home.buildHomeDateFormatter(sampleLocale)
                        .format(java.time.LocalDate.of(2026, 12, 27))
                }
                Text(
                    text = sampleDateText,
                    style = dateStyle,
                    color = mutedColor,
                    maxLines = 1,
                )
            }

            Spacer(modifier = Modifier.height(6.dp))
            if (appearance.showDividers) {
                HorizontalDivider(thickness = 1.dp, color = outlineColor)
                Spacer(modifier = Modifier.height(6.dp))
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                verticalArrangement = appearance.toVerticalArrangement(),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    previewLabels.forEachIndexed { index, label ->
                        val slot = String.format(Locale.ROOT, "%02d", index + 1)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = appearance.toHorizontalArrangement(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (appearance.showQuickActionNumbers && !isEndAligned) {
                                Text(
                                    text = slot,
                                    style = slotStyle,
                                    color = inkColor,
                                    maxLines = 1,
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                            }
                            Text(
                                text = label,
                                style = itemStyle,
                                color = inkColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (appearance.showQuickActionNumbers && isEndAligned) {
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = slot,
                                    style = slotStyle,
                                    color = inkColor,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
