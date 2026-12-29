package com.garan.drytoast.ui.search

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.garan.drytoast.ui.theme.DryToastTheme
import kotlinx.collections.immutable.persistentListOf
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DryToastSearchPlaceholderTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun idleShowsSwipeHintAndActiveShowsTypeToLaunch() {
        var isSearchActive by mutableStateOf(false)

        composeRule.setContent {
            DryToastTheme(darkTheme = true) {
                DryToastSearchSurface(
                    query = "",
                    onQueryChange = {},
                    results = persistentListOf(),
                    onItemClick = {},
                    isSearchActive = isSearchActive,
                    onActivateSearch = { isSearchActive = true },
                )
            }
        }

        composeRule.onNodeWithText("Swipe up or type...").assertIsDisplayed()
        composeRule.onNodeWithText("Type to launch...").assertDoesNotExist()

        composeRule.onNodeWithText("Swipe up or type...").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Type to launch...").assertIsDisplayed()
        composeRule.onNodeWithText("Swipe up or type...").assertDoesNotExist()
    }
}
