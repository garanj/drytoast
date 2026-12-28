package com.garan.drytoast

import android.graphics.BitmapFactory
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.garan.drytoast.core.model.AppAccessState
import com.garan.drytoast.core.model.AppAssignment
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.CustomProfile
import com.garan.drytoast.core.model.DayOfWeek
import com.garan.drytoast.core.model.FrictionChoice
import com.garan.drytoast.core.model.FrictionPolicy
import com.garan.drytoast.core.model.GeneralSettings
import com.garan.drytoast.core.model.HomeTextAlignment
import com.garan.drytoast.core.model.HomeTextScale
import com.garan.drytoast.core.model.HomeTextWeight
import com.garan.drytoast.core.model.HomeTypeface
import com.garan.drytoast.core.model.HomeVerticalAnchor
import com.garan.drytoast.core.model.InstalledApp
import com.garan.drytoast.core.model.NfcTrigger
import com.garan.drytoast.core.model.NfcTriggerMode
import com.garan.drytoast.core.model.ProfileDefaultRule
import com.garan.drytoast.core.model.ProfileTrigger
import com.garan.drytoast.core.model.SavedTrigger
import com.garan.drytoast.core.model.ScheduleTrigger
import com.garan.drytoast.core.model.ThemeMode
import com.garan.drytoast.core.model.ThemeTint
import com.garan.drytoast.core.model.TimeOfDay
import com.garan.drytoast.core.model.TriggerRule
import com.garan.drytoast.core.search.MatchType
import com.garan.drytoast.core.search.SearchItem
import com.garan.drytoast.core.search.SearchResult
import com.garan.drytoast.ui.friction.CaretTracingSurface
import com.garan.drytoast.ui.friction.DragSortSurface
import com.garan.drytoast.ui.home.DryToastHomeCanvas
import com.garan.drytoast.ui.home.HomeAppearanceSpec
import com.garan.drytoast.ui.home.LocalHomeAppearance
import com.garan.drytoast.ui.search.DryToastSearchSurface
import com.garan.drytoast.ui.search.QuickActionUiItem
import com.garan.drytoast.ui.settings.AppearanceEditorScreen
import com.garan.drytoast.ui.settings.HardenedModeScreen
import com.garan.drytoast.ui.settings.ProfilesScreen
import com.garan.drytoast.ui.theme.DryToastTheme
import com.github.takahirom.roborazzi.captureRoboImage
import com.google.common.truth.Truth.assertThat
import kotlinx.collections.immutable.persistentListOf
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Generates and verifies 2x HiDPI (`640 × 940` px, `w320dp-h470dp-xhdpi`) unframed screenshots
 * for `drytoast.app` (`site/images/`), cycling Dry Toast's Instrument Tints and typefaces.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w320dp-h470dp-xhdpi")
class SiteImagesScreenshotTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    private val calendarKey = ComponentKey("com.google.android.calendar", "AllInOneActivity")
    private val cameraKey = ComponentKey("com.android.camera", "CameraActivity")
    private val clockKey = ComponentKey("com.google.android.deskclock", "DeskClock")
    private val mapsKey = ComponentKey("com.google.android.apps.maps", "MapsActivity")
    private val messagesKey = ComponentKey("com.google.android.apps.messaging", "ConversationListActivity")
    private val notesKey = ComponentKey("com.example.notes", "MainActivity")
    private val newsKey = ComponentKey("com.example.news", "FeedActivity")

    private val sampleApps = listOf(
        InstalledApp(calendarKey, "Calendar"),
        InstalledApp(cameraKey, "Camera"),
        InstalledApp(clockKey, "Clock"),
        InstalledApp(mapsKey, "Maps"),
        InstalledApp(messagesKey, "Messages"),
        InstalledApp(notesKey, "Notes"),
        InstalledApp(newsKey, "News Reader"),
    )

    private val quickActions = persistentListOf(
        QuickActionUiItem(1, messagesKey, "Messages", AppAccessState.Direct),
        QuickActionUiItem(2, calendarKey, "Calendar", AppAccessState.Direct),
        QuickActionUiItem(3, mapsKey, "Maps", AppAccessState.Direct),
        QuickActionUiItem(4, notesKey, "Notes", AppAccessState.Direct),
        QuickActionUiItem(5, cameraKey, "Camera", AppAccessState.Direct),
    )

    private val sampleTriggers = listOf(
        SavedTrigger(
            id = "t-work",
            name = "Workday",
            trigger = ProfileTrigger.Schedule(
                ScheduleTrigger(
                    days = setOf(
                        DayOfWeek.MONDAY,
                        DayOfWeek.TUESDAY,
                        DayOfWeek.WEDNESDAY,
                        DayOfWeek.THURSDAY,
                        DayOfWeek.FRIDAY,
                    ),
                    startTime = TimeOfDay(9, 0),
                    endTime = TimeOfDay(17, 30),
                ),
            ),
        ),
        SavedTrigger(
            id = "t-evening",
            name = "Living Room NFC",
            trigger = ProfileTrigger.Nfc(NfcTrigger()),
        ),
    )

    private val sampleProfiles = listOf(
        CustomProfile(
            id = "work",
            name = "Work",
            priority = 0,
            enabled = true,
            colorIndex = 0,
            activationRules = listOf(TriggerRule(listOf("t-work"))),
            appAssignments = mapOf(
                newsKey to AppAssignment.Guarded(FrictionChoice.CARET_TRACING),
            ),
        ),
        CustomProfile(
            id = "evening",
            name = "Evening",
            priority = 1,
            enabled = true,
            colorIndex = 2,
            activationRules = listOf(TriggerRule(listOf("t-evening"))),
            defaultRule = ProfileDefaultRule.BLOCK_ALL,
            appAssignments = mapOf(newsKey to AppAssignment.Standard),
        ),
    )

    private fun captureSiteImage(fileName: String) {
        val outFile = File("../site/images/$fileName")
        outFile.parentFile?.mkdirs()
        composeTestRule.onRoot().captureRoboImage(outFile)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(outFile.absolutePath, bounds)
        assertThat(bounds.outWidth).isEqualTo(640)
        assertThat(bounds.outHeight).isEqualTo(940)
    }

    @Composable
    private fun SiteFrame(
        darkTheme: Boolean,
        themeTint: ThemeTint = ThemeTint.NEUTRAL,
        typeface: HomeTypeface = HomeTypeface.SANS,
        appearance: HomeAppearanceSpec = HomeAppearanceSpec(typeface = typeface),
        content: @Composable () -> Unit,
    ) {
        DryToastTheme(darkTheme = darkTheme, themeTint = themeTint, typeface = typeface) {
            CompositionLocalProvider(LocalHomeAppearance provides appearance) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background),
                ) {
                    content()
                }
            }
        }
    }

    @Test
    fun siteImage_home() {
        composeTestRule.setContent {
            SiteFrame(darkTheme = true, themeTint = ThemeTint.NEUTRAL, typeface = HomeTypeface.SANS) {
                DryToastHomeCanvas(
                    timeText = "10:09",
                    dateText = "Monday, November 2",
                    statusText = "",
                    activeProfiles = persistentListOf(sampleProfiles[0]),
                    contentTopSpacing = 12.dp,
                ) {
                    DryToastSearchSurface(
                        query = "",
                        onQueryChange = {},
                        results = persistentListOf(),
                        onItemClick = {},
                        quickActions = quickActions,
                    )
                }
            }
        }
        captureSiteImage("home.png")
    }

    @Test
    fun siteImage_search() {
        val results = persistentListOf(
            SearchResult(
                item = SearchItem.App(calendarKey, "Calendar", AppAccessState.Direct),
                score = 799_995,
                matchType = MatchType.PREFIX,
            ),
            SearchResult(
                item = SearchItem.App(cameraKey, "Camera", AppAccessState.Direct),
                score = 799_990,
                matchType = MatchType.PREFIX,
            ),
            SearchResult(
                item = SearchItem.App(newsKey, "News Reader", AppAccessState.Guarded(FrictionPolicy.TypedIntention)),
                score = 799_980,
                matchType = MatchType.SUBSTRING,
            ),
        )
        composeTestRule.setContent {
            SiteFrame(darkTheme = true, themeTint = ThemeTint.SAGE, typeface = HomeTypeface.MONO) {
                DryToastHomeCanvas(
                    timeText = "10:09",
                    dateText = "Monday, November 2",
                    statusText = "",
                    activeProfiles = persistentListOf(sampleProfiles[0]),
                    showDialerIcon = false,
                    showHelpIcon = false,
                    showSettingsIcon = false,
                    contentTopSpacing = 12.dp,
                ) {
                    DryToastSearchSurface(
                        query = "ca",
                        onQueryChange = {},
                        results = results,
                        onItemClick = {},
                    )
                }
            }
        }
        captureSiteImage("search.png")
    }

    @Test
    fun siteImage_toaster() {
        composeTestRule.setContent {
            SiteFrame(darkTheme = false, themeTint = ThemeTint.TOAST, typeface = HomeTypeface.MONO) {
                CaretTracingSurface(onConfirmOpen = {}, onDismiss = {}, embedded = true)
            }
        }
        captureSiteImage("toaster.png")
    }

    @Test
    fun siteImage_friction() {
        composeTestRule.setContent {
            SiteFrame(darkTheme = true, themeTint = ThemeTint.AMBER, typeface = HomeTypeface.MONO) {
                DragSortSurface(
                    onConfirmOpen = {},
                    onDismiss = {},
                    pairCount = 4,
                    seed = 42L,
                    embedded = true,
                )
            }
        }
        captureSiteImage("friction.png")
    }

    @Test
    fun siteImage_appearance() {
        val general = GeneralSettings(
            themeMode = ThemeMode.DARK,
            themeTint = ThemeTint.TOAST,
            homeTypeface = HomeTypeface.SERIF,
            homeTextAlignment = HomeTextAlignment.START,
        )
        composeTestRule.setContent {
            SiteFrame(darkTheme = true, themeTint = ThemeTint.TOAST, typeface = HomeTypeface.SERIF) {
                AppearanceEditorScreen(
                    general = general,
                    quickActions = sampleApps.take(4),
                    onUpdateThemeMode = {},
                    onUpdateThemeTint = {},
                    onUpdateAlignment = {},
                    onUpdateVerticalAnchor = {},
                    onUpdateTextScale = {},
                    onUpdateTypeface = {},
                    onUpdateTextWeight = {},
                    onUpdateItalic = {},
                    onUpdateShowQuickActionNumbers = {},
                    onUpdateShowHomeDividers = {},
                    onResetAppearance = {},
                    onBack = {},
                )
            }
        }
        captureSiteImage("appearance.png")
    }

    @Test
    fun siteImage_profiles() {
        composeTestRule.setContent {
            SiteFrame(darkTheme = true, themeTint = ThemeTint.DUSK, typeface = HomeTypeface.SANS) {
                ProfilesScreen(
                    profiles = sampleProfiles,
                    savedTriggers = sampleTriggers,
                    onSaveProfile = {},
                    onDeleteProfile = {},
                    onReorderProfiles = {},
                    onConfigureProfileApps = {},
                    onBack = {},
                )
            }
        }
        captureSiteImage("profiles.png")
    }

    @Test
    fun siteImage_hardened() {
        composeTestRule.setContent {
            SiteFrame(darkTheme = true, themeTint = ThemeTint.AQUA, typeface = HomeTypeface.SANS) {
                HardenedModeScreen(
                    isHardenedModeActive = true,
                    blockNewAppInstalls = true,
                    isSettingsLocked = true,
                    onBack = {},
                )
            }
        }
        captureSiteImage("hardened.png")
    }

    @Test
    fun siteImage_setup_daily_driver() {
        val walletKey = ComponentKey("com.google.android.apps.walletnfcrel", "WalletActivity")
        val dailyQuickActions = persistentListOf(
            QuickActionUiItem(1, messagesKey, "Messages", AppAccessState.Direct),
            QuickActionUiItem(2, mapsKey, "Maps", AppAccessState.Direct),
            QuickActionUiItem(3, walletKey, "Wallet", AppAccessState.Direct),
            QuickActionUiItem(4, cameraKey, "Camera", AppAccessState.Direct),
        )
        val appearance = HomeAppearanceSpec(
            alignment = HomeTextAlignment.START,
            textScale = HomeTextScale.SMALL,
            typeface = HomeTypeface.SERIF,
            textWeight = HomeTextWeight.REGULAR,
            showQuickActionNumbers = true,
            showDividers = true,
        )
        composeTestRule.setContent {
            SiteFrame(
                darkTheme = true,
                themeTint = ThemeTint.TOAST,
                typeface = HomeTypeface.SERIF,
                appearance = appearance,
            ) {
                DryToastHomeCanvas(
                    timeText = "09:15",
                    dateText = "Tuesday 29 December",
                    statusText = "",
                    activeProfiles = persistentListOf(sampleProfiles[0]),
                    contentTopSpacing = 8.dp,
                ) {
                    DryToastSearchSurface(
                        query = "",
                        onQueryChange = {},
                        results = persistentListOf(),
                        onItemClick = {},
                        quickActions = dailyQuickActions,
                    )
                }
            }
        }
        captureSiteImage("setup-daily-driver.png")
    }

    @Test
    fun siteImage_setup_office_commuter() {
        val appearance = HomeAppearanceSpec(
            alignment = HomeTextAlignment.CENTER,
            typeface = HomeTypeface.SANS,
        )
        composeTestRule.setContent {
            SiteFrame(
                darkTheme = false,
                themeTint = ThemeTint.SAGE,
                typeface = HomeTypeface.SANS,
                appearance = appearance,
            ) {
                DragSortSurface(
                    onConfirmOpen = {},
                    onDismiss = {},
                    pairCount = 4,
                    seed = 17L,
                    embedded = true,
                )
            }
        }
        captureSiteImage("setup-office-commuter.png")
    }

    @Test
    fun siteImage_setup_nfc_break() {
        val nfcTriggers = listOf(
            SavedTrigger(
                id = "t-fridge-break",
                name = "Fridge NFC Tag",
                trigger = ProfileTrigger.Nfc(
                    NfcTrigger(
                        mode = NfcTriggerMode.TIMED_SESSION,
                        durationMinutes = 15,
                        maxDailyUses = 2,
                    ),
                ),
            ),
            SavedTrigger(
                id = "t-living-room",
                name = "Living Room Card",
                trigger = ProfileTrigger.Nfc(
                    NfcTrigger(
                        mode = NfcTriggerMode.TOGGLE_ON_TAP,
                    ),
                ),
            ),
        )
        val nfcProfiles = listOf(
            CustomProfile(
                id = "break-15",
                name = "15-Min Break",
                priority = 0,
                enabled = true,
                colorIndex = 1,
                activationRules = listOf(TriggerRule(listOf("t-fridge-break"))),
                appAssignments = mapOf(newsKey to AppAssignment.Standard),
            ),
            CustomProfile(
                id = "evening-nfc",
                name = "Evening News",
                priority = 1,
                enabled = true,
                colorIndex = 2,
                activationRules = listOf(TriggerRule(listOf("t-living-room"))),
                appAssignments = mapOf(newsKey to AppAssignment.Standard),
            ),
        )
        composeTestRule.setContent {
            SiteFrame(
                darkTheme = true,
                themeTint = ThemeTint.AQUA,
                typeface = HomeTypeface.SANS,
            ) {
                ProfilesScreen(
                    profiles = nfcProfiles,
                    savedTriggers = nfcTriggers,
                    onSaveProfile = {},
                    onDeleteProfile = {},
                    onReorderProfiles = {},
                    onConfigureProfileApps = {},
                    onBack = {},
                )
            }
        }
        captureSiteImage("setup-nfc-break.png")
    }

    @Test
    fun siteImage_setup_bedtime_hardened() {
        val bedtimeProfile = CustomProfile(
            id = "bedtime",
            name = "Bedtime",
            priority = 0,
            enabled = true,
            colorIndex = 3,
            defaultRule = ProfileDefaultRule.BLOCK_ALL,
            appAssignments = mapOf(clockKey to AppAssignment.Standard),
        )
        val bedtimeQuickActions = persistentListOf(
            QuickActionUiItem(1, clockKey, "Clock", AppAccessState.Direct),
            QuickActionUiItem(2, notesKey, "Notes", AppAccessState.Direct),
        )
        val appearance = HomeAppearanceSpec(
            alignment = HomeTextAlignment.CENTER,
            verticalAnchor = HomeVerticalAnchor.CENTER,
            typeface = HomeTypeface.MONO,
            textWeight = HomeTextWeight.LIGHT,
            showQuickActionNumbers = false,
            showDividers = false,
        )
        composeTestRule.setContent {
            SiteFrame(
                darkTheme = true,
                themeTint = ThemeTint.AMBER,
                typeface = HomeTypeface.MONO,
                appearance = appearance,
            ) {
                DryToastHomeCanvas(
                    timeText = "22:15",
                    dateText = "Tuesday 29 December",
                    statusText = "11 unlocks · 2h 14m rest",
                    activeProfiles = persistentListOf(bedtimeProfile),
                    contentTopSpacing = 16.dp,
                ) {
                    DryToastSearchSurface(
                        query = "",
                        onQueryChange = {},
                        results = persistentListOf(),
                        onItemClick = {},
                        quickActions = bedtimeQuickActions,
                    )
                }
            }
        }
        captureSiteImage("setup-bedtime-hardened.png")
    }
}
