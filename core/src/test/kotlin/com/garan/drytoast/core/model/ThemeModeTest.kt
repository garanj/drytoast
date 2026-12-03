package com.garan.drytoast.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class ThemeModeTest {

    @Test
    fun entries_coverDarkLightAndSystemInOrder() {
        assertThat(ThemeMode.entries).containsExactly(
            ThemeMode.DARK,
            ThemeMode.LIGHT,
            ThemeMode.SYSTEM,
        ).inOrder()
    }

    @Test
    fun generalSettings_defaultsToDarkThemeMode_andIgnoresThemeModeInStagedComparison() {
        val defaultGeneral = GeneralSettings()
        assertThat(defaultGeneral.themeMode).isEqualTo(ThemeMode.DARK)

        val lightGeneral = defaultGeneral.copy(themeMode = ThemeMode.LIGHT)
        val systemGeneral = defaultGeneral.copy(themeMode = ThemeMode.SYSTEM)

        assertThat(defaultGeneral.hasSameConfigurationAs(lightGeneral)).isTrue()
        assertThat(defaultGeneral.hasSameConfigurationAs(systemGeneral)).isTrue()

        val liveSettings = DryToastSettings(general = defaultGeneral)
        val shadowOnlyThemeDiff = StagedSettingsSnapshot(general = lightGeneral)
        assertThat(liveSettings.hasSameConfigurationAs(shadowOnlyThemeDiff)).isTrue()
    }
}
