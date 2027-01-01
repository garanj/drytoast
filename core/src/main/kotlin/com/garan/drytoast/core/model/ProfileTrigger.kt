package com.garan.drytoast.core.model

/**
 * Trigger criteria governing when a custom profile activates.
 *
 * Designed to be extended across temporal schedules, geographic zones, and physical NFC relays.
 */
sealed interface ProfileTrigger {

    /**
     * Temporal trigger evaluated on a recurring schedule.
     */
    data class Schedule(val schedule: ScheduleTrigger = ScheduleTrigger()) : ProfileTrigger {
        override val requiredCapabilities: Set<ProfileCapability>
            get() = setOf(ProfileCapability.EXACT_ALARM)

        override fun isActive(
            currentDay: DayOfWeek,
            currentTime: TimeOfDay,
            currentLocation: LocationFix?,
            wasPreviouslyActive: Boolean,
        ): Boolean = schedule.isActive(currentDay, currentTime)
    }

    /**
     * Spatial trigger evaluated against a circular geographic zone with boundary hysteresis.
     */
    data class Geo(val geo: GeoTrigger = GeoTrigger()) : ProfileTrigger {
        override val requiredCapabilities: Set<ProfileCapability>
            get() = setOf(ProfileCapability.BACKGROUND_LOCATION)

        override fun isActive(
            currentDay: DayOfWeek,
            currentTime: TimeOfDay,
            currentLocation: LocationFix?,
            wasPreviouslyActive: Boolean,
        ): Boolean = geo.isActive(currentLocation, wasPreviouslyActive)
    }

    /**
     * Physical tag trigger (NFC and/or QR/household barcode) evaluated via tag scan latching and session expiry.
     */
    data class Nfc(val nfc: NfcTrigger = NfcTrigger()) : ProfileTrigger {
        override val requiredCapabilities: Set<ProfileCapability>
            get() {
                if (!nfc.hasAnyTags) return emptySet()
                return buildSet {
                    if (nfc.hasNfcTags) add(ProfileCapability.NFC_HARDWARE_ENABLED)
                    if (nfc.hasBarcodeTags) add(ProfileCapability.CAMERA_ACCESS)
                    if (nfc.mode == NfcTriggerMode.AUTO_LOCK && nfc.autoLockDays.isNotEmpty()) {
                        add(ProfileCapability.EXACT_ALARM)
                    }
                }
            }

        /**
         * Mixed NFC + Barcode triggers satisfy hardware capability via `(NFC || CAMERA)` so a
         * non-NFC phone with a barcode tag (or a camera-less phone with an NFC tag) never shows a
         * false missing-hardware fault.
         */
        override fun missingCapabilities(availableCapabilities: Set<ProfileCapability>): Set<ProfileCapability> {
            if (!nfc.hasAnyTags) return emptySet()
            return buildSet {
                if (nfc.mode == NfcTriggerMode.AUTO_LOCK &&
                    nfc.autoLockDays.isNotEmpty() &&
                    ProfileCapability.EXACT_ALARM !in availableCapabilities
                ) {
                    add(ProfileCapability.EXACT_ALARM)
                }
                val nfcUsable = nfc.hasNfcTags && ProfileCapability.NFC_HARDWARE_ENABLED in availableCapabilities
                val cameraUsable = nfc.hasBarcodeTags && ProfileCapability.CAMERA_ACCESS in availableCapabilities
                if (!nfcUsable && !cameraUsable) {
                    if (nfc.hasNfcTags) add(ProfileCapability.NFC_HARDWARE_ENABLED)
                    if (nfc.hasBarcodeTags) add(ProfileCapability.CAMERA_ACCESS)
                }
            }
        }

        override fun isActive(
            currentDay: DayOfWeek,
            currentTime: TimeOfDay,
            currentLocation: LocationFix?,
            wasPreviouslyActive: Boolean,
        ): Boolean = nfc.hasAnyTags && wasPreviouslyActive
    }

    /**
     * OS permissions or hardware capabilities required for this trigger to function reliably.
     */
    val requiredCapabilities: Set<ProfileCapability>

    /**
     * Evaluates which [ProfileCapability] items are missing given [availableCapabilities].
     * Defaults to `requiredCapabilities - availableCapabilities`; overridden by [Nfc] for
     * `(NFC || CAMERA)` mixed-tag disjunction semantics.
     */
    fun missingCapabilities(availableCapabilities: Set<ProfileCapability>): Set<ProfileCapability> =
        requiredCapabilities - availableCapabilities

    /**
     * Evaluates whether this trigger is currently active given temporal and spatial context.
     */
    fun isActive(
        currentDay: DayOfWeek,
        currentTime: TimeOfDay,
        currentLocation: LocationFix? = null,
        wasPreviouslyActive: Boolean = false,
    ): Boolean
}
