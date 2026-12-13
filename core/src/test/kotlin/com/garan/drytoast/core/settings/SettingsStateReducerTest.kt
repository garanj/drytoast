package com.garan.drytoast.core.settings

import com.garan.drytoast.core.model.AppAssignment
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.CustomProfile
import com.garan.drytoast.core.model.DayOfWeek
import com.garan.drytoast.core.model.GeneralSettings
import com.garan.drytoast.core.model.InstalledApp
import com.garan.drytoast.core.model.NfcDailyUsage
import com.garan.drytoast.core.model.NfcLatchState
import com.garan.drytoast.core.model.ProfileDefaultRule
import com.garan.drytoast.core.model.ProfileTrigger
import com.garan.drytoast.core.model.SavedTrigger
import com.garan.drytoast.core.model.ScheduleTrigger
import com.garan.drytoast.core.model.StagedSettingsSnapshot
import com.garan.drytoast.core.model.ThemeMode
import com.garan.drytoast.core.model.TimeOfDay
import com.garan.drytoast.core.model.TriggerRule
import com.garan.drytoast.core.port.PackageChangeEvent
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class SettingsStateReducerTest {

    private val socialComp = ComponentKey("com.social.app", "com.social.app.Main", 0L)
    private val notesComp = ComponentKey("com.notes.app", "com.notes.app.Main", 0L)

    @Test
    fun `saveCustomProfile, saveTrigger, transform, and delete match trimmed IDs without creating duplicates`() {
        var state = SettingsStateReducer.createInitialState(currentBootCount = 10)
        val schedule = ProfileTrigger.Schedule(
            ScheduleTrigger(
                days = setOf(DayOfWeek.MONDAY),
                startTime = TimeOfDay(8, 0),
                endTime = TimeOfDay(17, 0),
            ),
        )

        state = SettingsStateReducer.saveTrigger(state, 10, SavedTrigger("t-work", "Work Hours", schedule))
        state = SettingsStateReducer.saveTrigger(state, 10, SavedTrigger("  t-work  ", "Work Hours v2", schedule))
        assertThat(state.settings.savedTriggers).hasSize(1)
        assertThat(state.settings.savedTriggers.single().name).isEqualTo("Work Hours v2")

        val prof = CustomProfile(
            id = "p-work",
            name = "Work",
            enabled = true,
            priority = 0,
            activationRules = listOf(TriggerRule(listOf("t-work"))),
        )
        state = SettingsStateReducer.saveCustomProfile(state, 10, prof)
        state = SettingsStateReducer.saveCustomProfile(
            state,
            10,
            prof.copy(id = "  p-work ", name = " Work Updated "),
        )
        assertThat(state.settings.customProfiles).hasSize(1)
        assertThat(state.settings.customProfiles.single().name).isEqualTo("Work Updated")

        state = SettingsStateReducer.transformCustomProfile(state, 10, "  p-work  ") {
            it.copy(defaultRule = ProfileDefaultRule.BLOCK_ALL)
        }
        assertThat(state.settings.customProfiles.single().defaultRule).isEqualTo(ProfileDefaultRule.BLOCK_ALL)

        // Deleting trigger with surrounding spaces strips rule and auto-disables profile left with 0 triggers
        state = SettingsStateReducer.deleteTrigger(state, 10, "  t-work ")
        assertThat(state.settings.savedTriggers).isEmpty()
        assertThat(state.settings.customProfiles.single().activationRules).isEmpty()
        assertThat(state.settings.customProfiles.single().enabled).isFalse()

        state = SettingsStateReducer.deleteCustomProfile(state, 10, "  p-work ")
        assertThat(state.settings.customProfiles).isEmpty()
    }

    @Test
    fun `requireRebootForSettingsChange stages edits, syncs immediate runtime flags, auto-collapses, and promotes`() {
        var state = SettingsStateReducer.createInitialState(currentBootCount = 100)

        // 1. Turning ON requireRebootForSettingsChange applies immediately to live
        state = SettingsStateReducer.transformGeneralSettings(state, 100) {
            it.copy(requireRebootForSettingsChange = true)
        }
        assertThat(state.settings.general.requireRebootForSettingsChange).isTrue()
        assertThat(state.settings.stagedShadow).isNull()
        assertThat(state.stagedAtBootCount).isNull()

        // 2. Subsequent config edit stages in stagedShadow and records boot count 100
        state = SettingsStateReducer.transformBaseProfile(state, 100) {
            it.copy(appAssignments = mapOf(socialComp to AppAssignment.Blocked))
        }
        assertThat(state.stagedAtBootCount).isEqualTo(100)
        assertThat(state.settings.baseProfile.appAssignments).isEmpty()
        assertThat(state.settings.editableSnapshot.baseProfile.appAssignments)
            .containsEntry(socialComp, AppAssignment.Blocked)

        // 3. Immediate runtime flags (themeMode, hint, onboarding) apply to BOTH live and shadow without collapsing
        state = SettingsStateReducer.transformGeneralSettings(state, 100) {
            it.copy(themeMode = ThemeMode.LIGHT)
        }
        state = SettingsStateReducer.setHasSeenFirstRunHint(state, true)
        state = SettingsStateReducer.setHasCompletedOnboarding(state, true)
        assertThat(state.settings.general.themeMode).isEqualTo(ThemeMode.LIGHT)
        assertThat(state.settings.general.hasSeenFirstRunHint).isTrue()
        assertThat(state.settings.general.hasCompletedOnboarding).isTrue()
        assertThat(state.settings.stagedShadow?.general?.themeMode).isEqualTo(ThemeMode.LIGHT)
        assertThat(state.settings.hasPendingRebootChanges).isTrue()

        // 4. Reverting the staged assignment back to empty auto-collapses stagedShadow & stagedAtBootCount
        val collapsed = SettingsStateReducer.transformBaseProfile(state, 100) {
            it.copy(appAssignments = emptyMap())
        }
        assertThat(collapsed.settings.stagedShadow).isNull()
        assertThat(collapsed.stagedAtBootCount).isNull()

        // 5. Advancing bootCount (100 -> 101) promotes virtually on resolveForRead AND persists on next promotion
        val readAtBoot101 = SettingsStateReducer.resolveForRead(state, currentBootCount = 101)
        assertThat(readAtBoot101.hasPendingRebootChanges).isFalse()
        assertThat(readAtBoot101.baseProfile.appAssignments).containsEntry(socialComp, AppAssignment.Blocked)

        val (promotedState, wasPromoted) = SettingsStateReducer.promotePendingSettingsOnBoot(state)
        assertThat(wasPromoted).isTrue()
        assertThat(promotedState.stagedAtBootCount).isNull()
        assertThat(promotedState.settings.stagedShadow).isNull()
        assertThat(promotedState.settings.baseProfile.appAssignments)
            .containsEntry(socialComp, AppAssignment.Blocked)
    }

    @Test
    fun `isSettingsLocked blocks user config mutations while allowing runtime session and boot promotion updates`() {
        var state = SettingsStateReducer.createInitialState(currentBootCount = 50)
        state = SettingsStateReducer.transformGeneralSettings(state, 50) {
            it.copy(requireRebootForSettingsChange = true)
        }
        state = SettingsStateReducer.transformGeneralSettings(state, 50) {
            it.copy(showUnlocks = false)
        }
        state = SettingsStateReducer.setSettingsLocked(state, true)

        // User config mutations & imports & discard are rejected while locked
        assertThat(
            SettingsStateReducer.transformGeneralSettings(state, 50) { it.copy(showRest = false) },
        ).isEqualTo(state)
        assertThat(
            SettingsStateReducer.transformBaseProfile(state, 50) {
                it.copy(quickActions = listOf(InstalledApp(notesComp, "Notes")))
            },
        ).isEqualTo(state)
        assertThat(SettingsStateReducer.discardPendingChanges(state)).isEqualTo(state)
        val (afterImport, importApplied) = SettingsStateReducer.importConfiguration(
            state = state,
            currentBootCount = 50,
            snapshot = StagedSettingsSnapshot(general = GeneralSettings(showRest = false)),
        )
        assertThat(importApplied).isFalse()
        assertThat(afterImport).isEqualTo(state)

        // Runtime session updates & boot promotion still succeed while locked
        state = SettingsStateReducer.updateBreakGlassUntil(state, 99_000L)
        state = SettingsStateReducer.updateDpcSuspendedPackages(state, setOf("com.social.app"))
        state = SettingsStateReducer.updateNfcLatches(
            state,
            mapOf("t1" to NfcLatchState("t1", 1_000L)),
            mapOf("t1" to NfcDailyUsage("2026-12-13", 1)),
        )
        assertThat(state.settings.breakGlassUntilEpochMillis).isEqualTo(99_000L)
        assertThat(state.settings.dpcSuspendedPackages).containsExactly("com.social.app")
        assertThat(state.settings.nfcLatches).containsKey("t1")

        val (bootPromoted, promoted) = SettingsStateReducer.promotePendingSettingsOnBoot(state)
        assertThat(promoted).isTrue()
        assertThat(bootPromoted.settings.general.showUnlocks).isFalse()
        assertThat(bootPromoted.settings.isSettingsLocked).isTrue()
    }

    @Test
    fun `removeApps preserves sibling aliases and promotes post-reboot staged shadow before pruning`() {
        val aliasA = ComponentKey("org.telegram.messenger", "DefaultIcon", 0L)
        val aliasB = ComponentKey("org.telegram.messenger", "ClassicIcon", 0L)
        val appA = InstalledApp(aliasA, "Telegram")
        val appB = InstalledApp(aliasB, "Telegram")

        var state = SettingsStateReducer.createInitialState(currentBootCount = 10)
        state = SettingsStateReducer.transformBaseProfile(state, 10) {
            it.copy(quickActions = listOf(appA, appB))
        }
        state = SettingsStateReducer.transformGeneralSettings(state, 10) {
            it.copy(requireRebootForSettingsChange = true)
        }
        state = SettingsStateReducer.transformGeneralSettings(state, 10) {
            it.copy(showUnlocks = false)
        }

        // Component-only disable removes only aliasA
        val afterAliasDisable = SettingsStateReducer.removeApps(state, 10, setOf(aliasA))
        assertThat(afterAliasDisable.settings.baseProfile.quickActions).containsExactly(appB)
        assertThat(afterAliasDisable.settings.editableSnapshot.baseProfile.quickActions).containsExactly(appB)

        // Post-reboot package-level removal promotes staged shadow (showUnlocks = false) and wipes package
        val afterBootUninstall = SettingsStateReducer.removeApps(
            state = afterAliasDisable,
            currentBootCount = 11,
            keys = setOf(
                ComponentKey(
                    packageName = "org.telegram.messenger",
                    activityName = PackageChangeEvent.Removed.PACKAGE_LEVEL_ACTIVITY,
                    userSerial = 0L,
                ),
            ),
        )
        assertThat(afterBootUninstall.stagedAtBootCount).isNull()
        assertThat(afterBootUninstall.settings.stagedShadow).isNull()
        assertThat(afterBootUninstall.settings.general.showUnlocks).isFalse()
        assertThat(afterBootUninstall.settings.baseProfile.quickActions).isEmpty()
    }
}
