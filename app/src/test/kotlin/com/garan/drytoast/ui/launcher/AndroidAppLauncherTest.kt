package com.garan.drytoast.ui.launcher

import android.content.Context
import android.content.pm.LauncherApps
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import androidx.test.core.app.ApplicationProvider
import com.garan.drytoast.core.model.ComponentKey
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AndroidAppLauncherTest {

    @Test
    fun launchApp_dispatchesIntentGracefully() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val launcher = AndroidAppLauncher(context)

        val component = ComponentKey(
            packageName = "com.example.test",
            activityName = "com.example.test.MainActivity",
            userSerial = 0L,
        )

        // Robolectric doesn't throw on standard launch Intent dispatch
        val result = launcher.launchApp(component)
        assertThat(result).isTrue()
    }

    @Test
    fun launchApp_unresolvedWorkProfileSerial_returnsFalseWithoutLaunchingPersonalApp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val launcher = AndroidAppLauncher(context)

        val workComponent = ComponentKey(
            packageName = "com.example.workapp",
            activityName = "com.example.workapp.MainActivity",
            userSerial = 99L,
        )

        val result = launcher.launchApp(workComponent)
        assertThat(result).isFalse()
    }

    @Test
    fun openAppInfo_dispatchesDetailsActivityGracefully() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val launcher = AndroidAppLauncher(context)

        val component = ComponentKey(
            packageName = "com.example.test",
            activityName = "com.example.test.MainActivity",
            userSerial = 0L,
        )

        val result = launcher.openAppInfo(component)
        assertThat(result).isTrue()
    }

    @Test
    fun openAppInfo_unresolvedWorkProfileSerial_returnsFalseWithoutLaunchingPersonalApp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val launcher = AndroidAppLauncher(context)

        val workComponent = ComponentKey(
            packageName = "com.example.workapp",
            activityName = "com.example.workapp.MainActivity",
            userSerial = 99L,
        )

        val result = launcher.openAppInfo(workComponent)
        assertThat(result).isFalse()
    }

    @Test
    fun launchDialer_dispatchesActionDialIntentGracefully() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val launcher = AndroidAppLauncher(context)

        val result = launcher.launchDialer()
        assertThat(result).isTrue()
    }

    @Test
    fun launchShortcut_dispatchesShortcutGracefullyForResolvedUserAndCatchesPlatformErrors() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val launcherApps = context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as LauncherApps
        val userManager = context.getSystemService(Context.USER_SERVICE) as UserManager
        val started = mutableListOf<Triple<String, String, UserHandle>>()

        val launcher = AndroidAppLauncher(
            context = context,
            launcherApps = launcherApps,
            userManager = userManager,
            shortcutStarter = { pkg, id, _, user ->
                if (id == "security_error") throw SecurityException("No host permission")
                started.add(Triple(pkg, id, user))
            },
        )
        val parent = ComponentKey(
            packageName = "com.example.calendar",
            activityName = "com.example.calendar.MainActivity",
            userSerial = 0L,
        )

        assertThat(launcher.launchShortcut(parent, "new_event")).isTrue()
        assertThat(started).containsExactly(Triple("com.example.calendar", "new_event", Process.myUserHandle()))
        assertThat(launcher.launchShortcut(parent, "security_error")).isFalse()
        assertThat(launcher.launchShortcut(parent, "   ")).isFalse()
    }

    @Test
    fun launchShortcut_unresolvedWorkProfileSerial_returnsFalseWithoutLaunchingPersonalShortcut() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val launcherApps = context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as LauncherApps
        val userManager = context.getSystemService(Context.USER_SERVICE) as UserManager
        var invoked = false
        val launcher = AndroidAppLauncher(
            context = context,
            launcherApps = launcherApps,
            userManager = userManager,
            shortcutStarter = { _, _, _, _ -> invoked = true },
        )
        val workParent = ComponentKey(
            packageName = "com.example.workcalendar",
            activityName = "com.example.workcalendar.MainActivity",
            userSerial = 99L,
        )

        assertThat(launcher.launchShortcut(workParent, "new_event")).isFalse()
        assertThat(invoked).isFalse()
    }
}
