package com.garan.drytoast.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test

class BaseProfileSettingsTest {

    private val dialerComponent = ComponentKey("com.google.android.dialer", "DialtactsActivity")
    private val clockComponent = ComponentKey("com.google.android.deskclock", "DeskClock")
    private val browserComponent = ComponentKey("com.android.chrome", "Main")
    private val socialComponent = ComponentKey("com.instagram.android", "MainActivity")

    @Test
    fun `quick actions exceeding max slots throws IllegalArgumentException`() {
        val apps = (1..8).map { InstalledApp(ComponentKey("pkg.$it", "act.$it"), "App $it") }
        assertThrows(IllegalArgumentException::class.java) {
            BaseProfileSettings(quickActions = apps)
        }
    }

    @Test
    fun `duplicate quick actions throws IllegalArgumentException`() {
        val browserApp = InstalledApp(browserComponent, "Chrome")
        assertThrows(IllegalArgumentException::class.java) {
            BaseProfileSettings(quickActions = listOf(browserApp, browserApp))
        }
    }

    @Test
    fun `quick actions allow app and distinct shortcuts from same parent while rejecting duplicates`() {
        val calendarKey = ComponentKey("com.google.android.calendar", "AllInOneActivity")
        val calendarApp = InstalledApp(calendarKey, "Calendar")
        val newEvent = AppShortcut(calendarKey, "new_event", "New event", "Calendar").toQuickActionApp()
        val newReminder = AppShortcut(calendarKey, "new_reminder", "New reminder", "Calendar").toQuickActionApp()

        val valid = BaseProfileSettings(quickActions = listOf(calendarApp, newEvent, newReminder))
        assertThat(valid.quickActions).hasSize(3)

        assertThrows(IllegalArgumentException::class.java) {
            BaseProfileSettings(quickActions = listOf(newEvent, newEvent))
        }
    }

    @Test
    fun `universal dialer invariant always resolves to Direct access`() {
        val settings = BaseProfileSettings(
            appAssignments = mapOf(
                dialerComponent to AppAssignment.Blocked,
            ),
        )

        assertThat(settings.resolveAccess(dialerComponent, isDefaultDialer = true))
            .isEqualTo(AppAccessState.Direct)
    }

    @Test
    fun `unassigned app defaults to Standard Direct access and fresh defaultFriction is CARET_TRACING`() {
        val settings = BaseProfileSettings()
        assertThat(settings.defaultFriction).isEqualTo(FrictionChoice.CARET_TRACING)
        assertThat(settings.resolveAccess(clockComponent, isDefaultDialer = false))
            .isEqualTo(AppAccessState.Direct)
    }

    @Test
    fun `blocked assignment resolves to Blocked`() {
        val settings = BaseProfileSettings(
            appAssignments = mapOf(socialComponent to AppAssignment.Blocked),
        )
        assertThat(settings.resolveAccess(socialComponent, isDefaultDialer = false))
            .isEqualTo(AppAccessState.Blocked)
    }

    @Test
    fun `guarded assignment without override uses default friction`() {
        val settings = BaseProfileSettings(
            defaultFriction = FrictionChoice.DRAG_SORT,
            appAssignments = mapOf(browserComponent to AppAssignment.Guarded(frictionOverride = null)),
        )
        assertThat(settings.resolveAccess(browserComponent, isDefaultDialer = false))
            .isEqualTo(AppAccessState.Guarded(FrictionPolicy.DragSort(pairCount = 6)))
    }

    @Test
    fun `guarded assignment with override takes precedence over default friction`() {
        val settings = BaseProfileSettings(
            defaultFriction = FrictionChoice.DRAG_SORT,
            appAssignments = mapOf(
                browserComponent to AppAssignment.Guarded(frictionOverride = FrictionChoice.CARET_TRACING),
            ),
        )
        assertThat(settings.resolveAccess(browserComponent, isDefaultDialer = false))
            .isEqualTo(
                AppAccessState.Guarded(FrictionPolicy.TimedDelay(seconds = FrictionChoice.CARET_DEFAULT_SECONDS)),
            )
    }

    @Test
    fun `package-level assignment matches component when activity differs`() {
        val pkgKey = ComponentKey("com.android.chrome", "*")
        val settings = BaseProfileSettings(
            appAssignments = mapOf(pkgKey to AppAssignment.Blocked),
        )
        assertThat(settings.resolveAccess(browserComponent, isDefaultDialer = false))
            .isEqualTo(AppAccessState.Blocked)
    }

    @Test
    fun `withQuickActionMoved reorders apps and shortcuts by quickActionKey and clamps bounds`() {
        val calendarKey = ComponentKey("com.google.android.calendar", "AllInOneActivity")
        val calendarApp = InstalledApp(calendarKey, "Calendar")
        val newEvent = AppShortcut(calendarKey, "new_event", "New event", "Calendar").toQuickActionApp()
        val clockApp = InstalledApp(clockComponent, "Clock")
        val initial = BaseProfileSettings(quickActions = listOf(calendarApp, newEvent, clockApp))

        // Boundary moves and unknown keys are exact no-ops
        assertThat(initial.withQuickActionMoved(calendarApp.quickActionKey, offset = -1))
            .isSameInstanceAs(initial)
        assertThat(initial.withQuickActionMoved(clockApp.quickActionKey, offset = 1))
            .isSameInstanceAs(initial)
        assertThat(initial.withQuickActionMoved("missing::key", offset = 1))
            .isSameInstanceAs(initial)
        assertThat(initial.withQuickActionMoved(newEvent.quickActionKey, offset = 0))
            .isSameInstanceAs(initial)

        // Move shortcut (sharing ComponentKey with parent Calendar app) up to slot 01
        val movedShortcutUp = initial.withQuickActionMoved(newEvent.quickActionKey, offset = -1)
        assertThat(movedShortcutUp.quickActions)
            .containsExactly(newEvent, calendarApp, clockApp)
            .inOrder()

        // Move Clock from bottom to top via multi-step offset (-10 clamps to index 0)
        val movedClockToTop = movedShortcutUp.withQuickActionMoved(clockApp.quickActionKey, offset = -10)
        assertThat(movedClockToTop.quickActions)
            .containsExactly(clockApp, newEvent, calendarApp)
            .inOrder()
    }
}
