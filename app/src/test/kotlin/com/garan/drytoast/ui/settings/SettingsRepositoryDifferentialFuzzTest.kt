package com.garan.drytoast.ui.settings

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import com.garan.drytoast.core.backup.ConfigBackupCodec
import com.garan.drytoast.core.backup.ConfigImportResult
import com.garan.drytoast.core.model.AppAssignment
import com.garan.drytoast.core.model.BaseProfileSettings
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.CustomProfile
import com.garan.drytoast.core.model.DayOfWeek
import com.garan.drytoast.core.model.FrictionChoice
import com.garan.drytoast.core.model.GeneralSettings
import com.garan.drytoast.core.model.GeoTrigger
import com.garan.drytoast.core.model.GeoTriggerMode
import com.garan.drytoast.core.model.InstalledApp
import com.garan.drytoast.core.model.NfcDailyUsage
import com.garan.drytoast.core.model.NfcLatchState
import com.garan.drytoast.core.model.NfcTagEntry
import com.garan.drytoast.core.model.NfcTrigger
import com.garan.drytoast.core.model.NfcTriggerMode
import com.garan.drytoast.core.model.ProfileDefaultRule
import com.garan.drytoast.core.model.ProfileTrigger
import com.garan.drytoast.core.model.SavedTrigger
import com.garan.drytoast.core.model.ScheduleTrigger
import com.garan.drytoast.core.model.StagedSettingsSnapshot
import com.garan.drytoast.core.model.ThemeMode
import com.garan.drytoast.core.model.TimeOfDay
import com.garan.drytoast.core.model.TimeWindow
import com.garan.drytoast.core.model.TriggerRule
import com.garan.drytoast.core.port.PackageChangeEvent
import com.garan.drytoast.data.settings.AndroidSettingsRepository
import com.google.common.truth.Truth.assertWithMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.random.Random

/**
 * Layer 2 Differential Property-Based State-Machine Fuzz Suite (#313).
 *
 * Drives 50 deterministic PRNG seeds x 40 randomized operations (= 2,000 state transitions)
 * simultaneously against a real file-backed [AndroidSettingsRepository] and [FakeSettingsRepository]
 * sharing a mutable boot counter. Asserts exact state equality after every single transition,
 * periodically cold-reloads a fresh [AndroidSettingsRepository] (uncached mapper) over DataStore,
 * and verifies lossless [ConfigBackupCodec] encode/decode round-trips on the editable snapshot.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SettingsRepositoryDifferentialFuzzTest {

    @get:Rule
    val tmpFolder = TemporaryFolder()

    private val codec = ConfigBackupCodec(pbkdf2Iterations = ConfigBackupCodec.MIN_PBKDF2_ITERATIONS)

    private val componentPool = listOf(
        ComponentKey("com.social.feed", "com.social.feed.MainActivity", 0L),
        ComponentKey("com.social.feed", "com.social.feed.AliasActivity", 0L),
        ComponentKey("com.video.stream", "com.video.stream.HomeActivity", 0L),
        ComponentKey("com.work.docs", "com.work.docs.EditorActivity", 10L),
        ComponentKey("com.chat.msg", "com.chat.msg.InboxActivity", 0L),
        ComponentKey("com.music.play", "com.music.play.PlayerActivity", 0L),
        ComponentKey("com.news.reader", "com.news.reader.FeedActivity", 0L),
        ComponentKey("com.maps.nav", "com.maps.nav.MapActivity", 0L),
    )

    private val triggerIdPool = listOf("trig-work", "trig-bed", "trig-gym", "trig-nfc")
    private val profileIdPool = listOf("prof-focus", "prof-sleep", "prof-travel", "prof-weekend")
    private val nfcUidPool = listOf("04:a1:b2:c3", "04-d4-e5-f6", "  04AABBCCDD  ", "04112233445566")

    @Test
    fun differentialFuzz_50SeedsBy40Steps_androidDataStoreMatchesFakeAndBackupCodec() =
        runTest(UnconfinedTestDispatcher()) {
            val testDispatcher = UnconfinedTestDispatcher(testScheduler)
            val context = ApplicationProvider.getApplicationContext<Context>()

            for (seed in 1L..50L) {
                val rng = Random(seed)
                var currentBootCount = 100
                val pbFile = tmpFolder.newFile("fuzz_seed_${seed}_${System.nanoTime()}.preferences_pb")
                val dsJob = SupervisorJob()
                val dataStore = PreferenceDataStoreFactory.create(
                    scope = CoroutineScope(testDispatcher + dsJob),
                    produceFile = { pbFile },
                )
                val startupPrefs = context.getSharedPreferences(
                    "fuzz_startup_theme_${seed}_${System.nanoTime()}",
                    Context.MODE_PRIVATE,
                )
                val androidRepo = AndroidSettingsRepository(
                    dataStore = dataStore,
                    ioDispatcher = testDispatcher,
                    bootCountProvider = { currentBootCount },
                    startupThemePrefs = startupPrefs,
                )
                val fakeRepo = FakeSettingsRepository(bootCountProvider = { currentBootCount })

                for (step in 1..40) {
                    val opDesc = executeRandomStep(
                        rng = rng,
                        opIndex = rng.nextInt(24),
                        androidRepo = androidRepo,
                        fakeRepo = fakeRepo,
                        advanceBootCount = {
                            currentBootCount += rng.nextInt(1, 4)
                            currentBootCount
                        },
                        seed = seed,
                        step = step,
                    )
                    val androidSettings = androidRepo.getSettings()
                    val fakeSettings = fakeRepo.getSettings()
                    val ctx = "seed=$seed step=$step boot=$currentBootCount op=$opDesc"
                    assertWithMessage("$ctx (getSettings)").that(androidSettings).isEqualTo(fakeSettings)
                    assertWithMessage("$ctx (observeSettings)")
                        .that(androidRepo.observeSettings().first())
                        .isEqualTo(fakeSettings)

                    if (step % 8 == 0 || step == 40) {
                        val coldMapperRepo = AndroidSettingsRepository(
                            dataStore = dataStore,
                            ioDispatcher = testDispatcher,
                            bootCountProvider = { currentBootCount },
                            startupThemePrefs = startupPrefs,
                        )
                        assertWithMessage("$ctx (cold uncached mapper reload)")
                            .that(coldMapperRepo.getSettings())
                            .isEqualTo(fakeSettings)

                        val editable = androidSettings.editableSnapshot
                        val decoded = codec.decode(codec.encode(editable))
                        assertWithMessage("$ctx (ConfigBackupCodec.decode)").that(decoded)
                            .isInstanceOf(ConfigImportResult.Success::class.java)
                        val decodedSnapshot = (decoded as ConfigImportResult.Success).snapshot.let { snap ->
                            snap.copy(general = snap.general.withRuntimeFlagsFrom(editable.general))
                        }
                        val scratchFake = FakeSettingsRepository().apply {
                            setHasSeenFirstRunHint(editable.general.hasSeenFirstRunHint)
                            setHasCompletedOnboarding(editable.general.hasCompletedOnboarding)
                        }
                        assertWithMessage("$ctx (scratch import)")
                            .that(scratchFake.importConfiguration(decodedSnapshot))
                            .isTrue()
                        assertWithMessage("$ctx (ConfigBackupCodec round-trip)")
                            .that(scratchFake.getSettings().editableSnapshot)
                            .isEqualTo(editable)
                    }
                }

                // Tear down the active DataStore instance and reopen the physical .preferences_pb file cold from disk
                dsJob.cancelAndJoin()
                val reloadJob = SupervisorJob()
                val diskReloadDataStore = PreferenceDataStoreFactory.create(
                    scope = CoroutineScope(testDispatcher + reloadJob),
                    produceFile = { pbFile },
                )
                val diskReloadRepo = AndroidSettingsRepository(
                    dataStore = diskReloadDataStore,
                    ioDispatcher = testDispatcher,
                    bootCountProvider = { currentBootCount },
                    startupThemePrefs = startupPrefs,
                )
                assertWithMessage("seed=$seed (physical .preferences_pb cold disk reload)")
                    .that(diskReloadRepo.getSettings())
                    .isEqualTo(fakeRepo.getSettings())
                reloadJob.cancelAndJoin()
            }
        }

    private suspend fun executeRandomStep(
        rng: Random,
        opIndex: Int,
        androidRepo: AndroidSettingsRepository,
        fakeRepo: FakeSettingsRepository,
        advanceBootCount: () -> Int,
        seed: Long,
        step: Int,
    ): String {
        val currentEditable = fakeRepo.getSettings().editableSnapshot
        return when (opIndex) {
            0 -> {
                val general = randomGeneralSettings(rng)
                androidRepo.updateGeneralSettings(general)
                fakeRepo.updateGeneralSettings(general)
                "updateGeneralSettings(reboot=${general.requireRebootForSettingsChange}, theme=${general.themeMode})"
            }
            1 -> {
                val flipReboot = rng.nextBoolean()
                val flipUnlocks = rng.nextBoolean()
                val nextTheme = ThemeMode.entries[rng.nextInt(ThemeMode.entries.size)]
                val owner = if (rng.nextBoolean()) "   " else "  Focus Owner ${rng.nextInt(5)}  "
                val transform: (GeneralSettings) -> GeneralSettings = { cur ->
                    val nextReboot = if (flipReboot) {
                        !cur.requireRebootForSettingsChange
                    } else {
                        cur.requireRebootForSettingsChange
                    }
                    cur.copy(
                        requireRebootForSettingsChange = nextReboot,
                        showUnlocks = if (flipUnlocks) !cur.showUnlocks else cur.showUnlocks,
                        themeMode = nextTheme,
                        hardenedOwnerName = owner,
                    )
                }
                androidRepo.transformGeneralSettings(transform)
                fakeRepo.transformGeneralSettings(transform)
                "transformGeneralSettings(flipReboot=$flipReboot, nextTheme=$nextTheme)"
            }
            2 -> {
                val theme = ThemeMode.entries[rng.nextInt(ThemeMode.entries.size)]
                androidRepo.setThemeMode(theme)
                fakeRepo.setThemeMode(theme)
                "setThemeMode($theme)"
            }
            3 -> {
                val seen = rng.nextBoolean()
                androidRepo.setHasSeenFirstRunHint(seen)
                fakeRepo.setHasSeenFirstRunHint(seen)
                "setHasSeenFirstRunHint($seen)"
            }
            4 -> {
                val done = rng.nextBoolean()
                androidRepo.setHasCompletedOnboarding(done)
                fakeRepo.setHasCompletedOnboarding(done)
                "setHasCompletedOnboarding($done)"
            }
            5 -> {
                val base = randomBaseProfile(rng)
                androidRepo.updateBaseProfile(base)
                fakeRepo.updateBaseProfile(base)
                "updateBaseProfile(quick=${base.quickActions.size}, assign=${base.appAssignments.size})"
            }
            6 -> {
                val nextFriction = FrictionChoice.entries[rng.nextInt(FrictionChoice.entries.size)]
                val extraQuick = randomQuickAction(rng)
                val transform: (BaseProfileSettings) -> BaseProfileSettings = { cur ->
                    val mergedQuick = (cur.quickActions + extraQuick)
                        .distinctBy { it.quickActionKey }
                        .take(BaseProfileSettings.MAX_QUICK_ACTIONS)
                    cur.copy(defaultFriction = nextFriction, quickActions = mergedQuick)
                }
                androidRepo.transformBaseProfile(transform)
                fakeRepo.transformBaseProfile(transform)
                "transformBaseProfile(friction=$nextFriction)"
            }
            7 -> {
                val comp = componentPool[rng.nextInt(componentPool.size)]
                val assignment = if (rng.nextInt(4) == 0) null else randomAssignment(rng)
                val superseded = if (rng.nextBoolean()) {
                    setOf(componentPool[rng.nextInt(componentPool.size)]) - comp
                } else {
                    emptySet()
                }
                androidRepo.updateBaseAppAssignment(comp, assignment, superseded)
                fakeRepo.updateBaseAppAssignment(comp, assignment, superseded)
                "updateBaseAppAssignment(${comp.id}, $assignment, superseded=${superseded.size})"
            }
            8 -> {
                val rawId = padId(rng, triggerIdPool[rng.nextInt(triggerIdPool.size)])
                val trigger = SavedTrigger(
                    id = rawId,
                    name = padId(rng, "Trigger ${rng.nextInt(10)}"),
                    trigger = randomProfileTrigger(rng),
                )
                androidRepo.saveTrigger(trigger)
                fakeRepo.saveTrigger(trigger)
                "saveTrigger('${trigger.id}')"
            }
            9 -> {
                val candidateIds = currentEditable.savedTriggers.map { it.id } + triggerIdPool
                val targetId = padId(rng, candidateIds[rng.nextInt(candidateIds.size)])
                androidRepo.deleteTrigger(targetId)
                fakeRepo.deleteTrigger(targetId)
                "deleteTrigger('$targetId')"
            }
            10 -> {
                val profile = randomCustomProfile(rng, currentEditable.savedTriggers)
                androidRepo.saveCustomProfile(profile)
                fakeRepo.saveCustomProfile(profile)
                val hasInline = profile.trigger != null
                "saveCustomProfile('${profile.id}', rules=${profile.activationRules.size}, inline=$hasInline)"
            }
            11 -> {
                val targetId = currentEditable.customProfiles.randomOrNull(rng)?.id
                    ?: profileIdPool[rng.nextInt(profileIdPool.size)]
                val newPriority = rng.nextInt(0, 6)
                val newRule = ProfileDefaultRule.entries[rng.nextInt(ProfileDefaultRule.entries.size)]
                val toggleEnabled = rng.nextBoolean()
                val transform: (CustomProfile) -> CustomProfile = { cur ->
                    cur.copy(
                        enabled = if (toggleEnabled) !cur.enabled else cur.enabled,
                        priority = newPriority,
                        defaultRule = newRule,
                    )
                }
                androidRepo.transformCustomProfile(targetId, transform)
                fakeRepo.transformCustomProfile(targetId, transform)
                "transformCustomProfile('$targetId')"
            }
            12 -> {
                val targetId = currentEditable.customProfiles.randomOrNull(rng)?.id
                    ?: profileIdPool[rng.nextInt(profileIdPool.size)]
                val comp = componentPool[rng.nextInt(componentPool.size)]
                val assignment = if (rng.nextInt(3) == 0) null else randomAssignment(rng)
                val superseded = if (rng.nextBoolean()) {
                    setOf(componentPool[rng.nextInt(componentPool.size)]) - comp
                } else {
                    emptySet()
                }
                androidRepo.updateCustomProfileAppAssignment(targetId, comp, assignment, superseded)
                fakeRepo.updateCustomProfileAppAssignment(targetId, comp, assignment, superseded)
                "updateCustomProfileAppAssignment('$targetId', ${comp.id})"
            }
            13 -> {
                val count = rng.nextInt(0, 4)
                val profiles = (0 until count).map { idx ->
                    randomCustomProfile(
                        rng = rng,
                        existingTriggers = currentEditable.savedTriggers,
                        forcedId = padId(rng, profileIdPool[idx % profileIdPool.size]),
                    )
                }
                androidRepo.updateCustomProfiles(profiles)
                fakeRepo.updateCustomProfiles(profiles)
                "updateCustomProfiles(count=$count)"
            }
            14 -> {
                val targetId = padId(rng, profileIdPool[rng.nextInt(profileIdPool.size)])
                androidRepo.deleteCustomProfile(targetId)
                fakeRepo.deleteCustomProfile(targetId)
                "deleteCustomProfile('$targetId')"
            }
            15 -> {
                val sample = componentPool[rng.nextInt(componentPool.size)]
                val removedKey = if (rng.nextBoolean()) {
                    sample
                } else {
                    ComponentKey(
                        packageName = sample.packageName,
                        activityName = PackageChangeEvent.Removed.PACKAGE_LEVEL_ACTIVITY,
                        userSerial = sample.userSerial,
                    )
                }
                val keys = if (rng.nextInt(6) == 0) emptySet() else setOf(removedKey)
                androidRepo.removeApps(keys)
                fakeRepo.removeApps(keys)
                "removeApps($keys)"
            }
            16 -> {
                // Keep unlocked ~75% of the time so mutations stay lively across the run
                val locked = rng.nextInt(4) == 0
                androidRepo.setSettingsLocked(locked)
                fakeRepo.setSettingsLocked(locked)
                "setSettingsLocked($locked)"
            }
            17 -> {
                androidRepo.discardPendingChanges()
                fakeRepo.discardPendingChanges()
                "discardPendingChanges()"
            }
            18 -> {
                val nextBoot = advanceBootCount()
                "advanceBootCount(->$nextBoot)"
            }
            19 -> {
                val androidPromoted = androidRepo.promotePendingSettingsOnBoot()
                val fakePromoted = fakeRepo.promotePendingSettingsOnBoot()
                assertWithMessage("seed=$seed step=$step promotePendingSettingsOnBoot return parity")
                    .that(androidPromoted)
                    .isEqualTo(fakePromoted)
                "promotePendingSettingsOnBoot(promoted=$androidPromoted)"
            }
            20 -> {
                val latchCount = rng.nextInt(0, 3)
                val latches = buildMap {
                    repeat(latchCount) {
                        val rawId = padId(rng, triggerIdPool[rng.nextInt(triggerIdPool.size)])
                        val latchedAt = rng.nextLong(1_000L, 9_000_000L)
                        val expiresAt = if (rng.nextBoolean()) latchedAt + 60_000L else null
                        val byUid = if (rng.nextBoolean()) nfcUidPool[rng.nextInt(nfcUidPool.size)] else null
                        put(
                            rawId,
                            NfcLatchState(
                                triggerId = rawId,
                                latchedAtEpochMillis = latchedAt,
                                expiresAtEpochMillis = expiresAt,
                                latchedByTagUid = byUid,
                            ),
                        )
                    }
                }
                val dailyUsage: Map<String, NfcDailyUsage>? = if (rng.nextBoolean()) {
                    null
                } else {
                    buildMap<String, NfcDailyUsage> {
                        repeat(rng.nextInt(0, 3)) {
                            val rawId = padId(rng, triggerIdPool[rng.nextInt(triggerIdPool.size)])
                            val date = if (rng.nextInt(5) == 0) "   " else "2026-12-13"
                            val taps = rng.nextInt(0, 5)
                            put(rawId, NfcDailyUsage(localDate = date, tapCount = taps))
                        }
                    }
                }
                androidRepo.updateNfcLatches(latches, dailyUsage)
                fakeRepo.updateNfcLatches(latches, dailyUsage)
                "updateNfcLatches(latches=${latches.size}, usage=${dailyUsage?.size})"
            }
            21 -> {
                val pkgs = buildSet {
                    repeat(rng.nextInt(0, 4)) {
                        val pkg = componentPool[rng.nextInt(componentPool.size)].packageName
                        add(if (rng.nextBoolean()) "  $pkg  " else pkg)
                    }
                    if (rng.nextInt(4) == 0) add("   ")
                }
                androidRepo.updateDpcSuspendedPackages(pkgs)
                fakeRepo.updateDpcSuspendedPackages(pkgs)
                "updateDpcSuspendedPackages(size=${pkgs.size})"
            }
            22 -> {
                val until = when (rng.nextInt(4)) {
                    0 -> null
                    1 -> 0L
                    2 -> -100L
                    else -> rng.nextLong(10_000L, 50_000_000L)
                }
                androidRepo.updateBreakGlassUntil(until)
                fakeRepo.updateBreakGlassUntil(until)
                "updateBreakGlassUntil($until)"
            }
            else -> {
                val triggers = (0 until rng.nextInt(1, 3)).map { idx ->
                    SavedTrigger(
                        id = padId(rng, triggerIdPool[idx]),
                        name = padId(rng, "Imported Trigger $idx"),
                        trigger = randomProfileTrigger(rng),
                    )
                }
                val profiles = (0 until rng.nextInt(0, 3)).map { idx ->
                    randomCustomProfile(
                        rng = rng,
                        existingTriggers = triggers,
                        forcedId = padId(rng, profileIdPool[idx]),
                    )
                }
                val snapshot = StagedSettingsSnapshot(
                    general = randomGeneralSettings(rng),
                    baseProfile = randomBaseProfile(rng),
                    customProfiles = profiles,
                    savedTriggers = triggers,
                )
                val androidImported = androidRepo.importConfiguration(snapshot)
                val fakeImported = fakeRepo.importConfiguration(snapshot)
                assertWithMessage("seed=$seed step=$step importConfiguration return parity")
                    .that(androidImported)
                    .isEqualTo(fakeImported)
                "importConfiguration(imported=$androidImported)"
            }
        }
    }

    private fun padId(rng: Random, base: String): String = if (rng.nextInt(3) == 0) "  $base  " else base

    private fun randomGeneralSettings(rng: Random): GeneralSettings {
        val graceOptions = GeneralSettings.GUARDED_SESSION_GRACE_OPTIONS_MINUTES
        val breakGlassOptions = GeneralSettings.BREAK_GLASS_DURATION_OPTIONS_MINUTES
        return GeneralSettings(
            showUnlocks = rng.nextBoolean(),
            showRest = rng.nextBoolean(),
            showDialerIcon = rng.nextBoolean(),
            showHelpIcon = rng.nextBoolean(),
            showSettingsIcon = rng.nextBoolean(),
            showAppShortcutsInSearch = rng.nextBoolean(),
            requireFullTypingOfGuardedApps = rng.nextBoolean(),
            requireRebootForSettingsChange = rng.nextInt(3) == 0,
            hasSeenFirstRunHint = rng.nextBoolean(),
            hasCompletedOnboarding = rng.nextBoolean(),
            guardedSessionGraceMinutes = graceOptions[rng.nextInt(graceOptions.size)],
            blockNewAppInstalls = rng.nextBoolean(),
            hardenedOwnerName = when (rng.nextInt(3)) {
                0 -> ""
                1 -> "   "
                else -> "  Studio Policy ${rng.nextInt(5)}  "
            },
            hardenedLockScreenInfo = if (rng.nextBoolean()) "  Property of Desk ${rng.nextInt(5)}  " else "   ",
            breakGlassTagUid = when (rng.nextInt(3)) {
                0 -> null
                1 -> "  : -  "
                else -> nfcUidPool[rng.nextInt(nfcUidPool.size)]
            },
            breakGlassDurationMinutes = breakGlassOptions[rng.nextInt(breakGlassOptions.size)],
            themeMode = ThemeMode.entries[rng.nextInt(ThemeMode.entries.size)],
        )
    }

    private fun randomBaseProfile(rng: Random): BaseProfileSettings {
        val quickActions = (0 until rng.nextInt(0, 9))
            .map { randomQuickAction(rng) }
            .distinctBy { it.quickActionKey }
            .take(BaseProfileSettings.MAX_QUICK_ACTIONS)
        val assignments = buildMap {
            repeat(rng.nextInt(0, 5)) {
                val comp = componentPool[rng.nextInt(componentPool.size)]
                put(comp, randomAssignment(rng))
            }
        }
        return BaseProfileSettings(
            defaultFriction = FrictionChoice.entries[rng.nextInt(FrictionChoice.entries.size)],
            appAssignments = assignments,
            quickActions = quickActions,
        )
    }

    private fun randomQuickAction(rng: Random): InstalledApp {
        val comp = componentPool[rng.nextInt(componentPool.size)]
        val isShortcut = rng.nextInt(3) == 0
        return if (isShortcut) {
            val idx = rng.nextInt(1, 4)
            InstalledApp(
                component = comp,
                label = "Shortcut $idx",
                shortcutId = "sc-$idx",
                parentAppLabel = "App ${comp.packageName.substringAfterLast('.')}",
            )
        } else {
            InstalledApp(
                component = comp,
                label = "App ${comp.packageName.substringAfterLast('.')}",
            )
        }
    }

    private fun randomAssignment(rng: Random): AppAssignment = when (rng.nextInt(4)) {
        0 -> AppAssignment.Standard
        1 -> AppAssignment.Blocked
        2 -> AppAssignment.Guarded(null)
        else -> AppAssignment.Guarded(FrictionChoice.entries[rng.nextInt(FrictionChoice.entries.size)])
    }

    private fun randomProfileTrigger(rng: Random): ProfileTrigger = when (rng.nextInt(3)) {
        0 -> {
            val sameDay = rng.nextBoolean()
            val chosenDays = DayOfWeek.entries.filter { rng.nextBoolean() }.ifEmpty { listOf(DayOfWeek.MONDAY) }
            if (sameDay) {
                ProfileTrigger.Schedule(
                    ScheduleTrigger(
                        days = chosenDays.toSet(),
                        startTime = TimeOfDay(rng.nextInt(0, 24), rng.nextInt(0, 4) * 15),
                        endTime = TimeOfDay(rng.nextInt(0, 24), rng.nextInt(0, 4) * 15),
                        sameScheduleEveryDay = true,
                    ),
                )
            } else {
                val windows = chosenDays.associateWith {
                    TimeWindow(
                        startTime = TimeOfDay(rng.nextInt(0, 24), rng.nextInt(0, 4) * 15),
                        endTime = TimeOfDay(rng.nextInt(0, 24), rng.nextInt(0, 4) * 15),
                    )
                }
                ProfileTrigger.Schedule(
                    ScheduleTrigger(
                        dailyWindows = windows,
                        sameScheduleEveryDay = false,
                    ),
                )
            }
        }
        1 -> ProfileTrigger.Geo(
            GeoTrigger(
                latitude = rng.nextDouble(-85.0, 85.0),
                longitude = rng.nextDouble(-179.0, 179.0),
                radiusMeters = rng.nextInt(50, 2_000),
                mode = GeoTriggerMode.entries[rng.nextInt(GeoTriggerMode.entries.size)],
            ),
        )
        else -> {
            val tags = (0 until rng.nextInt(1, 4)).map {
                NfcTagEntry(
                    uid = nfcUidPool[rng.nextInt(nfcUidPool.size)],
                    label = if (rng.nextBoolean()) "  Desk Card  " else "Tag",
                )
            }
            ProfileTrigger.Nfc(
                NfcTrigger(
                    tags = tags,
                    mode = NfcTriggerMode.entries[rng.nextInt(NfcTriggerMode.entries.size)],
                    durationMinutes = listOf(15, 30, 60, 120)[rng.nextInt(4)],
                    maxDailyUses = if (rng.nextBoolean()) null else rng.nextInt(1, 6),
                ),
            )
        }
    }

    private fun randomCustomProfile(
        rng: Random,
        existingTriggers: List<SavedTrigger>,
        forcedId: String? = null,
    ): CustomProfile {
        val rawId = forcedId ?: padId(rng, profileIdPool[rng.nextInt(profileIdPool.size)])
        val availableIds = existingTriggers.map { it.id.trim() }.filter { it.isNotEmpty() }.distinct()
        val useLegacyInline = availableIds.isEmpty() || rng.nextInt(5) == 0
        val (inlineTrigger, rules, enabled) = if (useLegacyInline) {
            if (rng.nextBoolean()) {
                Triple(randomProfileTrigger(rng), emptyList(), rng.nextBoolean())
            } else {
                Triple(null, emptyList(), false)
            }
        } else {
            val ruleCount = rng.nextInt(1, 3)
            val generatedRules = (0 until ruleCount).map {
                val idsInRule = (0 until rng.nextInt(1, minOf(3, availableIds.size) + 1))
                    .map { padId(rng, availableIds[rng.nextInt(availableIds.size)]) }
                TriggerRule(idsInRule)
            }
            Triple(null, generatedRules, rng.nextBoolean())
        }

        val assignments = buildMap {
            repeat(rng.nextInt(0, 4)) {
                put(componentPool[rng.nextInt(componentPool.size)], randomAssignment(rng))
            }
        }
        val override = if (rng.nextBoolean()) {
            null
        } else {
            FrictionChoice.entries[rng.nextInt(FrictionChoice.entries.size)]
        }
        return CustomProfile(
            id = rawId,
            name = padId(rng, "Profile ${rawId.trim()}"),
            enabled = enabled,
            priority = rng.nextInt(0, 6),
            trigger = inlineTrigger,
            activationRules = rules,
            appAssignments = assignments,
            defaultRule = ProfileDefaultRule.entries[rng.nextInt(ProfileDefaultRule.entries.size)],
            frictionOverride = override,
            colorIndex = rng.nextInt(0, CustomProfile.PALETTE_SIZE),
        )
    }
}
