package com.garan.drytoast.ui.settings

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import com.garan.drytoast.core.model.AppRestrictionDefinition
import com.garan.drytoast.core.model.AppRestrictionType
import com.garan.drytoast.core.model.BaseProfileSettings
import com.garan.drytoast.core.model.CustomProfile
import com.garan.drytoast.core.model.ProfileDefaultRule
import com.garan.drytoast.core.model.RestrictionOverride
import com.garan.drytoast.core.model.RestrictionValue
import com.garan.drytoast.core.model.SavedUrlList
import com.garan.drytoast.core.port.ManagedAppSchemaSummary
import com.garan.drytoast.ui.theme.DryToastTheme
import com.google.common.truth.Truth.assertThat
import kotlinx.collections.immutable.persistentListOf
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h900dp")
class AppRestrictionsUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun managedAppsScreen_displaysManagedAppsAndEmptyState() {
        var selectedPkg: String? = null
        composeTestRule.setContent {
            DryToastTheme {
                ManagedAppsScreen(
                    managedApps = persistentListOf(
                        ManagedAppSchemaSummary("com.android.chrome", "Chrome", 18),
                    ),
                    configuredCountByPackage = mapOf("com.android.chrome" to 2),
                    onSelectApp = { pkg, _ -> selectedPkg = pkg },
                    onNavigateToUrlLists = {},
                    onBack = {},
                )
            }
        }

        composeTestRule.onNodeWithTag(RestrictionsTestTags.managedAppRow("com.android.chrome"))
            .assertIsDisplayed()
            .performClick()
        assertThat(selectedPkg).isEqualTo("com.android.chrome")
        composeTestRule.onNodeWithText("2 set · 18 available · com.android.chrome").assertIsDisplayed()
    }

    @Test
    fun urlListsScreen_createsNormalizedListAndShowsReferencingProfilesOnDelete() {
        var savedList: SavedUrlList? = null
        var deletedId: String? = null
        val existingSocial = SavedUrlList("social", "Social Media", listOf("reddit.com", "x.com"))
        val base = BaseProfileSettings(
            appRestrictions = mapOf(
                "com.android.chrome" to mapOf(
                    "URLBlocklist" to RestrictionValue.UrlListRefs(listIds = listOf("social")),
                ),
            ),
        )
        val deepWork = CustomProfile(
            id = "p-work",
            name = "Deep Work",
            priority = 0,
            appRestrictions = mapOf(
                "com.android.chrome" to mapOf(
                    "URLBlocklist" to RestrictionOverride.Set(
                        RestrictionValue.UrlListRefs(listIds = listOf("social")),
                    ),
                ),
            ),
        )

        composeTestRule.setContent {
            DryToastTheme {
                UrlListsScreen(
                    urlLists = persistentListOf(existingSocial),
                    baseProfile = base,
                    customProfiles = persistentListOf(deepWork),
                    onSaveUrlList = { savedList = it },
                    onDeleteUrlList = { deletedId = it },
                    onBack = {},
                )
            }
        }

        // Verify usage summary on card
        composeTestRule.onNodeWithText("Used by: Base defaults, Deep Work").assertIsDisplayed()

        // Create new URL list with hosts-file prefix, comment, and denylisted chrome:// entry
        composeTestRule.onNodeWithTag(RestrictionsTestTags.URL_LISTS_ADD_BUTTON).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(RestrictionsTestTags.URL_LIST_EDITOR_NAME_INPUT)
            .performTextInput("News")
        composeTestRule.onNodeWithTag(RestrictionsTestTags.URL_LIST_EDITOR_ENTRIES_INPUT)
            .performTextInput("# comment\n0.0.0.0 bbc.co.uk\nchrome://policy\nhttps://news.ycombinator.com")
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(RestrictionsTestTags.URL_LIST_EDITOR_DROPPED_DENYLISTED).assertIsDisplayed()
        composeTestRule.onNodeWithTag(RestrictionsTestTags.URL_LIST_EDITOR_FULL_URL_TIP).assertIsDisplayed()
        composeTestRule.onNodeWithTag(RestrictionsTestTags.URL_LIST_EDITOR_SAVE_BUTTON)
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()

        assertThat(savedList?.name).isEqualTo("News")
        assertThat(savedList?.entries).containsExactly("bbc.co.uk", "https://news.ycombinator.com").inOrder()

        // Delete existing list -> D5 confirmation names Base defaults & Deep Work
        composeTestRule.onNodeWithTag(RestrictionsTestTags.urlListDelete("social")).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(RestrictionsTestTags.URL_LIST_DELETE_DIALOG).assertIsDisplayed()
        composeTestRule.onNodeWithText(
            "“Social Media” is used by Base defaults, Deep Work. Deleting it removes those references " +
                "and reverts empty rules to Inherit / Not set.",
        ).assertIsDisplayed()
        composeTestRule.onNodeWithTag(RestrictionsTestTags.URL_LIST_DELETE_CONFIRM).performClick()
        assertThat(deletedId).isEqualTo("social")
    }

    @Test
    fun appRestrictionEditorScreen_filtersEditsChoiceAndShowsAllowAllNoticeAndUrlOverflow() {
        val bigListA = SavedUrlList("big-a", "Big A", (1..600).map { "a$it.example.com" })
        val bigListB = SavedUrlList("big-b", "Big B", (1..500).map { "b$it.example.com" })
        val defs = persistentListOf(
            AppRestrictionDefinition(
                key = "URLBlocklist",
                type = AppRestrictionType.STRING,
                title = "Block access to a list of URLs",
            ),
            AppRestrictionDefinition(
                key = "IncognitoModeAvailability",
                type = AppRestrictionType.CHOICE,
                title = "Incognito mode availability",
                choiceEntries = listOf("Enabled", "Disabled"),
                choiceValues = listOf("0", "1"),
            ),
            AppRestrictionDefinition(
                key = "CustomEnterpriseKey",
                type = AppRestrictionType.BOOLEAN,
                title = "Custom Enterprise Key",
            ),
        )
        val recordedOverrides = mutableListOf<Pair<String, RestrictionOverride?>>()

        composeTestRule.setContent {
            DryToastTheme {
                AppRestrictionEditorScreen(
                    appLabel = "Chrome",
                    packageName = "com.android.chrome",
                    definitions = defs,
                    baseValues = mapOf(
                        "IncognitoModeAvailability" to RestrictionValue.Choice("1"),
                    ),
                    profileOverrides = mapOf(
                        "URLBlocklist" to RestrictionOverride.Set(
                            RestrictionValue.UrlListRefs(listIds = listOf("big-a", "big-b"), blockAll = true),
                        ),
                    ),
                    savedUrlLists = persistentListOf(bigListA, bigListB),
                    isCustomProfile = true,
                    customProfileName = "Weekend",
                    profileDefaultRule = ProfileDefaultRule.ALLOW_ALL,
                    onUpdateBaseValue = { _, _ -> },
                    onUpdateProfileOverride = { k, o -> recordedOverrides.add(k to o) },
                    onNavigateToUrlLists = {},
                    onBack = {},
                )
            }
        }

        // D2 ALLOW_ALL notice is shown
        composeTestRule.onNodeWithTag(RestrictionsTestTags.EDITOR_ALLOW_ALL_NOTICE).assertIsDisplayed()

        // 1,101 effective entries triggers Chromium 1,000-entry overflow warning
        composeTestRule.onNodeWithTag(RestrictionsTestTags.urlOverflowWarning("URLBlocklist")).assertIsDisplayed()

        // COMMON filter hides CustomEnterpriseKey; switching to ALL reveals it
        composeTestRule.onNodeWithTag(RestrictionsTestTags.restrictionRow("CustomEnterpriseKey"))
            .assertDoesNotExist()
        composeTestRule.onNodeWithTag(RestrictionsTestTags.EDITOR_FILTER_ALL).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(RestrictionsTestTags.EDITOR_LIST)
            .performScrollToNode(hasTestTag(RestrictionsTestTags.restrictionRow("CustomEnterpriseKey")))
        composeTestRule.onNodeWithTag(RestrictionsTestTags.restrictionRow("CustomEnterpriseKey"))
            .assertIsDisplayed()

        // Switch IncognitoModeAvailability to Clear
        composeTestRule.onNodeWithTag(RestrictionsTestTags.EDITOR_LIST)
            .performScrollToNode(hasTestTag(RestrictionsTestTags.restrictionRow("IncognitoModeAvailability")))
        composeTestRule.onNodeWithTag(
            RestrictionsTestTags.restrictionModeOption("IncognitoModeAvailability", "CLEAR"),
        ).performSemanticsAction(SemanticsActions.OnClick)
        assertThat(recordedOverrides).contains("IncognitoModeAvailability" to RestrictionOverride.Clear)
    }

    @Test
    fun settingsScreen_gatesManagedAppRowsBehindHardenedModeAndShowsV1ImportDialog() {
        var confirmedV1 = false
        composeTestRule.setContent {
            DryToastTheme {
                DryToastSettingsScreen(
                    uiState = SettingsUiState(
                        isHardenedModeActive = false,
                        isSettingsLoaded = true,
                    ),
                    onBack = {},
                    onNavigateToConfigureApps = {},
                    onUpdateShowUnlocks = {},
                    onUpdateShowRest = {},
                    onUpdateRequireFullTyping = {},
                    onUpdateDefaultFriction = {},
                    onAddQuickAction = {},
                    onRemoveQuickAction = {},
                    showImportV1WarningDialog = true,
                    onConfirmImportV1Overwrite = { confirmedV1 = true },
                )
            }
        }

        // Non-Hardened Mode hides Managed Apps & URL Lists nav items
        composeTestRule.onNodeWithTag(SettingsTestTags.NAV_MANAGED_APPS).assertDoesNotExist()
        composeTestRule.onNodeWithTag(SettingsTestTags.NAV_URL_LISTS).assertDoesNotExist()

        // D3 v1 overwrite warning dialog renders and confirms
        composeTestRule.onNodeWithTag(RestrictionsTestTags.IMPORT_V1_WARNING_DIALOG).assertIsDisplayed()
        composeTestRule.onNodeWithTag(RestrictionsTestTags.IMPORT_V1_WARNING_CONFIRM).performClick()
        assertThat(confirmedV1).isTrue()
    }
}
