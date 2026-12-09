package com.garan.drytoast.ui.settings

import android.content.Context
import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.garan.drytoast.R
import com.garan.drytoast.core.backup.ConfigBackupCodec
import com.garan.drytoast.core.backup.ConfigImportError
import com.garan.drytoast.core.model.FrictionChoice
import com.garan.drytoast.core.security.VerificationDomain
import com.garan.drytoast.ui.theme.DryToastTheme
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SettingsComponentsAndRouteTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun settingsMasterNavItem_exposesSelectionSemanticsOnlyInMasterPaneAndDispatchesClick() {
        var clickedSection: String? = null

        composeTestRule.setContent {
            DryToastTheme {
                Column {
                    SettingsMasterNavItem(
                        headline = "Custom profiles",
                        summary = "2 profiles (1 active)",
                        isMasterPane = true,
                        isSelected = true,
                        testTag = "master_selected_row",
                        onClick = { clickedSection = "selected" },
                    )
                    SettingsMasterNavItem(
                        headline = "Hardened mode",
                        summary = "Inactive",
                        isMasterPane = true,
                        isSelected = false,
                        testTag = "master_unselected_row",
                        onClick = { clickedSection = "unselected" },
                    )
                    SettingsMasterNavItem(
                        headline = "Break-glass NFC",
                        summary = "Unconfigured",
                        isMasterPane = false,
                        isSelected = false,
                        testTag = "single_pane_row",
                        onClick = { clickedSection = "single" },
                    )
                }
            }
        }

        composeTestRule.onNodeWithTag("master_selected_row").assertIsSelected()
        composeTestRule.onNodeWithTag("master_unselected_row").assertIsNotSelected()

        val singlePaneSemantics = composeTestRule.onNodeWithTag("single_pane_row").fetchSemanticsNode()
        assertThat(singlePaneSemantics.config.getOrNull(SemanticsProperties.Selected)).isNull()

        composeTestRule.onNodeWithTag("master_unselected_row").performClick()
        assertThat(clickedSection).isEqualTo("unselected")
    }

    @Test
    fun settingsChevronItem_respectsEnabledFlagAndDispatchesClickWhenEnabled() {
        var enabledClicks = 0
        var disabledClicks = 0

        composeTestRule.setContent {
            DryToastTheme {
                Column {
                    SettingsChevronItem(
                        headline = "Export configuration",
                        summary = "Save backup JSON",
                        testTag = "chevron_enabled",
                        onClick = { enabledClicks++ },
                    )
                    SettingsChevronItem(
                        headline = "Import configuration",
                        summary = "Settings locked",
                        testTag = "chevron_disabled",
                        enabled = false,
                        dimHeadlineWhenDisabled = true,
                        onClick = { disabledClicks++ },
                    )
                }
            }
        }

        composeTestRule.onNodeWithTag("chevron_enabled").performClick()
        assertThat(enabledClicks).isEqualTo(1)

        composeTestRule.onNodeWithTag("chevron_disabled").assertIsNotEnabled()
        assertThat(disabledClicks).isEqualTo(0)
    }

    @Test
    fun keyToDigit_mapsStandardAndNumPadKeysAndRejectsOtherKeys() {
        val expectedPairs = listOf(
            Key.Zero to 0,
            Key.NumPad0 to 0,
            Key.One to 1,
            Key.NumPad1 to 1,
            Key.Two to 2,
            Key.NumPad2 to 2,
            Key.Three to 3,
            Key.NumPad3 to 3,
            Key.Four to 4,
            Key.NumPad4 to 4,
            Key.Five to 5,
            Key.NumPad5 to 5,
            Key.Six to 6,
            Key.NumPad6 to 6,
            Key.Seven to 7,
            Key.NumPad7 to 7,
            Key.Eight to 8,
            Key.NumPad8 to 8,
            Key.Nine to 9,
            Key.NumPad9 to 9,
        )
        for ((key, expectedDigit) in expectedPairs) {
            assertThat(keyToDigit(key)).isEqualTo(expectedDigit)
        }
        assertThat(keyToDigit(Key.Enter)).isNull()
        assertThat(keyToDigit(Key.A)).isNull()
        assertThat(keyToDigit(Key.Backspace)).isNull()
    }

    @Test
    fun challengeVerificationSection_standaloneRotatesChallengeOnThirdFailureAndBlocksMultiWindow() {
        composeTestRule.setContent {
            DryToastTheme {
                ChallengeVerificationSection(
                    domain = VerificationDomain.SETTINGS_LOCK,
                    confirmButtonText = "Unlock",
                    confirmButtonTestTag = "standalone_confirm",
                    cancelButtonTestTag = "standalone_cancel",
                    onVerified = {},
                    onCancel = {},
                    initialChallenge = "424",
                    nowEpochMillisProvider = { 1_700_000_000_000L },
                )
            }
        }

        composeTestRule.onNodeWithTag(HardenedModeTestTags.CHALLENGE_CODE_VALUE).assertTextEquals("424")

        // Enter 3 consecutive wrong 6-digit codes ("000000") -> challenge must rotate on strike 3
        repeat(MAX_CHALLENGE_FAILED_ATTEMPTS) {
            repeat(6) {
                composeTestRule.onNodeWithTag(HardenedModeTestTags.keypadDigitTag(0)).performClick()
            }
            composeTestRule.onNodeWithTag("standalone_confirm").performClick()
        }

        composeTestRule.onNodeWithTag(HardenedModeTestTags.CHALLENGE_ERROR_TEXT).assertIsDisplayed()
        val rotatedChallenge = composeTestRule
            .onNodeWithTag(HardenedModeTestTags.CHALLENGE_CODE_VALUE)
            .fetchSemanticsNode()
            .config[SemanticsProperties.Text]
            .joinToString("") { it.text }
        assertThat(rotatedChallenge).hasLength(3)
        assertThat(rotatedChallenge).isNotEqualTo("424")
    }

    @Test
    fun settingsRouteHelpers_readBoundedUtf8TextTruncatesOversizedPayloadAndFormatsAllImportErrors() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tempFile = File.createTempFile("oversized-backup", ".json", context.cacheDir)
        try {
            val oversizedLength = ConfigBackupCodec.MAX_INPUT_CHARS + 512
            tempFile.writeText("x".repeat(oversizedLength), Charsets.UTF_8)
            val fileUri = Uri.fromFile(tempFile)

            val bounded = readBoundedUtf8Text(context, fileUri)
            assertThat(bounded).isNotNull()
            assertThat(bounded!!.length).isEqualTo(ConfigBackupCodec.MAX_INPUT_CHARS + 1)

            // Verify every ConfigImportError branch produces a non-blank localized string
            val resources = context.resources
            for (error in ConfigImportError.entries) {
                val formatted = formatImportError(resources, error, "bad field")
                assertThat(formatted.isNotBlank()).isTrue()
            }
            assertThat(formatImportError(resources, ConfigImportError.INPUT_TOO_LARGE, ""))
                .isEqualTo(context.getString(R.string.backup_import_too_large))
            assertThat(formatImportError(resources, ConfigImportError.UNSUPPORTED_VERSION, ""))
                .isEqualTo(context.getString(R.string.backup_import_unsupported_version))
            assertThat(formatImportError(resources, ConfigImportError.INVALID_PASSPHRASE_OR_TAMPERED, ""))
                .isEqualTo(context.getString(R.string.backup_import_wrong_passphrase))
            assertThat(formatImportError(resources, ConfigImportError.INVALID_CONFIG_VALUES, "radiusMeters"))
                .contains("radiusMeters")
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun settingsBottomSections_hidesRateOnPlayButtonWhenPlayStoreUnavailable() {
        composeTestRule.setContent {
            DryToastTheme {
                LazyColumn(modifier = Modifier.testTag("bottom_list")) {
                    settingsBottomSections(
                        currentFriction = FrictionChoice.TYPED_INTENTION,
                        isSettingsLocked = false,
                        onUpdateDefaultFriction = {},
                        onShowExportConfigSheet = {},
                        onRequestImport = {},
                        onOpenDocs = {},
                        onOpenSecondDeviceUrl = {},
                        onSendFeedback = {},
                        showRateOnPlay = false,
                        onRateOnPlay = {},
                    )
                }
            }
        }

        composeTestRule.onNodeWithTag("bottom_list")
            .performScrollToNode(hasTestTag(SettingsTestTags.FEEDBACK_BUTTON))
        composeTestRule.onNodeWithTag(SettingsTestTags.FEEDBACK_BUTTON).assertIsDisplayed()
        composeTestRule.onNodeWithTag(SettingsTestTags.RATE_ON_PLAY_BUTTON).assertDoesNotExist()
    }

    @Test
    fun settingsBottomSections_showsRateOnPlayButtonBelowFeedbackAndDispatchesClick() {
        var rateClicks = 0

        composeTestRule.setContent {
            DryToastTheme {
                LazyColumn(modifier = Modifier.testTag("bottom_list")) {
                    settingsBottomSections(
                        currentFriction = FrictionChoice.TYPED_INTENTION,
                        isSettingsLocked = false,
                        onUpdateDefaultFriction = {},
                        onShowExportConfigSheet = {},
                        onRequestImport = {},
                        onOpenDocs = {},
                        onOpenSecondDeviceUrl = {},
                        onSendFeedback = {},
                        showRateOnPlay = true,
                        onRateOnPlay = { rateClicks++ },
                    )
                }
            }
        }

        composeTestRule.onNodeWithTag("bottom_list")
            .performScrollToNode(hasTestTag(SettingsTestTags.RATE_ON_PLAY_BUTTON))
        composeTestRule.onNodeWithTag(SettingsTestTags.RATE_ON_PLAY_BUTTON).assertIsDisplayed()
        val feedbackBottom = composeTestRule
            .onNodeWithTag(SettingsTestTags.FEEDBACK_BUTTON)
            .fetchSemanticsNode()
            .boundsInRoot
            .bottom
        val rateTop = composeTestRule
            .onNodeWithTag(SettingsTestTags.RATE_ON_PLAY_BUTTON)
            .fetchSemanticsNode()
            .boundsInRoot
            .top
        assertThat(rateTop).isAtLeast(feedbackBottom)

        composeTestRule.onNodeWithTag(SettingsTestTags.RATE_ON_PLAY_BUTTON).performClick()
        assertThat(rateClicks).isEqualTo(1)
    }
}
