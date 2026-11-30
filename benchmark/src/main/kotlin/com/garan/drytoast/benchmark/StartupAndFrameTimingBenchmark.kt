package com.garan.drytoast.benchmark

import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import com.garan.drytoast.benchmark.BaselineProfileGenerator.Companion.HOME_CANVAS_TAG
import com.garan.drytoast.benchmark.BaselineProfileGenerator.Companion.SEARCH_INPUT_TAG
import com.garan.drytoast.benchmark.BaselineProfileGenerator.Companion.SEARCH_PLACEHOLDER_TAG
import com.garan.drytoast.benchmark.BaselineProfileGenerator.Companion.ensureDefaultHomeRoleGranted
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Macrobenchmark suite measuring Dry Toast cold/warm startup times and 120Hz frame timing
 * across the home canvas and search surface.
 */
@RunWith(AndroidJUnit4::class)
class StartupAndFrameTimingBenchmark {

    @get:Rule
    val benchmarkRule = MacrobenchmarkRule()

    @Test
    fun startupCold() {
        benchmarkRule.measureRepeated(
            packageName = BaselineProfileGenerator.PACKAGE_NAME,
            metrics = listOf(StartupTimingMetric()),
            iterations = 5,
            startupMode = StartupMode.COLD,
            setupBlock = {
                ensureDefaultHomeRoleGranted()
                pressHome()
            },
        ) {
            startActivityAndWait()
            device.wait(Until.hasObject(By.res(HOME_CANVAS_TAG)), 5_000L)
        }
    }

    @Test
    fun startupWarm() {
        benchmarkRule.measureRepeated(
            packageName = BaselineProfileGenerator.PACKAGE_NAME,
            metrics = listOf(StartupTimingMetric()),
            iterations = 5,
            startupMode = StartupMode.WARM,
            setupBlock = {
                ensureDefaultHomeRoleGranted()
                pressHome()
            },
        ) {
            startActivityAndWait()
            device.wait(Until.hasObject(By.res(HOME_CANVAS_TAG)), 5_000L)
        }
    }

    @Test
    fun searchActivationAndFrameTiming() {
        benchmarkRule.measureRepeated(
            packageName = BaselineProfileGenerator.PACKAGE_NAME,
            metrics = listOf(FrameTimingMetric()),
            iterations = 5,
            startupMode = StartupMode.WARM,
            setupBlock = {
                ensureDefaultHomeRoleGranted()
            },
        ) {
            startActivityAndWait()
            val searchPrompt = device.wait(Until.findObject(By.res(SEARCH_PLACEHOLDER_TAG)), 5_000L)
            if (searchPrompt != null) {
                searchPrompt.click()
                device.waitForIdle()
                val searchInput = device.wait(Until.findObject(By.res(SEARCH_INPUT_TAG)), 2_000L)
                searchInput?.text = "ca"
                device.waitForIdle()
                device.pressBack()
                device.waitForIdle()
            }
        }
    }
}
