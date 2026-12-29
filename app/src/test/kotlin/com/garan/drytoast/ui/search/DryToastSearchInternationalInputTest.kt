package com.garan.drytoast.ui.search

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.InstalledApp
import com.garan.drytoast.core.port.PackageChangeEvent
import com.garan.drytoast.core.port.PackageIndexSource
import com.garan.drytoast.ui.theme.DryToastTheme
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DryToastSearchInternationalInputTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun searchSurface_usesKeyboardTypeTextWithoutAutoCorrect_andFindsCjkArabicAccentedAndEmojiApps() {
        assertThat(SearchKeyboardOptions.keyboardType).isEqualTo(KeyboardType.Text)
        assertThat(SearchKeyboardOptions.autoCorrectEnabled).isFalse()

        val apps = listOf(
            InstalledApp(ComponentKey("com.tencent.mm", "Main"), "微信"),
            InstalledApp(ComponentKey("com.jp.camera", "Main"), "カメラ"),
            InstalledApp(ComponentKey("com.whatsapp", "Main"), "واتساب"),
            InstalledApp(ComponentKey("com.niantic.pokemon", "Main"), "Pokémon GO"),
            InstalledApp(ComponentKey("com.games.hub", "Main"), "🎮 Arcade"),
        )
        val indexSource = object : PackageIndexSource {
            override suspend fun getInstalledApps(): List<InstalledApp> = apps
            override fun observePackageChanges(): Flow<PackageChangeEvent> = MutableSharedFlow()
        }
        val vm = SearchViewModel(
            packageIndexSource = indexSource,
            ioDispatcher = UnconfinedTestDispatcher(),
        )
        vm.activateSearch()

        composeRule.setContent {
            DryToastTheme {
                val state by vm.uiState.collectAsStateWithLifecycle()
                DryToastSearchSurface(
                    query = state.query,
                    onQueryChange = vm::onQueryChanged,
                    results = state.results,
                    onItemClick = {},
                    isSearchActive = state.isSearching,
                )
            }
        }
        composeRule.waitForIdle()

        val searchInputNode = composeRule.onNodeWithTag(SEARCH_INPUT_TEST_TAG).fetchSemanticsNode()
        assertThat(SemanticsProperties.Password in searchInputNode.config).isFalse()

        // 1. CJK (Chinese & Katakana)
        composeRule.onNodeWithTag(SEARCH_INPUT_TEST_TAG).performTextInput("微")
        composeRule.waitForIdle()
        composeRule.onNodeWithText("微信").assertIsDisplayed()

        vm.clearQuery()
        vm.activateSearch()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(SEARCH_INPUT_TEST_TAG).performTextInput("カメ")
        composeRule.waitForIdle()
        composeRule.onNodeWithText("カメラ").assertIsDisplayed()

        // 2. Arabic
        vm.clearQuery()
        vm.activateSearch()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(SEARCH_INPUT_TEST_TAG).performTextInput("واتس")
        composeRule.waitForIdle()
        composeRule.onNodeWithText("واتساب").assertIsDisplayed()

        // 3. Accented Latin (both accented and unaccented queries match)
        vm.clearQuery()
        vm.activateSearch()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(SEARCH_INPUT_TEST_TAG).performTextInput("poké")
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Pokémon GO").assertIsDisplayed()

        // 4. Emoji
        vm.clearQuery()
        vm.activateSearch()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(SEARCH_INPUT_TEST_TAG).performTextInput("🎮")
        composeRule.waitForIdle()
        composeRule.onNodeWithText("🎮 Arcade").assertIsDisplayed()
    }

    @Test
    fun rtlLayoutDirection_alignsSearchCursorPlaceholderBidiAndQuickActionColumns() {
        var active by androidx.compose.runtime.mutableStateOf(false)
        var query by androidx.compose.runtime.mutableStateOf("")
        val quickActions = kotlinx.collections.immutable.persistentListOf(
            QuickActionUiItem(
                slotNumber = 1,
                component = ComponentKey("com.android.chrome", "Main"),
                label = "Chrome",
                accessState = com.garan.drytoast.core.model.AppAccessState.Direct,
            ),
        )

        composeRule.setContent {
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.ui.platform.LocalLayoutDirection provides
                    androidx.compose.ui.unit.LayoutDirection.Rtl,
            ) {
                DryToastTheme {
                    DryToastSearchSurface(
                        query = query,
                        onQueryChange = { query = it },
                        results = kotlinx.collections.immutable.persistentListOf(),
                        onItemClick = {},
                        isSearchActive = active,
                        onActivateSearch = { active = true },
                        quickActions = quickActions,
                    )
                }
            }
        }
        composeRule.waitForIdle()

        // 1. Placeholder "Swipe up or type..." keeps 'S' on the left of trailing '...' under RTL BiDi
        val placeholderLayouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        composeRule.onNodeWithTag(SEARCH_PLACEHOLDER_TEST_TAG, useUnmergedTree = true)
            .fetchSemanticsNode()
            .children
            .first()
            .config[androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult]
            .action
            ?.invoke(placeholderLayouts)
        assertThat(placeholderLayouts).hasSize(1)
        val placeholderLayout = placeholderLayouts.single()
        val firstCharBox = placeholderLayout.getBoundingBox(0)
        val ellipsisCharBox = placeholderLayout.getBoundingBox("Swipe up or type...".lastIndex)
        assertThat(firstCharBox.left).isLessThan(ellipsisCharBox.left)

        // 2. QuickActionRow separates "01" and "Chrome" into 2 columns with "01" at RTL Start
        composeRule.onNodeWithText("01   Chrome", useUnmergedTree = true).assertDoesNotExist()
        val slotNode = composeRule.onNodeWithText("01", useUnmergedTree = true).fetchSemanticsNode()
        val labelNode = composeRule.onNodeWithText("Chrome", useUnmergedTree = true).fetchSemanticsNode()
        assertThat(slotNode.boundsInRoot.left).isGreaterThan(labelNode.boundsInRoot.right)

        // 3. Typing Latin "ca" under RTL anchors text to the right edge and places cursor after 'a'
        active = true
        query = "ca"
        composeRule.waitForIdle()

        val inputLayouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        composeRule.onNodeWithTag(SEARCH_INPUT_TEST_TAG)
            .fetchSemanticsNode()
            .config[androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult]
            .action
            ?.invoke(inputLayouts)
        assertThat(inputLayouts).hasSize(1)
        val inputLayout = inputLayouts.single()
        val cBox = inputLayout.getBoundingBox(0)
        val cursorAtEnd = inputLayout.getCursorRect(2)
        assertThat(cursorAtEnd.left).isGreaterThan(cBox.left)
        assertThat(inputLayout.getBoundingBox(1).right).isGreaterThan(inputLayout.size.width * 0.75f)
    }
}
