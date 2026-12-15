package com.garan.drytoast.ui.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.garan.drytoast.R
import com.garan.drytoast.core.model.HomeSetupPromptKind
import com.garan.drytoast.ui.settings.DryToastIcons

const val HOME_SETUP_PROMPT_ROOT_TEST_TAG = "home_setup_prompt_root"
const val HOME_SETUP_PROMPT_ACTION_TEST_TAG = "home_setup_prompt_action"
const val HOME_SETUP_PROMPT_DISMISS_TEST_TAG = "home_setup_prompt_dismiss"

/**
 * Quiet, hairline-separated Day-0 setup callout displayed at the bottom of the ambient Home canvas
 * above the dialer/help utility row.
 *
 * Strictly monochrome, static, zero bordered cards, `48.dp × 48.dp` accessible touch targets, and
 * uncapped `fontScale` text wrapping.
 */
@Composable
internal fun HomeNextStepCallout(
    promptKind: HomeSetupPromptKind,
    onActivate: (HomeSetupPromptKind) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val promptText = when (promptKind) {
        HomeSetupPromptKind.PIN_DAILY_TOOLS -> stringResource(R.string.home_setup_prompt_pin_tools)
        HomeSetupPromptKind.SET_UP_FOCUS_PROFILE -> stringResource(R.string.home_setup_prompt_add_profile)
    }
    val baseLabelSmall = MaterialTheme.typography.labelSmall
    val eyebrowStyle = remember(baseLabelSmall) {
        baseLabelSmall.copy(
            letterSpacing = 1.4.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag(HOME_SETUP_PROMPT_ROOT_TEST_TAG),
    ) {
        HorizontalDivider(
            color = MaterialTheme.colorScheme.outlineVariant,
            thickness = 1.dp,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.home_setup_prompt_eyebrow),
                style = eyebrowStyle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                    .testTag(HOME_SETUP_PROMPT_DISMISS_TEST_TAG),
            ) {
                Icon(
                    imageVector = DryToastIcons.Close,
                    contentDescription = stringResource(R.string.cd_dismiss_setup_prompt),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp)
                .clickable(role = Role.Button) { onActivate(promptKind) }
                .padding(bottom = 8.dp)
                .testTag(HOME_SETUP_PROMPT_ACTION_TEST_TAG),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = promptText,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Icon(
                imageVector = DryToastIcons.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}
