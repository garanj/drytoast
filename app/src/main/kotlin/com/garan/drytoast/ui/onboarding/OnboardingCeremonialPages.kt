package com.garan.drytoast.ui.onboarding

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.garan.drytoast.R
import com.garan.drytoast.ui.friction.CachedToasterScene
import com.garan.drytoast.ui.friction.SLICE_COUNT
import com.garan.drytoast.ui.friction.SLICE_LOWERED_Z_OFFSET
import com.garan.drytoast.ui.settings.DryToastIcons
import com.garan.drytoast.ui.theme.LocalToasterSceneColors

@Composable
internal fun InstrumentPhilosophyPage() {
    val isCompactHeight = LocalConfiguration.current.screenHeightDp < 440
    OnboardingPageContainer(
        eyebrow = stringResource(R.string.onboarding_p1_eyebrow),
        title = stringResource(R.string.onboarding_p1_title),
        subtitle = stringResource(R.string.onboarding_p1_subtitle),
        body = stringResource(R.string.onboarding_p1_body),
    ) {
        if (!isCompactHeight) {
            OnboardingToasterIllustration(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp),
            )
        }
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
internal fun OnboardingToasterIllustration(modifier: Modifier = Modifier) {
    val toasterColors = LocalToasterSceneColors.current
    val previewPoppedCount = 4
    val staticSliceOffsets = remember {
        Array(SLICE_COUNT) { index ->
            Animatable(if (index < previewPoppedCount) 0f else SLICE_LOWERED_Z_OFFSET)
        }
    }
    Box(
        modifier = modifier.testTag(OnboardingTestTags.TOASTER_ILLUSTRATION),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .height(132.dp)
                .aspectRatio(1.25f)
                .drawWithCache {
                    val scene = CachedToasterScene(size.width, size.height)
                    onDrawBehind {
                        scene.drawScene(
                            scope = this,
                            poppedCount = previewPoppedCount,
                            dialFraction = 0.5f,
                            leverFraction = 0.85f,
                            isHolding = true,
                            sliceOffsetsZ = staticSliceOffsets,
                            colors = toasterColors,
                        )
                    }
                },
        )
    }
}

@Composable
internal fun SetDefaultLauncherPage(
    isDefaultLauncher: Boolean,
    showRoleRequiredWarning: Boolean,
    onPreviewHome: () -> Unit,
) {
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

        if (!isDefaultLauncher) {
            Spacer(modifier = Modifier.height(16.dp))
            OutlinedButton(
                onClick = onPreviewHome,
                shape = RoundedCornerShape(2.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag(OnboardingTestTags.PREVIEW_HOME_BUTTON),
            ) {
                Text(
                    text = stringResource(R.string.onboarding_preview_home),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                )
            }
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
                .widthIn(max = ONBOARDING_CEREMONIAL_MAX_WIDTH)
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
            Spacer(modifier = Modifier.height(if (isCompactHeight) 16.dp else 20.dp))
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
                .padding(vertical = 12.dp),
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
