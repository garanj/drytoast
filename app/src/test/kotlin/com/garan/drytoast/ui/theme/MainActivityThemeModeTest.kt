package com.garan.drytoast.ui.theme

import android.content.Context
import android.graphics.drawable.ColorDrawable
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import com.garan.drytoast.DryToastAppContainer
import com.garan.drytoast.MainActivity
import com.garan.drytoast.core.model.ThemeMode
import com.garan.drytoast.data.settings.AndroidSettingsRepository
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MainActivityThemeModeTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val container = DryToastAppContainer.from(context)
        runBlocking {
            container.settingsRepository.setThemeMode(ThemeMode.DARK)
        }
    }

    @After
    fun tearDown() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val container = DryToastAppContainer.from(context)
        runBlocking {
            container.settingsRepository.setThemeMode(ThemeMode.DARK)
        }
    }

    @Test
    fun setThemeMode_updatesWindowDecorBackgroundLiveWithoutActivityRecreation() {
        val activity = composeRule.activity
        val container = DryToastAppContainer.from(activity)

        composeRule.waitForIdle()
        val initialBg = (activity.window.decorView.background as ColorDrawable).color
        assertThat(initialBg).isEqualTo(AmoledBlack.toArgb())

        runBlocking {
            container.settingsRepository.setThemeMode(ThemeMode.LIGHT)
        }
        composeRule.waitForIdle()

        assertThat(AndroidSettingsRepository.readStartupThemeMode(activity)).isEqualTo(ThemeMode.LIGHT)
        val lightBg = (activity.window.decorView.background as ColorDrawable).color
        assertThat(lightBg).isEqualTo(PaperWhite.toArgb())
        assertThat(composeRule.activity).isSameInstanceAs(activity)

        runBlocking {
            container.settingsRepository.setThemeMode(ThemeMode.DARK)
        }
        composeRule.waitForIdle()

        val restoredDarkBg = (activity.window.decorView.background as ColorDrawable).color
        assertThat(restoredDarkBg).isEqualTo(AmoledBlack.toArgb())
    }
}
