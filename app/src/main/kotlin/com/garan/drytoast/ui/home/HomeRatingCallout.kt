package com.garan.drytoast.ui.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.garan.drytoast.R
import com.garan.drytoast.core.model.RatingPromptReducer
import com.garan.drytoast.ui.settings.DryToastIcons

const val HOME_RATING_CALLOUT_ROOT_TEST_TAG = "home_rating_callout_root"
const val HOME_RATING_CALLOUT_ACTION_TEST_TAG = "home_rating_callout_action"
const val HOME_RATING_CALLOUT_DISMISS_TEST_TAG = "home_rating_callout_dismiss"
private const val RATING_CALLOUT_SEPARATOR = " · "

internal fun buildRatingCalloutAnnotatedString(
    rawText: String,
    leadColor: androidx.compose.ui.graphics.Color,
    actionColor: androidx.compose.ui.graphics.Color,
): AnnotatedString {
    val sepIndex = rawText.indexOf(RATING_CALLOUT_SEPARATOR)
    return buildAnnotatedString {
        if (sepIndex >= 0) {
            val actionStart = sepIndex + RATING_CALLOUT_SEPARATOR.length
            withStyle(SpanStyle(color = leadColor)) {
                append(rawText.substring(0, actionStart))
            }
            withStyle(SpanStyle(color = actionColor, fontWeight = FontWeight.Medium)) {
                append(rawText.substring(actionStart))
            }
        } else {
            withStyle(SpanStyle(color = actionColor, fontWeight = FontWeight.Medium)) {
                append(rawText)
            }
        }
    }
}

/**
 * Quiet, hairline-separated, auto-expiring Day-4 rating callout tucked into the ambient Home
 * footer above the dialer/help utility row (never shifts Quick Actions).
 *
 * Strictly monochrome, static, zero bordered cards, `48.dp × 48.dp` accessible touch targets, and
 * uncapped `fontScale` text wrapping.
 */
@Composable
internal fun HomeRatingCallout(
    copyVariantIndex: Int,
    onRateTapped: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val labelRes = when (Math.floorMod(copyVariantIndex, RatingPromptReducer.COPY_VARIANT_COUNT)) {
        0 -> R.string.home_rating_prompt_variant_0
        1 -> R.string.home_rating_prompt_variant_1
        2 -> R.string.home_rating_prompt_variant_2
        else -> R.string.home_rating_prompt_variant_3
    }
    val styledLabel = buildRatingCalloutAnnotatedString(
        rawText = stringResource(labelRes),
        leadColor = MaterialTheme.colorScheme.onSurfaceVariant,
        actionColor = MaterialTheme.colorScheme.onSurface,
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag(HOME_RATING_CALLOUT_ROOT_TEST_TAG),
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
            Row(
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 48.dp)
                    .clickable(role = Role.Button, onClick = onRateTapped)
                    .padding(vertical = 8.dp)
                    .testTag(HOME_RATING_CALLOUT_ACTION_TEST_TAG),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = styledLabel,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Icon(
                    imageVector = DryToastIcons.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(16.dp),
                )
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                    .testTag(HOME_RATING_CALLOUT_DISMISS_TEST_TAG),
            ) {
                Icon(
                    imageVector = DryToastIcons.Close,
                    contentDescription = stringResource(R.string.cd_dismiss_rating_prompt),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}
