package com.garan.drytoast.ui.search

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.garan.drytoast.core.model.AppAccessState
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.search.MatchType
import com.garan.drytoast.core.search.SearchItem
import com.garan.drytoast.core.search.SearchResult
import com.garan.drytoast.ui.theme.DryToastTheme
import com.google.common.truth.Truth.assertThat
import kotlinx.collections.immutable.persistentListOf
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DryToastSearchActionRowTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun searchSurface_distinguishesActionsWithCommandGlyphAndKeycapBadgeFromApps() {
        val clickedItems = mutableListOf<SearchItem>()
        val systemSettingsKey = ComponentKey("com.android.settings", "Settings", 0L)
        val results = persistentListOf(
            SearchResult(
                item = SearchItem.App(systemSettingsKey, "Settings", AppAccessState.Direct),
                score = 1_000_000,
                matchType = MatchType.EXACT,
            ),
            SearchResult(
                item = SearchItem.Action("settings", "Dry Toast Settings"),
                score = 1_000_000,
                matchType = MatchType.EXACT,
            ),
        )

        composeRule.setContent {
            DryToastTheme {
                DryToastSearchSurface(
                    query = "settings",
                    onQueryChange = {},
                    results = results,
                    onItemClick = { clickedItems.add(it) },
                )
            }
        }

        // App row renders plain label without action icon or [ACTION] badge
        composeRule.onNodeWithText("Settings").assertIsDisplayed()
        // Action row renders leading command prompt icon + label + [ACTION] keycap pill
        composeRule.onNodeWithTag("search_action_icon_settings", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("search_action_badge_settings", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("ACTION", useUnmergedTree = true).assertIsDisplayed()

        composeRule.onNodeWithText("Dry Toast Settings").performClick()
        assertThat(clickedItems).containsExactly(SearchItem.Action("settings", "Dry Toast Settings"))
    }

    @Test
    fun searchResultRow_at200PercentFontScale_stacksActionBadgeCleanlyWithoutOverflow() {
        val actionResult = SearchResult(
            item = SearchItem.Action("wallpaper", "Set Pure Black Wallpaper"),
            score = 800_000,
            matchType = MatchType.PREFIX,
        )

        composeRule.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.FontScale(2.0f)) {
                DryToastTheme {
                    SearchResultRow(
                        result = actionResult,
                        onClick = {},
                        modifier = Modifier.width(320.dp),
                    )
                }
            }
        }

        val labelBounds = composeRule.onNodeWithText("Set Pure Black Wallpaper", useUnmergedTree = true)
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        val badgeBounds = composeRule.onNodeWithTag("search_action_badge_wallpaper", useUnmergedTree = true)
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()

        assertThat(labelBounds.right).isAtMost(320.dp)
        assertThat(badgeBounds.right).isAtMost(320.dp)
        assertThat(badgeBounds.top).isAtLeast(labelBounds.bottom)
    }
}
