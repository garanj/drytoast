package com.garan.drytoast.ui

import android.content.Intent
import android.os.SystemClock
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Configurator
import androidx.test.uiautomator.UiDevice
import com.garan.drytoast.DryToastAppContainer
import com.garan.drytoast.MainActivity
import com.garan.drytoast.ui.settings.ProfilesTestTags
import com.garan.drytoast.ui.settings.SettingsTestTags
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DryToastFoldableRecreationInstrumentedTest {

    private lateinit var device: UiDevice
    private var scenario: ActivityScenario<MainActivity>? = null
    private var previousWaitForIdleTimeout: Long = 10_000L

    @Before
    fun setUp() {
        val configurator = Configurator.getInstance()
        previousWaitForIdleTimeout = configurator.waitForIdleTimeout
        // OutlinedTextField's 500ms cursor blink + multi-stage sw805dp SystemUI Taskbar / Gboard
        // unfold transitions prevent UiAutomator's 500ms quiet-window heuristic from settling,
        // which otherwise stalls each findObject() poll for the full 10s default timeout.
        configurator.waitForIdleTimeout = 500L

        val instrumentation = InstrumentationRegistry.getInstrumentation()
        device = UiDevice.getInstance(instrumentation)
        instrumentation.uiAutomation.adoptShellPermissionIdentity("android.permission.QUERY_ALL_PACKAGES")
        device.wakeUp()
        device.executeShellCommand("wm dismiss-keyguard")
        device.setOrientationNatural()

        val container = DryToastAppContainer.from(instrumentation.targetContext)
        container.defaultLauncherOverrideForTesting = true
        runBlocking {
            val currentGeneral = container.settingsRepository.getSettings().editableSnapshot.general
            container.settingsRepository.updateGeneralSettings(
                currentGeneral.copy(hasCompletedOnboarding = true),
            )
            container.settingsRepository.setHasCompletedOnboarding(true)
        }
    }

    @After
    fun tearDown() {
        runCatching { Configurator.getInstance().waitForIdleTimeout = previousWaitForIdleTimeout }
        runCatching { scenario?.close() }
        runCatching { device.executeShellCommand("wm size reset") }
        runCatching { device.executeShellCommand("wm density reset") }
        runCatching { device.setOrientationNatural() }
        runCatching { device.unfreezeRotation() }
        runCatching {
            InstrumentationRegistry.getInstrumentation().uiAutomation.dropShellPermissionIdentity()
        }
        device.pressHome()
        device.waitForIdle()
    }

    @Test
    fun foldableCoverToInnerDensityTransition_recreatesActivityAndPreservesOpenTriggerEditorDraft() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val targetContext = instrumentation.targetContext

        try {
            // 1. Start on simulated foldable cover display (1080x2400 @ 420dpi)
            device.executeShellCommand("wm size 1080x2400")
            device.executeShellCommand("wm density 420")
            assertThat(
                pollFresh(10_000L) {
                    device.displayWidth == 1080 && device.displayHeight == 2400
                },
            ).isTrue()
            device.waitForIdle()

            val homeIntent = Intent(targetContext, MainActivity::class.java).apply {
                action = Intent.ACTION_MAIN
                addCategory(Intent.CATEGORY_HOME)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            scenario = ActivityScenario.launch(homeIntent)
            var initialActivityIdentity = 0
            scenario?.onActivity { activity ->
                activity.setShowWhenLocked(true)
                activity.setTurnScreenOn(true)
                initialActivityIdentity = System.identityHashCode(activity)
                activity.searchViewModel.activateSearch()
                activity.searchViewModel.onQueryChanged("dry toast settings")
            }
            assertThat(waitForActivityWindowFocus()).isTrue()

            // 2. Navigate Home (settings action) -> Settings -> Profiles -> Triggers -> Add Trigger
            checkNotNull(
                device.waitForFresh(By.text("Dry Toast Settings"), 10_000L),
            ) { "Expected 'Dry Toast Settings' action row on Home" }.click()
            device.waitForIdle()

            checkNotNull(
                device.waitForFresh(By.res(SettingsTestTags.NAV_PROFILES), 10_000L),
            ) { "Expected Custom profiles row in Settings" }.click()
            device.waitForIdle()

            checkNotNull(
                device.waitForFresh(By.res(ProfilesTestTags.TAB_TRIGGERS), 10_000L),
            ) { "Expected Triggers tab on Profiles screen" }.click()
            device.waitForIdle()

            checkNotNull(
                device.waitForFresh(By.res(ProfilesTestTags.ADD_TRIGGER_BUTTON), 10_000L),
            ) { "Expected Add Trigger button on Triggers tab" }.click()
            device.waitForIdle()

            val imeSelector = By.pkg(java.util.regex.Pattern.compile(".*inputmethod.*"))
            val nameField = checkNotNull(
                device.waitForFresh(By.res(ProfilesTestTags.TRIGGER_EDITOR_NAME_INPUT), 10_000L),
            ) { "Expected TriggerEditorSheet name input on cover display" }
            nameField.click()
            // Wait for cold-starting IME (Gboard) to finish binding on 2-core CI AVDs so switching
            // trigger types below exercises dismissSheetIme() against an active InputConnection
            // rather than racing a late Gboard window popup during unfold recreation.
            device.waitForFresh(imeSelector, 5_000L)
            nameField.text = "Studio Fold"
            device.waitForIdle()
            assertThat(device.waitForFresh(By.textContains("Studio Fold"), 5_000L)).isNotNull()

            // Switch trigger kind to Geo so both text draft and selected kind are verified
            checkNotNull(
                device.waitForFresh(By.res(ProfilesTestTags.TRIGGER_EDITOR_TYPE_GEO), 5_000L),
            ) { "Expected Geo trigger type button" }.click()
            assertThat(device.waitUntilGoneFresh(imeSelector, 5_000L)).isTrue()
            device.waitForIdle()

            assertThat(device.waitForFresh(By.text("Inside zone"), 5_000L)).isNotNull()

            // 3. Unfold to simulated inner foldable display (1812x2176 @ 360dpi), triggering Activity recreation
            device.executeShellCommand("wm size 1812x2176")
            device.executeShellCommand("wm density 360")

            assertThat(
                pollFresh(15_000L) {
                    device.displayWidth == 1812 && device.displayHeight == 2176
                },
            ).isTrue()

            // Note: While ModalBottomSheet is open, its dialog sub-window holds window focus above MainActivity,
            // so check RESUMED lifecycle state + 360dpi configuration + new Activity instance identity.
            assertThat(
                pollFresh(15_000L) {
                    var recreatedAndResumed = false
                    runCatching {
                        scenario?.onActivity { activity ->
                            recreatedAndResumed =
                                System.identityHashCode(activity) != initialActivityIdentity &&
                                activity.resources.configuration.densityDpi == 360 &&
                                activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
                        }
                    }
                    recreatedAndResumed
                },
            ).isTrue()
            SystemClock.sleep(250L)

            // 4. Verify TriggerEditorSheet remained open across recreation with draft name & Geo kind intact
            val postFoldInput = device.waitForFresh(By.res(ProfilesTestTags.TRIGGER_EDITOR_NAME_INPUT), 25_000L)
            if (postFoldInput == null) {
                val rawDump = java.io.ByteArrayOutputStream().also { out ->
                    runCatching { device.dumpWindowHierarchy(out) }
                }.toString(Charsets.UTF_8.name())
                val appNodes = rawDump.lineSequence()
                    .filter { "com.garan.drytoast" in it || "com.google.android.inputmethod" in it }
                    .joinToString("\n")
                    .take(6_000)
                val focusDump = runCatching {
                    device.executeShellCommand("dumpsys window windows")
                        .lineSequence()
                        .filter { "mCurrentFocus" in it || "mFocusedApp" in it || "Window #" in it }
                        .joinToString("\n")
                }.getOrDefault("<no dumpsys>")
                error(
                    "Missing TRIGGER_EDITOR_NAME_INPUT after unfold!\nFOCUS:\n$focusDump\n" +
                        "APP_NODES:\n${appNodes.ifEmpty { rawDump.take(4_000) }}",
                )
            }
            assertThat(postFoldInput).isNotNull()
            assertThat(
                device.waitForFresh(By.textContains("Studio Fold"), 10_000L),
            ).isNotNull()
            assertThat(
                device.waitForFresh(By.text("Inside zone"), 10_000L),
            ).isNotNull()
        } finally {
            runCatching { device.executeShellCommand("wm size reset") }
            runCatching { device.executeShellCommand("wm density reset") }
            device.waitForIdle()
        }
    }

    private fun waitForActivityWindowFocus(): Boolean = pollFresh(5_000L) {
        var focused = false
        runCatching {
            scenario?.onActivity { activity ->
                focused = activity.hasWindowFocus()
            }
        }
        focused
    }
}
