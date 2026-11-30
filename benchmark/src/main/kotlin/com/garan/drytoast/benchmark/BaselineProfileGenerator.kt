package com.garan.drytoast.benchmark

import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {

    @get:Rule
    val baselineProfileRule = BaselineProfileRule()

    @Test
    fun generateBaselineProfile() {
        baselineProfileRule.collect(
            packageName = PACKAGE_NAME,
            includeInStartupProfile = true,
        ) {
            ensureDefaultHomeRoleGranted()
            pressHome()
            startActivityAndWait()

            // Exercise search surface activation and zero-allocation fuzzy search path
            device.wait(Until.hasObject(By.res(HOME_CANVAS_TAG)), 5_000L)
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

    companion object {
        const val PACKAGE_NAME = "com.garan.drytoast"
        const val HOME_CANVAS_TAG = "home_canvas_root"
        const val SEARCH_PLACEHOLDER_TAG = "search_input_placeholder"
        const val SEARCH_INPUT_TAG = "search_input_field"

        internal fun MacrobenchmarkScope.ensureDefaultHomeRoleGranted() {
            device.executeShellCommand("cmd role add-role-holder android.app.role.HOME $PACKAGE_NAME")
        }
    }
}
