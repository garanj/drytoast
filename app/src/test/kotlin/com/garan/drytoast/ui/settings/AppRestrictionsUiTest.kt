package com.garan.drytoast.ui.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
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

        // Tapping URLBlocklist compact row opens editor sheet showing Chromium 1,000-entry overflow warning
        composeTestRule.onNodeWithTag(RestrictionsTestTags.restrictionRow("URLBlocklist"))
            .assertIsDisplayed()
            .performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(RestrictionsTestTags.EDITOR_SHEET).assertIsDisplayed()
        composeTestRule.onNodeWithTag(RestrictionsTestTags.urlOverflowWarning("URLBlocklist")).assertIsDisplayed()

        // COMMON filter hides CustomEnterpriseKey; switching to ALL reveals it
        composeTestRule.onNodeWithTag(RestrictionsTestTags.EDITOR_FILTER_ALL)
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(RestrictionsTestTags.restrictionRow("CustomEnterpriseKey"))
            .assertExists()

        // Open IncognitoModeAvailability sheet and switch to Clear
        composeTestRule.onNodeWithTag(RestrictionsTestTags.restrictionRow("IncognitoModeAvailability"))
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()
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

    @Test
    fun appRestrictionEditor_debouncesTextAndIntegerEdits_andExposesAccessibilityRoles() {
        val updates = mutableListOf<Pair<String, RestrictionValue?>>()
        val defs = persistentListOf(
            AppRestrictionDefinition(
                key = "URLBlocklist",
                title = "URL Blocklist",
                description = "",
                type = AppRestrictionType.STRING,
            ),
            AppRestrictionDefinition(
                key = "ForceGoogleSafeSearch",
                title = "Force SafeSearch",
                description = "",
                type = AppRestrictionType.BOOLEAN,
            ),
            AppRestrictionDefinition(
                key = "CustomHomepage",
                title = "Homepage",
                description = "",
                type = AppRestrictionType.STRING,
            ),
            AppRestrictionDefinition(
                key = "MaxConnections",
                title = "Max Connections",
                description = "",
                type = AppRestrictionType.INTEGER,
            ),
            AppRestrictionDefinition(
                key = "IncognitoModeAvailability",
                title = "Incognito Mode",
                description = "",
                type = AppRestrictionType.CHOICE,
                choiceEntries = listOf("Enabled", "Disabled"),
                choiceValues = listOf("0", "1"),
            ),
        )

        composeTestRule.setContent {
            DryToastTheme {
                AppRestrictionEditorScreen(
                    appLabel = "Chrome",
                    packageName = "com.android.chrome",
                    definitions = defs,
                    baseValues = mapOf(
                        "URLBlocklist" to RestrictionValue.UrlListRefs(listIds = emptyList(), blockAll = false),
                        "ForceGoogleSafeSearch" to RestrictionValue.Bool(true),
                        "CustomHomepage" to RestrictionValue.Str(""),
                        "MaxConnections" to RestrictionValue.IntVal(4),
                        "IncognitoModeAvailability" to RestrictionValue.Choice("1"),
                    ),
                    profileOverrides = emptyMap(),
                    savedUrlLists = persistentListOf(SavedUrlList("l1", "Social", listOf("reddit.com"))),
                    isCustomProfile = false,
                    onUpdateBaseValue = { k, v -> updates.add(k to v) },
                    onUpdateProfileOverride = { _, _ -> },
                    onNavigateToUrlLists = {},
                    onBack = {},
                )
            }
        }

        // Switch to ALL filter so CustomHomepage and MaxConnections are visible
        composeTestRule.onNodeWithTag(RestrictionsTestTags.EDITOR_FILTER_ALL).performClick()

        // TalkBack Role.Switch on URL Block-all inside URLBlocklist editor sheet
        composeTestRule.onNodeWithTag(RestrictionsTestTags.restrictionRow("URLBlocklist")).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(RestrictionsTestTags.urlBlockAllSwitch("URLBlocklist"))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch))
            .assertIsOff()

        // Boolean switch inside ForceGoogleSafeSearch editor sheet
        composeTestRule.onNodeWithTag(RestrictionsTestTags.restrictionRow("ForceGoogleSafeSearch"))
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(RestrictionsTestTags.restrictionBoolSwitch("ForceGoogleSafeSearch"))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch))
            .assertIsOn()

        // STRING field debounces keystrokes (no immediate write; single coalesced write after debounce)
        composeTestRule.onNodeWithTag(RestrictionsTestTags.restrictionRow("CustomHomepage"))
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(RestrictionsTestTags.restrictionTextInput("CustomHomepage"))
            .performTextReplacement("https://example.org")
        assertThat(updates.filter { it.first == "CustomHomepage" }).isEmpty()
        composeTestRule.mainClock.advanceTimeBy(RESTRICTION_TEXT_DEBOUNCE_MS + 100L)
        composeTestRule.waitForIdle()
        assertThat(updates.filter { it.first == "CustomHomepage" })
            .containsExactly("CustomHomepage" to RestrictionValue.Str("https://example.org"))

        // INTEGER field debounces keystrokes too
        composeTestRule.onNodeWithTag(RestrictionsTestTags.restrictionRow("MaxConnections"))
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(RestrictionsTestTags.restrictionTextInput("MaxConnections"))
            .performTextReplacement("12")
        assertThat(updates.filter { it.first == "MaxConnections" }).isEmpty()
        composeTestRule.mainClock.advanceTimeBy(RESTRICTION_TEXT_DEBOUNCE_MS + 100L)
        composeTestRule.waitForIdle()
        assertThat(updates.filter { it.first == "MaxConnections" })
            .containsExactly("MaxConnections" to RestrictionValue.IntVal(12))

        // CHOICE options render inline inside editor sheet with Role.RadioButton + selected state
        composeTestRule.onNodeWithTag(RestrictionsTestTags.restrictionRow("IncognitoModeAvailability"))
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(RestrictionsTestTags.restrictionPickerOption("1"))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
            .assertIsSelected()
    }

    @Test
    fun urlBlocklist_tappingSetOpensEditorEvenWhenBackingStoreDropsEmptyUrlRefs() {
        val socialList = SavedUrlList("social", "Social Media", listOf("reddit.com", "x.com"))
        val defs = persistentListOf(
            AppRestrictionDefinition(
                key = "URLBlocklist",
                title = "Block access to a list of URLs",
                description = "Blocks access to the listed URLs. ".repeat(15),
                type = AppRestrictionType.STRING,
            ),
        )
        // Simulate real DataStore + RestrictionsJson behavior: empty UrlListRefs is dropped on round-trip
        var baseValues by mutableStateOf<Map<String, RestrictionValue>>(emptyMap())

        composeTestRule.setContent {
            DryToastTheme {
                AppRestrictionEditorScreen(
                    appLabel = "Chrome",
                    packageName = "com.android.chrome",
                    definitions = defs,
                    baseValues = baseValues,
                    profileOverrides = emptyMap(),
                    savedUrlLists = persistentListOf(socialList),
                    isCustomProfile = false,
                    onUpdateBaseValue = { key, value ->
                        val sanitized = if (
                            value is RestrictionValue.UrlListRefs &&
                            value.listIds.isEmpty() &&
                            !value.blockAll
                        ) {
                            null
                        } else {
                            value
                        }
                        baseValues = if (sanitized == null) baseValues - key else baseValues + (key to sanitized)
                    },
                    onUpdateProfileOverride = { _, _ -> },
                    onNavigateToUrlLists = {},
                    onBack = {},
                )
            }
        }

        // Tap compact URLBlocklist row to open ModalBottomSheet
        composeTestRule.onNodeWithTag(RestrictionsTestTags.restrictionRow("URLBlocklist")).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(RestrictionsTestTags.EDITOR_SHEET).assertIsDisplayed()

        // Long description starts collapsed with "Show more" toggle
        composeTestRule.onNodeWithTag(RestrictionsTestTags.EDITOR_DESCRIPTION_TOGGLE)
            .assertExists()
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Show less").assertExists()
        composeTestRule.onNodeWithTag(RestrictionsTestTags.EDITOR_DESCRIPTION_TOGGLE)
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Show more").assertExists()

        // Tap Set -> immediately opens URL editor controls even though baseValues stays empty
        composeTestRule.onNodeWithTag(RestrictionsTestTags.restrictionModeOption("URLBlocklist", "SET"))
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()
        assertThat(baseValues).isEmpty()
        composeTestRule.onNodeWithTag(RestrictionsTestTags.urlBlockAllSwitch("URLBlocklist")).assertExists()
        composeTestRule.onNodeWithTag(RestrictionsTestTags.urlListAttachChip("URLBlocklist", "social"))
            .assertExists()
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()

        // Selecting a list persists cleanly
        assertThat(baseValues["URLBlocklist"])
            .isEqualTo(RestrictionValue.UrlListRefs(listIds = listOf("social"), blockAll = false))

        // Unticking the last list clears persistence without collapsing the editor panel
        composeTestRule.onNodeWithTag(RestrictionsTestTags.urlListAttachChip("URLBlocklist", "social"))
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()
        assertThat(baseValues).isEmpty()
        composeTestRule.onNodeWithTag(RestrictionsTestTags.urlBlockAllSwitch("URLBlocklist")).assertExists()

        // Tapping Not set collapses the URL editor
        composeTestRule.onNodeWithTag(RestrictionsTestTags.restrictionModeOption("URLBlocklist", "INHERIT_OR_UNSET"))
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(RestrictionsTestTags.urlBlockAllSwitch("URLBlocklist")).assertDoesNotExist()
    }

    @Test
    fun managedAppsAndRestrictionEditor_showHairlineLoadingIndicatorsWhenLoading() {
        var showEditor by mutableStateOf(false)
        composeTestRule.setContent {
            DryToastTheme {
                if (!showEditor) {
                    ManagedAppsScreen(
                        managedApps = persistentListOf(),
                        configuredCountByPackage = emptyMap(),
                        isLoading = true,
                        onSelectApp = { _, _ -> },
                        onNavigateToUrlLists = {},
                        onBack = {},
                    )
                } else {
                    AppRestrictionEditorScreen(
                        appLabel = "Chrome",
                        packageName = "com.android.chrome",
                        definitions = persistentListOf(),
                        baseValues = emptyMap(),
                        profileOverrides = emptyMap(),
                        savedUrlLists = persistentListOf(),
                        isLoading = true,
                        onUpdateBaseValue = { _, _ -> },
                        onUpdateProfileOverride = { _, _ -> },
                        onNavigateToUrlLists = {},
                        onBack = {},
                    )
                }
            }
        }

        composeTestRule.onNodeWithTag(RestrictionsTestTags.MANAGED_APPS_LOADING).assertIsDisplayed()
        composeTestRule.onNodeWithText("Scanning installed apps…").assertIsDisplayed()

        showEditor = true
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(RestrictionsTestTags.EDITOR_LOADING).assertIsDisplayed()
        composeTestRule.onNodeWithText("Loading restrictions…").assertIsDisplayed()
    }

    @Test
    fun formatRestrictionSummary_usesLocalizedResourcesNotHardcodedEnglish() {
        val boolDef = AppRestrictionDefinition(
            key = "ForceGoogleSafeSearch",
            title = "SafeSearch",
            description = "",
            type = AppRestrictionType.BOOLEAN,
        )
        val urlDef = AppRestrictionDefinition(
            key = "URLBlocklist",
            title = "URL Blocklist",
            description = "",
            type = AppRestrictionType.STRING,
        )
        var boolSummary = ""
        var oneListSummary = ""
        var emptyUrlSummary = ""

        composeTestRule.setContent {
            DryToastTheme {
                boolSummary = formatRestrictionSummary(RestrictionValue.Bool(true), boolDef)
                oneListSummary = formatRestrictionSummary(
                    RestrictionValue.UrlListRefs(listIds = listOf("l1"), blockAll = false),
                    urlDef,
                )
                emptyUrlSummary = formatRestrictionSummary(
                    RestrictionValue.UrlListRefs(listIds = emptyList(), blockAll = false),
                    urlDef,
                )
            }
        }
        composeTestRule.waitForIdle()

        assertThat(boolSummary).isEqualTo("On")
        assertThat(oneListSummary).isEqualTo("1 list")
        assertThat(emptyUrlSummary).isEqualTo("None selected")
    }
}
