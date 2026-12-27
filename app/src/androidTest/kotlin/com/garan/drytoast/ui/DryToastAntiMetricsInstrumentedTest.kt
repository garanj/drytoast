package com.garan.drytoast.ui

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import com.garan.drytoast.MainActivity
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.regex.Pattern

@RunWith(AndroidJUnit4::class)
class DryToastAntiMetricsInstrumentedTest {

    private lateinit var device: UiDevice
    private var scenario: ActivityScenario<MainActivity>? = null

    @Before
    fun setUp() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        device = UiDevice.getInstance(instrumentation)
        instrumentation.uiAutomation.adoptShellPermissionIdentity("android.permission.QUERY_ALL_PACKAGES")

        // Reset both persisted and in-memory anti-metrics state atomically for test isolation
        val container = com.garan.drytoast.DryToastAppContainer.from(instrumentation.targetContext)
        container.antiMetricsRepository.clearForTesting()

        device.wakeUp()
        device.executeShellCommand("wm dismiss-keyguard")
        device.executeShellCommand("am wait-for-broadcast-idle")
        container.defaultLauncherOverrideForTesting = true
        kotlinx.coroutines.runBlocking {
            container.settingsRepository.setHasCompletedOnboarding(true)
            container.settingsRepository.transformGeneralSettings {
                it.copy(showUnlocks = true, showRest = true)
            }
        }
    }

    @After
    fun tearDown() {
        scenario?.close()
        try {
            InstrumentationRegistry.getInstrumentation().uiAutomation.dropShellPermissionIdentity()
        } catch (_: Exception) {}
        device.pressHome()
    }

    @Test
    fun sleepAndUnlock_updatesAntiMetricsReadout() {
        val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        val intent = Intent(targetContext, MainActivity::class.java).apply {
            action = Intent.ACTION_MAIN
            addCategory(Intent.CATEGORY_HOME)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        scenario = ActivityScenario.launch(intent)
        scenario?.onActivity { activity ->
            activity.setShowWhenLocked(true)
            activity.setTurnScreenOn(true)
        }

        // Wait for Home Canvas to be visible
        val initialStatus = device.waitForFresh(
            By.text(Pattern.compile(".*UNLOCK.*")),
            15000L,
        )
        assertThat(initialStatus).isNotNull()

        // 1. Simulate screen-off sleep event (48 minutes prior)
        val screenOffTime = System.currentTimeMillis() - 48 * 60_000L
        scenario?.onActivity { activity ->
            activity.antiMetricsRepository.onScreenOff(screenOffTime)
        }

        // 2. Simulate device unlock event
        scenario?.onActivity { activity ->
            activity.antiMetricsRepository.onUnlock(System.currentTimeMillis())
        }
        device.waitForIdle()

        // 3. Verify anti-metric readout updates with rest duration and incremented unlock count on live UI canvas
        val updatedStatus = device.waitForFresh(
            By.text(Pattern.compile("REST 48M.*·.*UNLOCK.*")),
            10000L,
        )
        assertThat(updatedStatus).isNotNull()
    }

    @Test
    fun realOsSleepAndKeyguardDismiss_deliversUserPresentFromSystemUiAndIncrementsUnlockCount() {
        val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        val powerManager = targetContext.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager
        val prefs = targetContext.getSharedPreferences("dry_toast_anti_metrics", Context.MODE_PRIVATE)
        val container = com.garan.drytoast.DryToastAppContainer.from(targetContext)
        // Wait for any initial setUp() unlock broadcast to settle before capturing baseline
        device.executeShellCommand("am wait-for-broadcast-idle")
        val baselineUnlocks = container.antiMetricsRepository.metrics.value.unlockCount

        // Real OS sleep: wait for both display off AND async ACTION_SCREEN_OFF delivery before waking,
        // otherwise waking before ACTION_SCREEN_OFF arrives hits the duplicate-unlock debounce guard.
        device.sleep()
        assertThat(
            pollFresh(5_000L) {
                !powerManager.isInteractive && prefs.contains("key_screen_off_timestamp")
            },
        ).isTrue()

        device.wakeUp()
        device.executeShellCommand("wm dismiss-keyguard")
        assertThat(pollFresh(5_000L) { powerManager.isInteractive }).isTrue()

        val incremented = pollFresh(5_000L) {
            container.antiMetricsRepository.metrics.value.unlockCount > baselineUnlocks
        }
        assertThat(incremented).isTrue()
    }
}
