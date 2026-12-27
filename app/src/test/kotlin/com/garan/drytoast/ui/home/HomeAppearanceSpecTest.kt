package com.garan.drytoast.ui.home

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.garan.drytoast.core.model.HomeTextWeight
import com.garan.drytoast.core.model.HomeTypeface
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class HomeAppearanceSpecTest {

    private val baseClock = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Light)
    private val baseDate = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal)

    @Test
    fun applyToClockStyle_mapsRestrainedWeightsAndTypeface() {
        val light = HomeAppearanceSpec(typeface = HomeTypeface.SERIF, textWeight = HomeTextWeight.LIGHT)
            .applyToClockStyle(baseClock)
        val regular = HomeAppearanceSpec(typeface = HomeTypeface.SANS, textWeight = HomeTextWeight.REGULAR)
            .applyToClockStyle(baseClock)
        val bold = HomeAppearanceSpec(typeface = HomeTypeface.MONO, textWeight = HomeTextWeight.BOLD)
            .applyToClockStyle(baseClock)

        assertThat(light.fontWeight).isEqualTo(FontWeight.ExtraLight)
        assertThat(light.fontFamily).isEqualTo(FontFamily.Serif)
        assertThat(regular.fontWeight).isEqualTo(FontWeight.Light)
        assertThat(regular.fontFamily).isEqualTo(FontFamily.SansSerif)
        assertThat(bold.fontWeight).isEqualTo(FontWeight.Medium)
        assertThat(bold.fontFamily).isEqualTo(FontFamily.Monospace)
    }

    @Test
    fun applyToDateStyle_mapsDirectWeightsAndTypeface() {
        val light = HomeAppearanceSpec(typeface = HomeTypeface.MONO, textWeight = HomeTextWeight.LIGHT)
            .applyToDateStyle(baseDate)
        val regular = HomeAppearanceSpec(typeface = HomeTypeface.SANS, textWeight = HomeTextWeight.REGULAR)
            .applyToDateStyle(baseDate)
        val bold = HomeAppearanceSpec(typeface = HomeTypeface.SERIF, textWeight = HomeTextWeight.BOLD)
            .applyToDateStyle(baseDate)

        assertThat(light.fontWeight).isEqualTo(FontWeight.Light)
        assertThat(light.fontFamily).isEqualTo(FontFamily.Monospace)
        assertThat(regular.fontWeight).isEqualTo(FontWeight.Normal)
        assertThat(regular.fontFamily).isEqualTo(FontFamily.SansSerif)
        assertThat(bold.fontWeight).isEqualTo(FontWeight.Bold)
        assertThat(bold.fontFamily).isEqualTo(FontFamily.Serif)
    }
}
