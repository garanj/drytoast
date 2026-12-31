package com.garan.drytoast.ui.home

import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.garan.drytoast.ui.theme.DarkColorScheme
import com.garan.drytoast.ui.theme.DryToastTheme
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h900dp")
class HomeRatingCalloutTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun homeRatingCallout_rendersVariantCopy_hasAccessible48dpTargets_andFiresCallbacks() {
        var ratedCount = 0
        var dismissedCount = 0

        composeTestRule.setContent {
            DryToastTheme {
                HomeRatingCallout(
                    copyVariantIndex = 0,
                    onRateTapped = { ratedCount++ },
                    onDismiss = { dismissedCount++ },
                )
            }
        }

        composeTestRule.onNodeWithTag(HOME_RATING_CALLOUT_ROOT_TEST_TAG).assertIsDisplayed()
        composeTestRule.onNodeWithText("Quiet phone? · Rate Dry Toast").assertIsDisplayed()
        composeTestRule.onNodeWithTag(HOME_RATING_CALLOUT_ACTION_TEST_TAG)
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        assertThat(ratedCount).isEqualTo(1)

        composeTestRule.onNodeWithTag(HOME_RATING_CALLOUT_DISMISS_TEST_TAG)
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        assertThat(dismissedCount).isEqualTo(1)
    }

    @Test
    fun homeRatingCallout_rendersAllFourDeadpanCopyVariants() {
        val expected = listOf(
            "Quiet phone? · Rate Dry Toast",
            "Still bored? · Rate Dry Toast",
            "Still unbuttered? · Rate on Play",
            "Enjoying the quiet? · Rate on Play",
        )
        composeTestRule.setContent {
            DryToastTheme {
                androidx.compose.foundation.layout.Column {
                    expected.indices.forEach { idx ->
                        HomeRatingCallout(copyVariantIndex = idx, onRateTapped = {}, onDismiss = {})
                    }
                }
            }
        }
        expected.forEach { line ->
            composeTestRule.onNodeWithText(line).assertIsDisplayed()
        }
    }

    @Test
    fun buildRatingCalloutAnnotatedString_highlightsActionSegmentWithPrimaryInkAndMediumWeight() {
        val styled = buildRatingCalloutAnnotatedString(
            rawText = "Quiet phone? · Rate Dry Toast",
            leadColor = DarkColorScheme.onSurfaceVariant,
            actionColor = DarkColorScheme.onSurface,
        )

        assertThat(styled.text).isEqualTo("Quiet phone? · Rate Dry Toast")
        assertThat(styled.spanStyles).hasSize(2)
        assertThat(styled.spanStyles[0].item.color).isEqualTo(DarkColorScheme.onSurfaceVariant)
        assertThat(styled.spanStyles[1].item.color).isEqualTo(DarkColorScheme.onSurface)
        assertThat(styled.spanStyles[1].item.fontWeight).isEqualTo(FontWeight.Medium)
        assertThat(styled.text.substring(styled.spanStyles[1].start, styled.spanStyles[1].end))
            .isEqualTo("Rate Dry Toast")
    }
}
