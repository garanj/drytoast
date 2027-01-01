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
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import com.garan.drytoast.ui.settings.DryToastIcons

const val HOME_DEFAULT_LAUNCHER_PROMPT_ROOT_TEST_TAG = "home_default_launcher_prompt_root"
const val HOME_DEFAULT_LAUNCHER_PROMPT_ACTION_TEST_TAG = "home_default_launcher_prompt_action"

/**
 * Quiet, hairline-separated status callout displayed at the bottom of the ambient Home canvas
 * while Dry Toast is being previewed without holding the system Default Home App (`ROLE_HOME`) role.
 */
@Composable
internal fun HomeDefaultLauncherCallout(onSetDefaultLauncher: () -> Unit, modifier: Modifier = Modifier) {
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
            .testTag(HOME_DEFAULT_LAUNCHER_PROMPT_ROOT_TEST_TAG),
    ) {
        HorizontalDivider(
            color = MaterialTheme.colorScheme.outlineVariant,
            thickness = 1.dp,
        )
        Text(
            text = stringResource(R.string.home_default_launcher_eyebrow),
            style = eyebrowStyle,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp)
                .clickable(role = Role.Button, onClick = onSetDefaultLauncher)
                .padding(bottom = 8.dp)
                .testTag(HOME_DEFAULT_LAUNCHER_PROMPT_ACTION_TEST_TAG),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.home_default_launcher_prompt),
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
