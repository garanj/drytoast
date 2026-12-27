package com.garan.drytoast.core.model

import org.junit.Assert.assertEquals
import org.junit.Test

class AppearanceSettingsTest {

    @Test
    fun resolveEffectiveThemeTint_returnsGlobalWhenNoActiveProfiles() {
        assertEquals(
            ThemeTint.TOAST,
            resolveEffectiveThemeTint(globalTint = ThemeTint.TOAST, activeProfiles = emptyList()),
        )
    }

    @Test
    fun resolveEffectiveThemeTint_returnsGlobalWhenActiveProfilesHaveNoOverride() {
        val work = CustomProfile(id = "work", name = "Work", priority = 0, themeTintOverride = null)
        val evening = CustomProfile(id = "evening", name = "Evening", priority = 1, themeTintOverride = null)

        assertEquals(
            ThemeTint.AQUA,
            resolveEffectiveThemeTint(globalTint = ThemeTint.AQUA, activeProfiles = listOf(work, evening)),
        )
    }

    @Test
    fun resolveEffectiveThemeTint_prefersHighestPriorityActiveProfileWithOverride() {
        val lowPriority =
            CustomProfile(id = "evening", name = "Evening", priority = 2, themeTintOverride = ThemeTint.AMBER)
        val highPriorityNoOverride = CustomProfile(id = "focus", name = "Focus", priority = 0, themeTintOverride = null)
        val midPriority = CustomProfile(id = "work", name = "Work", priority = 1, themeTintOverride = ThemeTint.AQUA)

        // Intentionally pass unsorted to verify priority ordering is enforced defensively.
        val resolved = resolveEffectiveThemeTint(
            globalTint = ThemeTint.NEUTRAL,
            activeProfiles = listOf(lowPriority, highPriorityNoOverride, midPriority),
        )
        assertEquals(ThemeTint.AQUA, resolved)
    }

    @Test
    fun homeTextScale_multipliersAreStrictlyAscending() {
        val multipliers = HomeTextScale.entries.map { it.multiplier }
        assertEquals(listOf(0.85f, 1.0f, 1.15f, 1.30f), multipliers)
    }
}
