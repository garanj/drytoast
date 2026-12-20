package com.garan.drytoast.ui.onboarding

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.garan.drytoast.R
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.InstalledApp
import com.garan.drytoast.core.port.HapticEngine
import com.garan.drytoast.core.port.NoOpHapticEngine
import com.garan.drytoast.ui.motion.DryToastMotion
import com.garan.drytoast.ui.settings.DryToastIcons
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableSet
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

object OnboardingTestTags {
    const val ROOT = "onboarding_root"
    const val HEADER_CONTAINER = "onboarding_header_container"
    const val FOOTER_CONTAINER = "onboarding_footer_container"
    const val PAGE_CONTENT = "onboarding_page_content"
    const val PAGER = "onboarding_pager"
    const val STEP_INDICATOR = "onboarding_step_indicator"
    const val BACK_BUTTON = "onboarding_back_button"
    const val SKIP_BUTTON = "onboarding_skip_button"
    const val NEXT_BUTTON = "onboarding_next_button"
    const val SET_DEFAULT_LAUNCHER_BUTTON = "onboarding_set_default_launcher_button"
    const val FINISH_BUTTON = "onboarding_finish_button"
    const val DEFAULT_LAUNCHER_STATUS = "onboarding_default_launcher_status"
    const val ROLE_REQUIRED_WARNING = "onboarding_role_required_warning"
    const val QUICK_ACTIONS_COUNTER = "onboarding_quick_actions_counter"
    const val QUICK_ACTIONS_FILTER_INPUT = "onboarding_quick_actions_filter_input"
    const val QUICK_ACTION_CANDIDATE_PREFIX = "onboarding_quick_action_candidate_"
    const val GUARD_COUNTER = "onboarding_guard_counter"
    const val GUARD_FILTER_INPUT = "onboarding_guard_filter_input"
    const val GUARD_CANDIDATE_PREFIX = "onboarding_guard_candidate_"

    fun quickActionCandidate(quickActionKey: String): String = QUICK_ACTION_CANDIDATE_PREFIX + quickActionKey

    fun guardCandidate(componentId: String): String = GUARD_CANDIDATE_PREFIX + componentId
}

internal const val ONBOARDING_PAGE_COUNT = 4
internal const val ONBOARDING_QUICK_ACTIONS_PAGE_INDEX = 1
internal const val ONBOARDING_GUARD_DISTRACTIONS_PAGE_INDEX = 2
internal val ONBOARDING_CEREMONIAL_MAX_WIDTH = 600.dp
private val ONBOARDING_MAX_WIDTH = ONBOARDING_CEREMONIAL_MAX_WIDTH

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun OnboardingScreen(
    isDefaultLauncher: Boolean,
    onRequestDefaultLauncher: () -> Unit,
    onCompleteOnboarding: () -> Unit,
    modifier: Modifier = Modifier,
    showRoleRequiredWarning: Boolean = false,
    hapticEngine: HapticEngine = NoOpHapticEngine,
    initialPage: Int = 0,
    availableApps: ImmutableList<InstalledApp> = persistentListOf(),
    gamePackageNames: ImmutableSet<String> = persistentSetOf(),
    selectedQuickActions: ImmutableList<InstalledApp> = persistentListOf(),
    selectedGuardedComponents: ImmutableSet<ComponentKey> = persistentSetOf(),
    dialerPackageName: String? = null,
    onRequestLoadApps: () -> Unit = {},
    onQuickActionsChanged: (List<InstalledApp>) -> Unit = {},
    onEnterGuardDistractionsStep: () -> Unit = {},
    onGuardedComponentsChanged: (Set<ComponentKey>) -> Unit = {},
) {
    val clampedInitialPage = initialPage.coerceIn(0, ONBOARDING_PAGE_COUNT - 1)
    val pagerState = rememberPagerState(
        initialPage = clampedInitialPage,
        pageCount = { ONBOARDING_PAGE_COUNT },
    )
    val coroutineScope = rememberCoroutineScope()

    LaunchedEffect(clampedInitialPage) {
        if (pagerState.currentPage != clampedInitialPage) {
            pagerState.scrollToPage(clampedInitialPage)
        }
    }

    LaunchedEffect(pagerState.currentPage) {
        if (pagerState.currentPage == ONBOARDING_QUICK_ACTIONS_PAGE_INDEX ||
            pagerState.currentPage == ONBOARDING_GUARD_DISTRACTIONS_PAGE_INDEX
        ) {
            onRequestLoadApps()
        }
    }

    LaunchedEffect(pagerState.currentPage, availableApps.isNotEmpty()) {
        if (pagerState.currentPage == ONBOARDING_GUARD_DISTRACTIONS_PAGE_INDEX && availableApps.isNotEmpty()) {
            onEnterGuardDistractionsStep()
        }
    }

    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.currentPage }
            .drop(1)
            .collect {
                hapticEngine.rotaryDetent()
            }
    }

    BackHandler(enabled = pagerState.currentPage > 0 || isDefaultLauncher) {
        if (pagerState.currentPage > 0) {
            coroutineScope.launch {
                pagerState.animateScrollToPage(
                    page = pagerState.currentPage - 1,
                    animationSpec = DryToastMotion.opticalTween(DryToastMotion.SHUTTER_OPEN_DURATION_MS),
                )
            }
        }
    }

    val isCompactHeight = LocalConfiguration.current.screenHeightDp < 440

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .semantics { testTagsAsResourceId = true }
            .testTag(OnboardingTestTags.ROOT),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.background)
                    .statusBarsPadding(),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = ONBOARDING_MAX_WIDTH)
                        .fillMaxWidth()
                        .testTag(OnboardingTestTags.HEADER_CONTAINER),
                ) {
                    OnboardingHeaderBar(
                        currentPage = pagerState.currentPage,
                        totalPages = ONBOARDING_PAGE_COUNT,
                        compact = isCompactHeight,
                    )
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant,
                        thickness = 1.dp,
                    )
                }
            }
        },
        bottomBar = {
            val isSkippableStep = pagerState.currentPage == ONBOARDING_QUICK_ACTIONS_PAGE_INDEX ||
                pagerState.currentPage == ONBOARDING_GUARD_DISTRACTIONS_PAGE_INDEX
            OnboardingBottomBar(
                currentPage = pagerState.currentPage,
                totalPages = ONBOARDING_PAGE_COUNT,
                isDefaultLauncher = isDefaultLauncher,
                compact = isCompactHeight,
                onPreviousPage = {
                    coroutineScope.launch {
                        pagerState.animateScrollToPage(
                            page = (pagerState.currentPage - 1).coerceAtLeast(0),
                            animationSpec = DryToastMotion.opticalTween(
                                DryToastMotion.SHUTTER_OPEN_DURATION_MS,
                            ),
                        )
                    }
                },
                onNextPage = {
                    coroutineScope.launch {
                        pagerState.animateScrollToPage(
                            page = (pagerState.currentPage + 1).coerceAtMost(ONBOARDING_PAGE_COUNT - 1),
                            animationSpec = DryToastMotion.opticalTween(
                                DryToastMotion.SHUTTER_OPEN_DURATION_MS,
                            ),
                        )
                    }
                },
                showSkip = isSkippableStep,
                onSkipPage = {
                    hapticEngine.rotaryDetent()
                    when (pagerState.currentPage) {
                        ONBOARDING_QUICK_ACTIONS_PAGE_INDEX -> onQuickActionsChanged(emptyList())
                        ONBOARDING_GUARD_DISTRACTIONS_PAGE_INDEX -> onGuardedComponentsChanged(emptySet())
                    }
                    coroutineScope.launch {
                        pagerState.animateScrollToPage(
                            page = (pagerState.currentPage + 1).coerceAtMost(ONBOARDING_PAGE_COUNT - 1),
                            animationSpec = DryToastMotion.opticalTween(
                                DryToastMotion.SHUTTER_OPEN_DURATION_MS,
                            ),
                        )
                    }
                },
                onRequestDefaultLauncher = {
                    hapticEngine.rotaryDetent()
                    onRequestDefaultLauncher()
                },
                onCompleteOnboarding = {
                    hapticEngine.targetSnap()
                    onCompleteOnboarding()
                },
            )
        },
    ) { innerPadding ->
        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .testTag(OnboardingTestTags.PAGER),
        ) { page ->
            when (page) {
                0 -> InstrumentPhilosophyPage()
                1 -> OnboardingQuickActionsPage(
                    availableApps = availableApps,
                    selectedQuickActions = selectedQuickActions,
                    dialerPackageName = dialerPackageName,
                    hapticEngine = hapticEngine,
                    onQuickActionsChanged = onQuickActionsChanged,
                )
                2 -> OnboardingGuardDistractionsPage(
                    availableApps = availableApps,
                    gamePackageNames = gamePackageNames,
                    pinnedQuickActions = selectedQuickActions,
                    selectedGuardedComponents = selectedGuardedComponents,
                    dialerPackageName = dialerPackageName,
                    hapticEngine = hapticEngine,
                    onGuardedComponentsChanged = onGuardedComponentsChanged,
                )
                3 -> SetDefaultLauncherPage(
                    isDefaultLauncher = isDefaultLauncher,
                    showRoleRequiredWarning = showRoleRequiredWarning,
                )
            }
        }
    }
}

@Composable
private fun OnboardingBottomBar(
    currentPage: Int,
    totalPages: Int,
    isDefaultLauncher: Boolean,
    onPreviousPage: () -> Unit,
    onNextPage: () -> Unit,
    onRequestDefaultLauncher: () -> Unit,
    onCompleteOnboarding: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    showSkip: Boolean = false,
    onSkipPage: () -> Unit = {},
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .navigationBarsPadding(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = ONBOARDING_MAX_WIDTH)
                .fillMaxWidth()
                .testTag(OnboardingTestTags.FOOTER_CONTAINER),
        ) {
            HorizontalDivider(
                color = MaterialTheme.colorScheme.outlineVariant,
                thickness = 1.dp,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = if (compact) 10.dp else 16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (currentPage > 0) {
                    OutlinedButton(
                        onClick = onPreviousPage,
                        shape = RoundedCornerShape(2.dp),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag(OnboardingTestTags.BACK_BUTTON),
                    ) {
                        Text(
                            text = stringResource(R.string.onboarding_back),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                } else {
                    Spacer(modifier = Modifier.width(1.dp))
                }

                if (currentPage < totalPages - 1) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (showSkip) {
                            TextButton(
                                onClick = onSkipPage,
                                shape = RoundedCornerShape(2.dp),
                                modifier = Modifier
                                    .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                    .testTag(OnboardingTestTags.SKIP_BUTTON),
                            ) {
                                Text(
                                    text = stringResource(R.string.onboarding_skip),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                        }
                        OnboardingPrimaryButton(
                            text = stringResource(R.string.onboarding_next),
                            testTag = OnboardingTestTags.NEXT_BUTTON,
                            onClick = onNextPage,
                        )
                    }
                } else if (isDefaultLauncher) {
                    OnboardingPrimaryButton(
                        text = stringResource(R.string.onboarding_enter_drytoast),
                        testTag = OnboardingTestTags.FINISH_BUTTON,
                        onClick = onCompleteOnboarding,
                    )
                } else {
                    OnboardingPrimaryButton(
                        text = stringResource(R.string.onboarding_set_default_launcher),
                        testTag = OnboardingTestTags.SET_DEFAULT_LAUNCHER_BUTTON,
                        onClick = onRequestDefaultLauncher,
                    )
                }
            }
        }
    }
}

@Composable
private fun OnboardingPrimaryButton(
    text: String,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Button(
        onClick = onClick,
        shape = RoundedCornerShape(2.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
        ),
        modifier = modifier
            .defaultMinSize(minHeight = 48.dp)
            .testTag(testTag),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun OnboardingHeaderBar(
    currentPage: Int,
    totalPages: Int,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val stepText = stringResource(R.string.onboarding_step_indicator_format, currentPage + 1, totalPages)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = if (compact) 10.dp else 16.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stepText,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            letterSpacing = 1.5.sp,
            modifier = Modifier.testTag(OnboardingTestTags.STEP_INDICATOR),
        )

        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            repeat(totalPages) { index ->
                val active = index <= currentPage
                Box(
                    modifier = Modifier
                        .width(16.dp)
                        .height(2.dp)
                        .background(
                            if (active) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.outlineVariant
                            },
                        ),
                )
            }
        }
    }
}

@Composable
private fun InstrumentPhilosophyPage() {
    OnboardingPageContainer(
        eyebrow = stringResource(R.string.onboarding_p1_eyebrow),
        title = stringResource(R.string.onboarding_p1_title),
        subtitle = stringResource(R.string.onboarding_p1_subtitle),
        body = stringResource(R.string.onboarding_p1_body),
    ) {
        OnboardingCalloutItem(
            label = stringResource(R.string.onboarding_p1_item1_label),
            description = stringResource(R.string.onboarding_p1_item1_desc),
        )
        OnboardingCalloutItem(
            label = stringResource(R.string.onboarding_p1_item2_label),
            description = stringResource(R.string.onboarding_p1_item2_desc),
        )
        OnboardingCalloutItem(
            label = stringResource(R.string.onboarding_p1_item3_label),
            description = stringResource(R.string.onboarding_p1_item3_desc),
        )
    }
}

@Composable
private fun SetDefaultLauncherPage(isDefaultLauncher: Boolean, showRoleRequiredWarning: Boolean) {
    OnboardingPageContainer(
        eyebrow = stringResource(R.string.onboarding_quick_start_step4_eyebrow),
        title = stringResource(R.string.onboarding_p6_title),
        subtitle = stringResource(R.string.onboarding_p6_subtitle),
        body = stringResource(R.string.onboarding_p6_body),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .padding(horizontal = 16.dp, vertical = 18.dp)
                .testTag(OnboardingTestTags.DEFAULT_LAUNCHER_STATUS),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (isDefaultLauncher) {
                Icon(
                    imageVector = DryToastIcons.Check,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(end = 8.dp),
                )
            }
            Text(
                text = if (isDefaultLauncher) {
                    stringResource(R.string.onboarding_default_launcher_active)
                } else {
                    stringResource(R.string.onboarding_default_launcher_pending)
                },
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                color = if (isDefaultLauncher) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }

        if (showRoleRequiredWarning && !isDefaultLauncher) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.onboarding_default_launcher_required_warning),
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(OnboardingTestTags.ROLE_REQUIRED_WARNING),
            )
        }
    }
}

@Composable
private fun OnboardingPageContainer(
    eyebrow: String,
    title: String,
    subtitle: String,
    body: String,
    content: @Composable () -> Unit,
) {
    val isCompactHeight = LocalConfiguration.current.screenHeightDp < 440
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = ONBOARDING_MAX_WIDTH)
                .fillMaxSize()
                .imePadding()
                .testTag(OnboardingTestTags.PAGE_CONTENT)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = if (isCompactHeight) 16.dp else 24.dp),
        ) {
            Text(
                text = eyebrow,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                letterSpacing = 1.5.sp,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(if (isCompactHeight) 12.dp else 16.dp))
            Text(
                text = body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(if (isCompactHeight) 16.dp else 24.dp))
            content()
        }
    }
}

@Composable
private fun OnboardingCalloutItem(label: String, description: String) {
    Column(modifier = Modifier.fillMaxWidth()) {
        HorizontalDivider(
            color = MaterialTheme.colorScheme.outlineVariant,
            thickness = 1.dp,
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 14.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
