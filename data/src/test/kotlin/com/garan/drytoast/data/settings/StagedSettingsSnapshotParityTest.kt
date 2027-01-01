package com.garan.drytoast.data.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import com.garan.drytoast.core.backup.ConfigBackupCodec
import com.garan.drytoast.core.backup.ConfigImportResult
import com.garan.drytoast.core.model.AppAssignment
import com.garan.drytoast.core.model.BarcodeScanButtonVisibility
import com.garan.drytoast.core.model.BarcodeSymbology
import com.garan.drytoast.core.model.BarcodeTagHasher
import com.garan.drytoast.core.model.BaseProfileSettings
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.CustomProfile
import com.garan.drytoast.core.model.DayOfWeek
import com.garan.drytoast.core.model.DryToastSettings
import com.garan.drytoast.core.model.FrictionChoice
import com.garan.drytoast.core.model.GeneralSettings
import com.garan.drytoast.core.model.HomeTextAlignment
import com.garan.drytoast.core.model.HomeTextScale
import com.garan.drytoast.core.model.HomeTextWeight
import com.garan.drytoast.core.model.HomeTypeface
import com.garan.drytoast.core.model.HomeVerticalAnchor
import com.garan.drytoast.core.model.InstalledApp
import com.garan.drytoast.core.model.ProfileDefaultRule
import com.garan.drytoast.core.model.ProfileTrigger
import com.garan.drytoast.core.model.RestrictionOverride
import com.garan.drytoast.core.model.RestrictionValue
import com.garan.drytoast.core.model.SavedTrigger
import com.garan.drytoast.core.model.SavedUrlList
import com.garan.drytoast.core.model.ScheduleTrigger
import com.garan.drytoast.core.model.StagedSettingsSnapshot
import com.garan.drytoast.core.model.ThemeMode
import com.garan.drytoast.core.model.ThemeTint
import com.garan.drytoast.core.model.TimeOfDay
import com.garan.drytoast.core.model.TimeWindow
import com.garan.drytoast.core.model.TriggerRule
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.lang.reflect.Modifier

/**
 * Reflection-driven P0-1 parity guard ensuring every configurable property on
 * [StagedSettingsSnapshot], [GeneralSettings], [BaseProfileSettings], and [CustomProfile]
 * survives:
 * 1. [DryToastSettings.toStagedSnapshot] & [DryToastSettings.hasSameConfigurationAs]
 * 2. Live persistence & reload via [AndroidSettingsRepository]
 * 3. Reboot-staged shadow persistence, boot-unchanged reload, and boot promotion
 * 4. Unrelated immediate runtime-flag edits (e.g. [ThemeMode]) while a shadow is staged
 * 5. [ConfigBackupCodec] plaintext & encrypted round-trips
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StagedSettingsSnapshotParityTest {

    @get:Rule
    val tmpFolder = TemporaryFolder()

    private val testDispatcher = UnconfinedTestDispatcher()
    private val testScope = TestScope(testDispatcher)
    private val fastCodec = ConfigBackupCodec(pbkdf2Iterations = ConfigBackupCodec.MIN_PBKDF2_ITERATIONS)

    private var currentBootCount: Int = 10
    private lateinit var testDataStore: DataStore<Preferences>
    private lateinit var repository: AndroidSettingsRepository

    private val chromeKey = ComponentKey("com.android.chrome", "com.google.android.apps.chrome.Main", 0L)
    private val socialKey = ComponentKey("com.example.social", "com.example.social.MainActivity", 0L)
    private val gamesKey = ComponentKey("com.example.games", "com.example.games.MainActivity", 0L)

    @Before
    fun setUp() {
        currentBootCount = 10
        val file = tmpFolder.newFile("parity_settings.preferences_pb")
        testDataStore = PreferenceDataStoreFactory.create(
            scope = testScope,
            produceFile = { file },
        )
        repository = AndroidSettingsRepository(
            dataStore = testDataStore,
            ioDispatcher = testDispatcher,
            bootCountProvider = { currentBootCount },
        )
    }

    /**
     * Runtime-only flags on [GeneralSettings] that intentionally bypass reboot-staging and backups.
     */
    private val runtimeOnlyGeneralFields = setOf(
        "hasSeenFirstRunHint",
        "hasCompletedOnboarding",
        "onboardingCompletedAtEpochMillis",
        "hasDismissedHomeSetupPrompt",
    )

    private fun buildFullyNonDefaultSnapshot(requireReboot: Boolean = false): StagedSettingsSnapshot {
        val trigger = SavedTrigger(
            id = "trig_work",
            name = "Work Hours",
            trigger = ProfileTrigger.Schedule(
                ScheduleTrigger(
                    dailyWindows = mapOf(
                        DayOfWeek.MONDAY to TimeWindow(TimeOfDay(9, 0), TimeOfDay(17, 0)),
                    ),
                    sameScheduleEveryDay = false,
                ),
            ),
        )
        val urlList = SavedUrlList(
            id = "list_social",
            name = "Social Media",
            entries = listOf("reddit.com", "x.com"),
        )
        val profile = CustomProfile(
            id = "prof_work",
            name = "Deep Work",
            enabled = false,
            priority = 3,
            trigger = trigger.trigger,
            activationRules = listOf(TriggerRule(listOf(trigger.id))),
            appAssignments = mapOf(
                socialKey to AppAssignment.Blocked,
                gamesKey to AppAssignment.Guarded(frictionOverride = FrictionChoice.DRAG_SORT),
            ),
            appRestrictions = mapOf(
                "com.android.chrome" to mapOf(
                    "URLBlocklist" to RestrictionOverride.Set(
                        RestrictionValue.UrlListRefs(listIds = listOf(urlList.id), blockAll = false),
                    ),
                    "IncognitoModeAvailability" to RestrictionOverride.Clear,
                ),
            ),
            defaultRule = ProfileDefaultRule.GUARD_ALL,
            frictionOverride = FrictionChoice.CARET_TRACING,
            colorIndex = 4,
            themeTintOverride = ThemeTint.AQUA,
        )
        return StagedSettingsSnapshot(
            general = GeneralSettings(
                showUnlocks = true,
                showRest = true,
                showDialerIcon = false,
                showHelpIcon = false,
                showSettingsIcon = false,
                showAppShortcutsInSearch = false,
                requireFullTypingOfGuardedApps = true,
                requireRebootForSettingsChange = requireReboot,
                guardedSessionGraceMinutes = 15,
                blockNewAppInstalls = true,
                hardenedOwnerName = "Focus Device",
                hardenedLockScreenInfo = "Return to desk 4B",
                breakGlassTagUid = "04:AA:BB:CC:DD",
                breakGlassBarcodeTag = BarcodeTagHasher.createRegisteredBarcode(
                    rawPayload = "5000168001234",
                    symbology = BarcodeSymbology.EAN_13,
                    label = "Safe Barcode",
                    id = "bg_parity_1",
                    iterations = 1_000,
                ),
                breakGlassDurationMinutes = 60,
                barcodeScanButtonVisibility = BarcodeScanButtonVisibility.HIDDEN,
                themeMode = ThemeMode.LIGHT,
                themeTint = ThemeTint.TOAST,
                homeTextAlignment = HomeTextAlignment.END,
                homeVerticalAnchor = HomeVerticalAnchor.BOTTOM,
                homeTextScale = HomeTextScale.LARGE,
                homeTypeface = HomeTypeface.MONO,
                homeTextWeight = HomeTextWeight.BOLD,
                homeTextItalic = true,
                showQuickActionNumbers = false,
                showHomeDividers = true,
            ),
            baseProfile = BaseProfileSettings(
                defaultFriction = FrictionChoice.RANDOM,
                appAssignments = mapOf(
                    chromeKey to AppAssignment.Guarded(frictionOverride = FrictionChoice.CARET_TRACING),
                    socialKey to AppAssignment.Blocked,
                ),
                quickActions = listOf(InstalledApp(chromeKey, "Chrome")),
                appRestrictions = mapOf(
                    "com.android.chrome" to mapOf(
                        "ForceGoogleSafeSearch" to RestrictionValue.Bool(true),
                        "IncognitoModeAvailability" to RestrictionValue.IntVal(1),
                    ),
                ),
            ),
            customProfiles = listOf(profile),
            savedTriggers = listOf(trigger),
            savedUrlLists = listOf(urlList),
        )
    }

    @Test
    fun fixture_setsEveryConfigurablePropertyToNonDefaultValue() {
        val defaultSnapshot = StagedSettingsSnapshot()
        val nonDefault = buildFullyNonDefaultSnapshot(requireReboot = true)

        assertAllInstanceFieldsDiffer(
            defaultObj = defaultSnapshot,
            nonDefaultObj = nonDefault,
            ignoredFields = emptySet(),
            label = "StagedSettingsSnapshot",
        )
        assertAllInstanceFieldsDiffer(
            defaultObj = GeneralSettings(),
            nonDefaultObj = nonDefault.general,
            ignoredFields = runtimeOnlyGeneralFields,
            label = "GeneralSettings",
        )
        assertAllInstanceFieldsDiffer(
            defaultObj = BaseProfileSettings(),
            nonDefaultObj = nonDefault.baseProfile,
            ignoredFields = emptySet(),
            label = "BaseProfileSettings",
        )
        assertAllInstanceFieldsDiffer(
            defaultObj = CustomProfile(id = "default_id", name = "Default"),
            nonDefaultObj = nonDefault.customProfiles.single(),
            ignoredFields = emptySet(),
            label = "CustomProfile",
        )
    }

    @Test
    fun fullNonDefaultSnapshot_survivesLivePersist_stagedShadow_bootPromotion_unrelatedEdit_andBackupCodec() =
        runTest(testDispatcher) {
            val nonDefaultLive = buildFullyNonDefaultSnapshot(requireReboot = false)

            // 1. Live import & reload preserves every configurable field
            assertThat(repository.importConfiguration(nonDefaultLive)).isTrue()
            val afterLive = repository.getSettings()
            assertThat(afterLive.hasSameConfigurationAs(nonDefaultLive)).isTrue()
            assertThat(afterLive.toStagedSnapshot()).isEqualTo(nonDefaultLive)

            // 2. Enable Require Reboot on live, then stage a second distinct snapshot
            repository.updateGeneralSettings(
                afterLive.general.copy(requireRebootForSettingsChange = true),
            )
            val stagedCandidate = nonDefaultLive.copy(
                general = nonDefaultLive.general.copy(
                    showUnlocks = true,
                    showSettingsIcon = true,
                    requireRebootForSettingsChange = true,
                    hardenedOwnerName = "Staged Owner",
                    themeMode = ThemeMode.DARK,
                ),
                baseProfile = nonDefaultLive.baseProfile.copy(
                    defaultFriction = FrictionChoice.DRAG_SORT,
                ),
            )
            assertThat(repository.importConfiguration(stagedCandidate)).isTrue()

            val whileStaged = repository.getSettings()
            assertThat(whileStaged.hasPendingRebootChanges).isTrue()
            assertThat(whileStaged.editableSnapshot.general.hardenedOwnerName).isEqualTo("Staged Owner")
            assertThat(whileStaged.editableSnapshot.baseProfile.defaultFriction).isEqualTo(FrictionChoice.DRAG_SORT)

            // 3. Unrelated immediate runtime-flag edit (themeMode) must NOT drop staged shadow fields
            repository.updateGeneralSettings(
                whileStaged.editableSnapshot.general.copy(themeMode = ThemeMode.SYSTEM),
            )
            val afterThemeEdit = repository.getSettings()
            assertThat(afterThemeEdit.general.themeMode).isEqualTo(ThemeMode.SYSTEM)
            assertThat(afterThemeEdit.hasPendingRebootChanges).isTrue()
            assertThat(afterThemeEdit.editableSnapshot.general.hardenedOwnerName).isEqualTo("Staged Owner")
            assertThat(afterThemeEdit.editableSnapshot.baseProfile.defaultFriction).isEqualTo(FrictionChoice.DRAG_SORT)
            assertThat(afterThemeEdit.editableSnapshot.savedTriggers).isEqualTo(stagedCandidate.savedTriggers)
            assertThat(afterThemeEdit.editableSnapshot.savedUrlLists).isEqualTo(stagedCandidate.savedUrlLists)
            assertThat(afterThemeEdit.editableSnapshot.baseProfile.appRestrictions)
                .isEqualTo(stagedCandidate.baseProfile.appRestrictions)
            assertThat(afterThemeEdit.editableSnapshot.customProfiles).isEqualTo(stagedCandidate.customProfiles)

            // 4. Boot-count unchanged keeps shadow staged; boot-count bump auto-promotes all fields
            assertThat(repository.getSettings().hasPendingRebootChanges).isTrue()

            currentBootCount = 11
            val afterPromotion = repository.getSettings()
            assertThat(afterPromotion.hasPendingRebootChanges).isFalse()
            assertThat(afterPromotion.general.hardenedOwnerName).isEqualTo("Staged Owner")
            assertThat(afterPromotion.general.themeMode).isEqualTo(ThemeMode.SYSTEM)
            assertThat(afterPromotion.baseProfile.defaultFriction).isEqualTo(FrictionChoice.DRAG_SORT)
            assertThat(afterPromotion.baseProfile.appRestrictions)
                .isEqualTo(stagedCandidate.baseProfile.appRestrictions)
            assertThat(afterPromotion.savedTriggers).isEqualTo(stagedCandidate.savedTriggers)
            assertThat(afterPromotion.savedUrlLists).isEqualTo(stagedCandidate.savedUrlLists)
            assertThat(afterPromotion.customProfiles).isEqualTo(stagedCandidate.customProfiles)

            // 5. Plaintext and encrypted ConfigBackupCodec round-trips preserve every field
            val liveSnapshot = afterPromotion.toStagedSnapshot()
            val plaintext = fastCodec.encode(liveSnapshot)
            val decodedPlain = fastCodec.decode(plaintext) as ConfigImportResult.Success
            assertThat(decodedPlain.snapshot).isEqualTo(liveSnapshot)

            val encrypted = fastCodec.encode(liveSnapshot, passphrase = "dry-toast-parity-pass")
            val decodedEnc = fastCodec.decode(encrypted, passphrase = "dry-toast-parity-pass")
                as ConfigImportResult.Success
            assertThat(decodedEnc.snapshot).isEqualTo(liveSnapshot)
        }

    private fun <T : Any> assertAllInstanceFieldsDiffer(
        defaultObj: T,
        nonDefaultObj: T,
        ignoredFields: Set<String>,
        label: String,
    ) {
        val unchanged = mutableListOf<String>()
        for (field in defaultObj::class.java.declaredFields) {
            if (Modifier.isStatic(field.modifiers) || field.isSynthetic) continue
            if (field.name in ignoredFields) continue
            field.isAccessible = true
            val defaultVal = field.get(defaultObj)
            val nonDefaultVal = field.get(nonDefaultObj)
            if (defaultVal == nonDefaultVal) {
                unchanged.add("$label.${field.name} (still $defaultVal)")
            }
        }
        assertThat(unchanged).isEmpty()
    }
}
