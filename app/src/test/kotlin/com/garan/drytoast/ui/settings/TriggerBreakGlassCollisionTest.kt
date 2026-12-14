package com.garan.drytoast.ui.settings

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.garan.drytoast.core.model.NfcTagRegistrationResult
import com.garan.drytoast.core.model.NfcTrigger
import com.garan.drytoast.core.model.ProfileTrigger
import com.garan.drytoast.core.port.HapticEngine
import com.garan.drytoast.ui.theme.DryToastTheme
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-mdpi")
class TriggerBreakGlassCollisionTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun triggerEditorSheet_rejectsReservedBreakGlassTagWithResistanceDetentAndAcceptsDistinctCard() {
        var registrationListener: ((NfcTagRegistrationResult) -> Unit)? = null
        var rawScanListener: ((String) -> Unit)? = null
        var resistanceCount = 0
        var savedTrigger: ProfileTrigger? = null
        val haptics = object : HapticEngine {
            override fun rotaryDetent() = Unit
            override fun targetSnap() = Unit
            override fun resistanceDetent() {
                resistanceCount++
            }
            override fun relaySnap() = Unit
        }

        composeTestRule.setContent {
            DryToastTheme {
                TriggerEditorSheet(
                    initialName = "Office Desk",
                    initialTrigger = ProfileTrigger.Nfc(NfcTrigger()),
                    isNewTrigger = true,
                    hapticEngine = haptics,
                    reservedBreakGlassTagUid = "04:AA:BB:CC",
                    onRegisterNfcRegistrationListener = { registrationListener = it },
                    onRegisterNfcScanListener = { rawScanListener = it },
                    onSaveTrigger = { _, trigger -> savedTrigger = trigger },
                    onDismiss = {},
                )
            }
        }

        // 1. Scan the Break-Glass card in lowercase non-colon format via registration listener
        composeTestRule.runOnIdle {
            registrationListener?.invoke(NfcTagRegistrationResult.Success("04aabbcc"))
        }
        composeTestRule.waitForIdle()

        assertThat(resistanceCount).isEqualTo(1)
        composeTestRule
            .onNodeWithText(
                "Reserved for Break-Glass (04:AA:BB:CC) — this card is already assigned to Break-Glass. " +
                    "Use a separate NFC tag.",
            )
            .assertIsDisplayed()
        composeTestRule
            .onNodeWithTag(ProfilesTestTags.triggerEditorNfcTagLabel("04:AA:BB:CC"))
            .assertDoesNotExist()
        composeTestRule
            .onNodeWithTag(ProfilesTestTags.TRIGGER_EDITOR_SAVE_BUTTON)
            .performScrollTo()
            .assertIsNotEnabled()

        // 2. Also reject raw scan listener path with dashed lowercase UID
        composeTestRule.runOnIdle {
            rawScanListener?.invoke("04-aa-bb-cc")
        }
        composeTestRule.waitForIdle()
        assertThat(resistanceCount).isEqualTo(2)
        composeTestRule
            .onNodeWithTag(ProfilesTestTags.triggerEditorNfcTagLabel("04:AA:BB:CC"))
            .assertDoesNotExist()

        // 3. Scan a distinct card -> error clears, tag appears, and Create button enables & commits
        composeTestRule.runOnIdle {
            registrationListener?.invoke(NfcTagRegistrationResult.Success("04:11:22:33"))
        }
        composeTestRule.waitForIdle()

        composeTestRule
            .onNodeWithTag(ProfilesTestTags.triggerEditorNfcTagLabel("04:11:22:33"))
            .assertIsDisplayed()
        composeTestRule
            .onNodeWithTag(ProfilesTestTags.TRIGGER_EDITOR_SAVE_BUTTON)
            .performScrollTo()
            .assertIsEnabled()
            .performClick()
        composeTestRule.waitForIdle()

        val nfc = (savedTrigger as? ProfileTrigger.Nfc)?.nfc
        assertThat(nfc?.tags?.map { it.normalizedUid }).containsExactly("04:11:22:33")
    }

    @Test
    fun profilesScreen_inlineCreateTriggerInProfileRulesSheet_threadsReservedBreakGlassTagUid() {
        var registrationListener: ((NfcTagRegistrationResult) -> Unit)? = null

        composeTestRule.setContent {
            DryToastTheme {
                ProfilesScreen(
                    profiles = emptyList(),
                    onSaveProfile = {},
                    onDeleteProfile = {},
                    onReorderProfiles = {},
                    onConfigureProfileApps = {},
                    onBack = {},
                    reservedBreakGlassTagUid = "04:DE:AD:01",
                    onRegisterNfcRegistrationListener = { registrationListener = it },
                )
            }
        }

        // Open ProfileRulesEditorSheet -> Add Trigger (opens TriggerEditorSheet directly when savedTriggers is empty)
        composeTestRule.onNodeWithTag(ProfilesTestTags.ADD_PROFILE_BUTTON).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(ProfilesTestTags.PROFILE_EDITOR_ADD_FIRST_TRIGGER).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(ProfilesTestTags.TRIGGER_EDITOR_TYPE_NFC).performClick()
        composeTestRule.waitForIdle()

        // Scanning the Break-Glass card inside the nested inline TriggerEditorSheet must be rejected
        composeTestRule.runOnIdle {
            registrationListener?.invoke(NfcTagRegistrationResult.Success("04dead01"))
        }
        composeTestRule.waitForIdle()

        composeTestRule
            .onNodeWithText(
                "Reserved for Break-Glass (04:DE:AD:01) — this card is already assigned to Break-Glass. " +
                    "Use a separate NFC tag.",
            )
            .assertIsDisplayed()
        composeTestRule
            .onNodeWithTag(ProfilesTestTags.triggerEditorNfcTagLabel("04:DE:AD:01"))
            .assertDoesNotExist()
    }
}
