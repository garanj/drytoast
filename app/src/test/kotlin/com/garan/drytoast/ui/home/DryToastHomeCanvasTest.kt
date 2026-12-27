package com.garan.drytoast.ui.home

import android.content.Context
import android.content.Intent
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.core.app.ApplicationProvider
import com.garan.drytoast.core.model.CustomProfile
import com.garan.drytoast.ui.theme.DryToastTheme
import com.google.common.truth.Truth.assertThat
import kotlinx.collections.immutable.persistentListOf
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.time.ZonedDateTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DryToastHomeCanvasTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun defaultCanvas_registersReceiverAndUpdatesDisplayedTimeOnTick() {
        var simulatedNow = ZonedDateTime.of(2026, 11, 2, 10, 9, 59, 0, java.time.ZoneId.of("UTC"))

        composeTestRule.setContent {
            DryToastTheme {
                DryToastHomeCanvas(
                    clockProvider = { simulatedNow },
                )
            }
        }

        composeTestRule.onNodeWithText("10:09").assertIsDisplayed()
        composeTestRule.onNodeWithText("Monday, November 2").assertIsDisplayed()
        composeTestRule.onNodeWithText("DRY TOAST").assertDoesNotExist()

        // Advance clock across minute boundary and send ACTION_TIME_TICK broadcast
        simulatedNow = simulatedNow.plusSeconds(1)
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.sendBroadcast(Intent(Intent.ACTION_TIME_TICK))
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("10:10").assertIsDisplayed()
        composeTestRule.onNodeWithText("DRY TOAST").assertDoesNotExist()
    }

    @Test
    fun defaultCanvas_unregistersTimeTickReceiverOnLifecycleStopAndReregistersOnStart() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val shadowApp = Shadows.shadowOf(context as android.app.Application)
        val lifecycleOwner = object : LifecycleOwner {
            val registry = LifecycleRegistry.createUnsafe(this).apply {
                currentState = Lifecycle.State.STARTED
            }
            override val lifecycle: Lifecycle get() = registry
        }

        composeTestRule.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides lifecycleOwner) {
                DryToastTheme {
                    DryToastHomeCanvas()
                }
            }
        }
        composeTestRule.waitForIdle()

        val hasTimeTickReceiverWhenStarted = shadowApp.registeredReceivers.any {
            it.intentFilter.hasAction(Intent.ACTION_TIME_TICK)
        }
        assertThat(hasTimeTickReceiverWhenStarted).isTrue()

        // Transition to CREATED (ON_STOP) -> receiver must be unregistered
        composeTestRule.runOnIdle {
            lifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        }
        composeTestRule.waitForIdle()

        val hasTimeTickReceiverWhenStopped = shadowApp.registeredReceivers.any {
            it.intentFilter.hasAction(Intent.ACTION_TIME_TICK)
        }
        assertThat(hasTimeTickReceiverWhenStopped).isFalse()

        // Transition back to STARTED (ON_START) -> receiver must re-register
        composeTestRule.runOnIdle {
            lifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        }
        composeTestRule.waitForIdle()

        val hasTimeTickReceiverWhenRestarted = shadowApp.registeredReceivers.any {
            it.intentFilter.hasAction(Intent.ACTION_TIME_TICK)
        }
        assertThat(hasTimeTickReceiverWhenRestarted).isTrue()
    }

    @Test
    fun canvas_displaysCapabilityFaultBadgeAndActiveProfileBadges_andInvokesCallbackOnClick() {
        var faultClicked = false
        val workProfile = CustomProfile(id = "work", name = "Work Focus", colorIndex = 0)

        composeTestRule.setContent {
            DryToastTheme {
                DryToastHomeCanvas(
                    timeText = "09:41",
                    dateText = "Monday, November 2",
                    statusText = "REST 8H 12M  •  4 UNLOCKS",
                    activeProfiles = persistentListOf(workProfile),
                    hasCapabilityIssues = true,
                    onCapabilityFaultClick = { faultClicked = true },
                )
            }
        }

        composeTestRule.onNodeWithContentDescription("Active profile: Work Focus").assertIsDisplayed()
        composeTestRule.onNodeWithText("W").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Missing profile permissions").assertIsDisplayed()
        composeTestRule.onNodeWithText("!").assertIsDisplayed()

        composeTestRule.onNodeWithContentDescription("Missing profile permissions").performClick()
        assertThat(faultClicked).isTrue()
    }

    @Test
    fun canvas_statusRowBadgeAppearance_doesNotShiftBelowContentVerticallyAtDefaultOrLargeFontScale() {
        val workProfile = CustomProfile(id = "work", name = "Work Focus", colorIndex = 0)
        var profiles by mutableStateOf(persistentListOf<CustomProfile>())
        var faultIssues by mutableStateOf(false)
        var fontScale by mutableStateOf(1.0f)

        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(density = 3.0f, fontScale = fontScale),
            ) {
                DryToastTheme {
                    DryToastHomeCanvas(
                        timeText = "22:24",
                        dateText = "Friday, November 13",
                        statusText = "REST 3M  •  80 UNLOCKS",
                        activeProfiles = profiles,
                        hasCapabilityIssues = faultIssues,
                    ) {
                        Text(
                            text = "Type to launch...",
                            modifier = Modifier.testTag("below_status_content"),
                        )
                    }
                }
            }
        }

        // 1. At 1.0x font scale: measure top coordinate before and after badges appear
        val topWithoutBadges1x = composeTestRule
            .onNodeWithTag("below_status_content")
            .getUnclippedBoundsInRoot()
            .top

        composeTestRule.runOnIdle {
            profiles = persistentListOf(workProfile)
            faultIssues = true
        }
        composeTestRule.waitForIdle()

        val topWithBadges1x = composeTestRule
            .onNodeWithTag("below_status_content")
            .getUnclippedBoundsInRoot()
            .top

        assertThat(topWithBadges1x).isEqualTo(topWithoutBadges1x)

        // 2. At 2.0x accessibility font scale: measure top coordinate before and after badges appear
        composeTestRule.runOnIdle {
            fontScale = 2.0f
            profiles = persistentListOf()
            faultIssues = false
        }
        composeTestRule.waitForIdle()

        val topWithoutBadges2x = composeTestRule
            .onNodeWithTag("below_status_content")
            .getUnclippedBoundsInRoot()
            .top

        composeTestRule.runOnIdle {
            profiles = persistentListOf(workProfile)
            faultIssues = true
        }
        composeTestRule.waitForIdle()

        val topWithBadges2x = composeTestRule
            .onNodeWithTag("below_status_content")
            .getUnclippedBoundsInRoot()
            .top

        assertThat(topWithBadges2x).isEqualTo(topWithoutBadges2x)
    }

    @Test
    fun canvas_displaysCenteredDialerIconNearBottomWhenEnabled_andHidesWhenDisabled() {
        var dialerClicked = false
        var showDialer by mutableStateOf(true)

        composeTestRule.setContent {
            DryToastTheme {
                DryToastHomeCanvas(
                    timeText = "10:09",
                    dateText = "Monday, November 2",
                    statusText = "Dry Toast",
                    showDialerIcon = showDialer,
                    onDialerClick = { dialerClicked = true },
                )
            }
        }

        val dialerNode = composeTestRule.onNodeWithTag(HOME_DIALER_BUTTON_TEST_TAG)
        dialerNode.assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Open dialer").assertIsDisplayed()

        dialerNode.performClick()
        assertThat(dialerClicked).isTrue()

        composeTestRule.runOnIdle {
            showDialer = false
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(HOME_DIALER_BUTTON_TEST_TAG).assertDoesNotExist()
    }

    @Test
    fun shouldUseCompactHomeHeader_portraitWithImeOpen_keepsStandardHomeHeader_whileLandscapeAndShortSplitCompact() {
        // 1. Portrait 360x780dp phone with 350dp keyboard open (remaining safe height 406dp < 440dp threshold):
        // Window excluding IME is 732dp (> 360dp portrait and >= 440dp) -> MUST keep StandardHomeHeader!
        assertThat(
            shouldUseCompactHomeHeader(
                availableSafeHeight = 406.dp,
                availableSafeWidth = 360.dp,
                extraImeHeight = 326.dp,
                hasHorizontalTabletopFold = false,
            ),
        ).isFalse()

        // 2. Genuine short split-screen portrait (360x400dp, no IME, safe height 376dp < 440dp) -> compacts!
        assertThat(
            shouldUseCompactHomeHeader(
                availableSafeHeight = 376.dp,
                availableSafeWidth = 360.dp,
                extraImeHeight = 0.dp,
                hasHorizontalTabletopFold = false,
            ),
        ).isTrue()

        // 3. Landscape phone (780x360dp, safe height 336dp < 440dp) -> compacts!
        assertThat(
            shouldUseCompactHomeHeader(
                availableSafeHeight = 336.dp,
                availableSafeWidth = 780.dp,
                extraImeHeight = 0.dp,
                hasHorizontalTabletopFold = false,
            ),
        ).isTrue()

        // 4. Landscape tablet (1280x800dp) with 350dp IME open (remaining safe height 426dp >= 300dp,
        // full window height excluding IME 752dp >= 440dp) -> keeps StandardHomeHeader without snapping!
        assertThat(
            shouldUseCompactHomeHeader(
                availableSafeHeight = 426.dp,
                availableSafeWidth = 1280.dp,
                extraImeHeight = 326.dp,
                hasHorizontalTabletopFold = false,
            ),
        ).isFalse()

        // 5. Extreme tiny remaining safe height (< 300dp even with tall window) -> compacts so search never clips!
        assertThat(
            shouldUseCompactHomeHeader(
                availableSafeHeight = 260.dp,
                availableSafeWidth = 360.dp,
                extraImeHeight = 472.dp,
                hasHorizontalTabletopFold = false,
            ),
        ).isTrue()
    }

    @Test
    fun capabilityFaultBadge_hasAtLeast48dpTouchTargetBounds() {
        composeTestRule.setContent {
            DryToastTheme {
                DryToastHomeCanvas(
                    timeText = "09:41",
                    dateText = "Monday, November 2",
                    statusText = "DRY TOAST",
                    hasCapabilityIssues = true,
                    onCapabilityFaultClick = {},
                )
            }
        }
        composeTestRule.waitForIdle()

        val badgeNode = composeTestRule.onNodeWithTag(HOME_CAPABILITY_FAULT_BADGE_TEST_TAG).fetchSemanticsNode()
        val minTouchPx = with(composeTestRule.density) { 48.dp.toPx() } - 0.5f
        assertThat(badgeNode.boundsInRoot.width).isAtLeast(minTouchPx)
        assertThat(badgeNode.boundsInRoot.height).isAtLeast(minTouchPx)
        assertThat(badgeNode.touchBoundsInRoot.width).isAtLeast(minTouchPx)
        assertThat(badgeNode.touchBoundsInRoot.height).isAtLeast(minTouchPx)
    }

    @Test
    fun defaultCanvas_respectsSystem12Or24HourSettingAndLocaleDatePattern() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        android.provider.Settings.System.putString(
            context.contentResolver,
            android.provider.Settings.System.TIME_12_24,
            "24",
        )

        var simulatedNow = ZonedDateTime.of(2026, 11, 2, 14, 32, 0, 0, java.time.ZoneId.of("UTC"))
        var currentLocale by mutableStateOf(java.util.Locale.US)

        composeTestRule.setContent {
            val baseConfig = androidx.compose.ui.platform.LocalConfiguration.current
            val localizedConfig = android.content.res.Configuration(baseConfig).apply {
                setLocale(currentLocale)
            }
            CompositionLocalProvider(
                androidx.compose.ui.platform.LocalConfiguration provides localizedConfig,
            ) {
                DryToastTheme {
                    DryToastHomeCanvas(
                        clockProvider = { simulatedNow },
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // 1. 24-hour mode + en-US locale -> "14:32" and "Monday, November 2"
        composeTestRule.onNodeWithText("14:32").assertIsDisplayed()
        composeTestRule.onNodeWithText("Monday, November 2").assertIsDisplayed()

        // 2. Switch OS setting to 12-hour mode and broadcast ACTION_TIME_CHANGED -> "2:32"
        android.provider.Settings.System.putString(
            context.contentResolver,
            android.provider.Settings.System.TIME_12_24,
            "12",
        )
        context.sendBroadcast(Intent(Intent.ACTION_TIME_CHANGED))
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("2:32").assertIsDisplayed()

        // 3. Midnight 00:05 in 12-hour mode -> "12:05"; in 24-hour mode -> "00:05"
        simulatedNow = ZonedDateTime.of(2026, 11, 2, 0, 5, 0, 0, java.time.ZoneId.of("UTC"))
        context.sendBroadcast(Intent(Intent.ACTION_TIME_TICK))
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("12:05").assertIsDisplayed()

        android.provider.Settings.System.putString(
            context.contentResolver,
            android.provider.Settings.System.TIME_12_24,
            "24",
        )
        context.sendBroadcast(Intent(Intent.ACTION_TIME_CHANGED))
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("00:05").assertIsDisplayed()

        // 4. Switch locale to en-GB -> "Monday, 2 November"
        composeTestRule.runOnIdle {
            currentLocale = java.util.Locale.UK
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Monday, 2 November").assertIsDisplayed()
    }

    @Test
    fun extractedHeadersBadgesAndFooter_renderIndependentlyAndDispatchCallbacks() {
        var faultClicked = false
        var dialerClicked = false
        var helpClicked = false
        val workProfile = CustomProfile(id = "work", name = "Work", colorIndex = 2)

        composeTestRule.setContent {
            DryToastTheme {
                androidx.compose.foundation.layout.Column {
                    StandardHomeHeader(
                        displayTime = "09:41",
                        displayDate = "Tuesday, December 1",
                        upperStatusText = "DRY TOAST",
                        statusTextStyle = androidx.compose.material3.MaterialTheme.typography.labelSmall,
                        activeProfiles = persistentListOf(workProfile),
                        hasCapabilityIssues = true,
                        onCapabilityFaultClick = { faultClicked = true },
                    )
                    CompactHomeHeader(
                        displayTime = "09:42",
                        displayDate = "Tue, Dec 1",
                        upperStatusText = "WORK",
                        statusTextStyle = androidx.compose.material3.MaterialTheme.typography.labelSmall,
                        activeProfiles = persistentListOf(),
                        hasCapabilityIssues = false,
                        onCapabilityFaultClick = {},
                        isUltraCompact = true,
                    )
                    HomeCanvasFooterBar(
                        showDialerIcon = true,
                        onDialerClick = { dialerClicked = true },
                        showHelpIcon = true,
                        onHelpClick = { helpClicked = true },
                    )
                }
            }
        }

        composeTestRule.onNodeWithTag(HOME_HEADER_STANDARD_TEST_TAG).assertIsDisplayed()
        composeTestRule.onNodeWithTag(HOME_HEADER_COMPACT_TEST_TAG).assertIsDisplayed()
        composeTestRule.onNodeWithText("W").assertIsDisplayed()

        composeTestRule.onNodeWithTag(HOME_CAPABILITY_FAULT_BADGE_TEST_TAG).performClick()
        assertThat(faultClicked).isTrue()

        composeTestRule.onNodeWithTag(HOME_DIALER_BUTTON_TEST_TAG).performClick()
        assertThat(dialerClicked).isTrue()

        composeTestRule.onNodeWithTag(HOME_HELP_BUTTON_TEST_TAG).performClick()
        assertThat(helpClicked).isTrue()
    }

    @Test
    fun shouldUseLandscapeSplitHomeLayout_activatesOnlyOnCompactHeightWideViewports() {
        // 1. Standard phone portrait (411x891dp, IME closed or open) -> false
        assertThat(
            shouldUseLandscapeSplitHomeLayout(
                availableSafeWidth = 411.dp,
                availableSafeHeight = 843.dp,
                extraImeHeight = 0.dp,
                hasHorizontalTabletopFold = false,
            ),
        ).isFalse()
        assertThat(
            shouldUseLandscapeSplitHomeLayout(
                availableSafeWidth = 411.dp,
                availableSafeHeight = 490.dp,
                extraImeHeight = 353.dp,
                hasHorizontalTabletopFold = false,
            ),
        ).isFalse()

        // 2. Standard phone landscape (891x390dp, safe area ~843x350dp, IME closed) -> true
        assertThat(
            shouldUseLandscapeSplitHomeLayout(
                availableSafeWidth = 843.dp,
                availableSafeHeight = 350.dp,
                extraImeHeight = 0.dp,
                hasHorizontalTabletopFold = false,
            ),
        ).isTrue()

        // 3. Standard phone landscape with IME open (safe height 146dp + extraImeHeight 204dp = 350dp < 480dp) -> true
        assertThat(
            shouldUseLandscapeSplitHomeLayout(
                availableSafeWidth = 843.dp,
                availableSafeHeight = 146.dp,
                extraImeHeight = 204.dp,
                hasHorizontalTabletopFold = false,
            ),
        ).isTrue()

        // 4. Compact 640x360dp phone landscape after 36dp cutout + 48dp 3-button nav bar (556dp >= 520dp) -> true
        assertThat(
            shouldUseLandscapeSplitHomeLayout(
                availableSafeWidth = 556.dp,
                availableSafeHeight = 336.dp,
                extraImeHeight = 0.dp,
                hasHorizontalTabletopFold = false,
            ),
        ).isTrue()

        // 5. Narrow side-by-side split-screen window (440x380dp, width < 520dp) -> false
        assertThat(
            shouldUseLandscapeSplitHomeLayout(
                availableSafeWidth = 440.dp,
                availableSafeHeight = 356.dp,
                extraImeHeight = 0.dp,
                hasHorizontalTabletopFold = false,
            ),
        ).isFalse()

        // 6. Half-opened foldable horizontal Tabletop posture -> false (uses physical hinge crease split)
        assertThat(
            shouldUseLandscapeSplitHomeLayout(
                availableSafeWidth = 680.dp,
                availableSafeHeight = 360.dp,
                extraImeHeight = 0.dp,
                hasHorizontalTabletopFold = true,
            ),
        ).isFalse()

        // 7. Unfolded inner foldable (673x841dp or 841x673dp) & 7"/10" tablets (960x600dp, 1280x800dp) -> false
        assertThat(
            shouldUseLandscapeSplitHomeLayout(
                availableSafeWidth = 841.dp,
                availableSafeHeight = 625.dp,
                extraImeHeight = 0.dp,
                hasHorizontalTabletopFold = false,
            ),
        ).isFalse()
        assertThat(
            shouldUseLandscapeSplitHomeLayout(
                availableSafeWidth = 960.dp,
                availableSafeHeight = 552.dp,
                extraImeHeight = 0.dp,
                hasHorizontalTabletopFold = false,
            ),
        ).isFalse()
        assertThat(
            shouldUseLandscapeSplitHomeLayout(
                availableSafeWidth = 1280.dp,
                availableSafeHeight = 426.dp,
                extraImeHeight = 326.dp,
                hasHorizontalTabletopFold = false,
            ),
        ).isFalse()
    }

    @Test
    fun quickActionRow_honoursShowQuickActionNumbersAndEndAlignmentMirroring() {
        val sampleItem = com.garan.drytoast.ui.search.QuickActionUiItem(
            slotNumber = 1,
            component = com.garan.drytoast.core.model.ComponentKey("com.example.msg", "Main", 0L),
            label = "Messages",
            accessState = com.garan.drytoast.core.model.AppAccessState.Direct,
        )
        var appearance by mutableStateOf(
            HomeAppearanceSpec(
                alignment = com.garan.drytoast.core.model.HomeTextAlignment.START,
                showQuickActionNumbers = true,
            ),
        )

        composeTestRule.setContent {
            DryToastTheme {
                CompositionLocalProvider(LocalHomeAppearance provides appearance) {
                    com.garan.drytoast.ui.search.QuickActionRow(
                        item = sampleItem,
                        onClick = {},
                    )
                }
            }
        }

        // Default START alignment places "01" to the left of "Messages"
        val startSlotLeft = composeTestRule.onNodeWithText("01", useUnmergedTree = true).getUnclippedBoundsInRoot().left
        val startLabelLeft = composeTestRule.onNodeWithText("Messages", useUnmergedTree = true)
            .getUnclippedBoundsInRoot().left
        assertThat(startSlotLeft).isLessThan(startLabelLeft)

        // END alignment mirrors "01" to the right of "Messages"
        appearance = appearance.copy(alignment = com.garan.drytoast.core.model.HomeTextAlignment.END)
        composeTestRule.waitForIdle()
        val endSlotLeft = composeTestRule.onNodeWithText("01", useUnmergedTree = true).getUnclippedBoundsInRoot().left
        val endLabelLeft = composeTestRule.onNodeWithText("Messages", useUnmergedTree = true)
            .getUnclippedBoundsInRoot().left
        assertThat(endSlotLeft).isGreaterThan(endLabelLeft)

        // Disabling showQuickActionNumbers removes "01" completely
        appearance = appearance.copy(showQuickActionNumbers = false)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("01", useUnmergedTree = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("Messages", useUnmergedTree = true).assertIsDisplayed()
    }
}
