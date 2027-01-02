package com.garan.drytoast.ui.home

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.garan.drytoast.BarcodeScanPurpose
import com.garan.drytoast.R
import com.garan.drytoast.core.model.AntiMetricsFormatter
import com.garan.drytoast.core.model.FrictionPolicy
import com.garan.drytoast.core.model.HomeSetupPromptKind
import com.garan.drytoast.core.model.ProfileCapability
import com.garan.drytoast.core.model.ProfileCapabilityIssue
import com.garan.drytoast.core.port.AntiMetricsRepository
import com.garan.drytoast.core.port.HapticEngine
import com.garan.drytoast.core.port.LaunchResult
import com.garan.drytoast.core.port.NoOpHapticEngine
import com.garan.drytoast.core.search.SearchItem
import com.garan.drytoast.ui.friction.CaretTracingSurface
import com.garan.drytoast.ui.friction.DragSortSurface
import com.garan.drytoast.ui.friction.TypedIntentionSurface
import com.garan.drytoast.ui.launcher.AppLauncher
import com.garan.drytoast.ui.launcher.ExternalIntentGatekeeper
import com.garan.drytoast.ui.search.DryToastSearchInputBar
import com.garan.drytoast.ui.search.DryToastSearchListPane
import com.garan.drytoast.ui.search.QuickActionUiItem
import com.garan.drytoast.ui.search.SearchViewModel
import kotlinx.collections.immutable.ImmutableList
import kotlin.math.abs

internal const val SETTINGS_LONG_PRESS_TIMEOUT_MS = 800L
internal val SWIPE_UP_SEARCH_drytoast = 48.dp
const val HOME_CANVAS_TEST_TAG = "home_canvas_root"
const val CAPABILITY_FAULT_SHEET_TEST_TAG = "home_capability_fault_sheet"
const val CAPABILITY_FAULT_GRANT_BUTTON_TEST_TAG = "home_capability_fault_grant_button"
const val CAPABILITY_FAULT_DISMISS_BUTTON_TEST_TAG = "home_capability_fault_dismiss_button"

/**
 * Top-level home screen for Dry Toast.
 * Houses the ambient typographic canvas, search surface, and back navigation handling.
 *
 * Back Navigation Policy:
 * 1. When a friction checkpoint is active, swiping/pressing back dismisses the checkpoint.
 * 2. When in search mode (active search or query non-empty), swiping/pressing back dismisses
 *    search mode, resets the query, and hides the soft keyboard.
 * 3. When in ambient home mode, back navigation is consumed cleanly as a no-op so the OS
 *    never finishes or restarts the root launcher activity window.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DryToastHomeScreen(
    viewModel: SearchViewModel,
    appLauncher: AppLauncher,
    modifier: Modifier = Modifier,
    hapticEngine: HapticEngine = NoOpHapticEngine,
    onDismissIme: () -> Unit = {},
    searchListState: LazyListState = rememberLazyListState(),
    antiMetricsRepository: AntiMetricsRepository? = null,
    statusText: String? = null,
    onOpenSettings: () -> Unit = {},
    onOpenSettingsLock: () -> Unit = {},
    onResolveCapabilityIssue: (ProfileCapability) -> Unit = {},
    onApplyPureBlackWallpaper: () -> Unit = {},
    onSendFeedback: () -> Unit = {},
    onOpenDocumentation: ((String) -> Unit)? = null,
    onActivateHomeSetupPrompt: (HomeSetupPromptKind) -> Unit = {},
    ratingPromptController: RatingPromptController? = null,
    ratingPromptCopyVariantOverride: Int? = null,
    onRateOnPlay: (() -> Unit)? = null,
    onDismissRatingPrompt: (() -> Unit)? = null,
    isImeVisible: Boolean = WindowInsets.isImeVisible,
    isHardenedModeActive: Boolean? = null,
    isDefaultLauncher: Boolean = true,
    onRequestDefaultLauncher: () -> Unit = {},
    hasCameraHardware: Boolean = false,
    onOpenBarcodeScanner: (BarcodeScanPurpose) -> Unit = {},
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val collectedRatingVariant by ratingPromptController?.calloutCopyVariant?.collectAsStateWithLifecycle()
        ?: remember { mutableStateOf(null) }
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var showCapabilityFaultSheet by remember { mutableStateOf(false) }
    var showConfirmBlackWallpaperDialog by remember { mutableStateOf(false) }
    var showHelpSheet by rememberSaveable { mutableStateOf(false) }
    val diagnosticTapTracker = remember { HomeTapDiagnosticTracker() }

    val metrics by antiMetricsRepository?.metrics?.collectAsStateWithLifecycle()
        ?: remember { mutableStateOf(null) }
    val showUnlocks = uiState.generalSettings.showUnlocks
    val showRest = uiState.generalSettings.showRest
    val effectiveStatusText = statusText
        ?: if (uiState.isBreakGlassActive) {
            stringResource(R.string.status_break_glass_format, uiState.breakGlassRemainingMinutes)
        } else if (!showUnlocks && !showRest) {
            ""
        } else {
            metrics?.let { AntiMetricsFormatter.formatStatus(it, showUnlocks = showUnlocks, showRest = showRest) }
                .orEmpty()
        }

    val activeFriction = uiState.activeFriction
    val inSearch = uiState.isSearching || uiState.query.isNotEmpty()
    val hasSeenFirstRunHint = uiState.generalSettings.hasSeenFirstRunHint

    fun hideImeAndClearFocus() {
        keyboardController?.hide()
        focusManager.clearFocus()
        onDismissIme()
    }

    fun resetSearchAndHideIme() {
        viewModel.dismissSearch()
        hideImeAndClearFocus()
    }

    // When the user dismisses the soft keyboard with an empty query (via the IME dismiss button or
    // the first back-swipe consumed by the IME), exit search mode immediately so the dialer icon
    // reappears and the swipe-up gesture is re-armed without requiring a second back-swipe.
    var imeWasVisibleDuringSearch by remember(inSearch) { mutableStateOf(false) }
    LaunchedEffect(inSearch, isImeVisible, uiState.query) {
        if (!inSearch) {
            imeWasVisibleDuringSearch = false
        } else if (isImeVisible) {
            imeWasVisibleDuringSearch = true
        } else if (imeWasVisibleDuringSearch && uiState.query.isEmpty()) {
            resetSearchAndHideIme()
        }
    }

    fun confirmGuardedOpen(gate: com.garan.drytoast.ui.search.ActiveFrictionGate) {
        val component = gate.app.component
        val shortcutId = gate.shortcutId
        viewModel.confirmFrictionAndLaunch(component) {
            val launched = if (shortcutId != null) {
                appLauncher.launchShortcut(component, shortcutId)
            } else {
                appLauncher.launchApp(component)
            }
            if (launched) {
                resetSearchAndHideIme()
            }
        }
    }

    // Clear any open or completed friction gate when the screen locks or the user leaves the launcher,
    // preventing pre-warmed friction checkpoints from lingering across sessions.
    DisposableEffect(lifecycleOwner, viewModel) {
        var stoppedSinceLastResume = false
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    if (stoppedSinceLastResume) {
                        stoppedSinceLastResume = false
                        viewModel.onReturnedHomeFromExternalApp()
                    } else {
                        viewModel.refreshScheduleEvaluation()
                    }
                }
                Lifecycle.Event.ON_STOP -> {
                    stoppedSinceLastResume = true
                    diagnosticTapTracker.reset()
                    viewModel.dismissFriction()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    BackHandler(enabled = activeFriction != null || inSearch || isDefaultLauncher) {
        if (activeFriction != null) {
            viewModel.dismissFriction()
        } else if (inSearch) {
            resetSearchAndHideIme()
        } else {
            // Ambient home canvas when default launcher: consume back navigation cleanly as a no-op
            // so the OS never invokes finishAfterTransition() or restarts the launcher activity.
        }
    }

    LaunchedEffect(
        inSearch,
        activeFriction != null,
        showCapabilityFaultSheet,
        showConfirmBlackWallpaperDialog,
        showHelpSheet,
    ) {
        if (inSearch ||
            activeFriction != null ||
            showCapabilityFaultSheet ||
            showConfirmBlackWallpaperDialog ||
            showHelpSheet
        ) {
            diagnosticTapTracker.reset()
        }
    }

    if (activeFriction != null) {
        when (val policy = activeFriction.policy) {
            is FrictionPolicy.DragSort -> {
                DragSortSurface(
                    pairCount = policy.pairCount,
                    onConfirmOpen = {
                        confirmGuardedOpen(activeFriction)
                    },
                    onDismiss = {
                        viewModel.dismissFriction()
                    },
                    hapticEngine = hapticEngine,
                )
            }
            is FrictionPolicy.TimedDelay -> {
                CaretTracingSurface(
                    totalDurationMs = policy.seconds * 1000L,
                    onConfirmOpen = {
                        confirmGuardedOpen(activeFriction)
                    },
                    onDismiss = {
                        viewModel.dismissFriction()
                    },
                    hapticEngine = hapticEngine,
                )
            }
            is FrictionPolicy.TypedIntention, is FrictionPolicy.SessionBudget -> {
                TypedIntentionSurface(
                    appLabel = activeFriction.app.label,
                    onConfirmOpen = {
                        confirmGuardedOpen(activeFriction)
                    },
                    onDismiss = {
                        viewModel.dismissFriction()
                    },
                    hapticEngine = hapticEngine,
                )
            }
        }
    } else {
        val currentHasSeenFirstRunHint by rememberUpdatedState(hasSeenFirstRunHint)
        val currentOnOpenSettings by rememberUpdatedState(onOpenSettings)
        val currentIsHardenedModeActive by rememberUpdatedState(isHardenedModeActive)
        val currentOnSwipeUpSearch by rememberUpdatedState {
            diagnosticTapTracker.reset()
            hapticEngine.rotaryDetent()
            viewModel.activateSearch()
        }

        val onSearchItemClick: (SearchItem) -> Unit = { item ->
            when (item) {
                is SearchItem.App -> {
                    when (val result = viewModel.evaluateLaunch(item)) {
                        is LaunchResult.Launched -> {
                            val launched = appLauncher.launchApp(item.component)
                            if (launched) {
                                resetSearchAndHideIme()
                            }
                        }
                        is LaunchResult.FrictionRequired -> {
                            hapticEngine.resistanceDetent()
                            val requiresKeyboard = result.policy is FrictionPolicy.TypedIntention ||
                                result.policy is FrictionPolicy.SessionBudget
                            if (!requiresKeyboard) {
                                hideImeAndClearFocus()
                            }
                            viewModel.openFriction(item, result.policy)
                        }
                        is LaunchResult.Blocked -> {
                            hapticEngine.resistanceDetent()
                        }
                    }
                }
                is SearchItem.Action -> {
                    when (item.id) {
                        "settings" -> {
                            resetSearchAndHideIme()
                            onOpenSettings()
                        }
                        "scan" -> {
                            resetSearchAndHideIme()
                            onOpenBarcodeScanner(BarcodeScanPurpose.RUNTIME)
                        }
                        "console_unlock" -> {
                            resetSearchAndHideIme()
                            onOpenSettingsLock()
                        }
                        "wallpaper" -> {
                            resetSearchAndHideIme()
                            showConfirmBlackWallpaperDialog = true
                        }
                        "feedback" -> {
                            resetSearchAndHideIme()
                            onSendFeedback()
                        }
                    }
                }
                is SearchItem.Shortcut -> {
                    when (val result = viewModel.evaluateLaunch(item)) {
                        is LaunchResult.Launched -> {
                            val launched = appLauncher.launchShortcut(
                                item.shortcut.parentComponent,
                                item.shortcut.shortcutId,
                            )
                            if (launched) {
                                resetSearchAndHideIme()
                            }
                        }
                        is LaunchResult.FrictionRequired -> {
                            hapticEngine.resistanceDetent()
                            val requiresKeyboard = result.policy is FrictionPolicy.TypedIntention ||
                                result.policy is FrictionPolicy.SessionBudget
                            if (!requiresKeyboard) {
                                hideImeAndClearFocus()
                            }
                            viewModel.openShortcutFriction(item, result.policy)
                        }
                        is LaunchResult.Blocked -> {
                            hapticEngine.resistanceDetent()
                        }
                    }
                }
            }
        }

        val onSearchItemLongClick: (SearchItem) -> Unit = { item ->
            val targetComponent = when (item) {
                is SearchItem.App -> item.component
                is SearchItem.Shortcut -> item.shortcut.parentComponent
                is SearchItem.Action -> null
            }
            if (targetComponent != null) {
                hapticEngine.resistanceDetent()
                if (viewModel.canOpenAppInfo(targetComponent)) {
                    val opened = appLauncher.openAppInfo(targetComponent)
                    if (opened) {
                        resetSearchAndHideIme()
                    }
                }
            }
        }

        val onQuickActionClick: (QuickActionUiItem) -> Unit = { quickItem ->
            diagnosticTapTracker.reset()
            viewModel.launchQuickAction(quickItem) {
                val launched = if (quickItem.shortcutId != null) {
                    appLauncher.launchShortcut(quickItem.component, quickItem.shortcutId)
                } else {
                    appLauncher.launchApp(quickItem.component)
                }
                if (launched) {
                    resetSearchAndHideIme()
                }
            }
        }

        @OptIn(ExperimentalComposeUiApi::class)
        Box(
            modifier = modifier
                .fillMaxSize()
                .semantics { testTagsAsResourceId = true },
        ) {
            val homeAppearance = remember(uiState.generalSettings) {
                HomeAppearanceSpec.fromGeneralSettings(uiState.generalSettings)
            }
            CompositionLocalProvider(LocalHomeAppearance provides homeAppearance) {
                DryToastHomeCanvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag(HOME_CANVAS_TEST_TAG)
                        .detectBareCanvasDiagnosticTaps(
                            enabled = !inSearch &&
                                !showCapabilityFaultSheet &&
                                !showConfirmBlackWallpaperDialog &&
                                !showHelpSheet,
                            tracker = diagnosticTapTracker,
                            onTriggered = {
                                showHomeDiagnosticToast(
                                    context = context,
                                    isHardenedModeActive = currentIsHardenedModeActive
                                        ?: viewModel.isHardenedModeActive(),
                                )
                            },
                        )
                        .swipeUpToOpenSearch(
                            enabled = !inSearch,
                            onSwipeUp = { currentOnSwipeUpSearch() },
                        )
                        .customLongClickable(
                            longPressTimeoutMillis = SETTINGS_LONG_PRESS_TIMEOUT_MS,
                            onLongClickLabel = stringResource(R.string.action_open_dry_toast_settings),
                            onLongClick = {
                                diagnosticTapTracker.reset()
                                hapticEngine.rotaryDetent()
                                if (!currentHasSeenFirstRunHint) {
                                    viewModel.markFirstRunHintSeen()
                                }
                                currentOnOpenSettings()
                            },
                        ),
                    statusText = effectiveStatusText,
                    activeProfiles = uiState.activeProfiles,
                    hasCapabilityIssues = uiState.capabilityIssues.isNotEmpty(),
                    onCapabilityFaultClick = {
                        diagnosticTapTracker.reset()
                        showCapabilityFaultSheet = true
                    },
                    showDialerIcon = uiState.generalSettings.showDialerIcon && !inSearch && !isImeVisible,
                    onDialerClick = {
                        diagnosticTapTracker.reset()
                        hapticEngine.rotaryDetent()
                        val launched = appLauncher.launchDialer()
                        if (launched) {
                            resetSearchAndHideIme()
                        }
                    },
                    showHelpIcon = uiState.generalSettings.showHelpIcon && !inSearch && !isImeVisible,
                    onHelpClick = {
                        diagnosticTapTracker.reset()
                        hapticEngine.rotaryDetent()
                        showHelpSheet = true
                    },
                    showSettingsIcon = uiState.generalSettings.showSettingsIcon &&
                        !uiState.isSettingsLocked &&
                        !inSearch &&
                        !isImeVisible,
                    onSettingsClick = {
                        diagnosticTapTracker.reset()
                        hapticEngine.rotaryDetent()
                        if (!currentHasSeenFirstRunHint) {
                            viewModel.markFirstRunHintSeen()
                        }
                        currentOnOpenSettings()
                    },
                    showScanIcon = uiState.shouldShowHomeScanButton(hasCameraHardware) &&
                        !inSearch &&
                        !isImeVisible,
                    onScanClick = {
                        diagnosticTapTracker.reset()
                        hapticEngine.rotaryDetent()
                        onOpenBarcodeScanner(BarcodeScanPurpose.RUNTIME)
                    },
                    onActiveProfilesBadgeClick = if (uiState.isLatchedByBarcodeTrigger && hasCameraHardware) {
                        {
                            diagnosticTapTracker.reset()
                            hapticEngine.rotaryDetent()
                            onOpenBarcodeScanner(BarcodeScanPurpose.RUNTIME)
                        }
                    } else {
                        null
                    },
                    contentTopSpacing = 24.dp,
                    onTimeTick = {
                        antiMetricsRepository?.refreshForCurrentDate()
                        viewModel.refreshScheduleEvaluation()
                    },
                    secondaryPaneContent = {
                        DryToastSearchListPane(
                            query = uiState.query,
                            results = uiState.results,
                            isSearchActive = inSearch,
                            listState = searchListState,
                            quickActions = uiState.quickActions,
                            onQuickActionClick = onQuickActionClick,
                            onItemClick = onSearchItemClick,
                            onItemLongClick = onSearchItemLongClick,
                            hapticEngine = hapticEngine,
                        )
                    },
                    bottomBannerContent = run {
                        val showDefaultLauncherPrompt = !isDefaultLauncher && !inSearch && !isImeVisible
                        val activeSetupPrompt = uiState.homeSetupPrompt
                            ?.takeIf { !showDefaultLauncherPrompt && !inSearch && !isImeVisible }
                        val activeRatingVariant = (ratingPromptCopyVariantOverride ?: collectedRatingVariant)
                            ?.takeIf {
                                !showDefaultLauncherPrompt &&
                                    !inSearch &&
                                    !isImeVisible &&
                                    activeSetupPrompt == null
                            }
                        when {
                            showDefaultLauncherPrompt -> {
                                {
                                    HomeDefaultLauncherCallout(
                                        onSetDefaultLauncher = {
                                            diagnosticTapTracker.reset()
                                            hapticEngine.rotaryDetent()
                                            onRequestDefaultLauncher()
                                        },
                                    )
                                }
                            }
                            activeSetupPrompt != null -> {
                                {
                                    HomeNextStepCallout(
                                        promptKind = activeSetupPrompt,
                                        onActivate = { kind ->
                                            diagnosticTapTracker.reset()
                                            hapticEngine.rotaryDetent()
                                            onActivateHomeSetupPrompt(kind)
                                        },
                                        onDismiss = {
                                            diagnosticTapTracker.reset()
                                            hapticEngine.rotaryDetent()
                                            viewModel.dismissHomeSetupPrompt()
                                            ratingPromptController?.onSetupPromptDismissed()
                                        },
                                    )
                                }
                            }
                            activeRatingVariant != null -> {
                                {
                                    HomeRatingCallout(
                                        copyVariantIndex = activeRatingVariant,
                                        onRateTapped = {
                                            diagnosticTapTracker.reset()
                                            hapticEngine.rotaryDetent()
                                            ratingPromptController?.markDismissedOrRated()
                                            if (onRateOnPlay != null) {
                                                onRateOnPlay()
                                            } else {
                                                com.garan.drytoast.ui.settings.PlayStoreIntentFactory
                                                    .launchRateOnPlay(context)
                                            }
                                        },
                                        onDismiss = {
                                            diagnosticTapTracker.reset()
                                            hapticEngine.rotaryDetent()
                                            ratingPromptController?.markDismissedOrRated()
                                            onDismissRatingPrompt?.invoke()
                                        },
                                    )
                                }
                            }
                            else -> null
                        }
                    },
                ) {
                    DryToastSearchInputBar(
                        query = uiState.query,
                        onQueryChange = viewModel::onQueryChanged,
                        results = uiState.results,
                        onItemClick = onSearchItemClick,
                        isSearchActive = inSearch,
                        onActivateSearch = viewModel::activateSearch,
                        hapticEngine = hapticEngine,
                    )
                }
            }

            if (showCapabilityFaultSheet && uiState.capabilityIssues.isNotEmpty()) {
                CapabilityFaultBottomSheet(
                    issues = uiState.capabilityIssues,
                    onGrantPermission = { capability ->
                        showCapabilityFaultSheet = false
                        onResolveCapabilityIssue(capability)
                    },
                    onDismiss = { showCapabilityFaultSheet = false },
                )
            }

            if (showHelpSheet) {
                HomeHelpBottomSheet(
                    onDismiss = { showHelpSheet = false },
                    onOpenDocumentation = onOpenDocumentation ?: { docsUrl ->
                        val intent = android.content.Intent(
                            android.content.Intent.ACTION_VIEW,
                            android.net.Uri.parse(docsUrl),
                        ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                        ExternalIntentGatekeeper.launchIfAllowed(
                            context = context,
                            intent = intent,
                            isPackageBlocked = viewModel::isExternalPackageBlocked,
                            onBlocked = hapticEngine::resistanceDetent,
                        )
                        Unit
                    },
                    onOpenSettings = {
                        showHelpSheet = false
                        diagnosticTapTracker.reset()
                        hapticEngine.rotaryDetent()
                        if (!currentHasSeenFirstRunHint) {
                            viewModel.markFirstRunHintSeen()
                        }
                        currentOnOpenSettings()
                    },
                )
            }

            if (showConfirmBlackWallpaperDialog) {
                AlertDialog(
                    onDismissRequest = { showConfirmBlackWallpaperDialog = false },
                    title = {
                        Text(text = stringResource(R.string.dialog_black_wallpaper_title))
                    },
                    text = {
                        Text(text = stringResource(R.string.dialog_black_wallpaper_message))
                    },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                showConfirmBlackWallpaperDialog = false
                                onApplyPureBlackWallpaper()
                            },
                        ) {
                            Text(text = stringResource(R.string.action_apply))
                        }
                    },
                    dismissButton = {
                        TextButton(
                            onClick = { showConfirmBlackWallpaperDialog = false },
                        ) {
                            Text(text = stringResource(R.string.action_cancel))
                        }
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
internal fun CapabilityFaultBottomSheet(
    issues: ImmutableList<ProfileCapabilityIssue>,
    onGrantPermission: (ProfileCapability) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val primaryCapability = issues.firstOrNull()?.missingCapabilities?.firstOrNull()
        ?: ProfileCapability.EXACT_ALARM

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
        modifier = Modifier.semantics { testTagsAsResourceId = true },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 24.dp)
                .padding(bottom = 24.dp)
                .testTag(CAPABILITY_FAULT_SHEET_TEST_TAG),
        ) {
            Text(
                text = stringResource(R.string.capability_fault_sheet_title),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.capability_fault_sheet_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(12.dp))

            val exactAlarmLabel = stringResource(R.string.capability_fault_exact_alarm)
            val backgroundLocationLabel = stringResource(R.string.capability_fault_background_location)
            val nfcHardwareLabel = stringResource(R.string.capability_fault_nfc_hardware)
            val cameraAccessLabel = stringResource(R.string.capability_fault_camera_access)

            issues.forEach { issue ->
                val issueCapability = issue.missingCapabilities.firstOrNull() ?: primaryCapability
                ListItem(
                    leadingContent = {
                        ActiveProfileSquareBadge(profile = issue.profile)
                    },
                    headlineContent = {
                        Text(
                            text = issue.profile.name,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    },
                    supportingContent = {
                        Text(
                            text = issue.missingCapabilities.joinToString(", ") { cap ->
                                when (cap) {
                                    ProfileCapability.EXACT_ALARM -> exactAlarmLabel
                                    ProfileCapability.BACKGROUND_LOCATION -> backgroundLocationLabel
                                    ProfileCapability.NFC_HARDWARE_ENABLED -> nfcHardwareLabel
                                    ProfileCapability.CAMERA_ACCESS -> cameraAccessLabel
                                }
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.clickable { onGrantPermission(issueCapability) },
                )
            }

            Spacer(modifier = Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, androidx.compose.ui.Alignment.End),
            ) {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag(CAPABILITY_FAULT_DISMISS_BUTTON_TEST_TAG),
                ) {
                    Text(stringResource(R.string.action_dismiss))
                }
                Button(
                    onClick = { onGrantPermission(primaryCapability) },
                    modifier = Modifier.testTag(CAPABILITY_FAULT_GRANT_BUTTON_TEST_TAG),
                ) {
                    Text(stringResource(R.string.action_grant_permission))
                }
            }
        }
    }
}

/**
 * Self-contained custom long-press modifier that waits [longPressTimeoutMillis] before invoking
 * [onLongClick] without mutating [androidx.compose.ui.platform.LocalViewConfiguration] on the
 * layout hierarchy. Keeps [onLongClick] via [rememberUpdatedState] so recompositions (such as
 * minute clock ticks) never cancel an in-progress hold.
 */
@Composable
internal fun Modifier.customLongClickable(
    longPressTimeoutMillis: Long = SETTINGS_LONG_PRESS_TIMEOUT_MS,
    onLongClickLabel: String? = null,
    onLongClick: () -> Unit,
): Modifier {
    val latestOnLongClick by rememberUpdatedState(onLongClick)
    return this
        .semantics {
            onLongClick(label = onLongClickLabel) {
                latestOnLongClick()
                true
            }
        }
        .pointerInput(longPressTimeoutMillis) {
            awaitEachGesture {
                val down = awaitFirstDown()
                val touchSlop = viewConfiguration.touchSlop
                val releasedOrCancelledEarly = withTimeoutOrNull(longPressTimeoutMillis) {
                    while (true) {
                        val event = awaitPointerEvent()
                        if (event.changes.none { it.pressed }) {
                            return@withTimeoutOrNull true
                        }
                        if (event.changes.any { it.isConsumed }) {
                            return@withTimeoutOrNull true
                        }
                        val activeChange = event.changes.firstOrNull { it.id == down.id } ?: event.changes.first()
                        if ((activeChange.position - down.position).getDistance() > touchSlop) {
                            return@withTimeoutOrNull true
                        }
                    }
                    @Suppress("UNREACHABLE_CODE")
                    true
                }
                if (releasedOrCancelledEarly == null) {
                    latestOnLongClick()
                    do {
                        val event = awaitPointerEvent()
                        event.changes.forEach { it.consume() }
                    } while (event.changes.any { it.pressed })
                }
            }
        }
}

/**
 * Detects an upward vertical swipe anywhere on the home canvas to activate search.
 *
 * Yields cleanly to child taps, 3-second long presses, and scrollable children by leaving the
 * initial down event unconsumed and aborting if a child consumes vertical drag movement.
 */
internal fun Modifier.swipeUpToOpenSearch(
    enabled: Boolean,
    drytoast: Dp = SWIPE_UP_SEARCH_drytoast,
    onSwipeUp: () -> Unit,
): Modifier = if (!enabled) {
    this
} else {
    pointerInput(drytoast) {
        val dryToastPx = drytoast.toPx()
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            var triggered = false
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) break
                if (triggered) {
                    change.consume()
                    continue
                }
                if (change.isConsumed) {
                    break
                }
                val dx = change.position.x - down.position.x
                val dy = change.position.y - down.position.y
                if (dy <= -dryToastPx && abs(dy) > abs(dx)) {
                    change.consume()
                    triggered = true
                    onSwipeUp()
                }
            }
        }
    }
}
