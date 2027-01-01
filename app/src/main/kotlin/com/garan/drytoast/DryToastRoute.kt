package com.garan.drytoast

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

internal const val DEEP_LINK_DISABLE_HARDENED = "disable_hardened"
internal const val DEEP_LINK_SETTINGS_LOCK = "settings_lock"
internal const val DEEP_LINK_SCAN_TAG = "scan_tag"

@Serializable
enum class BarcodeScanPurpose {
    RUNTIME,
    REGISTER_PROFILE_TAG,
    REGISTER_BREAK_GLASS,
    KEYHOLE_LOCKED_SETTINGS,
}

@Serializable
sealed interface DryToastRoute : NavKey {
    @Serializable
    data object Onboarding : DryToastRoute

    @Serializable
    data object Home : DryToastRoute

    @Serializable
    data object Settings : DryToastRoute

    @Serializable
    data object Appearance : DryToastRoute

    @Serializable
    data object HardenedMode : DryToastRoute

    @Serializable
    data object DisableHardenedMode : DryToastRoute

    @Serializable
    data object SettingsLock : DryToastRoute

    @Serializable
    data object BreakGlass : DryToastRoute

    @Serializable
    data object Profiles : DryToastRoute

    @Serializable
    data class ConfigureApps(val profileId: String? = null) : DryToastRoute

    @Serializable
    data class ManagedApps(val profileId: String? = null) : DryToastRoute

    @Serializable
    data class AppRestrictionEditor(
        val profileId: String? = null,
        val packageName: String,
        val appLabel: String = "",
    ) : DryToastRoute

    @Serializable
    data object UrlLists : DryToastRoute

    @Serializable
    data class BarcodeScanner(
        val purpose: BarcodeScanPurpose = BarcodeScanPurpose.RUNTIME,
        val targetDraftSessionId: String? = null,
    ) : DryToastRoute
}
