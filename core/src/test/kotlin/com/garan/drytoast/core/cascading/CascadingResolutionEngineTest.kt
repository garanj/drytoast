package com.garan.drytoast.core.cascading

import com.garan.drytoast.core.model.AppAccessState
import com.garan.drytoast.core.model.AppAssignment
import com.garan.drytoast.core.model.BaseProfileSettings
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.CustomProfile
import com.garan.drytoast.core.model.DayOfWeek
import com.garan.drytoast.core.model.FrictionChoice
import com.garan.drytoast.core.model.FrictionPolicy
import com.garan.drytoast.core.model.GeoTrigger
import com.garan.drytoast.core.model.GeoTriggerMode
import com.garan.drytoast.core.model.LocationFix
import com.garan.drytoast.core.model.NfcTagEntry
import com.garan.drytoast.core.model.NfcTrigger
import com.garan.drytoast.core.model.NfcTriggerMode
import com.garan.drytoast.core.model.ProfileTrigger
import com.garan.drytoast.core.model.SavedTrigger
import com.garan.drytoast.core.model.ScheduleTrigger
import com.garan.drytoast.core.model.TimeOfDay
import com.garan.drytoast.core.model.TriggerRule
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class CascadingResolutionEngineTest {

    private val dialerComponent = ComponentKey("com.android.dialer", "com.android.dialer.DialtactsActivity")
    private val socialComponent = ComponentKey("com.social.app", "com.social.app.MainActivity")
    private val workComponent = ComponentKey("com.work.chat", "com.work.chat.MainActivity")
    private val utilityComponent = ComponentKey("com.tool.calc", "com.tool.calc.MainActivity")

    private val weekdayDaySchedule = ScheduleTrigger(
        days = setOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY),
        startTime = TimeOfDay(9, 0),
        endTime = TimeOfDay(17, 0),
    )

    private val engine = CascadingResolutionEngine()

    @Test
    fun universalDialerInvariant_alwaysDirectEvenWhenBlocked() {
        val base = BaseProfileSettings(
            appAssignments = mapOf(dialerComponent to AppAssignment.Blocked),
        )
        val profile = CustomProfile(
            id = "work",
            name = "Work",
            priority = 0,
            trigger = ProfileTrigger.Schedule(weekdayDaySchedule),
            appAssignments = mapOf(dialerComponent to AppAssignment.Blocked),
        )

        val resolved = engine.resolveAppAccess(
            component = dialerComponent,
            baseProfile = base,
            customProfiles = listOf(profile),
            currentDay = DayOfWeek.MONDAY,
            currentTime = TimeOfDay(10, 0),
            isDefaultDialer = true,
        )

        assertThat(resolved).isEqualTo(AppAccessState.Direct)
    }

    @Test
    fun noActiveProfiles_fallsBackToBaseProfile() {
        val base = BaseProfileSettings(
            defaultFriction = FrictionChoice.TYPED_INTENTION,
            appAssignments = mapOf(
                socialComponent to AppAssignment.Blocked,
                workComponent to AppAssignment.Guarded(),
            ),
        )
        val inactiveProfile = CustomProfile(
            id = "work",
            name = "Work",
            priority = 0,
            enabled = false, // Disabled
            trigger = ProfileTrigger.Schedule(weekdayDaySchedule),
            appAssignments = mapOf(socialComponent to AppAssignment.Standard),
        )

        val socialAccess = engine.resolveAppAccess(
            component = socialComponent,
            baseProfile = base,
            customProfiles = listOf(inactiveProfile),
            currentDay = DayOfWeek.MONDAY,
            currentTime = TimeOfDay(10, 0),
            isDefaultDialer = false,
        )
        assertThat(socialAccess).isEqualTo(AppAccessState.Blocked)

        val workAccess = engine.resolveAppAccess(
            component = workComponent,
            baseProfile = base,
            customProfiles = listOf(inactiveProfile),
            currentDay = DayOfWeek.MONDAY,
            currentTime = TimeOfDay(10, 0),
            isDefaultDialer = false,
        )
        assertThat(workAccess).isEqualTo(AppAccessState.Guarded(FrictionPolicy.TypedIntention))

        val utilityAccess = engine.resolveAppAccess(
            component = utilityComponent,
            baseProfile = base,
            customProfiles = listOf(inactiveProfile),
            currentDay = DayOfWeek.MONDAY,
            currentTime = TimeOfDay(10, 0),
            isDefaultDialer = false,
        )
        assertThat(utilityAccess).isEqualTo(AppAccessState.Direct)
    }

    @Test
    fun singleActiveProfile_appliesExplicitOverridesAndCascadesDefault() {
        val base = BaseProfileSettings(
            defaultFriction = FrictionChoice.TYPED_INTENTION,
            appAssignments = mapOf(
                socialComponent to AppAssignment.Guarded(),
                workComponent to AppAssignment.Blocked,
                utilityComponent to AppAssignment.Standard,
            ),
        )
        val workProfile = CustomProfile(
            id = "work",
            name = "Work",
            priority = 0,
            enabled = true,
            trigger = ProfileTrigger.Schedule(weekdayDaySchedule),
            appAssignments = mapOf(
                socialComponent to AppAssignment.Blocked, // Explicitly blocked during work
                workComponent to AppAssignment.Standard, // Explicitly standard (allowed) during work
                // utilityComponent is unmanaged (DEFAULT) -> should cascade to base (Standard)
            ),
        )

        val social = engine.resolveAppAccess(
            component = socialComponent,
            baseProfile = base,
            customProfiles = listOf(workProfile),
            currentDay = DayOfWeek.MONDAY,
            currentTime = TimeOfDay(10, 0),
            isDefaultDialer = false,
        )
        assertThat(social).isEqualTo(AppAccessState.Blocked)

        val work = engine.resolveAppAccess(
            component = workComponent,
            baseProfile = base,
            customProfiles = listOf(workProfile),
            currentDay = DayOfWeek.MONDAY,
            currentTime = TimeOfDay(10, 0),
            isDefaultDialer = false,
        )
        assertThat(work).isEqualTo(AppAccessState.Direct)

        val utility = engine.resolveAppAccess(
            component = utilityComponent,
            baseProfile = base,
            customProfiles = listOf(workProfile),
            currentDay = DayOfWeek.MONDAY,
            currentTime = TimeOfDay(10, 0),
            isDefaultDialer = false,
        )
        assertThat(utility).isEqualTo(AppAccessState.Direct)
    }

    @Test
    fun multiProfilePriority_higherPriorityWinsWhenConflicting() {
        val base = BaseProfileSettings(
            appAssignments = mapOf(socialComponent to AppAssignment.Standard),
        )

        // Focus profile (priority 0 = highest)
        val focusProfile = CustomProfile(
            id = "focus",
            name = "Deep Focus",
            priority = 0,
            enabled = true,
            trigger = ProfileTrigger.Schedule(weekdayDaySchedule),
            appAssignments = mapOf(socialComponent to AppAssignment.Blocked),
        )

        // General Work profile (priority 1 = lower)
        val workProfile = CustomProfile(
            id = "work",
            name = "Work",
            priority = 1,
            enabled = true,
            trigger = ProfileTrigger.Schedule(weekdayDaySchedule),
            appAssignments = mapOf(socialComponent to AppAssignment.Guarded()),
        )

        // When focus is priority 0, social is Blocked
        val resolved1 = engine.resolveAppAccess(
            component = socialComponent,
            baseProfile = base,
            customProfiles = listOf(focusProfile, workProfile),
            currentDay = DayOfWeek.MONDAY,
            currentTime = TimeOfDay(10, 0),
            isDefaultDialer = false,
        )
        assertThat(resolved1).isEqualTo(AppAccessState.Blocked)

        // If user reorders so work is priority 0 and focus is priority 1:
        val reorderedFocus = focusProfile.copy(priority = 1)
        val reorderedWork = workProfile.copy(priority = 0)
        val resolved2 = engine.resolveAppAccess(
            component = socialComponent,
            baseProfile = base,
            customProfiles = listOf(reorderedWork, reorderedFocus),
            currentDay = DayOfWeek.MONDAY,
            currentTime = TimeOfDay(10, 0),
            isDefaultDialer = false,
        )
        assertThat(resolved2).isInstanceOf(AppAccessState.Guarded::class.java)
    }

    @Test
    fun multiProfileCascading_unassignedInHigherCascadesToLowerActiveProfile() {
        val base = BaseProfileSettings(
            appAssignments = mapOf(workComponent to AppAssignment.Blocked),
        )

        // Priority 0: Focus profile does NOT mention workComponent (it's DEFAULT)
        val focusProfile = CustomProfile(
            id = "focus",
            name = "Deep Focus",
            priority = 0,
            enabled = true,
            trigger = ProfileTrigger.Schedule(weekdayDaySchedule),
            appAssignments = mapOf(socialComponent to AppAssignment.Blocked),
        )

        // Priority 1: Work profile unblocks workComponent
        val workProfile = CustomProfile(
            id = "work",
            name = "Work",
            priority = 1,
            enabled = true,
            trigger = ProfileTrigger.Schedule(weekdayDaySchedule),
            appAssignments = mapOf(workComponent to AppAssignment.Standard),
        )

        val resolved = engine.resolveAppAccess(
            component = workComponent,
            baseProfile = base,
            customProfiles = listOf(focusProfile, workProfile),
            currentDay = DayOfWeek.MONDAY,
            currentTime = TimeOfDay(10, 0),
            isDefaultDialer = false,
        )
        // Focus profile had no rule, so cascaded to Work profile which allowed it
        assertThat(resolved).isEqualTo(AppAccessState.Direct)
    }

    @Test
    fun frictionInheritance_appOverrideBeatsProfileOverrideBeatsBaseDefault() {
        val base = BaseProfileSettings(
            defaultFriction = FrictionChoice.TYPED_INTENTION,
        )

        val profileWithFriction = CustomProfile(
            id = "work",
            name = "Work",
            priority = 0,
            enabled = true,
            trigger = ProfileTrigger.Schedule(weekdayDaySchedule),
            frictionOverride = FrictionChoice.CARET_TRACING,
            appAssignments = mapOf(
                socialComponent to AppAssignment.Guarded(), // Inherits profile override (Caret Tracing)
                workComponent to AppAssignment.Guarded(FrictionChoice.DRAG_SORT), // Has app override (Drag Sort)
            ),
        )

        val social = engine.resolveAppAccess(
            component = socialComponent,
            baseProfile = base,
            customProfiles = listOf(profileWithFriction),
            currentDay = DayOfWeek.MONDAY,
            currentTime = TimeOfDay(10, 0),
            isDefaultDialer = false,
        )
        assertThat(social).isEqualTo(
            AppAccessState.Guarded(FrictionPolicy.TimedDelay(seconds = FrictionChoice.CARET_DEFAULT_SECONDS)),
        )

        val work = engine.resolveAppAccess(
            component = workComponent,
            baseProfile = base,
            customProfiles = listOf(profileWithFriction),
            currentDay = DayOfWeek.MONDAY,
            currentTime = TimeOfDay(10, 0),
            isDefaultDialer = false,
        )
        assertThat(work).isEqualTo(AppAccessState.Guarded(FrictionPolicy.DragSort(pairCount = 6)))
    }

    @Test
    fun resolveWorkingSet_mergesActiveProfilesAndBaseProfileRules() {
        val base = BaseProfileSettings(
            defaultFriction = FrictionChoice.TYPED_INTENTION,
            appAssignments = mapOf(
                utilityComponent to AppAssignment.Guarded(),
                socialComponent to AppAssignment.Standard,
            ),
        )
        val focusProfile = CustomProfile(
            id = "focus",
            name = "Deep Focus",
            priority = 0,
            enabled = true,
            trigger = ProfileTrigger.Schedule(weekdayDaySchedule),
            appAssignments = mapOf(
                socialComponent to AppAssignment.Blocked,
                dialerComponent to AppAssignment.Blocked,
            ),
        )

        val workingSet = engine.resolveWorkingSet(
            baseProfile = base,
            customProfiles = listOf(focusProfile),
            currentDay = DayOfWeek.MONDAY,
            currentTime = TimeOfDay(10, 0),
            defaultDialerPackage = dialerComponent.packageName,
        )

        assertThat(workingSet.activeProfiles).containsExactly(focusProfile)
        assertThat(workingSet.effectiveProfile.id).isEqualTo("focus")
        assertThat(workingSet.effectiveProfile.name).isEqualTo("Deep Focus")
        assertThat(workingSet.effectiveProfile.appRules[socialComponent]).isEqualTo(AppAccessState.Blocked)
        assertThat(workingSet.effectiveProfile.appRules[utilityComponent])
            .isEqualTo(AppAccessState.Guarded(FrictionPolicy.TypedIntention))
        assertThat(workingSet.effectiveProfile.appRules[dialerComponent]).isEqualTo(AppAccessState.Direct)
        assertThat(workingSet.blockedComponents).containsExactly(socialComponent)
    }

    @Test
    fun geoProfile_activatesWithLocationAndPreservesHysteresisOnBoundaryDrift() {
        val officeCenter = LocationFix(latitude = 51.5074, longitude = -0.1278)
        val officeGeoProfile = CustomProfile(
            id = "office",
            name = "Office",
            priority = 0,
            enabled = true,
            trigger = ProfileTrigger.Geo(
                GeoTrigger(
                    latitude = officeCenter.latitude,
                    longitude = officeCenter.longitude,
                    radiusMeters = 250,
                    mode = GeoTriggerMode.INSIDE,
                ),
            ),
            appAssignments = mapOf(socialComponent to AppAssignment.Blocked),
        )
        val base = BaseProfileSettings(
            appAssignments = mapOf(socialComponent to AppAssignment.Standard),
        )

        // 1. Inside 100m -> active
        val insideFix =
            LocationFix(latitude = officeCenter.latitude + (100.0 / 111_194.9266), longitude = officeCenter.longitude)
        val ws1 = engine.resolveWorkingSet(
            baseProfile = base,
            customProfiles = listOf(officeGeoProfile),
            currentDay = DayOfWeek.MONDAY,
            currentTime = TimeOfDay(10, 0),
            defaultDialerPackage = dialerComponent.packageName,
            currentLocation = insideFix,
            previouslyActiveProfileIds = emptySet(),
        )
        assertThat(ws1.activeProfiles).containsExactly(officeGeoProfile)
        assertThat(ws1.blockedComponents).containsExactly(socialComponent)

        // 2. Drifts to 265m (within +25m exit hysteresis buffer) -> stays active when previously active
        val boundaryFix =
            LocationFix(latitude = officeCenter.latitude + (265.0 / 111_194.9266), longitude = officeCenter.longitude)
        val ws2 = engine.resolveWorkingSet(
            baseProfile = base,
            customProfiles = listOf(officeGeoProfile),
            currentDay = DayOfWeek.MONDAY,
            currentTime = TimeOfDay(10, 1),
            defaultDialerPackage = dialerComponent.packageName,
            currentLocation = boundaryFix,
            previouslyActiveProfileIds = setOf("office"),
        )
        assertThat(ws2.activeProfiles).containsExactly(officeGeoProfile)

        // 3. Moves to 300m (beyond 275m buffer) -> deactivates
        val outsideFix =
            LocationFix(latitude = officeCenter.latitude + (300.0 / 111_194.9266), longitude = officeCenter.longitude)
        val ws3 = engine.resolveWorkingSet(
            baseProfile = base,
            customProfiles = listOf(officeGeoProfile),
            currentDay = DayOfWeek.MONDAY,
            currentTime = TimeOfDay(10, 2),
            defaultDialerPackage = dialerComponent.packageName,
            currentLocation = outsideFix,
            previouslyActiveProfileIds = setOf("office"),
        )
        assertThat(ws3.activeProfiles).isEmpty()

        // 4. Null location (Location Services off / permission missing) -> fails safe to inactive even for OUTSIDE mode
        val awayGeoProfile = officeGeoProfile.copy(
            id = "away",
            trigger = ProfileTrigger.Geo(
                GeoTrigger(
                    latitude = officeCenter.latitude,
                    longitude = officeCenter.longitude,
                    radiusMeters = 250,
                    mode = GeoTriggerMode.OUTSIDE,
                ),
            ),
        )
        val wsNull = engine.resolveWorkingSet(
            baseProfile = base,
            customProfiles = listOf(officeGeoProfile, awayGeoProfile),
            currentDay = DayOfWeek.MONDAY,
            currentTime = TimeOfDay(10, 3),
            defaultDialerPackage = dialerComponent.packageName,
            currentLocation = null,
            previouslyActiveProfileIds = setOf("office", "away"),
        )
        assertThat(wsNull.activeProfiles).isEmpty()
    }

    @Test
    fun reusableTriggers_evaluatesAndWithinRuleAndOrAcrossRulesWithTriggerHysteresis() {
        val officeCenter = LocationFix(latitude = 51.5074, longitude = -0.1278)
        val insideFix =
            LocationFix(latitude = officeCenter.latitude + (100.0 / 111_194.9266), longitude = officeCenter.longitude)
        val boundaryFix =
            LocationFix(latitude = officeCenter.latitude + (265.0 / 111_194.9266), longitude = officeCenter.longitude)
        val farFix =
            LocationFix(latitude = officeCenter.latitude + (500.0 / 111_194.9266), longitude = officeCenter.longitude)

        val workHoursTrigger = SavedTrigger(
            id = "t-work-hours",
            name = "Work Hours",
            trigger = ProfileTrigger.Schedule(weekdayDaySchedule),
        )
        val officeGeoTrigger = SavedTrigger(
            id = "t-office-geo",
            name = "At Office",
            trigger = ProfileTrigger.Geo(
                GeoTrigger(
                    latitude = officeCenter.latitude,
                    longitude = officeCenter.longitude,
                    radiusMeters = 250,
                    mode = GeoTriggerMode.INSIDE,
                ),
            ),
        )
        val weekendEveningTrigger = SavedTrigger(
            id = "t-weekend",
            name = "Saturday Study",
            trigger = ProfileTrigger.Schedule(
                ScheduleTrigger(
                    days = setOf(DayOfWeek.SATURDAY),
                    startTime = TimeOfDay(14, 0),
                    endTime = TimeOfDay(18, 0),
                ),
            ),
        )
        val savedTriggers = listOf(workHoursTrigger, officeGeoTrigger, weekendEveningTrigger)

        // Profile activates when: (Work Hours AND At Office) OR (Saturday Study)
        val focusProfile = CustomProfile(
            id = "focus",
            name = "Focus",
            priority = 0,
            enabled = true,
            trigger = null,
            activationRules = listOf(
                TriggerRule(listOf("t-work-hours", "t-office-geo")),
                TriggerRule(listOf("t-weekend")),
            ),
            appAssignments = mapOf(socialComponent to AppAssignment.Blocked),
        )
        val base = BaseProfileSettings(
            appAssignments = mapOf(socialComponent to AppAssignment.Standard),
        )

        // 1. Monday 10:00 (Work Hours = true), but far from Office (At Office = false) -> AND rule is FALSE
        val wsTimeOnly = engine.resolveWorkingSet(
            baseProfile = base,
            customProfiles = listOf(focusProfile),
            currentDay = DayOfWeek.MONDAY,
            currentTime = TimeOfDay(10, 0),
            defaultDialerPackage = dialerComponent.packageName,
            currentLocation = farFix,
            savedTriggers = savedTriggers,
        )
        assertThat(wsTimeOnly.activeProfiles).isEmpty()

        // 2. Sunday 10:00 (Work Hours = false), inside Office (At Office = true) -> AND rule is FALSE
        val wsGeoOnly = engine.resolveWorkingSet(
            baseProfile = base,
            customProfiles = listOf(focusProfile),
            currentDay = DayOfWeek.SUNDAY,
            currentTime = TimeOfDay(10, 0),
            defaultDialerPackage = dialerComponent.packageName,
            currentLocation = insideFix,
            savedTriggers = savedTriggers,
        )
        assertThat(wsGeoOnly.activeProfiles).isEmpty()

        // 3. Monday 10:00 (Work Hours = true) AND inside Office (At Office = true) -> AND rule is TRUE
        val wsBoth = engine.resolveWorkingSet(
            baseProfile = base,
            customProfiles = listOf(focusProfile),
            currentDay = DayOfWeek.MONDAY,
            currentTime = TimeOfDay(10, 0),
            defaultDialerPackage = dialerComponent.packageName,
            currentLocation = insideFix,
            savedTriggers = savedTriggers,
        )
        assertThat(wsBoth.activeProfiles).containsExactly(focusProfile)
        assertThat(wsBoth.activeTriggerIds).containsExactly("t-work-hours", "t-office-geo")

        // 4. Drifts to 265m on Monday 10:05 -> trigger hysteresis keeps t-office-geo active
        val wsDrift = engine.resolveWorkingSet(
            baseProfile = base,
            customProfiles = listOf(focusProfile),
            currentDay = DayOfWeek.MONDAY,
            currentTime = TimeOfDay(10, 5),
            defaultDialerPackage = dialerComponent.packageName,
            currentLocation = boundaryFix,
            savedTriggers = savedTriggers,
            previouslyActiveTriggerIds = wsBoth.activeTriggerIds,
        )
        assertThat(wsDrift.activeProfiles).containsExactly(focusProfile)

        // 5. Saturday 15:00 while far from Office -> second OR rule (t-weekend) activates profile
        val wsOrRule = engine.resolveWorkingSet(
            baseProfile = base,
            customProfiles = listOf(focusProfile),
            currentDay = DayOfWeek.SATURDAY,
            currentTime = TimeOfDay(15, 0),
            defaultDialerPackage = dialerComponent.packageName,
            currentLocation = farFix,
            savedTriggers = savedTriggers,
        )
        assertThat(wsOrRule.activeProfiles).containsExactly(focusProfile)
    }

    @Test
    fun reusableTriggers_missingTriggerInAndRuleFailsSafeWhileValidOrRuleStillActivates() {
        val workHoursTrigger = SavedTrigger(
            id = "t-work-hours",
            name = "Work Hours",
            trigger = ProfileTrigger.Schedule(weekdayDaySchedule),
        )
        val eveningTrigger = SavedTrigger(
            id = "t-evening",
            name = "Evening",
            trigger = ProfileTrigger.Schedule(
                ScheduleTrigger(
                    days = setOf(DayOfWeek.MONDAY),
                    startTime = TimeOfDay(19, 0),
                    endTime = TimeOfDay(22, 0),
                ),
            ),
        )

        // Rule 1 has [t-work-hours AND t-missing]; Rule 2 has [t-evening]
        val profile = CustomProfile(
            id = "resilient",
            name = "Resilient",
            priority = 0,
            enabled = true,
            trigger = null,
            activationRules = listOf(
                TriggerRule(listOf("t-work-hours", "t-missing")),
                TriggerRule(listOf("t-evening")),
            ),
            appAssignments = mapOf(socialComponent to AppAssignment.Blocked),
        )

        // Monday 10:00 -> t-work-hours is active, but t-missing is not -> Rule 1 is false -> inactive
        val wsMorning = engine.resolveWorkingSet(
            baseProfile = BaseProfileSettings(),
            customProfiles = listOf(profile),
            currentDay = DayOfWeek.MONDAY,
            currentTime = TimeOfDay(10, 0),
            defaultDialerPackage = dialerComponent.packageName,
            savedTriggers = listOf(workHoursTrigger, eveningTrigger),
        )
        assertThat(wsMorning.activeProfiles).isEmpty()

        // Monday 20:00 -> Rule 2 (t-evening) is satisfied -> profile activates
        val wsEvening = engine.resolveWorkingSet(
            baseProfile = BaseProfileSettings(),
            customProfiles = listOf(profile),
            currentDay = DayOfWeek.MONDAY,
            currentTime = TimeOfDay(20, 0),
            defaultDialerPackage = dialerComponent.packageName,
            savedTriggers = listOf(workHoursTrigger, eveningTrigger),
        )
        assertThat(wsEvening.activeProfiles).containsExactly(profile)
    }

    @Test
    fun reusableTriggers_sharedAcrossProfilesAndDualGeoAndRule_evaluatesPriorityAndSpatialExclusion() {
        val campusCenter = LocationFix(latitude = 51.5074, longitude = -0.1278)
        val breakRoomCenter = LocationFix(
            latitude = campusCenter.latitude + (100.0 / 111_194.9266),
            longitude = campusCenter.longitude,
        )

        val workHours = SavedTrigger(
            id = "t-work",
            name = "Work Hours",
            trigger = ProfileTrigger.Schedule(weekdayDaySchedule),
        )
        val insideCampus = SavedTrigger(
            id = "t-inside-campus",
            name = "Inside Campus",
            trigger = ProfileTrigger.Geo(
                GeoTrigger(
                    latitude = campusCenter.latitude,
                    longitude = campusCenter.longitude,
                    radiusMeters = 500,
                    mode = GeoTriggerMode.INSIDE,
                ),
            ),
        )
        val outsideBreakRoom = SavedTrigger(
            id = "t-outside-breakroom",
            name = "Outside Break Room",
            trigger = ProfileTrigger.Geo(
                GeoTrigger(
                    latitude = breakRoomCenter.latitude,
                    longitude = breakRoomCenter.longitude,
                    radiusMeters = 100,
                    mode = GeoTriggerMode.OUTSIDE,
                ),
            ),
        )

        // Priority 0: Strict Desk Focus = Work Hours AND Inside Campus AND Outside Break Room -> Blocks social
        val strictFocus = CustomProfile(
            id = "strict-desk",
            name = "Strict Desk",
            priority = 0,
            enabled = true,
            trigger = null,
            activationRules = listOf(
                TriggerRule(listOf("t-work", "t-inside-campus", "t-outside-breakroom")),
            ),
            appAssignments = mapOf(socialComponent to AppAssignment.Blocked),
        )

        // Priority 1: General Work = Work Hours AND Inside Campus -> Guards social
        val generalWork = CustomProfile(
            id = "general-work",
            name = "General Work",
            priority = 1,
            enabled = true,
            trigger = null,
            activationRules = listOf(
                TriggerRule(listOf("t-work", "t-inside-campus")),
            ),
            appAssignments = mapOf(socialComponent to AppAssignment.Guarded()),
        )

        val triggers = listOf(workHours, insideCampus, outsideBreakRoom)

        // 1. At campus center (100m from break room, wait: let's stand 300m south of campus center -> inside 500m campus, 400m from break room)
        val deskLocation = LocationFix(
            latitude = campusCenter.latitude - (200.0 / 111_194.9266),
            longitude = campusCenter.longitude,
        )
        val wsAtDesk = engine.resolveWorkingSet(
            baseProfile = BaseProfileSettings(),
            customProfiles = listOf(strictFocus, generalWork),
            currentDay = DayOfWeek.MONDAY,
            currentTime = TimeOfDay(10, 0),
            defaultDialerPackage = dialerComponent.packageName,
            currentLocation = deskLocation,
            savedTriggers = triggers,
        )
        // Both profiles active, Strict Desk (priority 0) wins and blocks socialComponent
        assertThat(wsAtDesk.activeProfiles).containsExactly(strictFocus, generalWork).inOrder()
        assertThat(wsAtDesk.blockedComponents).containsExactly(socialComponent)

        // 2. Step into Break Room -> Outside Break Room becomes false -> Strict Desk deactivates, General Work remains active (Guarded)
        val wsInBreakRoom = engine.resolveWorkingSet(
            baseProfile = BaseProfileSettings(),
            customProfiles = listOf(strictFocus, generalWork),
            currentDay = DayOfWeek.MONDAY,
            currentTime = TimeOfDay(10, 5),
            defaultDialerPackage = dialerComponent.packageName,
            currentLocation = breakRoomCenter,
            savedTriggers = triggers,
        )
        assertThat(wsInBreakRoom.activeProfiles).containsExactly(generalWork)
        assertThat(wsInBreakRoom.blockedComponents).isEmpty()
        assertThat(wsInBreakRoom.effectiveProfile.appRules[socialComponent]).isNotNull()
    }

    @Test
    fun nfcTriggerWithAndCompanionRule_rejectsEarlyTapsLatchesWhenCompanionMetAndAutoUnlatchesWhenCompanionLost() {
        val lateNightTrigger = SavedTrigger(
            id = "t-late-night",
            name = "Late Night",
            trigger = ProfileTrigger.Schedule(
                ScheduleTrigger(
                    days = setOf(DayOfWeek.MONDAY),
                    startTime = TimeOfDay(21, 0),
                    endTime = TimeOfDay(23, 30),
                ),
            ),
        )
        val bedsideNfcTrigger = SavedTrigger(
            id = "t-bedside-nfc",
            name = "Bedside Tag",
            trigger = ProfileTrigger.Nfc(
                NfcTrigger(
                    tags = listOf(NfcTagEntry(uid = "04:A2:3F:8B", label = "Nightstand")),
                    mode = NfcTriggerMode.TOGGLE_ON_TAP,
                ),
            ),
        )
        val savedTriggers = listOf(lateNightTrigger, bedsideNfcTrigger)

        // Sleep Profile requires: Bedside Tag AND Late Night
        val sleepProfile = CustomProfile(
            id = "sleep",
            name = "Sleep",
            priority = 0,
            enabled = true,
            trigger = null,
            activationRules = listOf(
                TriggerRule(listOf("t-bedside-nfc", "t-late-night")),
            ),
            appAssignments = mapOf(socialComponent to AppAssignment.Blocked),
        )
        val profiles = listOf(sleepProfile)

        // 1. Tap tag early at Monday 20:00 (before Late Night starts at 21:00) -> rejected, does NOT latch
        val earlyTap = engine.processNfcTagTap(
            rawTagUid = "04:A2:3F:8B",
            savedTriggers = savedTriggers,
            customProfiles = profiles,
            currentDay = DayOfWeek.MONDAY,
            currentTime = TimeOfDay(20, 0),
            nowEpochMillis = 1_000_000L,
        )
        assertThat(earlyTap.outcome).isEqualTo(NfcTapOutcome.COMPANION_CONDITIONS_NOT_MET)
        assertThat(earlyTap.updatedLatches).isEmpty()

        // 2. Tap tag at Monday 21:15 (inside Late Night window) -> latches ON and activates Sleep profile
        val validTap = engine.processNfcTagTap(
            rawTagUid = "04:A2:3F:8B",
            savedTriggers = savedTriggers,
            customProfiles = profiles,
            currentDay = DayOfWeek.MONDAY,
            currentTime = TimeOfDay(21, 15),
            nowEpochMillis = 2_000_000L,
        )
        assertThat(validTap.outcome).isEqualTo(NfcTapOutcome.LATCHED_ON)
        assertThat(validTap.updatedLatches).containsKey("t-bedside-nfc")

        val wsActive = engine.resolveWorkingSet(
            baseProfile = BaseProfileSettings(),
            customProfiles = profiles,
            currentDay = DayOfWeek.MONDAY,
            currentTime = TimeOfDay(21, 15),
            defaultDialerPackage = dialerComponent.packageName,
            savedTriggers = savedTriggers,
            nfcLatchStates = validTap.updatedLatches,
            nowEpochMillis = 2_000_000L,
        )
        assertThat(wsActive.activeProfiles).containsExactly(sleepProfile)
        assertThat(wsActive.activeNfcLatches).containsKey("t-bedside-nfc")

        // 3. When Late Night window ends at Monday 23:45 -> companion condition lost -> auto-unlatches!
        val wsAfterWindow = engine.resolveWorkingSet(
            baseProfile = BaseProfileSettings(),
            customProfiles = profiles,
            currentDay = DayOfWeek.MONDAY,
            currentTime = TimeOfDay(23, 45),
            defaultDialerPackage = dialerComponent.packageName,
            savedTriggers = savedTriggers,
            nfcLatchStates = wsActive.activeNfcLatches,
            nowEpochMillis = 3_000_000L,
        )
        assertThat(wsAfterWindow.activeProfiles).isEmpty()
        assertThat(wsAfterWindow.activeNfcLatches).isEmpty()
    }

    @Test
    fun nfcTriggerTimedSession_activatesForDurationTogglesOffOnSecondTapAndAutoExpires() {
        val deskNfcTrigger = SavedTrigger(
            id = "t-desk-nfc",
            name = "Desk Tag",
            trigger = ProfileTrigger.Nfc(
                NfcTrigger(
                    tags = listOf(NfcTagEntry(uid = "04:B1:22:99", label = "Desk")),
                    mode = NfcTriggerMode.TIMED_SESSION,
                    durationMinutes = 30,
                ),
            ),
        )
        val savedTriggers = listOf(deskNfcTrigger)
        val deepWork = CustomProfile(
            id = "deep-work",
            name = "Deep Work",
            priority = 0,
            enabled = true,
            trigger = null,
            activationRules = listOf(TriggerRule(listOf("t-desk-nfc"))),
            appAssignments = mapOf(socialComponent to AppAssignment.Blocked),
        )
        val profiles = listOf(deepWork)
        val t0 = 10_000_000L

        // 1. Tap tag -> latches ON for 30 minutes
        val tapOn = engine.processNfcTagTap(
            rawTagUid = "04:B1:22:99",
            savedTriggers = savedTriggers,
            customProfiles = profiles,
            currentDay = DayOfWeek.TUESDAY,
            currentTime = TimeOfDay(10, 0),
            nowEpochMillis = t0,
        )
        assertThat(tapOn.outcome).isEqualTo(NfcTapOutcome.LATCHED_ON)
        assertThat(tapOn.updatedLatches["t-desk-nfc"]?.expiresAtEpochMillis)
            .isEqualTo(t0 + 30 * 60_000L)

        // 2. 15 minutes later -> still active
        val wsMidSession = engine.resolveWorkingSet(
            baseProfile = BaseProfileSettings(),
            customProfiles = profiles,
            currentDay = DayOfWeek.TUESDAY,
            currentTime = TimeOfDay(10, 15),
            defaultDialerPackage = dialerComponent.packageName,
            savedTriggers = savedTriggers,
            nfcLatchStates = tapOn.updatedLatches,
            nowEpochMillis = t0 + 15 * 60_000L,
        )
        assertThat(wsMidSession.activeProfiles).containsExactly(deepWork)

        // 3. At 30 minutes -> session expires automatically and unlatches
        val wsExpired = engine.resolveWorkingSet(
            baseProfile = BaseProfileSettings(),
            customProfiles = profiles,
            currentDay = DayOfWeek.TUESDAY,
            currentTime = TimeOfDay(10, 30),
            defaultDialerPackage = dialerComponent.packageName,
            savedTriggers = savedTriggers,
            nfcLatchStates = tapOn.updatedLatches,
            nowEpochMillis = t0 + 30 * 60_000L,
        )
        assertThat(wsExpired.activeProfiles).isEmpty()
        assertThat(wsExpired.activeNfcLatches).isEmpty()

        // 4. Tap ON again, then tap a second time 5 minutes later -> early exit (UNLATCHED_OFF)
        val tapAgain = engine.processNfcTagTap(
            rawTagUid = "04:B1:22:99",
            savedTriggers = savedTriggers,
            customProfiles = profiles,
            currentDay = DayOfWeek.TUESDAY,
            currentTime = TimeOfDay(11, 0),
            previouslyActiveTriggerIds = wsMidSession.activeTriggerIds,
            previouslyActiveProfileIds = setOf(deepWork.id),
            currentNfcLatches = tapOn.updatedLatches,
            nowEpochMillis = t0 + 5 * 60_000L,
        )
        assertThat(tapAgain.outcome).isEqualTo(NfcTapOutcome.UNLATCHED_OFF)
        assertThat(tapAgain.updatedLatches).isEmpty()

        // 5. Resolving working set after 2nd-tap unlatch must NOT re-activate from previouslyActiveTriggerIds
        val wsAfterSecondTap = engine.resolveWorkingSet(
            baseProfile = BaseProfileSettings(),
            customProfiles = profiles,
            currentDay = DayOfWeek.TUESDAY,
            currentTime = TimeOfDay(11, 0),
            defaultDialerPackage = dialerComponent.packageName,
            previouslyActiveProfileIds = setOf(deepWork.id),
            savedTriggers = savedTriggers,
            previouslyActiveTriggerIds = wsMidSession.activeTriggerIds,
            nfcLatchStates = tapAgain.updatedLatches,
            nowEpochMillis = t0 + 5 * 60_000L,
        )
        assertThat(wsAfterSecondTap.activeTriggerIds).isEmpty()
        assertThat(wsAfterSecondTap.activeProfiles).isEmpty()
        assertThat(wsAfterSecondTap.activeNfcLatches).isEmpty()
    }

    @Test
    fun multiNfcAndRule_isRejectedWhileMultiNfcOrRulesActivateIndependently() {
        val nfcKeyA = SavedTrigger(
            id = "t-nfc-a",
            name = "Desk Tag A",
            trigger = ProfileTrigger.Nfc(
                NfcTrigger(
                    tags = listOf(NfcTagEntry(uid = "04:AA:11:22", label = "Key A")),
                    mode = NfcTriggerMode.TOGGLE_ON_TAP,
                ),
            ),
        )
        val nfcKeyB = SavedTrigger(
            id = "t-nfc-b",
            name = "Hallway Tag B",
            trigger = ProfileTrigger.Nfc(
                NfcTrigger(
                    tags = listOf(NfcTagEntry(uid = "04:BB:33:44", label = "Key B")),
                    mode = NfcTriggerMode.TOGGLE_ON_TAP,
                ),
            ),
        )
        val triggers = listOf(nfcKeyA, nfcKeyB)

        // 1. An invalid AND rule containing two NFC triggers is rejected (at most 1 NFC trigger per AND rule)
        val invalidMultiNfcAndProfile = CustomProfile(
            id = "invalid-and",
            name = "Invalid Multi-NFC AND",
            priority = 0,
            enabled = true,
            trigger = null,
            activationRules = listOf(TriggerRule(listOf("t-nfc-a", "t-nfc-b"))),
            appAssignments = mapOf(socialComponent to AppAssignment.Blocked),
        )
        val rejectedTap = engine.processNfcTagTap(
            rawTagUid = "04:AA:11:22",
            savedTriggers = triggers,
            customProfiles = listOf(invalidMultiNfcAndProfile),
            currentDay = DayOfWeek.WEDNESDAY,
            currentTime = TimeOfDay(14, 0),
            nowEpochMillis = 1_000L,
        )
        assertThat(rejectedTap.outcome).isEqualTo(NfcTapOutcome.COMPANION_CONDITIONS_NOT_MET)
        assertThat(rejectedTap.updatedLatches).isEmpty()

        // 2. Separate OR rules (Rule 1 = NFC A, Rule 2 = NFC B) each have 1 NFC trigger and activate independently
        val multiNfcOrProfile = CustomProfile(
            id = "valid-or",
            name = "Multi-NFC OR",
            priority = 0,
            enabled = true,
            trigger = null,
            activationRules = listOf(
                TriggerRule(listOf("t-nfc-a")),
                TriggerRule(listOf("t-nfc-b")),
            ),
            appAssignments = mapOf(socialComponent to AppAssignment.Blocked),
        )
        val tapA = engine.processNfcTagTap(
            rawTagUid = "04:AA:11:22",
            savedTriggers = triggers,
            customProfiles = listOf(multiNfcOrProfile),
            currentDay = DayOfWeek.WEDNESDAY,
            currentTime = TimeOfDay(14, 0),
            nowEpochMillis = 2_000L,
        )
        assertThat(tapA.outcome).isEqualTo(NfcTapOutcome.LATCHED_ON)
        assertThat(tapA.updatedLatches.keys).containsExactly("t-nfc-a")
    }

    @Test
    fun nfcTriggerTimedSession_enforcesMaxDailyUsesOnlyWhenSessionActuallyStartsAndResetsNextDay() {
        val workHoursTrigger = SavedTrigger(
            id = "t-work-hours",
            name = "Work Hours",
            trigger = ProfileTrigger.Schedule(
                ScheduleTrigger(
                    days = setOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY),
                    startTime = TimeOfDay(9, 0),
                    endTime = TimeOfDay(17, 0),
                ),
            ),
        )
        val breakNfcSpec = NfcTrigger(
            tags = listOf(NfcTagEntry(uid = "04:CC:55:66", label = "Break Tag")),
            mode = NfcTriggerMode.TIMED_SESSION,
            durationMinutes = 15,
            maxDailyUses = 2,
        )
        val breakNfcTrigger = SavedTrigger(
            id = "t-break-nfc",
            name = "Break Tag",
            trigger = ProfileTrigger.Nfc(breakNfcSpec),
        )
        val triggers = listOf(workHoursTrigger, breakNfcTrigger)
        val breakProfile = CustomProfile(
            id = "break-profile",
            name = "Short Break",
            priority = 0,
            enabled = true,
            trigger = null,
            activationRules = listOf(TriggerRule(listOf("t-work-hours", "t-break-nfc"))),
            appAssignments = mapOf(socialComponent to AppAssignment.Standard),
        )
        val profiles = listOf(breakProfile)
        val day1 = "2026-11-16"
        val day2 = "2026-11-17"
        val t0 = 10_000_000L

        // 1. Tap before Work Hours (08:30) -> companion Schedule condition NOT met -> does NOT start and does NOT count
        val failedEarlyTap = engine.processNfcTagTap(
            rawTagUid = "04:CC:55:66",
            savedTriggers = triggers,
            customProfiles = profiles,
            currentDay = DayOfWeek.MONDAY,
            currentTime = TimeOfDay(8, 30),
            nowEpochMillis = t0,
            currentDailyUsage = emptyMap(),
            currentLocalDate = day1,
        )
        assertThat(failedEarlyTap.outcome).isEqualTo(NfcTapOutcome.COMPANION_CONDITIONS_NOT_MET)
        assertThat(failedEarlyTap.updatedLatches).isEmpty()
        assertThat(breakNfcSpec.getTapsToday(failedEarlyTap.updatedDailyUsage["t-break-nfc"], day1)).isEqualTo(0)

        // 2. Tap 1 during Work Hours (10:00) -> starts session 1, increments daily count to 1
        val tap1Start = engine.processNfcTagTap(
            rawTagUid = "04:CC:55:66",
            savedTriggers = triggers,
            customProfiles = profiles,
            currentDay = DayOfWeek.MONDAY,
            currentTime = TimeOfDay(10, 0),
            nowEpochMillis = t0 + 60_000L,
            currentDailyUsage = failedEarlyTap.updatedDailyUsage,
            currentLocalDate = day1,
        )
        assertThat(tap1Start.outcome).isEqualTo(NfcTapOutcome.LATCHED_ON)
        assertThat(breakNfcSpec.getTapsToday(tap1Start.updatedDailyUsage["t-break-nfc"], day1)).isEqualTo(1)
        assertThat(breakNfcSpec.hasRemainingTaps(tap1Start.updatedDailyUsage["t-break-nfc"], day1)).isTrue()

        // 3. Tap to end session 1 early (10:05) -> unlatches OFF, does NOT increment daily count (still 1)
        val tap1StopEarly = engine.processNfcTagTap(
            rawTagUid = "04:CC:55:66",
            savedTriggers = triggers,
            customProfiles = profiles,
            currentDay = DayOfWeek.MONDAY,
            currentTime = TimeOfDay(10, 5),
            currentNfcLatches = tap1Start.updatedLatches,
            nowEpochMillis = t0 + 6 * 60_000L,
            currentDailyUsage = tap1Start.updatedDailyUsage,
            currentLocalDate = day1,
        )
        assertThat(tap1StopEarly.outcome).isEqualTo(NfcTapOutcome.UNLATCHED_OFF)
        assertThat(tap1StopEarly.updatedLatches).isEmpty()
        assertThat(breakNfcSpec.getTapsToday(tap1StopEarly.updatedDailyUsage["t-break-nfc"], day1)).isEqualTo(1)

        // 4. Tap 2 during Work Hours (14:00) -> starts session 2, increments daily count to 2 (reaches maxDailyUses = 2)
        val tap2Start = engine.processNfcTagTap(
            rawTagUid = "04:CC:55:66",
            savedTriggers = triggers,
            customProfiles = profiles,
            currentDay = DayOfWeek.MONDAY,
            currentTime = TimeOfDay(14, 0),
            currentNfcLatches = tap1StopEarly.updatedLatches,
            nowEpochMillis = t0 + 240 * 60_000L,
            currentDailyUsage = tap1StopEarly.updatedDailyUsage,
            currentLocalDate = day1,
        )
        assertThat(tap2Start.outcome).isEqualTo(NfcTapOutcome.LATCHED_ON)
        assertThat(breakNfcSpec.getTapsToday(tap2Start.updatedDailyUsage["t-break-nfc"], day1)).isEqualTo(2)
        assertThat(breakNfcSpec.hasRemainingTaps(tap2Start.updatedDailyUsage["t-break-nfc"], day1)).isFalse()

        // 5. After session 2 expires naturally at 14:15, tapping a 3rd time at 15:00 on day1 is rejected (DAILY_LIMIT_REACHED)
        val tap3Blocked = engine.processNfcTagTap(
            rawTagUid = "04:CC:55:66",
            savedTriggers = triggers,
            customProfiles = profiles,
            currentDay = DayOfWeek.MONDAY,
            currentTime = TimeOfDay(15, 0),
            currentNfcLatches = tap2Start.updatedLatches,
            nowEpochMillis = t0 + 300 * 60_000L,
            currentDailyUsage = tap2Start.updatedDailyUsage,
            currentLocalDate = day1,
        )
        assertThat(tap3Blocked.outcome).isEqualTo(NfcTapOutcome.DAILY_LIMIT_REACHED)
        assertThat(tap3Blocked.updatedLatches).isEmpty()
        assertThat(breakNfcSpec.getTapsToday(tap3Blocked.updatedDailyUsage["t-break-nfc"], day1)).isEqualTo(2)

        // 6. On the next local calendar day (day2 = "2026-11-17"), getTapsToday(day2) is 0 and tapping starts a new session!
        assertThat(breakNfcSpec.getTapsToday(tap3Blocked.updatedDailyUsage["t-break-nfc"], day2)).isEqualTo(0)
        assertThat(breakNfcSpec.hasRemainingTaps(tap3Blocked.updatedDailyUsage["t-break-nfc"], day2)).isTrue()

        val tapNextDay = engine.processNfcTagTap(
            rawTagUid = "04:CC:55:66",
            savedTriggers = triggers,
            customProfiles = profiles,
            currentDay = DayOfWeek.TUESDAY,
            currentTime = TimeOfDay(10, 0),
            currentNfcLatches = tap3Blocked.updatedLatches,
            nowEpochMillis = t0 + 86_400_000L,
            currentDailyUsage = tap3Blocked.updatedDailyUsage,
            currentLocalDate = day2,
        )
        assertThat(tapNextDay.outcome).isEqualTo(NfcTapOutcome.LATCHED_ON)
        assertThat(breakNfcSpec.getTapsToday(tapNextDay.updatedDailyUsage["t-break-nfc"], day2)).isEqualTo(1)
    }

    @Test
    fun mutatingLatchedNfcTrigger_updatesTimedExpiryOrUnlatchesWhenTappedTagRemoved() {
        val initialNfcTrigger = SavedTrigger(
            id = "t-nfc",
            name = "Focus Tag",
            trigger = ProfileTrigger.Nfc(
                NfcTrigger(
                    tags = listOf(
                        NfcTagEntry(uid = "04:A1:B2:C3", label = "Primary"),
                        NfcTagEntry(uid = "04:D4:E5:F6", label = "Backup"),
                    ),
                    mode = NfcTriggerMode.TOGGLE_ON_TAP,
                ),
            ),
        )
        val profile = CustomProfile(
            id = "focus",
            name = "Focus",
            priority = 0,
            enabled = true,
            trigger = null,
            activationRules = listOf(TriggerRule(listOf("t-nfc"))),
            appAssignments = mapOf(socialComponent to AppAssignment.Blocked),
        )
        val t0 = 5_000_000L

        // 1. Tap Primary tag in TOGGLE_ON_TAP mode -> latches indefinitely (expiresAtEpochMillis = null)
        val tapResult = engine.processNfcTagTap(
            rawTagUid = "04:a1:b2:c3",
            savedTriggers = listOf(initialNfcTrigger),
            customProfiles = listOf(profile),
            currentDay = DayOfWeek.THURSDAY,
            currentTime = TimeOfDay(9, 0),
            nowEpochMillis = t0,
        )
        assertThat(tapResult.outcome).isEqualTo(NfcTapOutcome.LATCHED_ON)
        val initialLatch = tapResult.updatedLatches["t-nfc"]!!
        assertThat(initialLatch.expiresAtEpochMillis).isNull()
        assertThat(initialLatch.latchedByTagUid).isEqualTo("04:A1:B2:C3")

        // 2. Edit trigger while latched: switch from TOGGLE_ON_TAP to TIMED_SESSION (15m)
        val timedNfcTrigger = initialNfcTrigger.copy(
            trigger = ProfileTrigger.Nfc(
                NfcTrigger(
                    tags = listOf(
                        NfcTagEntry(uid = "04:A1:B2:C3", label = "Primary"),
                        NfcTagEntry(uid = "04:D4:E5:F6", label = "Backup"),
                    ),
                    mode = NfcTriggerMode.TIMED_SESSION,
                    durationMinutes = 15,
                ),
            ),
        )
        val wsAt10Min = engine.resolveWorkingSet(
            baseProfile = BaseProfileSettings(),
            customProfiles = listOf(profile),
            currentDay = DayOfWeek.THURSDAY,
            currentTime = TimeOfDay(9, 10),
            defaultDialerPackage = dialerComponent.packageName,
            savedTriggers = listOf(timedNfcTrigger),
            nfcLatchStates = tapResult.updatedLatches,
            nowEpochMillis = t0 + 10 * 60_000L,
        )
        assertThat(wsAt10Min.activeProfiles).containsExactly(profile)
        assertThat(wsAt10Min.activeNfcLatches["t-nfc"]?.expiresAtEpochMillis)
            .isEqualTo(t0 + 15 * 60_000L)

        // At 15 minutes -> reconciled timed session expires!
        val wsAt15Min = engine.resolveWorkingSet(
            baseProfile = BaseProfileSettings(),
            customProfiles = listOf(profile),
            currentDay = DayOfWeek.THURSDAY,
            currentTime = TimeOfDay(9, 15),
            defaultDialerPackage = dialerComponent.packageName,
            savedTriggers = listOf(timedNfcTrigger),
            nfcLatchStates = wsAt10Min.activeNfcLatches,
            nowEpochMillis = t0 + 15 * 60_000L,
        )
        assertThat(wsAt15Min.activeProfiles).isEmpty()
        assertThat(wsAt15Min.activeNfcLatches).isEmpty()

        // 3. Edit trigger while latched: remove Primary tag (04:A1:B2:C3), keeping only Backup tag
        val primaryRemovedTrigger = initialNfcTrigger.copy(
            trigger = ProfileTrigger.Nfc(
                NfcTrigger(
                    tags = listOf(NfcTagEntry(uid = "04:D4:E5:F6", label = "Backup")),
                    mode = NfcTriggerMode.TOGGLE_ON_TAP,
                ),
            ),
        )
        val wsAfterTagRemoved = engine.resolveWorkingSet(
            baseProfile = BaseProfileSettings(),
            customProfiles = listOf(profile),
            currentDay = DayOfWeek.THURSDAY,
            currentTime = TimeOfDay(9, 5),
            defaultDialerPackage = dialerComponent.packageName,
            savedTriggers = listOf(primaryRemovedTrigger),
            nfcLatchStates = tapResult.updatedLatches,
            nowEpochMillis = t0 + 5 * 60_000L,
        )
        assertThat(wsAfterTagRemoved.activeProfiles).isEmpty()
        assertThat(wsAfterTagRemoved.activeNfcLatches).isEmpty()
    }

    @Test
    fun resolvedWorkingSet_exposesGuardedAndBlockedComponentsExcludingDialer() {
        val base = BaseProfileSettings(
            appAssignments = mapOf(
                socialComponent to AppAssignment.Blocked,
                workComponent to AppAssignment.Guarded(),
                utilityComponent to AppAssignment.Standard,
                dialerComponent to AppAssignment.Guarded(),
            ),
        )

        val ws = engine.resolveWorkingSet(
            baseProfile = base,
            customProfiles = emptyList(),
            currentDay = DayOfWeek.MONDAY,
            currentTime = TimeOfDay(10, 0),
            defaultDialerPackage = dialerComponent.packageName,
        )

        assertThat(ws.blockedComponents).containsExactly(socialComponent)
        assertThat(ws.guardedComponents).containsExactly(workComponent)
    }

    @Test
    fun `matchesBreakGlassTag normalizes hex UIDs and rejects null or blank`() {
        assertThat(engine.matchesBreakGlassTag("04a1b2c3", "04:A1:B2:C3")).isTrue()
        assertThat(engine.matchesBreakGlassTag("04:A1:B2:C3", "04:a1:b2:c3")).isTrue()
        assertThat(engine.matchesBreakGlassTag("04:A1:B2:C4", "04:A1:B2:C3")).isFalse()
        assertThat(engine.matchesBreakGlassTag("04:A1:B2:C3", null)).isFalse()
        assertThat(engine.matchesBreakGlassTag("", "04:A1:B2:C3")).isFalse()
    }

    @Test
    fun `resolveWorkingSet with isBreakGlassActive overrides blocked and guarded apps across all tiers`() {
        val base = BaseProfileSettings(
            appAssignments = mapOf(
                socialComponent to AppAssignment.Blocked,
                workComponent to AppAssignment.Guarded(),
            ),
        )
        val profile = CustomProfile(
            id = "strict",
            name = "Strict",
            priority = 0,
            enabled = true,
            trigger = ProfileTrigger.Schedule(
                ScheduleTrigger(
                    days = setOf(DayOfWeek.MONDAY),
                    startTime = TimeOfDay(8, 0),
                    endTime = TimeOfDay(18, 0),
                ),
            ),
            appAssignments = mapOf(utilityComponent to AppAssignment.Blocked),
        )

        val ws = engine.resolveWorkingSet(
            baseProfile = base,
            customProfiles = listOf(profile),
            currentDay = DayOfWeek.MONDAY,
            currentTime = TimeOfDay(10, 0),
            defaultDialerPackage = dialerComponent.packageName,
            isBreakGlassActive = true,
        )

        assertThat(ws.effectiveProfile.id).isEqualTo("break-glass")
        assertThat(ws.activeProfiles).isEmpty()
        assertThat(ws.blockedComponents).isEmpty()
        assertThat(ws.guardedComponents).isEmpty()
    }

    @Test
    fun `defaultRule BLOCK_ALL blocks unspecified apps honors explicit Allow and keeps Dialer exempt`() {
        val base = BaseProfileSettings(
            appAssignments = mapOf(
                socialComponent to AppAssignment.Standard,
            ),
        )
        val bedtime = CustomProfile(
            id = "bedtime",
            name = "Bedtime",
            priority = 0,
            enabled = true,
            trigger = ProfileTrigger.Schedule(
                ScheduleTrigger(
                    days = setOf(DayOfWeek.MONDAY),
                    startTime = TimeOfDay(22, 0),
                    endTime = TimeOfDay(7, 0),
                ),
            ),
            appAssignments = mapOf(
                utilityComponent to AppAssignment.Standard,
            ),
            defaultRule = com.garan.drytoast.core.model.ProfileDefaultRule.BLOCK_ALL,
        )

        val ws = engine.resolveWorkingSet(
            baseProfile = base,
            customProfiles = listOf(bedtime),
            currentDay = DayOfWeek.MONDAY,
            currentTime = TimeOfDay(23, 0),
            defaultDialerPackage = dialerComponent.packageName,
            additionalComponents = listOf(workComponent, dialerComponent),
        )

        assertThat(ws.effectiveProfile.defaultAccess).isEqualTo(AppAccessState.Blocked)
        // Explicit Allow in Bedtime -> Direct
        assertThat(ws.effectiveProfile.appRules[utilityComponent]).isEqualTo(AppAccessState.Direct)
        // Dialer safety invariant -> always Direct
        assertThat(ws.effectiveProfile.appRules[dialerComponent]).isEqualTo(AppAccessState.Direct)
        // Unspecified apps (whether in Base or additionalComponents) -> Blocked
        assertThat(ws.blockedComponents).containsExactly(socialComponent, workComponent)
        // Newly installed app not even in appRules -> still blocked by IntentGatekeeper via defaultAccess!
        val newlyInstalled = ComponentKey("com.example.newapp", "Main", 0L)
        val gatekeeper = com.garan.drytoast.core.gatekeeper.IntentGatekeeper()
        assertThat(gatekeeper.resolveAccess(newlyInstalled, ws.effectiveProfile, dialerComponent.packageName))
            .isEqualTo(AppAccessState.Blocked)
        assertThat(gatekeeper.resolveAccess(dialerComponent, ws.effectiveProfile, dialerComponent.packageName))
            .isEqualTo(AppAccessState.Direct)
        assertThat(gatekeeper.resolveAccess(utilityComponent, ws.effectiveProfile, dialerComponent.packageName))
            .isEqualTo(AppAccessState.Direct)
    }

    @Test
    fun `defaultRule ALLOW_ALL overrides lower profiles and base while honoring own explicit Block`() {
        val base = BaseProfileSettings(
            appAssignments = mapOf(
                socialComponent to AppAssignment.Blocked,
                workComponent to AppAssignment.Guarded(),
            ),
        )
        val vacation = CustomProfile(
            id = "vacation",
            name = "Vacation",
            priority = 0,
            enabled = true,
            trigger = ProfileTrigger.Schedule(
                ScheduleTrigger(
                    days = setOf(DayOfWeek.MONDAY),
                    startTime = TimeOfDay(8, 0),
                    endTime = TimeOfDay(20, 0),
                ),
            ),
            appAssignments = mapOf(
                utilityComponent to AppAssignment.Blocked,
            ),
            defaultRule = com.garan.drytoast.core.model.ProfileDefaultRule.ALLOW_ALL,
        )
        val strictLower = CustomProfile(
            id = "strict-lower",
            name = "Strict Lower",
            priority = 1,
            enabled = true,
            trigger = ProfileTrigger.Schedule(
                ScheduleTrigger(
                    days = setOf(DayOfWeek.MONDAY),
                    startTime = TimeOfDay(8, 0),
                    endTime = TimeOfDay(20, 0),
                ),
            ),
            appAssignments = mapOf(
                socialComponent to AppAssignment.Blocked,
            ),
            defaultRule = com.garan.drytoast.core.model.ProfileDefaultRule.BLOCK_ALL,
        )

        val ws = engine.resolveWorkingSet(
            baseProfile = base,
            customProfiles = listOf(vacation, strictLower),
            currentDay = DayOfWeek.MONDAY,
            currentTime = TimeOfDay(12, 0),
            defaultDialerPackage = dialerComponent.packageName,
        )

        assertThat(ws.effectiveProfile.defaultAccess).isEqualTo(AppAccessState.Direct)
        assertThat(ws.blockedComponents).containsExactly(utilityComponent)
        assertThat(ws.guardedComponents).isEmpty()
        assertThat(ws.effectiveProfile.appRules[socialComponent]).isEqualTo(AppAccessState.Direct)
        assertThat(ws.effectiveProfile.appRules[workComponent]).isEqualTo(AppAccessState.Direct)
    }

    @Test
    fun `defaultRule GUARD_ALL guards unspecified apps with profile friction override and keeps Dialer exempt`() {
        val base = BaseProfileSettings(defaultFriction = FrictionChoice.TYPED_INTENTION)
        val mindful = CustomProfile(
            id = "mindful",
            name = "Mindful",
            priority = 0,
            enabled = true,
            trigger = ProfileTrigger.Schedule(
                ScheduleTrigger(
                    days = setOf(DayOfWeek.MONDAY),
                    startTime = TimeOfDay(8, 0),
                    endTime = TimeOfDay(20, 0),
                ),
            ),
            appAssignments = mapOf(
                utilityComponent to AppAssignment.Standard,
            ),
            defaultRule = com.garan.drytoast.core.model.ProfileDefaultRule.GUARD_ALL,
            frictionOverride = FrictionChoice.CARET_TRACING,
        )

        val ws = engine.resolveWorkingSet(
            baseProfile = base,
            customProfiles = listOf(mindful),
            currentDay = DayOfWeek.MONDAY,
            currentTime = TimeOfDay(12, 0),
            defaultDialerPackage = dialerComponent.packageName,
            additionalComponents = listOf(socialComponent, dialerComponent),
        )

        assertThat(ws.effectiveProfile.defaultAccess)
            .isEqualTo(AppAccessState.Guarded(FrictionPolicy.TimedDelay(FrictionChoice.CARET_DEFAULT_SECONDS)))
        assertThat(ws.guardedComponents).containsExactly(socialComponent)
        assertThat(ws.effectiveProfile.appRules[utilityComponent]).isEqualTo(AppAccessState.Direct)
        assertThat(ws.effectiveProfile.appRules[dialerComponent]).isEqualTo(AppAccessState.Direct)
    }

    @Test
    fun `multi-profile cascading precedence with FALLTHROUGH above BLOCK_ALL and BLOCK_ALL above ALLOW_ALL`() {
        val schedule = ProfileTrigger.Schedule(
            ScheduleTrigger(
                days = setOf(DayOfWeek.MONDAY),
                startTime = TimeOfDay(8, 0),
                endTime = TimeOfDay(20, 0),
            ),
        )
        // Case A: Priority 0 = FALLTHROUGH (allows social), Priority 1 = BLOCK_ALL (allows utility)
        val p0Fallthrough = CustomProfile(
            id = "p0",
            name = "P0",
            priority = 0,
            enabled = true,
            trigger = schedule,
            appAssignments = mapOf(socialComponent to AppAssignment.Standard),
            defaultRule = com.garan.drytoast.core.model.ProfileDefaultRule.FALLTHROUGH,
        )
        val p1BlockAll = CustomProfile(
            id = "p1",
            name = "P1",
            priority = 1,
            enabled = true,
            trigger = schedule,
            appAssignments = mapOf(utilityComponent to AppAssignment.Standard),
            defaultRule = com.garan.drytoast.core.model.ProfileDefaultRule.BLOCK_ALL,
        )

        val wsA = engine.resolveWorkingSet(
            baseProfile = BaseProfileSettings(),
            customProfiles = listOf(p0Fallthrough, p1BlockAll),
            currentDay = DayOfWeek.MONDAY,
            currentTime = TimeOfDay(12, 0),
            defaultDialerPackage = dialerComponent.packageName,
            additionalComponents = listOf(workComponent),
        )
        assertThat(wsA.effectiveProfile.defaultAccess).isEqualTo(AppAccessState.Blocked)
        assertThat(wsA.effectiveProfile.appRules[socialComponent]).isEqualTo(AppAccessState.Direct)
        assertThat(wsA.effectiveProfile.appRules[utilityComponent]).isEqualTo(AppAccessState.Direct)
        assertThat(wsA.blockedComponents).containsExactly(workComponent)

        // Case B: Priority 0 = BLOCK_ALL (allows social), Priority 1 = ALLOW_ALL (allows utility)
        // Priority 0's BLOCK_ALL stops cascading, so utility is BLOCKED (Priority 1 cannot override Priority 0)
        val p0BlockAll = p0Fallthrough.copy(defaultRule = com.garan.drytoast.core.model.ProfileDefaultRule.BLOCK_ALL)
        val p1AllowAll = p1BlockAll.copy(defaultRule = com.garan.drytoast.core.model.ProfileDefaultRule.ALLOW_ALL)
        val wsB = engine.resolveWorkingSet(
            baseProfile = BaseProfileSettings(),
            customProfiles = listOf(p0BlockAll, p1AllowAll),
            currentDay = DayOfWeek.MONDAY,
            currentTime = TimeOfDay(12, 0),
            defaultDialerPackage = dialerComponent.packageName,
            additionalComponents = listOf(workComponent),
        )
        assertThat(wsB.effectiveProfile.defaultAccess).isEqualTo(AppAccessState.Blocked)
        assertThat(wsB.effectiveProfile.appRules[socialComponent]).isEqualTo(AppAccessState.Direct)
        assertThat(wsB.blockedComponents).containsExactly(utilityComponent, workComponent)

        // Case C: Break-Glass active overrides even Priority 0 BLOCK_ALL
        val wsBreakGlass = engine.resolveWorkingSet(
            baseProfile = BaseProfileSettings(),
            customProfiles = listOf(p0BlockAll),
            currentDay = DayOfWeek.MONDAY,
            currentTime = TimeOfDay(12, 0),
            defaultDialerPackage = dialerComponent.packageName,
            additionalComponents = listOf(workComponent),
            isBreakGlassActive = true,
        )
        assertThat(wsBreakGlass.effectiveProfile.defaultAccess).isEqualTo(AppAccessState.Direct)
        assertThat(wsBreakGlass.blockedComponents).isEmpty()
    }

    @Test
    fun `resolveAppAccess when Break-Glass active overrides Blocked, Guarded, BLOCK_ALL, and GUARD_ALL to Direct`() {
        val schedule = ProfileTrigger.Schedule(
            ScheduleTrigger(
                days = setOf(DayOfWeek.MONDAY),
                startTime = TimeOfDay(8, 0),
                endTime = TimeOfDay(20, 0),
            ),
        )
        val base = BaseProfileSettings(
            defaultFriction = FrictionChoice.RANDOM,
            appAssignments = mapOf(
                socialComponent to AppAssignment.Blocked,
                utilityComponent to AppAssignment.Guarded(FrictionChoice.DRAG_SORT),
            ),
        )
        val strictBlockAll = CustomProfile(
            id = "lockdown",
            name = "Lockdown",
            priority = 0,
            enabled = true,
            trigger = schedule,
            appAssignments = mapOf(
                workComponent to AppAssignment.Blocked,
            ),
            defaultRule = com.garan.drytoast.core.model.ProfileDefaultRule.BLOCK_ALL,
        )
        val strictGuardAll = CustomProfile(
            id = "guard-all",
            name = "Guard All",
            priority = 0,
            enabled = true,
            trigger = schedule,
            defaultRule = com.garan.drytoast.core.model.ProfileDefaultRule.GUARD_ALL,
            frictionOverride = FrictionChoice.CARET_TRACING,
        )

        // Active Break-Glass overrides Base Blocked, Base Guarded, Custom explicit Blocked, BLOCK_ALL, and GUARD_ALL
        for (target in listOf(socialComponent, utilityComponent, workComponent, dialerComponent)) {
            assertThat(
                engine.resolveAppAccess(
                    component = target,
                    baseProfile = base,
                    customProfiles = listOf(strictBlockAll),
                    currentDay = DayOfWeek.MONDAY,
                    currentTime = TimeOfDay(12, 0),
                    isDefaultDialer = (target == dialerComponent),
                    isBreakGlassActive = true,
                ),
            ).isEqualTo(AppAccessState.Direct)

            assertThat(
                engine.resolveAppAccess(
                    component = target,
                    baseProfile = base,
                    customProfiles = listOf(strictGuardAll),
                    currentDay = DayOfWeek.MONDAY,
                    currentTime = TimeOfDay(12, 0),
                    isDefaultDialer = (target == dialerComponent),
                    isBreakGlassActive = true,
                ),
            ).isEqualTo(AppAccessState.Direct)
        }

        // Inactive Break-Glass (default false) enforces underlying rules while preserving Universal Dialer Invariant
        assertThat(
            engine.resolveAppAccess(
                component = socialComponent,
                baseProfile = base,
                customProfiles = emptyList(),
                currentDay = DayOfWeek.MONDAY,
                currentTime = TimeOfDay(12, 0),
                isDefaultDialer = false,
                isBreakGlassActive = false,
            ),
        ).isEqualTo(AppAccessState.Blocked)

        assertThat(
            engine.resolveAppAccess(
                component = utilityComponent,
                baseProfile = base,
                customProfiles = emptyList(),
                currentDay = DayOfWeek.MONDAY,
                currentTime = TimeOfDay(12, 0),
                isDefaultDialer = false,
            ),
        ).isEqualTo(AppAccessState.Guarded(FrictionPolicy.DragSort()))

        assertThat(
            engine.resolveAppAccess(
                component = workComponent,
                baseProfile = base,
                customProfiles = listOf(strictBlockAll),
                currentDay = DayOfWeek.MONDAY,
                currentTime = TimeOfDay(12, 0),
                isDefaultDialer = false,
            ),
        ).isEqualTo(AppAccessState.Blocked)

        assertThat(
            engine.resolveAppAccess(
                component = dialerComponent,
                baseProfile = base,
                customProfiles = listOf(strictBlockAll),
                currentDay = DayOfWeek.MONDAY,
                currentTime = TimeOfDay(12, 0),
                isDefaultDialer = true,
                isBreakGlassActive = false,
            ),
        ).isEqualTo(AppAccessState.Direct)
    }

    @Test
    fun `work profile userSerial isolation prevents personal package assignments from bleeding across profiles`() {
        val personalSlackMain = ComponentKey("com.Slack", "com.Slack.MainActivity", userSerial = 0L)
        val personalSlackShare = ComponentKey("com.Slack", "com.Slack.ShareActivity", userSerial = 0L)
        val workSlackMain = ComponentKey("com.Slack", "com.Slack.MainActivity", userSerial = 10L)
        val workSlackShare = ComponentKey("com.Slack", "com.Slack.ShareActivity", userSerial = 10L)

        val base = BaseProfileSettings(
            appAssignments = mapOf(
                personalSlackMain to AppAssignment.Blocked,
            ),
        )
        // Same-user sibling activity falls back to package rule; Work Profile (#10) stays Direct!
        assertThat(base.resolveAccess(personalSlackShare, isDefaultDialer = false))
            .isEqualTo(AppAccessState.Blocked)
        assertThat(base.resolveAccess(workSlackMain, isDefaultDialer = false))
            .isEqualTo(AppAccessState.Direct)
        assertThat(base.resolveAccess(workSlackShare, isDefaultDialer = false))
            .isEqualTo(AppAccessState.Direct)

        val focusProfile = CustomProfile(
            id = "focus",
            name = "Focus",
            priority = 0,
            enabled = true,
            trigger = ProfileTrigger.Schedule(
                ScheduleTrigger(
                    days = setOf(DayOfWeek.MONDAY),
                    startTime = TimeOfDay(9, 0),
                    endTime = TimeOfDay(17, 0),
                ),
            ),
            appAssignments = mapOf(
                workSlackMain to AppAssignment.Blocked,
            ),
        )
        val baseWithoutBlocks = BaseProfileSettings()
        val ws = engine.resolveWorkingSet(
            baseProfile = baseWithoutBlocks,
            customProfiles = listOf(focusProfile),
            currentDay = DayOfWeek.MONDAY,
            currentTime = TimeOfDay(12, 0),
            defaultDialerPackage = dialerComponent.packageName,
            additionalComponents = listOf(personalSlackMain, personalSlackShare, workSlackShare),
        )

        // Work Slack (#10) main + sibling activity are Blocked; Personal Slack (#0) stays Direct!
        assertThat(ws.effectiveProfile.resolveAccess(workSlackMain, isDefaultDialer = false))
            .isEqualTo(AppAccessState.Blocked)
        assertThat(ws.effectiveProfile.resolveAccess(workSlackShare, isDefaultDialer = false))
            .isEqualTo(AppAccessState.Blocked)
        assertThat(ws.effectiveProfile.resolveAccess(personalSlackMain, isDefaultDialer = false))
            .isEqualTo(AppAccessState.Direct)
        assertThat(ws.effectiveProfile.resolveAccess(personalSlackShare, isDefaultDialer = false))
            .isEqualTo(AppAccessState.Direct)
    }

    @Test
    fun uninstalledTombstoneRules_doNotInterfere_andImmediatelyEnforceOnReinstallEvenIfActivityRenamed() {
        val instagramOld = ComponentKey("com.instagram.android", "com.instagram.android.OldSplashActivity", 0L)
        val instagramNew = ComponentKey("com.instagram.android", "com.instagram.android.NewMainActivity", 0L)
        val instagramWork = ComponentKey("com.instagram.android", "com.instagram.android.NewMainActivity", 10L)
        val tiktokOld = ComponentKey("com.zhiliaoapp.musically", "com.ss.android.ugc.aweme.SplashActivity", 0L)
        val tiktokNew = ComponentKey("com.zhiliaoapp.musically", "com.ss.android.ugc.aweme.MainActivity", 0L)
        val installedClock = ComponentKey("com.android.deskclock", "com.android.deskclock.DeskClock", 0L)

        val baseProfile = BaseProfileSettings(
            appAssignments = mapOf(
                instagramOld to AppAssignment.Blocked,
            ),
        )
        val singleAppFocusProfile = CustomProfile(
            id = "focus-tiktok",
            name = "Focus",
            priority = 0,
            enabled = true,
            defaultRule = com.garan.drytoast.core.model.ProfileDefaultRule.FALLTHROUGH,
            trigger = ProfileTrigger.Schedule(
                ScheduleTrigger(
                    days = setOf(DayOfWeek.MONDAY),
                    startTime = TimeOfDay(9, 0),
                    endTime = TimeOfDay(17, 0),
                ),
            ),
            appAssignments = mapOf(
                tiktokOld to AppAssignment.Guarded(FrictionChoice.DRAG_SORT),
            ),
        )

        // 1. While Instagram & TikTok are uninstalled, working set resolves cleanly without crashing
        val wsWhileUninstalled = engine.resolveWorkingSet(
            baseProfile = baseProfile,
            customProfiles = listOf(singleAppFocusProfile),
            currentDay = DayOfWeek.MONDAY,
            currentTime = TimeOfDay(12, 0),
            defaultDialerPackage = dialerComponent.packageName,
            additionalComponents = listOf(installedClock),
        )
        assertThat(wsWhileUninstalled.activeProfiles).containsExactly(singleAppFocusProfile)
        assertThat(wsWhileUninstalled.effectiveProfile.resolveAccess(installedClock, isDefaultDialer = false))
            .isEqualTo(AppAccessState.Direct)

        // 2. Upon reinstall — even with renamed launcher Activity classes — Blocked and Guarded rules enforce immediately!
        val wsAfterReinstall = engine.resolveWorkingSet(
            baseProfile = baseProfile,
            customProfiles = listOf(singleAppFocusProfile),
            currentDay = DayOfWeek.MONDAY,
            currentTime = TimeOfDay(12, 0),
            defaultDialerPackage = dialerComponent.packageName,
            additionalComponents = listOf(installedClock, instagramNew, instagramWork, tiktokNew),
        )
        assertThat(wsAfterReinstall.effectiveProfile.resolveAccess(instagramNew, isDefaultDialer = false))
            .isEqualTo(AppAccessState.Blocked)
        assertThat(wsAfterReinstall.blockedComponents).contains(instagramNew)
        assertThat(wsAfterReinstall.effectiveProfile.resolveAccess(tiktokNew, isDefaultDialer = false))
            .isInstanceOf(AppAccessState.Guarded::class.java)
        assertThat(wsAfterReinstall.guardedComponents).contains(tiktokNew)

        // Work profile (#10) remains isolated from personal profile (#0) tombstone rule
        assertThat(wsAfterReinstall.effectiveProfile.resolveAccess(instagramWork, isDefaultDialer = false))
            .isEqualTo(AppAccessState.Direct)
    }

    @Test
    fun allDayScheduleBlockAllProfile_enforcesThrough2359WithoutNightlyHoleAndReleasesAtNextDayMidnight() {
        val browser = ComponentKey("com.browser.app", "Main")
        val baseProfile = BaseProfileSettings(
            appAssignments = mapOf(browser to AppAssignment.Standard),
        )
        val sundaySabbatical = SavedTrigger(
            id = "trig-sunday-all-day",
            name = "Sunday All Day",
            trigger = ProfileTrigger.Schedule(
                ScheduleTrigger(
                    days = setOf(DayOfWeek.SUNDAY),
                    startTime = TimeOfDay(0, 0),
                    endTime = TimeOfDay(0, 0),
                ),
            ),
        )
        val sabbaticalProfile = CustomProfile(
            id = "sabbatical",
            name = "Sunday Sabbatical",
            priority = 0,
            enabled = true,
            defaultRule = com.garan.drytoast.core.model.ProfileDefaultRule.BLOCK_ALL,
            trigger = null,
            activationRules = listOf(com.garan.drytoast.core.model.TriggerRule(listOf("trig-sunday-all-day"))),
        )

        for (sundaySpot in listOf(TimeOfDay(0, 0), TimeOfDay(12, 0), TimeOfDay(23, 59))) {
            val ws = engine.resolveWorkingSet(
                baseProfile = baseProfile,
                customProfiles = listOf(sabbaticalProfile),
                savedTriggers = listOf(sundaySabbatical),
                currentDay = DayOfWeek.SUNDAY,
                currentTime = sundaySpot,
                defaultDialerPackage = dialerComponent.packageName,
                additionalComponents = listOf(browser, dialerComponent),
            )
            assertThat(ws.blockedComponents).contains(browser)
            // Universal dialer safety invariant remains permanently Direct
            assertThat(ws.effectiveProfile.resolveAccess(dialerComponent, isDefaultDialer = true))
                .isEqualTo(AppAccessState.Direct)
        }

        // Monday 00:00 -> cleanly releases back to Base Profile (Direct)
        val wsMonday = engine.resolveWorkingSet(
            baseProfile = baseProfile,
            customProfiles = listOf(sabbaticalProfile),
            savedTriggers = listOf(sundaySabbatical),
            currentDay = DayOfWeek.MONDAY,
            currentTime = TimeOfDay(0, 0),
            defaultDialerPackage = dialerComponent.packageName,
            additionalComponents = listOf(browser),
        )
        assertThat(wsMonday.blockedComponents).isEmpty()
        assertThat(wsMonday.effectiveProfile.resolveAccess(browser, isDefaultDialer = false))
            .isEqualTo(AppAccessState.Direct)
    }
}
