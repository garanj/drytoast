package com.garan.drytoast.ui.search

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.garan.drytoast.R
import com.garan.drytoast.ui.home.DryToastHomeCanvas
import com.garan.drytoast.ui.theme.DryToastTheme
import com.google.common.truth.Truth.assertThat
import kotlinx.collections.immutable.persistentListOf
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "hi")
class HindiLocalizationTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun hindiLocale_resolvesHomeSearchPlaceholdersAndTypedIntentionPhrases() {
        val phrases = composeRule.activity.resources.getStringArray(R.array.typed_intention_phrases)
        assertThat(phrases).hasLength(30)
        assertThat(phrases.first()).contains("%s")

        var isSearchActive = false
        composeRule.setContent {
            DryToastTheme(darkTheme = true) {
                DryToastHomeCanvas(
                    timeText = "09:30",
                    dateText = "मंगलवार, 29 दिसंबर",
                    statusText = "",
                    activeProfiles = persistentListOf(),
                ) {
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
        }

        composeRule.onNodeWithText("ऊपर स्वाइप करें या टाइप करें…").assertIsDisplayed()
        composeRule.onNodeWithText("ऊपर स्वाइप करें या टाइप करें…").performClick()
    }
}
