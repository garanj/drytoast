package com.garan.drytoast

import android.graphics.BitmapFactory
import androidx.activity.ComponentActivity
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.scene.SinglePaneSceneStrategy
import androidx.navigation3.ui.NavDisplay
import com.garan.drytoast.core.model.AppAccessState
import com.garan.drytoast.core.model.AppAssignment
import com.garan.drytoast.core.model.AppShortcut
import com.garan.drytoast.core.model.BaseProfileSettings
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.CustomProfile
import com.garan.drytoast.core.model.DayOfWeek
import com.garan.drytoast.core.model.FrictionChoice
import com.garan.drytoast.core.model.FrictionPolicy
import com.garan.drytoast.core.model.GeneralSettings
import com.garan.drytoast.core.model.HomeTextAlignment
import com.garan.drytoast.core.model.HomeTypeface
import com.garan.drytoast.core.model.InstalledApp
import com.garan.drytoast.core.model.NfcTagEntry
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
import com.garan.drytoast.ui.home.DryToastHomeCanvas
import com.garan.drytoast.ui.home.HomeAppearanceSpec
import com.garan.drytoast.ui.home.LocalHomeAppearance
import com.garan.drytoast.ui.search.DryToastSearchSurface
import com.garan.drytoast.ui.search.QuickActionUiItem
import com.garan.drytoast.ui.settings.AppearanceEditorScreen
import com.garan.drytoast.ui.settings.ConfigureAppsScreen
import com.garan.drytoast.ui.settings.DryToastSettingsScreen
import com.garan.drytoast.ui.settings.ProfilesScreen
import com.garan.drytoast.ui.settings.SettingsDetailSection
import com.garan.drytoast.ui.settings.SettingsTwoPaneSceneStrategy
import com.garan.drytoast.ui.settings.SettingsUiState
import com.garan.drytoast.ui.settings.rememberSettingsTwoPaneSceneStrategy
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
 * Generates and verifies high-resolution Google Play Console store listing screenshots in exact
 * numbered upload order across all four required form factors:
 * - **Phone (`docs/play-store/phone/`):** 6 scenes, `1080 × 1920` px (`9:16`, `w432dp-h768dp-400dpi`)
 * - **7-inch Tablet (`docs/play-store/tablet-7in/`):** 4 scenes, `1920 × 1200` px (`16:10`, `w960dp-h600dp-xhdpi`)
 * - **10-inch Tablet (`docs/play-store/tablet-10in/`):** 4 scenes, `2560 × 1600` px (`16:10`, `w1280dp-h800dp-xhdpi`)
 * - **Foldable (`docs/play-store/foldable/`):** 5 scenes (`1:1` `2160 × 2160`, `4:3` `2520 × 1890`, `10:16` `1200 × 1920`)
 *
 * Each gallery leads with Dry Toast's default Dark AMOLED polarity in Slots 1–2 and surfaces
 * Light / E-Ink mode in Slot 3 (peeking into Play's first-glance carousel) inside a monochrome
 * editorial device frame.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class PlayStoreAssetsScreenshotTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    private val calendarKey = ComponentKey("com.google.android.calendar", "AllInOneActivity")
    private val cameraKey = ComponentKey("com.android.camera", "CameraActivity")
    private val chromeKey = ComponentKey("com.android.chrome", "Main")
    private val clockKey = ComponentKey("com.google.android.deskclock", "DeskClock")
    private val discordKey = ComponentKey("com.discord", "MainActivity")
    private val gmailKey = ComponentKey("com.google.android.gm", "ConversationListActivityGmail")
    private val mapsKey = ComponentKey("com.google.android.apps.maps", "MapsActivity")
    private val socialKey = ComponentKey("com.instagram.android", "MainActivity")
    private val videoKey = ComponentKey("com.google.android.youtube", "HomeActivity")

    private val sampleApps = persistentListOf(
        InstalledApp(calendarKey, "Calendar"),
        InstalledApp(cameraKey, "Camera"),
        InstalledApp(chromeKey, "Chrome"),
        InstalledApp(clockKey, "Clock"),
        InstalledApp(discordKey, "Discord"),
        InstalledApp(gmailKey, "Gmail"),
        InstalledApp(socialKey, "Instagram"),
        InstalledApp(mapsKey, "Maps"),
        InstalledApp(videoKey, "YouTube"),
    )

    private val baseAssignments = mapOf(
        chromeKey to AppAssignment.Guarded(),
        discordKey to AppAssignment.Blocked,
        gmailKey to AppAssignment.Guarded(),
        socialKey to AppAssignment.Blocked,
        videoKey to AppAssignment.Blocked,
    )

    private val quickActions = persistentListOf(
        QuickActionUiItem(1, cameraKey, "Camera", AppAccessState.Direct),
        QuickActionUiItem(2, gmailKey, "Gmail", AppAccessState.Guarded(FrictionPolicy.TypedIntention)),
        QuickActionUiItem(3, mapsKey, "Maps", AppAccessState.Direct),
    )

    private val workTrigger = SavedTrigger(
        id = "t-work",
        name = "Workday Focus",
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
                endTime = TimeOfDay(17, 0),
            ),
        ),
    )

    private val bedtimeTrigger = SavedTrigger(
        id = "t-bedtime",
        name = "Evening Wind-Down",
        trigger = ProfileTrigger.Schedule(
            ScheduleTrigger(
                days = DayOfWeek.entries.toSet(),
                startTime = TimeOfDay(22, 0),
                endTime = TimeOfDay(6, 30),
            ),
        ),
    )

    private val sampleProfiles = persistentListOf(
        CustomProfile(
            id = "work",
            name = "Deep Work",
            priority = 0,
            enabled = true,
            colorIndex = 0,
            activationRules = listOf(TriggerRule(listOf("t-work"))),
            appAssignments = mapOf(
                socialKey to AppAssignment.Blocked,
                videoKey to AppAssignment.Blocked,
                chromeKey to AppAssignment.Guarded(),
            ),
        ),
        CustomProfile(
            id = "bedtime",
            name = "Bedtime",
            priority = 1,
            enabled = true,
            colorIndex = 2,
            activationRules = listOf(TriggerRule(listOf("t-bedtime"))),
            defaultRule = ProfileDefaultRule.BLOCK_ALL,
            appAssignments = mapOf(clockKey to AppAssignment.Standard),
        ),
    )

    private fun capturePlayAsset(relativePath: String, expectedWidth: Int, expectedHeight: Int) {
        val assetFile = File("../docs/play-store/$relativePath")
        assetFile.parentFile?.mkdirs()
        composeTestRule.onRoot().captureRoboImage(assetFile)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(assetFile.absolutePath, bounds)
        assertThat(bounds.outWidth).isEqualTo(expectedWidth)
        assertThat(bounds.outHeight).isEqualTo(expectedHeight)
        assertThat(bounds.outWidth).isIn(960..3840)
        assertThat(bounds.outHeight).isIn(960..3840)
    }

    private val deskNfcTrigger = SavedTrigger(
        id = "t-desk-nfc",
        name = "Desk NFC Sticker",
        trigger = ProfileTrigger.Nfc(
            NfcTrigger(
                tags = listOf(NfcTagEntry("04:A2:3F:8B", "Desk")),
                mode = NfcTriggerMode.TOGGLE_ON_TAP,
            ),
        ),
    )

    private val phoneProfilesWithNfc = persistentListOf(
        CustomProfile(
            id = "work",
            name = "Deep Work",
            priority = 0,
            enabled = true,
            colorIndex = 0,
            activationRules = listOf(TriggerRule(listOf("t-desk-nfc"))),
            appAssignments = mapOf(
                socialKey to AppAssignment.Blocked,
                videoKey to AppAssignment.Blocked,
                chromeKey to AppAssignment.Guarded(),
            ),
        ),
        sampleProfiles[1],
    )

    // -------------------------------------------------------------------------
    // PHONE (1080 × 1920 px, 9:16 portrait) — 7 ordered scenes (#415)
    // -------------------------------------------------------------------------

    @Test
    @Config(sdk = [34], qualifiers = "w432dp-h768dp-400dpi")
    fun playStore_phone_01_homeDark() {
        composeTestRule.setContent {
            PlayStoreMarketingFrame(
                eyebrow = "FREE · OPEN SOURCE · ZERO INTERNET",
                headline = "A calm, text-only launcher.",
                darkTheme = true,
                compact = true,
                themeTint = ThemeTint.NEUTRAL,
                typeface = HomeTypeface.SANS,
            ) {
                SampleHomeContent(contentTopSpacing = 12.dp)
            }
        }
        capturePlayAsset("phone/01_home_dark_1080x1920.png", expectedWidth = 1080, expectedHeight = 1920)
    }

    @Test
    @Config(sdk = [34], qualifiers = "w432dp-h768dp-400dpi")
    fun playStore_phone_02_configureAppsAquaLight() {
        composeTestRule.setContent {
            PlayStoreMarketingFrame(
                eyebrow = "NO ACCESSIBILITY SERVICE",
                headline = "Allow, Guard, or Block.",
                darkTheme = false,
                compact = true,
                themeTint = ThemeTint.AQUA,
                typeface = HomeTypeface.SANS,
            ) {
                ConfigureAppsScreen(
                    availableApps = sampleApps,
                    initialAssignments = baseAssignments,
                    defaultFriction = FrictionChoice.TYPED_INTENTION,
                    onSave = {},
                    onBack = {},
                )
            }
        }
        capturePlayAsset(
            "phone/02_configure_apps_aqua_light_1080x1920.png",
            expectedWidth = 1080,
            expectedHeight = 1920,
        )
    }

    @Test
    @Config(sdk = [34], qualifiers = "w432dp-h768dp-400dpi")
    fun playStore_phone_03_toasterToastLight() {
        composeTestRule.setContent {
            PlayStoreMarketingFrame(
                eyebrow = "INTENTIONAL FRICTION",
                headline = "Pause before you scroll.",
                darkTheme = false,
                compact = true,
                themeTint = ThemeTint.TOAST,
                typeface = HomeTypeface.MONO,
            ) {
                CaretTracingSurface(
                    onConfirmOpen = {},
                    onDismiss = {},
                    embedded = true,
                )
            }
        }
        capturePlayAsset("phone/03_toaster_toast_light_1080x1920.png", expectedWidth = 1080, expectedHeight = 1920)
    }

    @Test
    @Config(sdk = [34], qualifiers = "w432dp-h768dp-400dpi")
    fun playStore_phone_04_profilesDuskDark() {
        composeTestRule.setContent {
            PlayStoreMarketingFrame(
                eyebrow = "SCHEDULES & $0.50 NFC TAGS",
                headline = "Lock apps with a tap.",
                darkTheme = true,
                compact = true,
                themeTint = ThemeTint.DUSK,
                typeface = HomeTypeface.SANS,
            ) {
                ProfilesScreen(
                    profiles = phoneProfilesWithNfc,
                    savedTriggers = persistentListOf(deskNfcTrigger, bedtimeTrigger),
                    onSaveProfile = {},
                    onDeleteProfile = {},
                    onReorderProfiles = {},
                    onConfigureProfileApps = {},
                    onBack = {},
                )
            }
        }
        capturePlayAsset("phone/04_profiles_dusk_dark_1080x1920.png", expectedWidth = 1080, expectedHeight = 1920)
    }

    @Test
    @Config(sdk = [34], qualifiers = "w432dp-h768dp-400dpi")
    fun playStore_phone_05_homeLightEInk() {
        composeTestRule.setContent {
            PlayStoreMarketingFrame(
                eyebrow = "LIGHT & E-INK MODE",
                headline = "Crisp in daylight.",
                darkTheme = false,
                compact = true,
                themeTint = ThemeTint.NEUTRAL,
                typeface = HomeTypeface.SERIF,
                appearance = HomeAppearanceSpec(
                    alignment = HomeTextAlignment.CENTER,
                    typeface = HomeTypeface.SERIF,
                ),
            ) {
                SampleHomeContent(contentTopSpacing = 12.dp)
            }
        }
        capturePlayAsset("phone/05_home_light_eink_1080x1920.png", expectedWidth = 1080, expectedHeight = 1920)
    }

    @Test
    @Config(sdk = [34], qualifiers = "w432dp-h768dp-400dpi")
    fun playStore_phone_06_searchSageDark() {
        composeTestRule.setContent {
            PlayStoreMarketingFrame(
                eyebrow = "INSTANT SEARCH",
                headline = "Type what you intend.",
                darkTheme = true,
                compact = true,
                themeTint = ThemeTint.SAGE,
                typeface = HomeTypeface.MONO,
            ) {
                SampleSearchContent(contentTopSpacing = 12.dp)
            }
        }
        capturePlayAsset("phone/06_search_sage_dark_1080x1920.png", expectedWidth = 1080, expectedHeight = 1920)
    }

    @Test
    @Config(sdk = [34], qualifiers = "w432dp-h768dp-400dpi")
    fun playStore_phone_07_appearanceToastDark() {
        val appearanceGeneral = GeneralSettings(
            themeMode = ThemeMode.DARK,
            themeTint = ThemeTint.TOAST,
            homeTypeface = HomeTypeface.SERIF,
            homeTextAlignment = HomeTextAlignment.START,
        )
        composeTestRule.setContent {
            PlayStoreMarketingFrame(
                eyebrow = "APPEARANCE EDITOR",
                headline = "Tactile tints & typography.",
                darkTheme = true,
                compact = true,
                themeTint = ThemeTint.TOAST,
                typeface = HomeTypeface.SERIF,
            ) {
                AppearanceEditorScreen(
                    general = appearanceGeneral,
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
        capturePlayAsset("phone/07_appearance_toast_dark_1080x1920.png", expectedWidth = 1080, expectedHeight = 1920)
    }

    // -------------------------------------------------------------------------
    // 7-INCH TABLET (1920 × 1200 px, 16:10 landscape) — 4 ordered scenes (#238, #280)
    // -------------------------------------------------------------------------

    @Test
    @Config(sdk = [34], qualifiers = "w960dp-h600dp-xhdpi")
    fun playStore_tablet7in_01_homeDark() {
        composeTestRule.setContent {
            PlayStoreMarketingFrame(
                eyebrow = "TEXT-ONLY LAUNCHER",
                headline = "Quiet by default.",
                darkTheme = true,
                compact = false,
            ) {
                SampleHomeContent(contentTopSpacing = 16.dp)
            }
        }
        capturePlayAsset("tablet-7in/01_home_dark_1920x1200.png", expectedWidth = 1920, expectedHeight = 1200)
    }

    @Test
    @Config(sdk = [34], qualifiers = "w960dp-h600dp-xhdpi")
    fun playStore_tablet7in_02_settingsMasterDetailDark() {
        val uiState = sampleSettingsUiState(themeMode = ThemeMode.DARK)
        composeTestRule.setContent {
            PlayStoreMarketingFrame(
                eyebrow = "APP GATEKEEPER",
                headline = "Allow, Guard, or Block.",
                darkTheme = true,
                compact = false,
                themeTint = ThemeTint.AQUA,
                typeface = HomeTypeface.MONO,
            ) {
                SampleSettingsTwoPane(uiState = uiState, showProfilesDetail = false)
            }
        }
        capturePlayAsset(
            "tablet-7in/02_settings_master_detail_dark_1920x1200.png",
            expectedWidth = 1920,
            expectedHeight = 1200,
        )
    }

    @Test
    @Config(sdk = [34], qualifiers = "w960dp-h600dp-xhdpi")
    fun playStore_tablet7in_03_homeLightEInk() {
        composeTestRule.setContent {
            PlayStoreMarketingFrame(
                eyebrow = "LIGHT & E-INK MODE",
                headline = "Crisp in daylight & e-ink.",
                darkTheme = false,
                compact = false,
                themeTint = ThemeTint.NEUTRAL,
                typeface = HomeTypeface.SERIF,
                appearance = HomeAppearanceSpec(
                    alignment = HomeTextAlignment.CENTER,
                    typeface = HomeTypeface.SERIF,
                ),
            ) {
                SampleHomeContent(contentTopSpacing = 16.dp)
            }
        }
        capturePlayAsset("tablet-7in/03_home_light_eink_1920x1200.png", expectedWidth = 1920, expectedHeight = 1200)
    }

    @Test
    @Config(sdk = [34], qualifiers = "w960dp-h600dp-xhdpi")
    fun playStore_tablet7in_04_toasterLightEInk() {
        composeTestRule.setContent {
            PlayStoreMarketingFrame(
                eyebrow = "INTENTIONAL FRICTION",
                headline = "Pause before you scroll.",
                darkTheme = false,
                compact = false,
                themeTint = ThemeTint.TOAST,
                typeface = HomeTypeface.MONO,
            ) {
                CaretTracingSurface(
                    onConfirmOpen = {},
                    onDismiss = {},
                    embedded = true,
                )
            }
        }
        capturePlayAsset(
            "tablet-7in/04_toaster_light_eink_1920x1200.png",
            expectedWidth = 1920,
            expectedHeight = 1200,
        )
    }

    // -------------------------------------------------------------------------
    // 10-INCH TABLET (2560 × 1600 px, 16:10 landscape) — 4 ordered scenes (#238, #280)
    // -------------------------------------------------------------------------

    @Test
    @Config(sdk = [34], qualifiers = "w1280dp-h800dp-xhdpi")
    fun playStore_tablet10in_01_homeSearchDark() {
        composeTestRule.setContent {
            PlayStoreMarketingFrame(
                eyebrow = "INSTANT SEARCH",
                headline = "Type what you intend.",
                darkTheme = true,
                compact = false,
                themeTint = ThemeTint.SAGE,
                typeface = HomeTypeface.MONO,
            ) {
                SampleSearchContent(contentTopSpacing = 24.dp)
            }
        }
        capturePlayAsset("tablet-10in/01_home_search_dark_2560x1600.png", expectedWidth = 2560, expectedHeight = 1600)
    }

    @Test
    @Config(sdk = [34], qualifiers = "w1280dp-h800dp-xhdpi")
    fun playStore_tablet10in_02_settingsProfilesDark() {
        val uiState = sampleSettingsUiState(themeMode = ThemeMode.DARK)
        composeTestRule.setContent {
            PlayStoreMarketingFrame(
                eyebrow = "FOCUS PROFILES",
                headline = "Rules by time, place & NFC.",
                darkTheme = true,
                compact = false,
                themeTint = ThemeTint.DUSK,
                typeface = HomeTypeface.SANS,
            ) {
                SampleSettingsTwoPane(uiState = uiState, showProfilesDetail = true)
            }
        }
        capturePlayAsset(
            "tablet-10in/02_settings_profiles_dark_2560x1600.png",
            expectedWidth = 2560,
            expectedHeight = 1600,
        )
    }

    @Test
    @Config(sdk = [34], qualifiers = "w1280dp-h800dp-xhdpi")
    fun playStore_tablet10in_03_homeLightEInk() {
        composeTestRule.setContent {
            PlayStoreMarketingFrame(
                eyebrow = "LIGHT & E-INK MODE",
                headline = "Crisp in daylight & e-ink.",
                darkTheme = false,
                compact = false,
                themeTint = ThemeTint.NEUTRAL,
                typeface = HomeTypeface.SERIF,
                appearance = HomeAppearanceSpec(
                    alignment = HomeTextAlignment.CENTER,
                    typeface = HomeTypeface.SERIF,
                ),
            ) {
                SampleHomeContent(contentTopSpacing = 24.dp)
            }
        }
        capturePlayAsset("tablet-10in/03_home_light_eink_2560x1600.png", expectedWidth = 2560, expectedHeight = 1600)
    }

    @Test
    @Config(sdk = [34], qualifiers = "w1280dp-h800dp-xhdpi")
    fun playStore_tablet10in_04_settingsLightEInk() {
        val uiState = sampleSettingsUiState(themeMode = ThemeMode.LIGHT)
        composeTestRule.setContent {
            PlayStoreMarketingFrame(
                eyebrow = "DARK · LIGHT · TINTS",
                headline = "Adaptive across every screen.",
                darkTheme = false,
                compact = false,
                themeTint = ThemeTint.TOAST,
                typeface = HomeTypeface.SANS,
            ) {
                SampleSettingsTwoPane(uiState = uiState, showProfilesDetail = false)
            }
        }
        capturePlayAsset(
            "tablet-10in/04_settings_light_eink_2560x1600.png",
            expectedWidth = 2560,
            expectedHeight = 1600,
        )
    }

    // -------------------------------------------------------------------------
    // FOLDABLE (Unfolded 1:1, Unfolded 4:3, Outer 10:16) — 5 ordered scenes (#280)
    // -------------------------------------------------------------------------

    @Test
    @Config(sdk = [34], qualifiers = "w720dp-h720dp-xxhdpi")
    fun playStore_foldable_01_homeUnfoldedDark1x1() {
        composeTestRule.setContent {
            PlayStoreMarketingFrame(
                eyebrow = "TEXT-ONLY LAUNCHER",
                headline = "Quiet by default.",
                darkTheme = true,
                compact = false,
                themeTint = ThemeTint.NEUTRAL,
                typeface = HomeTypeface.SANS,
            ) {
                SampleHomeContent(contentTopSpacing = 16.dp)
            }
        }
        capturePlayAsset(
            "foldable/01_home_unfolded_dark_1x1_2160x2160.png",
            expectedWidth = 2160,
            expectedHeight = 2160,
        )
    }

    @Test
    @Config(sdk = [34], qualifiers = "w840dp-h630dp-xxhdpi")
    fun playStore_foldable_02_settingsUnfoldedDark4x3() {
        val uiState = sampleSettingsUiState(themeMode = ThemeMode.DARK)
        composeTestRule.setContent {
            PlayStoreMarketingFrame(
                eyebrow = "ADAPTIVE TWO-PANE",
                headline = "Built for foldables.",
                darkTheme = true,
                compact = false,
                themeTint = ThemeTint.AQUA,
                typeface = HomeTypeface.MONO,
            ) {
                SampleSettingsTwoPane(uiState = uiState, showProfilesDetail = false)
            }
        }
        capturePlayAsset(
            "foldable/02_settings_unfolded_dark_4x3_2520x1890.png",
            expectedWidth = 2520,
            expectedHeight = 1890,
        )
    }

    @Test
    @Config(sdk = [34], qualifiers = "w720dp-h720dp-xxhdpi")
    fun playStore_foldable_03_homeUnfoldedLightEInk1x1() {
        composeTestRule.setContent {
            PlayStoreMarketingFrame(
                eyebrow = "LIGHT & E-INK MODE",
                headline = "Crisp in daylight.",
                darkTheme = false,
                compact = false,
                themeTint = ThemeTint.NEUTRAL,
                typeface = HomeTypeface.SERIF,
                appearance = HomeAppearanceSpec(
                    alignment = HomeTextAlignment.CENTER,
                    typeface = HomeTypeface.SERIF,
                ),
            ) {
                SampleHomeContent(contentTopSpacing = 16.dp)
            }
        }
        capturePlayAsset(
            "foldable/03_home_unfolded_light_eink_1x1_2160x2160.png",
            expectedWidth = 2160,
            expectedHeight = 2160,
        )
    }

    @Test
    @Config(sdk = [34], qualifiers = "w400dp-h640dp-xxhdpi")
    fun playStore_foldable_04_outerSearchDark10x16() {
        composeTestRule.setContent {
            PlayStoreMarketingFrame(
                eyebrow = "INSTANT SEARCH",
                headline = "Type what you intend.",
                darkTheme = true,
                compact = true,
                themeTint = ThemeTint.SAGE,
                typeface = HomeTypeface.MONO,
            ) {
                SampleSearchContent(contentTopSpacing = 12.dp)
            }
        }
        capturePlayAsset(
            "foldable/04_outer_search_dark_10x16_1200x1920.png",
            expectedWidth = 1200,
            expectedHeight = 1920,
        )
    }

    @Test
    @Config(sdk = [34], qualifiers = "w720dp-h720dp-xxhdpi")
    fun playStore_foldable_05_profilesUnfoldedDark1x1() {
        val uiState = sampleSettingsUiState()
        composeTestRule.setContent {
            PlayStoreMarketingFrame(
                eyebrow = "FOCUS PROFILES",
                headline = "Rules by time, place & NFC.",
                darkTheme = true,
                compact = false,
                themeTint = ThemeTint.DUSK,
                typeface = HomeTypeface.SANS,
            ) {
                ProfilesScreen(
                    profiles = uiState.customProfiles,
                    savedTriggers = uiState.savedTriggers,
                    onSaveProfile = {},
                    onDeleteProfile = {},
                    onReorderProfiles = {},
                    onConfigureProfileApps = {},
                    onBack = {},
                )
            }
        }
        capturePlayAsset(
            "foldable/05_profiles_unfolded_dark_1x1_2160x2160.png",
            expectedWidth = 2160,
            expectedHeight = 2160,
        )
    }

    // -------------------------------------------------------------------------
    // Shared Editorial Presentation Frame & Sample Scenes
    // -------------------------------------------------------------------------

    @Composable
    private fun PlayStoreMarketingFrame(
        eyebrow: String,
        headline: String,
        darkTheme: Boolean,
        compact: Boolean,
        themeTint: ThemeTint = ThemeTint.NEUTRAL,
        typeface: HomeTypeface = HomeTypeface.SANS,
        appearance: HomeAppearanceSpec = HomeAppearanceSpec(typeface = typeface),
        content: @Composable () -> Unit,
    ) {
        DryToastTheme(
            darkTheme = darkTheme,
            themeTint = themeTint,
            typeface = typeface,
        ) {
            CompositionLocalProvider(LocalHomeAppearance provides appearance) {
                val colors = MaterialTheme.colorScheme
                val matBackground = if (darkTheme) colors.surfaceContainerLow else colors.surfaceContainer
                val bezelColor = if (darkTheme) colors.surfaceContainerHigh else colors.onSurface
                val bezelBorderColor = if (darkTheme) colors.outline else colors.onSurface
                val outerCorner = if (compact) 26.dp else 20.dp
                val innerCorner = if (compact) 20.dp else 14.dp
                val horizontalPad = if (compact) 18.dp else 28.dp
                val topPad = if (compact) 22.dp else 20.dp
                val bottomPad = if (compact) 18.dp else 22.dp
                val headerBottomGap = if (compact) 16.dp else 14.dp

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(matBackground)
                        .padding(start = horizontalPad, end = horizontalPad, top = topPad, bottom = bottomPad),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = eyebrow,
                        style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 2.sp),
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = headline,
                        style = if (compact) {
                            MaterialTheme.typography.headlineMedium
                        } else {
                            MaterialTheme.typography.headlineLarge
                        },
                        fontWeight = FontWeight.Medium,
                        color = colors.onBackground,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(modifier = Modifier.height(headerBottomGap))
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        shape = RoundedCornerShape(outerCorner),
                        color = bezelColor,
                        border = BorderStroke(1.5.dp, bezelBorderColor),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(6.dp)
                                .clip(RoundedCornerShape(innerCorner))
                                .background(colors.background),
                        ) {
                            content()
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun SampleHomeContent(contentTopSpacing: Dp) {
        DryToastHomeCanvas(
            timeText = "10:09",
            dateText = "Monday, November 2",
            statusText = "REST 48M  ·  2 UNLOCKS",
            activeProfiles = sampleProfiles,
            contentTopSpacing = contentTopSpacing,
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

    @Composable
    private fun SampleSearchContent(contentTopSpacing: Dp) {
        val results = sampleSearchResults()
        DryToastHomeCanvas(
            timeText = "10:09",
            dateText = "Monday, November 2",
            statusText = "REST 48M  ·  2 UNLOCKS",
            activeProfiles = persistentListOf(sampleProfiles[0]),
            showDialerIcon = false,
            showHelpIcon = false,
            showSettingsIcon = false,
            contentTopSpacing = contentTopSpacing,
        ) {
            DryToastSearchSurface(
                query = "ca",
                onQueryChange = {},
                results = results,
                onItemClick = {},
            )
        }
    }

    @Composable
    private fun SampleSettingsTwoPane(uiState: SettingsUiState, showProfilesDetail: Boolean) {
        val backStack = remember(showProfilesDetail) {
            if (showProfilesDetail) {
                mutableStateListOf<DryToastRoute>(
                    DryToastRoute.Home,
                    DryToastRoute.Settings,
                    DryToastRoute.Profiles,
                )
            } else {
                mutableStateListOf<DryToastRoute>(
                    DryToastRoute.Home,
                    DryToastRoute.Settings,
                )
            }
        }
        val twoPaneStrategy = rememberSettingsTwoPaneSceneStrategy<DryToastRoute>(isExpanded = true) {
            ConfigureAppsScreen(
                availableApps = sampleApps,
                initialAssignments = baseAssignments,
                defaultFriction = FrictionChoice.TYPED_INTENTION,
                onSave = {},
                onBack = {},
            )
        }
        NavDisplay(
            backStack = backStack,
            sceneStrategies = listOf(twoPaneStrategy, SinglePaneSceneStrategy()),
            onBack = {},
            entryProvider = entryProvider {
                entry<DryToastRoute.Home> {}
                entry<DryToastRoute.Settings>(metadata = SettingsTwoPaneSceneStrategy.masterMetadata()) {
                    DryToastSettingsScreen(
                        uiState = uiState,
                        onBack = {},
                        onNavigateToConfigureApps = {},
                        onUpdateShowUnlocks = {},
                        onUpdateShowRest = {},
                        onUpdateRequireFullTyping = {},
                        onUpdateDefaultFriction = {},
                        onAddQuickAction = {},
                        onRemoveQuickAction = {},
                    )
                }
                entry<DryToastRoute.Profiles>(
                    metadata = SettingsTwoPaneSceneStrategy.detailMetadata(SettingsDetailSection.PROFILES),
                ) {
                    ProfilesScreen(
                        profiles = uiState.customProfiles,
                        savedTriggers = uiState.savedTriggers,
                        onSaveProfile = {},
                        onDeleteProfile = {},
                        onReorderProfiles = {},
                        onConfigureProfileApps = {},
                        onBack = {},
                    )
                }
            },
        )
    }

    private fun sampleSearchResults() = persistentListOf(
        SearchResult(
            item = SearchItem.App(
                component = calendarKey,
                label = "Calendar",
                accessState = AppAccessState.Direct,
            ),
            score = 799_995,
            matchType = MatchType.PREFIX,
        ),
        SearchResult(
            item = SearchItem.Shortcut(
                shortcut = AppShortcut(
                    parentComponent = calendarKey,
                    shortcutId = "new_event",
                    label = "New event",
                    parentAppLabel = "Calendar",
                ),
                accessState = AppAccessState.Direct,
            ),
            score = 799_990,
            matchType = MatchType.PREFIX,
        ),
        SearchResult(
            item = SearchItem.App(
                component = chromeKey,
                label = "Chrome",
                accessState = AppAccessState.Guarded(FrictionPolicy.TypedIntention),
            ),
            score = 799_980,
            matchType = MatchType.SUBSTRING,
        ),
        SearchResult(
            item = SearchItem.Action("settings", "Dry Toast Settings"),
            score = 799_970,
            matchType = MatchType.SUBSTRING,
        ),
    )

    private fun sampleSettingsUiState(themeMode: ThemeMode = ThemeMode.DARK): SettingsUiState = SettingsUiState(
        general = GeneralSettings(
            showUnlocks = true,
            showRest = true,
            requireFullTypingOfGuardedApps = false,
            themeMode = themeMode,
        ),
        baseProfile = BaseProfileSettings(
            defaultFriction = FrictionChoice.TYPED_INTENTION,
            quickActions = listOf(
                InstalledApp(chromeKey, "Chrome"),
                InstalledApp(clockKey, "Clock"),
            ),
            appAssignments = baseAssignments,
        ),
        customProfiles = sampleProfiles,
        savedTriggers = persistentListOf(workTrigger, bedtimeTrigger),
        availableApps = sampleApps,
        isLoading = false,
    )
}
