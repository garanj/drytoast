package com.garan.drytoast.data.packageindex

import android.content.ComponentName
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import androidx.test.core.app.ApplicationProvider
import com.garan.drytoast.core.model.AppShortcut
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.InstalledApp
import com.garan.drytoast.core.port.PackageChangeEvent
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowLauncherApps
import org.robolectric.shadows.ShadowUserManager
import org.robolectric.util.ReflectionHelpers

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AndroidPackageIndexSourceTest {

    private lateinit var context: Context
    private lateinit var launcherApps: LauncherApps
    private lateinit var userManager: UserManager
    private lateinit var shadowLauncherApps: ShadowLauncherApps
    private lateinit var shadowUserManager: ShadowUserManager
    private val testDispatcher = StandardTestDispatcher()
    private lateinit var packageIndexSource: AndroidPackageIndexSource

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        launcherApps = context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as LauncherApps
        userManager = context.getSystemService(Context.USER_SERVICE) as UserManager
        shadowLauncherApps = Shadows.shadowOf(launcherApps)
        shadowUserManager = Shadows.shadowOf(userManager)

        packageIndexSource = AndroidPackageIndexSource(
            launcherApps = launcherApps,
            userManager = userManager,
            ioDispatcher = testDispatcher,
        )
    }

    private fun createLauncherActivityInfo(
        component: ComponentName,
        labelStr: String,
        userHandle: UserHandle,
    ): LauncherActivityInfo {
        val info = Shadow.newInstanceOf(LauncherActivityInfo::class.java)
        val activityInfo = ActivityInfo().apply {
            packageName = component.packageName
            name = component.className
            applicationInfo = ApplicationInfo().apply {
                packageName = component.packageName
                nonLocalizedLabel = labelStr
            }
            nonLocalizedLabel = labelStr
        }
        val internal = ReflectionHelpers.callConstructor(
            Class.forName("android.content.pm.LauncherActivityInfoInternal"),
            ReflectionHelpers.ClassParameter(ActivityInfo::class.java, activityInfo),
            ReflectionHelpers.ClassParameter(
                Class.forName("android.content.pm.IncrementalStatesInfo"),
                null,
            ),
            ReflectionHelpers.ClassParameter(UserHandle::class.java, userHandle),
        )
        ReflectionHelpers.setField(internal, "mComponentName", component)
        ReflectionHelpers.setField(info, "mInternal", internal)
        ReflectionHelpers.setField(info, "mPm", context.packageManager)
        return info
    }

    @Suppress("DEPRECATION")
    private fun registerUserProfile(userHandle: UserHandle, serialNumber: Long) {
        shadowUserManager.addUserProfile(userHandle)
        shadowUserManager.setSerialNumberForUser(userHandle, serialNumber)
    }

    @Test
    fun `getInstalledApps returns apps across personal and work profiles`() = runTest(testDispatcher) {
        val personalUser = Process.myUserHandle()
        val workUser = UserHandle.getUserHandleForUid(100000)
        registerUserProfile(personalUser, 0L)
        registerUserProfile(workUser, 10L)

        val personalClock = createLauncherActivityInfo(
            ComponentName("com.example.clock", "com.example.clock.ClockActivity"),
            "Clock",
            personalUser,
        )
        val workSlack = createLauncherActivityInfo(
            ComponentName("com.slack", "com.slack.SlackActivity"),
            "Slack (Work)",
            workUser,
        )

        shadowLauncherApps.addActivity(personalUser, personalClock)
        shadowLauncherApps.addActivity(workUser, workSlack)

        val apps = packageIndexSource.getInstalledApps()
        assertThat(apps).containsExactly(
            InstalledApp(
                component = ComponentKey("com.example.clock", "com.example.clock.ClockActivity", userSerial = 0L),
                label = "Clock",
            ),
            InstalledApp(
                component = ComponentKey("com.slack", "com.slack.SlackActivity", userSerial = 10L),
                label = "Slack (Work)",
            ),
        )

        val components = packageIndexSource.getInstalledComponents()
        assertThat(components).containsExactly(
            ComponentKey("com.example.clock", "com.example.clock.ClockActivity", userSerial = 0L),
            ComponentKey("com.slack", "com.slack.SlackActivity", userSerial = 10L),
        )
    }

    @Test
    fun `callback onPackageAdded and onPackageRemoved emit correct domain events`() = runTest(testDispatcher) {
        val user = Process.myUserHandle()
        registerUserProfile(user, 0L)

        val clockComponent = ComponentName("com.example.clock", "com.example.clock.ClockActivity")
        val clockInfo = createLauncherActivityInfo(clockComponent, "Clock", user)
        shadowLauncherApps.addActivity(user, clockInfo)

        val events = mutableListOf<PackageChangeEvent>()
        val callback = packageIndexSource.createLauncherCallback { events.add(it) }

        // Test onPackageAdded
        callback.onPackageAdded("com.example.clock", user)
        assertThat(events).hasSize(1)
        val addedEvent = events[0] as PackageChangeEvent.Added
        assertThat(addedEvent.app).isEqualTo(
            InstalledApp(
                component = ComponentKey("com.example.clock", "com.example.clock.ClockActivity", userSerial = 0L),
                label = "Clock",
            ),
        )

        // Test onPackageChanged with new activity added to package
        val alarmComponent = ComponentName("com.example.clock", "com.example.clock.AlarmActivity")
        val alarmInfo = createLauncherActivityInfo(alarmComponent, "Alarms", user)
        shadowLauncherApps.addActivity(user, alarmInfo)
        callback.onPackageChanged("com.example.clock", user)
        assertThat(events).hasSize(3)
        assertThat(events[1]).isInstanceOf(PackageChangeEvent.Changed::class.java)
        assertThat(events[2]).isInstanceOf(PackageChangeEvent.Changed::class.java)

        // Test onPackageRemoved
        callback.onPackageRemoved("com.example.clock", user)
        assertThat(events).hasSize(5)
        val removed1 = events[3] as PackageChangeEvent.Removed
        val removed2 = events[4] as PackageChangeEvent.Removed
        assertThat(setOf(removed1.component, removed2.component)).containsExactly(
            ComponentKey("com.example.clock", "com.example.clock.ClockActivity", userSerial = 0L),
            ComponentKey("com.example.clock", "com.example.clock.AlarmActivity", userSerial = 0L),
        )
        // Test onPackagesAvailable and onPackagesUnavailable
        callback.onPackagesAvailable(arrayOf("com.example.clock"), user, false)
        // 2 activities re-added
        assertThat(events).hasSize(7)

        // When replacing = true (in-place app update), onPackagesUnavailable must NOT emit Removed events
        callback.onPackagesUnavailable(arrayOf("com.example.clock"), user, true)
        assertThat(events).hasSize(7)

        // And onPackagesAvailable(replacing = true) emits Changed events
        callback.onPackagesAvailable(arrayOf("com.example.clock"), user, true)
        assertThat(events).hasSize(9)
        assertThat(events[7]).isInstanceOf(PackageChangeEvent.Changed::class.java)
        assertThat(events[8]).isInstanceOf(PackageChangeEvent.Changed::class.java)

        callback.onPackagesUnavailable(arrayOf("com.example.clock"), user, false)
        // 2 activities removed
        assertThat(events).hasSize(11)
    }

    @Test
    fun `observePackageChanges emits events in real-time when callback is registered`() = runTest(testDispatcher) {
        val user = Process.myUserHandle()
        registerUserProfile(user, 0L)

        val clockComponent = ComponentName("com.example.clock", "com.example.clock.ClockActivity")
        val clockInfo = createLauncherActivityInfo(clockComponent, "Clock", user)
        shadowLauncherApps.addActivity(user, clockInfo)

        val collected = mutableListOf<PackageChangeEvent>()
        val job = launch(testDispatcher) {
            packageIndexSource.observePackageChanges().collect {
                collected.add(it)
            }
        }
        testScheduler.advanceUntilIdle()

        shadowLauncherApps.notifyPackageAdded("com.example.clock")
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        testScheduler.advanceUntilIdle()

        assertThat(collected).isNotEmpty()
        assertThat(
            (collected.first() as PackageChangeEvent.Added).app.component.packageName,
        ).isEqualTo("com.example.clock")

        job.cancel()
    }

    @Test
    fun `observePackageChanges unregisters callback upon flow cancellation`() = runTest(testDispatcher) {
        val user = Process.myUserHandle()
        registerUserProfile(user, 0L)

        val clockComponent = ComponentName("com.example.clock", "com.example.clock.ClockActivity")
        val clockInfo = createLauncherActivityInfo(clockComponent, "Clock", user)
        shadowLauncherApps.addActivity(user, clockInfo)

        val emittedEvents = mutableListOf<PackageChangeEvent>()
        val job = launch(testDispatcher) {
            packageIndexSource.observePackageChanges().collect {
                emittedEvents.add(it)
            }
        }

        testScheduler.advanceUntilIdle()
        val callbacksWhileActive = ReflectionHelpers.getField<List<*>>(shadowLauncherApps, "callbacks")
        assertThat(callbacksWhileActive).hasSize(1)

        shadowLauncherApps.notifyPackageAdded("com.example.clock")
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        testScheduler.advanceUntilIdle()
        assertThat(emittedEvents).hasSize(1)

        // Cancel collection -> awaitClose must unregister callback from LauncherApps
        job.cancel()
        testScheduler.advanceUntilIdle()

        val callbacksAfterCancel = ReflectionHelpers.getField<List<*>>(shadowLauncherApps, "callbacks")
        assertThat(callbacksAfterCancel).isEmpty()

        // Subsequent OS package notifications must NOT emit into cancelled collector
        val postCancelComponent = ComponentName("com.example.camera", "com.example.camera.CameraActivity")
        val postCancelInfo = createLauncherActivityInfo(postCancelComponent, "Camera", user)
        shadowLauncherApps.addActivity(user, postCancelInfo)
        shadowLauncherApps.notifyPackageAdded("com.example.camera")
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        testScheduler.advanceUntilIdle()

        assertThat(emittedEvents).hasSize(1)
    }

    @Test
    fun `getInstalledApps and callbacks exclude Dry Toast self package`() = runTest(testDispatcher) {
        val user = Process.myUserHandle()
        registerUserProfile(user, 0L)

        val selfActivity = createLauncherActivityInfo(
            ComponentName("com.garan.drytoast", "com.garan.drytoast.MainActivity"),
            "Dry Toast",
            user,
        )
        val cameraActivity = createLauncherActivityInfo(
            ComponentName("com.android.camera", "com.android.camera.CameraActivity"),
            "Camera",
            user,
        )
        shadowLauncherApps.addActivity(user, selfActivity)
        shadowLauncherApps.addActivity(user, cameraActivity)

        val apps = packageIndexSource.getInstalledApps()
        assertThat(apps).hasSize(1)
        assertThat(apps.first().component.packageName).isEqualTo("com.android.camera")

        val events = mutableListOf<PackageChangeEvent>()
        val callback = packageIndexSource.createLauncherCallback { events.add(it) }
        callback.onPackageAdded("com.garan.drytoast", user)
        callback.onPackageChanged("com.garan.drytoast", user)
        assertThat(events).isEmpty()
    }

    @Test
    fun `onPackageAdded for headless package never blocks caller thread`() = runTest(testDispatcher) {
        val user = Process.myUserHandle()
        registerUserProfile(user, 0L)

        val events = mutableListOf<PackageChangeEvent>()
        val callback = packageIndexSource.createLauncherCallback { events.add(it) }

        val startNanos = System.nanoTime()
        callback.onPackageAdded("com.example.headless.service", user)
        val elapsedMs = (System.nanoTime() - startNanos) / 1_000_000

        // Must return immediately (< 50ms), never blocking the main thread with Thread.sleep(200) * 5
        assertThat(elapsedMs).isLessThan(50L)
        assertThat(events).isEmpty()
    }

    @Test
    fun `observePackageChanges retries delayed package parsing asynchronously without blocking main thread`() =
        runTest(testDispatcher) {
            val user = Process.myUserHandle()
            registerUserProfile(user, 0L)

            val collected = mutableListOf<PackageChangeEvent>()
            val job = launch(testDispatcher) {
                packageIndexSource.observePackageChanges().collect {
                    collected.add(it)
                }
            }
            testScheduler.advanceUntilIdle()

            // Notify package added BEFORE activity is registered in PackageManager/LauncherApps
            val startNanos = System.nanoTime()
            shadowLauncherApps.notifyPackageAdded("com.example.delayed")
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            val mainThreadElapsedMs = (System.nanoTime() - startNanos) / 1_000_000
            assertThat(mainThreadElapsedMs).isLessThan(50L)

            // Register activity 150ms later in virtual time
            testScheduler.advanceTimeBy(150)
            val delayedInfo = createLauncherActivityInfo(
                ComponentName("com.example.delayed", "com.example.delayed.MainActivity"),
                "Delayed App",
                user,
            )
            shadowLauncherApps.addActivity(user, delayedInfo)

            testScheduler.advanceUntilIdle()
            assertThat(collected).hasSize(1)
            val added = collected.first() as PackageChangeEvent.Added
            assertThat(added.app.label).isEqualTo("Delayed App")

            job.cancel()
        }

    @Test
    fun `getInstalledComponents enumerates personal and work components without reading LauncherActivityInfo label`() =
        runTest(testDispatcher) {
            val personalUser = Process.myUserHandle()
            val workUser = UserHandle.getUserHandleForUid(100000)
            registerUserProfile(personalUser, 0L)
            registerUserProfile(workUser, 10L)

            fun createLabelForbiddenActivityInfo(
                component: ComponentName,
                userHandle: UserHandle,
            ): LauncherActivityInfo {
                val info = Shadow.newInstanceOf(LauncherActivityInfo::class.java)
                val activityInfo = object : ActivityInfo() {
                    override fun loadLabel(pm: PackageManager): CharSequence = throw AssertionError(
                        "getInstalledComponents() must NEVER resolve LauncherActivityInfo.getLabel()!",
                    )
                }.apply {
                    packageName = component.packageName
                    name = component.className
                    applicationInfo = ApplicationInfo().apply {
                        packageName = component.packageName
                    }
                }
                val internal = ReflectionHelpers.callConstructor(
                    Class.forName("android.content.pm.LauncherActivityInfoInternal"),
                    ReflectionHelpers.ClassParameter(ActivityInfo::class.java, activityInfo),
                    ReflectionHelpers.ClassParameter(
                        Class.forName("android.content.pm.IncrementalStatesInfo"),
                        null,
                    ),
                    ReflectionHelpers.ClassParameter(UserHandle::class.java, userHandle),
                )
                ReflectionHelpers.setField(internal, "mComponentName", component)
                ReflectionHelpers.setField(info, "mInternal", internal)
                ReflectionHelpers.setField(info, "mPm", context.packageManager)
                return info
            }

            shadowLauncherApps.addActivity(
                personalUser,
                createLabelForbiddenActivityInfo(
                    ComponentName("com.garan.drytoast", "com.garan.drytoast.MainActivity"),
                    personalUser,
                ),
            )
            shadowLauncherApps.addActivity(
                personalUser,
                createLabelForbiddenActivityInfo(
                    ComponentName("com.example.camera", "com.example.camera.CameraActivity"),
                    personalUser,
                ),
            )
            shadowLauncherApps.addActivity(
                workUser,
                createLabelForbiddenActivityInfo(
                    ComponentName("com.slack", "com.slack.SlackActivity"),
                    workUser,
                ),
            )

            val components = packageIndexSource.getInstalledComponents()
            assertThat(components).containsExactly(
                ComponentKey("com.example.camera", "com.example.camera.CameraActivity", userSerial = 0L),
                ComponentKey("com.slack", "com.slack.SlackActivity", userSerial = 10L),
            )
        }

    @Test
    fun `observePackageChanges offloads callback label resolution onto ioDispatcher off main thread`() =
        runTest(testDispatcher) {
            val user = Process.myUserHandle()
            registerUserProfile(user, 0L)

            val mainLooper = android.os.Looper.getMainLooper()
            var labelResolutionCount = 0

            val info = Shadow.newInstanceOf(LauncherActivityInfo::class.java)
            val component = ComponentName("com.example.heavy", "com.example.heavy.MainActivity")
            val activityInfo = object : ActivityInfo() {
                override fun loadLabel(pm: PackageManager): CharSequence {
                    labelResolutionCount++
                    return "Heavy App"
                }
            }.apply {
                packageName = component.packageName
                name = component.className
                applicationInfo = ApplicationInfo().apply {
                    packageName = component.packageName
                }
            }
            val internal = ReflectionHelpers.callConstructor(
                Class.forName("android.content.pm.LauncherActivityInfoInternal"),
                ReflectionHelpers.ClassParameter(ActivityInfo::class.java, activityInfo),
                ReflectionHelpers.ClassParameter(
                    Class.forName("android.content.pm.IncrementalStatesInfo"),
                    null,
                ),
                ReflectionHelpers.ClassParameter(UserHandle::class.java, user),
            )
            ReflectionHelpers.setField(internal, "mComponentName", component)
            ReflectionHelpers.setField(info, "mInternal", internal)
            ReflectionHelpers.setField(info, "mPm", context.packageManager)
            shadowLauncherApps.addActivity(user, info)

            val collected = mutableListOf<PackageChangeEvent>()
            val job = launch(testDispatcher) {
                packageIndexSource.observePackageChanges().collect {
                    collected.add(it)
                }
            }
            testScheduler.advanceUntilIdle()

            // Deliver callback on main looper without advancing ioDispatcher (testDispatcher):
            // Main thread must NOT perform label/IPC resolution synchronously!
            shadowLauncherApps.notifyPackageAdded("com.example.heavy")
            Shadows.shadowOf(mainLooper).idle()
            assertThat(labelResolutionCount).isEqualTo(0)
            assertThat(collected).isEmpty()

            // Advancing ioDispatcher executes the offloaded IPC & emits the Added event
            testScheduler.advanceUntilIdle()
            assertThat(labelResolutionCount).isGreaterThan(0)
            assertThat(collected).hasSize(1)

            job.cancel()
        }

    private fun buildTestShortcut(
        pkg: String,
        id: String,
        shortLabel: String?,
        activity: ComponentName? = null,
        rank: Int = 0,
        enabled: Boolean = true,
    ): ShortcutInfo {
        val info = Shadow.newInstanceOf(ShortcutInfo::class.java)
        ReflectionHelpers.setField(info, "mPackageName", pkg)
        ReflectionHelpers.setField(info, "mId", id)
        ReflectionHelpers.setField(info, "mTitle", shortLabel)
        ReflectionHelpers.setField(info, "mActivity", activity)
        ReflectionHelpers.setField(info, "mRank", rank)
        val flags = if (enabled) {
            ShortcutInfo::class.java.getDeclaredField("FLAG_MANIFEST").apply { isAccessible = true }.getInt(null)
        } else {
            ShortcutInfo::class.java.getDeclaredField("FLAG_DISABLED").apply { isAccessible = true }.getInt(null)
        }
        ReflectionHelpers.setField(info, "mFlags", flags)
        return info
    }

    @Test
    fun `getStaticShortcuts returns empty list when launcher lacks shortcut host permission`() =
        runTest(testDispatcher) {
            val sourceWithoutPerm = AndroidPackageIndexSource(
                launcherApps = launcherApps,
                userManager = userManager,
                ioDispatcher = testDispatcher,
                shortcutHostBridge = object : ShortcutHostBridge {
                    override fun hasShortcutHostPermission(): Boolean = false
                    override fun queryShortcuts(queryFlags: Int, user: UserHandle): List<ShortcutInfo> {
                        error("queryShortcuts must not be invoked without shortcut host permission")
                    }
                },
            )

            assertThat(sourceWithoutPerm.getStaticShortcuts()).isEmpty()
        }

    @Test
    fun `getStaticShortcuts queries FLAG_MATCH_MANIFEST filters invalid entries and tolerates locked profile`() =
        runTest(testDispatcher) {
            val personalUser = Process.myUserHandle()
            val workUser = UserHandle.getUserHandleForUid(100000)
            val lockedWorkUser = UserHandle.getUserHandleForUid(200000)
            registerUserProfile(personalUser, 0L)
            registerUserProfile(workUser, 10L)
            registerUserProfile(lockedWorkUser, 20L)

            val calendarActivity = ComponentName("com.example.calendar", "com.example.calendar.MainActivity")
            val slackWorkActivity = ComponentName("com.slack", "com.slack.SlackActivity")
            val lockedActivity = ComponentName("com.corp.mail", "com.corp.mail.MainActivity")
            shadowLauncherApps.addActivity(
                personalUser,
                createLauncherActivityInfo(calendarActivity, "Calendar", personalUser),
            )
            shadowLauncherApps.addActivity(
                workUser,
                createLauncherActivityInfo(slackWorkActivity, "Slack (Work)", workUser),
            )
            shadowLauncherApps.addActivity(
                lockedWorkUser,
                createLauncherActivityInfo(lockedActivity, "Corp Mail", lockedWorkUser),
            )

            val observedFlags = mutableListOf<Int>()
            val source = AndroidPackageIndexSource(
                launcherApps = launcherApps,
                userManager = userManager,
                ioDispatcher = testDispatcher,
                shortcutHostBridge = object : ShortcutHostBridge {
                    override fun hasShortcutHostPermission(): Boolean = true
                    override fun queryShortcuts(queryFlags: Int, user: UserHandle): List<ShortcutInfo>? {
                        observedFlags.add(queryFlags)
                        return when (user) {
                            personalUser -> listOf(
                                buildTestShortcut(
                                    pkg = "com.example.calendar",
                                    id = "new_reminder",
                                    shortLabel = "New reminder",
                                    activity = calendarActivity,
                                    rank = 2,
                                ),
                                buildTestShortcut(
                                    pkg = "com.example.calendar",
                                    id = "new_event",
                                    shortLabel = "New event",
                                    activity = calendarActivity,
                                    rank = 1,
                                ),
                                buildTestShortcut(
                                    pkg = "com.example.calendar",
                                    id = "disabled_shortcut",
                                    shortLabel = "Disabled",
                                    enabled = false,
                                ),
                                buildTestShortcut(
                                    pkg = "com.orphan.headless",
                                    id = "orphan_action",
                                    shortLabel = "Orphan",
                                ),
                                buildTestShortcut(
                                    pkg = "com.garan.drytoast",
                                    id = "self_shortcut",
                                    shortLabel = "Self",
                                ),
                            )
                            workUser -> listOf(
                                buildTestShortcut(
                                    pkg = "com.slack",
                                    id = "new_dm",
                                    shortLabel = "New message",
                                    rank = 0,
                                ),
                            )
                            lockedWorkUser -> null // Simulates quiet-mode / SecurityException caught in bridge
                            else -> emptyList()
                        }
                    }
                },
            )

            val shortcuts = source.getStaticShortcuts()

            // Strictly FLAG_MATCH_MANIFEST (never FLAG_MATCH_DYNAMIC or FLAG_MATCH_PINNED)
            assertThat(observedFlags).isNotEmpty()
            observedFlags.forEach { flags ->
                assertThat(flags).isEqualTo(LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST)
            }

            assertThat(shortcuts).containsExactly(
                AppShortcut(
                    parentComponent = ComponentKey(
                        "com.example.calendar",
                        "com.example.calendar.MainActivity",
                        userSerial = 0L,
                    ),
                    shortcutId = "new_event",
                    label = "New event",
                    parentAppLabel = "Calendar",
                ),
                AppShortcut(
                    parentComponent = ComponentKey(
                        "com.example.calendar",
                        "com.example.calendar.MainActivity",
                        userSerial = 0L,
                    ),
                    shortcutId = "new_reminder",
                    label = "New reminder",
                    parentAppLabel = "Calendar",
                ),
                AppShortcut(
                    parentComponent = ComponentKey(
                        "com.slack",
                        "com.slack.SlackActivity",
                        userSerial = 10L,
                    ),
                    shortcutId = "new_dm",
                    label = "New message",
                    parentAppLabel = "Slack (Work)",
                ),
            ).inOrder()
        }

    @Test
    fun `getStaticShortcuts skips shortcuts bound to disabled launcher activity aliases`() = runTest(testDispatcher) {
        val user = Process.myUserHandle()
        registerUserProfile(user, 0L)

        // YouTube exposes 1 enabled launcher alias while declaring ~7 disabled alternate-icon
        // <activity-alias>es that each register their own manifest shortcuts with distinct IDs.
        val activeAlias = ComponentName(
            "com.google.android.youtube",
            "com.google.android.youtube.app.honeycomb.Shell\$HomeActivity",
        )
        val disabledAlias1 = ComponentName(
            "com.google.android.youtube",
            "com.google.android.youtube.app.honeycomb.Shell\$HomeActivityAlias1",
        )
        val disabledAlias2 = ComponentName(
            "com.google.android.youtube",
            "com.google.android.youtube.app.honeycomb.Shell\$HomeActivityAlias2",
        )
        shadowLauncherApps.addActivity(
            user,
            createLauncherActivityInfo(activeAlias, "YouTube", user),
        )

        val source = AndroidPackageIndexSource(
            launcherApps = launcherApps,
            userManager = userManager,
            ioDispatcher = testDispatcher,
            shortcutHostBridge = object : ShortcutHostBridge {
                override fun hasShortcutHostPermission(): Boolean = true
                override fun queryShortcuts(queryFlags: Int, user: UserHandle): List<ShortcutInfo> = listOf(
                    buildTestShortcut(
                        pkg = "com.google.android.youtube",
                        id = "search-shortcut",
                        shortLabel = "Search",
                        activity = activeAlias,
                        rank = 0,
                    ),
                    buildTestShortcut(
                        pkg = "com.google.android.youtube",
                        id = "shorts-shortcut",
                        shortLabel = "Shorts",
                        activity = activeAlias,
                        rank = 1,
                    ),
                    buildTestShortcut(
                        pkg = "com.google.android.youtube",
                        id = "search-shortcut-alias1",
                        shortLabel = "Search",
                        activity = disabledAlias1,
                        rank = 0,
                    ),
                    buildTestShortcut(
                        pkg = "com.google.android.youtube",
                        id = "shorts-shortcut-alias1",
                        shortLabel = "Shorts",
                        activity = disabledAlias1,
                        rank = 1,
                    ),
                    buildTestShortcut(
                        pkg = "com.google.android.youtube",
                        id = "search-shortcut-alias2",
                        shortLabel = "Search",
                        activity = disabledAlias2,
                        rank = 0,
                    ),
                    // Legacy/untargeted shortcut with activity == null still falls back to primary activity
                    buildTestShortcut(
                        pkg = "com.google.android.youtube",
                        id = "subscriptions-shortcut",
                        shortLabel = "Subscriptions",
                        activity = null,
                        rank = 2,
                    ),
                )
            },
        )

        val shortcuts = source.getStaticShortcuts()

        assertThat(shortcuts.map { it.shortcutId to it.label }).containsExactly(
            "search-shortcut" to "Search",
            "shorts-shortcut" to "Shorts",
            "subscriptions-shortcut" to "Subscriptions",
        ).inOrder()
    }

    @Test
    fun `onPackageRemoved on cold boot before getInstalledApps emits package-level Removed event`() =
        runTest(testDispatcher) {
            val personalUser = Process.myUserHandle()
            val workUser = UserHandle.getUserHandleForUid(100000)
            registerUserProfile(personalUser, 0L)
            registerUserProfile(workUser, 10L)

            // Cold boot: getInstalledApps() has NEVER been called, so knownComponents is empty!
            val events = mutableListOf<PackageChangeEvent>()
            val callback = packageIndexSource.createLauncherCallback { events.add(it) }

            callback.onPackageRemoved("com.instagram.android", personalUser)
            callback.onPackageRemoved("com.slack", workUser)

            assertThat(events).containsExactly(
                PackageChangeEvent.Removed(
                    component = ComponentKey(
                        packageName = "com.instagram.android",
                        activityName = PackageChangeEvent.Removed.PACKAGE_LEVEL_ACTIVITY,
                        userSerial = 0L,
                    ),
                    isTemporaryUnavailable = false,
                ),
                PackageChangeEvent.Removed(
                    component = ComponentKey(
                        packageName = "com.slack",
                        activityName = PackageChangeEvent.Removed.PACKAGE_LEVEL_ACTIVITY,
                        userSerial = 10L,
                    ),
                    isTemporaryUnavailable = false,
                ),
            ).inOrder()
        }

    @Test
    fun `onPackagesUnavailable when replacing is false marks event as temporaryUnavailable`() =
        runTest(testDispatcher) {
            val user = Process.myUserHandle()
            registerUserProfile(user, 0L)

            val clockComponent = ComponentName("com.example.clock", "com.example.clock.ClockActivity")
            val clockInfo = createLauncherActivityInfo(clockComponent, "Clock", user)
            shadowLauncherApps.addActivity(user, clockInfo)

            val events = mutableListOf<PackageChangeEvent>()
            val callback = packageIndexSource.createLauncherCallback { events.add(it) }
            callback.onPackageAdded("com.example.clock", user)
            events.clear()

            // 1. In-place app update (replacing = true) emits 0 Removed events
            callback.onPackagesUnavailable(arrayOf("com.example.clock"), user, true)
            assertThat(events).isEmpty()

            // 2. External storage unmount (replacing = false) emits Removed with isTemporaryUnavailable = true
            callback.onPackagesUnavailable(arrayOf("com.example.clock"), user, false)
            assertThat(events).containsExactly(
                PackageChangeEvent.Removed(
                    component = ComponentKey("com.example.clock", "com.example.clock.ClockActivity", 0L),
                    isTemporaryUnavailable = true,
                    isPackageRemoved = true,
                ),
            )
        }

    @Test
    fun `onPackageChanged when activity alias swapped marks disabled alias with isPackageRemoved false`() =
        runTest(testDispatcher) {
            val user = Process.myUserHandle()
            registerUserProfile(user, 0L)

            val oldAlias = ComponentName("org.telegram.messenger", "org.telegram.messenger.DefaultIcon")
            val newAlias = ComponentName("org.telegram.messenger", "org.telegram.messenger.ClassicIcon")
            val oldInfo = createLauncherActivityInfo(oldAlias, "Telegram", user)
            shadowLauncherApps.addActivity(user, oldInfo)

            val events = mutableListOf<PackageChangeEvent>()
            val callback = packageIndexSource.createLauncherCallback { events.add(it) }
            callback.onPackageAdded("org.telegram.messenger", user)
            events.clear()

            // App swaps launcher icon via setComponentEnabledSetting: DefaultIcon disabled, ClassicIcon enabled
            val activityMultimap = ReflectionHelpers.getField<
                com.google.common.collect.Multimap<UserHandle, LauncherActivityInfo>,
                >(
                shadowLauncherApps,
                "activityList",
            )
            activityMultimap.remove(user, oldInfo)
            shadowLauncherApps.addActivity(user, createLauncherActivityInfo(newAlias, "Telegram", user))
            callback.onPackageChanged("org.telegram.messenger", user)

            assertThat(events).containsExactly(
                PackageChangeEvent.Changed(
                    InstalledApp(
                        ComponentKey("org.telegram.messenger", "org.telegram.messenger.ClassicIcon", 0L),
                        "Telegram",
                    ),
                ),
                PackageChangeEvent.Removed(
                    component = ComponentKey("org.telegram.messenger", "org.telegram.messenger.DefaultIcon", 0L),
                    isTemporaryUnavailable = false,
                    isPackageRemoved = false,
                ),
            ).inOrder()
        }

    @Test
    fun `observePackageChanges shares single LauncherApps callback across subscribers and unregisters`() =
        runTest(testDispatcher) {
            val user = Process.myUserHandle()
            registerUserProfile(user, 0L)
            val callbacksList = ReflectionHelpers.getStaticField<MutableList<*>>(
                org.robolectric.shadows.ShadowLauncherApps::class.java,
                "callbacks",
            )
            callbacksList.clear()

            val events1 = mutableListOf<PackageChangeEvent>()
            val events2 = mutableListOf<PackageChangeEvent>()
            val job1 = launch(testDispatcher) {
                packageIndexSource.observePackageChanges().collect { events1.add(it) }
            }
            val job2 = launch(testDispatcher) {
                packageIndexSource.observePackageChanges().collect { events2.add(it) }
            }
            testScheduler.runCurrent()

            // Two concurrent UI subscribers must share ONE OS LauncherApps.Callback registration
            assertThat(callbacksList).hasSize(1)

            val addedComp = ComponentName("com.example.shared", "com.example.shared.MainActivity")
            val addedInfo = createLauncherActivityInfo(addedComp, "Shared App", user)
            shadowLauncherApps.addActivity(user, addedInfo)
            shadowLauncherApps.notifyPackageAdded("com.example.shared")
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            testScheduler.runCurrent()

            val expectedAdded = PackageChangeEvent.Added(
                InstalledApp(
                    ComponentKey("com.example.shared", "com.example.shared.MainActivity", 0L),
                    "Shared App",
                ),
            )
            assertThat(events1).containsExactly(expectedAdded)
            assertThat(events2).containsExactly(expectedAdded)

            // Both subscribers also receive the exact component Removed event (zero knownComponents race!)
            events1.clear()
            events2.clear()
            shadowLauncherApps.notifyPackageRemoved("com.example.shared")
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            testScheduler.runCurrent()

            val expectedRemoved = PackageChangeEvent.Removed(
                component = ComponentKey("com.example.shared", "com.example.shared.MainActivity", 0L),
                isTemporaryUnavailable = false,
                isPackageRemoved = true,
            )
            assertThat(events1).containsExactly(expectedRemoved)
            assertThat(events2).containsExactly(expectedRemoved)

            // Cancelling subscriber 1 keeps the shared callback registered for subscriber 2
            job1.cancel()
            testScheduler.runCurrent()
            assertThat(callbacksList).hasSize(1)

            // Cancelling the last subscriber unregisters the OS callback completely
            job2.cancel()
            testScheduler.runCurrent()
            assertThat(callbacksList).isEmpty()
        }

    @Test
    fun `getApp does not return stale cached app after uninstall or label change while unsubscribed`() =
        runTest(testDispatcher) {
            val user = Process.myUserHandle()
            registerUserProfile(user, 0L)

            val clockComp = ComponentName("com.example.clock", "com.example.clock.ClockActivity")
            val clockKey = ComponentKey("com.example.clock", "com.example.clock.ClockActivity", 0L)
            val initialInfo = createLauncherActivityInfo(clockComp, "Clock EN", user)
            shadowLauncherApps.addActivity(user, initialInfo)

            // Populate knownComponents without any active observePackageChanges() subscriber
            assertThat(packageIndexSource.getInstalledApps().map { it.label }).containsExactly("Clock EN")
            assertThat(packageIndexSource.getApp(clockKey)?.label).isEqualTo("Clock EN")

            val activityMultimap = ReflectionHelpers.getField<
                com.google.common.collect.Multimap<UserHandle, LauncherActivityInfo>,
                >(
                shadowLauncherApps,
                "activityList",
            )

            // 1. Warm-process locale change updates OS label while unsubscribed -> getApp returns fresh label
            activityMultimap.remove(user, initialInfo)
            val localizedInfo = createLauncherActivityInfo(clockComp, "Horloge FR", user)
            shadowLauncherApps.addActivity(user, localizedInfo)
            assertThat(packageIndexSource.getApp(clockKey)?.label).isEqualTo("Horloge FR")

            // 2. Package uninstalled while unsubscribed -> getApp MUST return null (not stale cached entry)
            activityMultimap.remove(user, localizedInfo)
            assertThat(packageIndexSource.getApp(clockKey)).isNull()
        }
}
