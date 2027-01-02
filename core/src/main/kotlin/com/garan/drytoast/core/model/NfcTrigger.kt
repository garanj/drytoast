package com.garan.drytoast.core.model

/**
 * Activation behavior when a physical NFC tag bound to an [NfcTrigger] is tapped.
 */
enum class NfcTriggerMode {
    /**
     * Tap a bound tag to latch the trigger ON; tap a bound tag again to unlatch OFF
     * (or automatically unlatches if a companion `AND` condition ends).
     */
    TOGGLE_ON_TAP,

    /**
     * Tap a bound tag to latch the trigger ON for [NfcTrigger.durationMinutes];
     * expires automatically at the end of the session or when tapped again early.
     */
    TIMED_SESSION,

    /**
     * Automatically latches the trigger ON at [NfcTrigger.autoLockTime] on [NfcTrigger.autoLockDays];
     * stays latched until a bound tag is tapped (or optional [NfcTrigger.autoLockEndTime] arrives).
     */
    AUTO_LOCK,
}

/**
 * A registered physical NFC tag identified by its read-only hardware UID.
 *
 * @property uid Canonical uppercase colon-separated hex hardware UID (e.g. `"04:A2:3F:8B:1C:90:80"`).
 * @property label Optional user-facing label for distinguishing multiple tags within a trigger.
 */
data class NfcTagEntry(val uid: String, val label: String = "") {
    val normalizedUid: String = normalizeUid(uid)

    init {
        require(normalizedUid.isNotBlank()) { "NFC tag UID must not be blank" }
    }

    companion object {
        const val DRY_TOAST_NDEF_SCHEME = "drytoast"
        const val DRY_TOAST_NDEF_HOST = "tag"
        const val DRY_TOAST_NDEF_URI = "$DRY_TOAST_NDEF_SCHEME://$DRY_TOAST_NDEF_HOST"

        /**
         * Normalizes a raw hex UID string (with or without colons, dashes, or spaces) into
         * uppercase colon-separated byte pairs (e.g. `"04a23f8b"` -> `"04:A2:3F:8B"`).
         */
        fun normalizeUid(raw: String): String {
            val hexOnly = raw.trim().filter { it.isLetterOrDigit() }.uppercase()
            if (hexOnly.isEmpty()) return ""
            if (!hexOnly.all { it in '0'..'9' || it in 'A'..'F' }) {
                return raw.trim().uppercase()
            }
            return if (hexOnly.length % 2 == 0) {
                hexOnly.chunked(2).joinToString(":")
            } else {
                hexOnly
            }
        }

        /**
         * Converts raw hardware tag ID bytes from `Tag.getId()` into a canonical uppercase hex UID.
         */
        fun formatUidBytes(bytes: ByteArray): String = bytes.joinToString(":") { byte ->
            val v = byte.toInt() and 0xFF
            val hi = "0123456789ABCDEF"[v ushr 4]
            val lo = "0123456789ABCDEF"[v and 0x0F]
            "$hi$lo"
        }
    }
}

/**
 * Outcome of scanning and provisioning a physical NFC tag during trigger registration.
 */
sealed interface NfcTagRegistrationResult {
    val uid: String

    /**
     * Tag already contains (or was successfully formatted/written with) Dry Toast's NDEF record.
     */
    data class Success(override val uid: String) : NfcTagRegistrationResult

    /**
     * Card does not expose `Ndef` or `NdefFormatable` technologies (e.g. non-NDEF access badge or bank card).
     */
    data class UnsupportedCard(override val uid: String) : NfcTagRegistrationResult

    /**
     * Tag exposes `Ndef` but is write-locked (`!isWritable`) and does not already contain Dry Toast's NDEF record.
     */
    data class ReadOnlyTag(override val uid: String) : NfcTagRegistrationResult

    /**
     * Tag exposes writable `Ndef` but its maximum byte capacity is smaller than Dry Toast's NDEF record.
     */
    data class InsufficientCapacity(override val uid: String, val maxSizeBytes: Int, val requiredBytes: Int) :
        NfcTagRegistrationResult

    /**
     * Tag was pulled out of the RF field or encountered an I/O error before NDEF formatting/writing completed.
     */
    data class WriteInterrupted(override val uid: String) : NfcTagRegistrationResult
}

/**
 * Physical NFC trigger definition containing one or more registered hardware tag UIDs
 * and an activation mode ([NfcTriggerMode.TOGGLE_ON_TAP], [NfcTriggerMode.TIMED_SESSION],
 * or [NfcTriggerMode.AUTO_LOCK]).
 *
 * @property maxDailyUses Optional cap on how many times a [NfcTriggerMode.TIMED_SESSION] trigger can be
 *   activated per local calendar day (`null` = unlimited). Only taps that successfully start an active
 *   session count toward this cap.
 * @property autoLockDays Days of the week on which [NfcTriggerMode.AUTO_LOCK] automatically latches ON.
 * @property autoLockTime Local wall-clock time at which [NfcTriggerMode.AUTO_LOCK] automatically latches ON.
 * @property autoLockEndTime Optional local wall-clock time at which [NfcTriggerMode.AUTO_LOCK] automatically
 *   turns OFF (`null` = tag-only unlock with no time expiry; when `autoLockEndTime < autoLockTime`, the window
 *   spans overnight into the following morning).
 * @property lockSettingsWhileActive Whether Dry Toast configuration edits are frozen while this trigger
 *   is actively latched and enforcing an enabled profile (until a bound tag is tapped, Break-Glass is
 *   activated, or Website TOTP unlock is completed).
 */
data class NfcTrigger(
    val tags: List<NfcTagEntry> = emptyList(),
    val barcodeTags: List<RegisteredTag.Barcode> = emptyList(),
    val mode: NfcTriggerMode = NfcTriggerMode.TOGGLE_ON_TAP,
    val durationMinutes: Int = DEFAULT_DURATION_MINUTES,
    val maxDailyUses: Int? = null,
    val autoLockDays: Set<DayOfWeek> = DEFAULT_AUTO_LOCK_DAYS,
    val autoLockTime: TimeOfDay = DEFAULT_AUTO_LOCK_TIME,
    val autoLockEndTime: TimeOfDay? = defaultAutoLockEndTime(autoLockTime),
    val lockSettingsWhileActive: Boolean = (mode == NfcTriggerMode.AUTO_LOCK),
) {
    init {
        require(durationMinutes in MIN_DURATION_MINUTES..MAX_DURATION_MINUTES) {
            "durationMinutes must be between $MIN_DURATION_MINUTES and $MAX_DURATION_MINUTES, was $durationMinutes"
        }
        require(maxDailyUses == null || maxDailyUses in MIN_DAILY_USES..MAX_DAILY_USES) {
            "maxDailyUses must be null or between $MIN_DAILY_USES and $MAX_DAILY_USES, was $maxDailyUses"
        }
        require(autoLockEndTime == null || autoLockEndTime != autoLockTime) {
            "autoLockEndTime must be null or differ from autoLockTime (${autoLockTime.formatted()})"
        }
    }

    /**
     * Nominal non-DST minute span between [autoLockTime] and [autoLockEndTime] (`1..1439`), or `null`
     * when tag-only (`autoLockEndTime == null`). Used for legacy v1–v3 wire compatibility fields.
     */
    val autoLockNominalMinutes: Int?
        get() = autoLockEndTime?.let { computeAutoLockWindowMinutes(autoLockTime, it).takeIf { m -> m > 0 } }

    val hasNfcTags: Boolean
        get() = tags.isNotEmpty()

    val hasBarcodeTags: Boolean
        get() = barcodeTags.isNotEmpty()

    val hasAnyTags: Boolean
        get() = tags.isNotEmpty() || barcodeTags.isNotEmpty()

    val totalTagCount: Int
        get() = tags.size + barcodeTags.size

    val allRegisteredTags: List<RegisteredTag>
        get() = tags.map { RegisteredTag.Nfc(uid = it.normalizedUid, label = it.label) } + barcodeTags

    /**
     * Effective daily activation cap (`null` when unlimited or when [mode] is [NfcTriggerMode.TOGGLE_ON_TAP]).
     */
    val effectiveMaxDailyUses: Int?
        get() = if (mode == NfcTriggerMode.TIMED_SESSION) maxDailyUses else null

    /**
     * Returns `true` if [rawTagUid] matches any registered NFC tag in [tags].
     */
    fun matchesTagUid(rawTagUid: String): Boolean {
        val stripped = rawTagUid.removePrefix(RegisteredTag.NFC_TAG_ID_PREFIX)
        val candidate = NfcTagEntry.normalizeUid(stripped)
        if (candidate.isEmpty()) return false
        return tags.any { it.normalizedUid == candidate }
    }

    /**
     * Channel-isolated scan matching: [ScannedTag.Nfc] ONLY matches [tags] (returning `"nfc:<UID>"`)
     * and [ScannedTag.Barcode] ONLY matches [barcodeTags] (returning `"bc:<id>"`).
     */
    fun matchesScannedTag(scannedTag: ScannedTag): String? = when (scannedTag) {
        is ScannedTag.Nfc -> {
            val candidate = NfcTagEntry.normalizeUid(scannedTag.rawUid)
            if (candidate.isNotEmpty() && tags.any { it.normalizedUid == candidate }) {
                "${RegisteredTag.NFC_TAG_ID_PREFIX}$candidate"
            } else {
                null
            }
        }

        is ScannedTag.Barcode -> {
            barcodeTags.firstOrNull { registered ->
                BarcodeTagHasher.matches(registered, scannedTag)
            }?.tagId
        }
    }

    /**
     * Returns `true` if [latchedTagKey] (either a legacy normalized NFC UID, `"nfc:<UID>"`, or
     * `"bc:<id>"`) is still registered on this trigger.
     */
    fun containsRegisteredTagKey(latchedTagKey: String): Boolean = when {
        latchedTagKey.startsWith(RegisteredTag.BARCODE_TAG_ID_PREFIX) -> {
            val targetId = latchedTagKey.removePrefix(RegisteredTag.BARCODE_TAG_ID_PREFIX)
            barcodeTags.any { it.id == targetId }
        }

        else -> matchesTagUid(latchedTagKey)
    }

    /**
     * Returns the number of timed sessions started on [currentLocalDate] (`"YYYY-MM-DD"`).
     */
    fun getTapsToday(usage: NfcDailyUsage?, currentLocalDate: String): Int = usage?.getTapsToday(currentLocalDate) ?: 0

    /**
     * Returns `true` if this trigger can be activated on [currentLocalDate] (`"YYYY-MM-DD"`).
     */
    fun hasRemainingTaps(usage: NfcDailyUsage?, currentLocalDate: String): Boolean =
        usage?.hasRemainingTaps(effectiveMaxDailyUses, currentLocalDate) ?: true

    /**
     * Returns an updated [NfcDailyUsage] recording one started session on [currentLocalDate] (`"YYYY-MM-DD"`).
     */
    fun markTapUsed(usage: NfcDailyUsage?, currentLocalDate: String): NfcDailyUsage =
        (usage ?: NfcDailyUsage(localDate = currentLocalDate, tapCount = 0)).markTapUsed(currentLocalDate)

    companion object {
        const val MIN_DURATION_MINUTES = 1
        const val MAX_DURATION_MINUTES = 240
        const val DEFAULT_DURATION_MINUTES = 60

        const val MIN_DAILY_USES = 1
        const val MAX_DAILY_USES = 99

        const val MIN_AUTO_LOCK_SAFETY_MINUTES = 1
        const val MAX_AUTO_LOCK_SAFETY_MINUTES = 1440
        const val DEFAULT_AUTO_LOCK_SAFETY_MINUTES = 480
        const val DEFAULT_TAG_ONLY_CATCH_UP_MINUTES = 720

        val DEFAULT_AUTO_LOCK_DAYS: Set<DayOfWeek> = DayOfWeek.entries.toSet()
        val DEFAULT_AUTO_LOCK_TIME: TimeOfDay = TimeOfDay(9, 0)
        val DEFAULT_AUTO_LOCK_END_TIME: TimeOfDay = TimeOfDay(17, 0)

        val DURATION_PRESETS_MINUTES = listOf(15, 30, 60, 120, 240)

        fun defaultAutoLockEndTime(startTime: TimeOfDay = DEFAULT_AUTO_LOCK_TIME): TimeOfDay =
            checkNotNull(endTimeFromLegacySafetyMinutes(startTime, DEFAULT_AUTO_LOCK_SAFETY_MINUTES))

        fun computeAutoLockWindowMinutes(startTime: TimeOfDay, endTime: TimeOfDay): Int =
            (endTime.totalMinutes - startTime.totalMinutes).mod(24 * 60)

        /**
         * Losslessly migrates legacy relative `autoLockSafetyMinutes` (`1..1440`) into a wall-clock
         * [TimeOfDay], clamping legacy `1440` (24h) to `1439` (`startTime - 1m`) so start and end
         * never collide.
         */
        fun endTimeFromLegacySafetyMinutes(startTime: TimeOfDay, safetyMinutes: Int?): TimeOfDay? {
            if (safetyMinutes == null) return null
            val clamped = safetyMinutes.coerceIn(MIN_AUTO_LOCK_SAFETY_MINUTES, MAX_AUTO_LOCK_SAFETY_MINUTES - 1)
            val total = (startTime.totalMinutes + clamped).mod(24 * 60)
            return TimeOfDay(total / 60, total % 60)
        }

        fun formatDuration(minutes: Int): String = when {
            minutes < 60 -> "${minutes}m"
            minutes % 60 == 0 -> "${minutes / 60}h"
            else -> "${minutes / 60}h ${minutes % 60}m"
        }
    }
}

/**
 * Per-trigger daily activation counter for [NfcTriggerMode.TIMED_SESSION] triggers.
 * Compares [localDate] (`"YYYY-MM-DD"`) against the current local calendar date at evaluation time
 * so daily limits reset deterministically at local midnight without relying on OS broadcasts.
 *
 * @property localDate ISO-8601 local calendar date (`"YYYY-MM-DD"`) when [tapCount] was recorded.
 * @property tapCount Number of timed sessions started on [localDate].
 */
data class NfcDailyUsage(val localDate: String, val tapCount: Int = 0) {
    init {
        require(tapCount >= 0) { "tapCount must be non-negative, was $tapCount" }
    }

    fun getTapsToday(currentLocalDate: String): Int =
        if (currentLocalDate.isNotBlank() && localDate == currentLocalDate) tapCount else 0

    fun hasRemainingTaps(maxDailyUses: Int?, currentLocalDate: String): Boolean =
        maxDailyUses == null || getTapsToday(currentLocalDate) < maxDailyUses

    fun markTapUsed(currentLocalDate: String): NfcDailyUsage = NfcDailyUsage(
        localDate = currentLocalDate,
        tapCount = getTapsToday(currentLocalDate) + 1,
    )
}

/**
 * Runtime latch state of an [NfcTrigger] identified by its [SavedTrigger.id].
 *
 * @property triggerId The ID of the [SavedTrigger] currently latched ON.
 * @property latchedAtEpochMillis Wall-clock epoch milliseconds when the trigger was latched.
 * @property expiresAtEpochMillis Optional wall-clock epoch milliseconds when a timed or safety-bounded session expires.
 * @property latchedByTagUid Optional normalized hardware UID of the physical tag that initiated this latch
 *   (`null` when latched automatically by [NfcTriggerMode.AUTO_LOCK]).
 * @property cycleAnchorEpochMillis Optional scheduled boundary epoch milliseconds anchoring safety expiry
 *   for [NfcTriggerMode.AUTO_LOCK] sessions (including late-boot catch-up and early manual-tap rollover).
 * @property autoLockCycleKey Optional `"YYYY-MM-DDTHH:mm"` slot key that initiated or rolled over this latch.
 * @property settingsLockCleared `true` when Website TOTP or ADB `UNLOCK_SETTINGS` explicitly released
 *   [NfcTrigger.lockSettingsWhileActive] for this latch instance.
 * @property isEnforcingProfile `true` when this latch is currently contributing to at least one active
 *   enabled [CustomProfile] (becomes `false` while companion `Geo`/`Schedule` `AND` conditions are inactive).
 */
data class NfcLatchState(
    val triggerId: String,
    val latchedAtEpochMillis: Long,
    val expiresAtEpochMillis: Long? = null,
    val latchedByTagUid: String? = null,
    val cycleAnchorEpochMillis: Long? = null,
    val autoLockCycleKey: String? = null,
    val settingsLockCleared: Boolean = false,
    val isEnforcingProfile: Boolean = true,
) {
    fun isActiveAt(nowEpochMillis: Long): Boolean =
        expiresAtEpochMillis == null || nowEpochMillis < expiresAtEpochMillis

    /**
     * Reconciles this latch state against a potentially updated [NfcTrigger] definition at [nowEpochMillis].
     * Returns `null` if the trigger no longer has tags, no longer includes [latchedByTagUid], or has expired.
     */
    fun reconcileWith(nfc: NfcTrigger, nowEpochMillis: Long): NfcLatchState? {
        if (!nfc.hasAnyTags) return null
        if (latchedByTagUid != null && !nfc.containsRegisteredTagKey(latchedByTagUid)) return null
        val effectiveExpiresAt = when (nfc.mode) {
            NfcTriggerMode.TOGGLE_ON_TAP -> null
            NfcTriggerMode.TIMED_SESSION -> latchedAtEpochMillis + nfc.durationMinutes * 60_000L
            NfcTriggerMode.AUTO_LOCK -> if (nfc.autoLockEndTime == null) {
                null
            } else {
                expiresAtEpochMillis ?: nfc.autoLockNominalMinutes?.let { windowMinutes ->
                    val anchor = cycleAnchorEpochMillis ?: latchedAtEpochMillis
                    anchor + windowMinutes * 60_000L
                }
            }
        }
        if (effectiveExpiresAt != null && nowEpochMillis >= effectiveExpiresAt) return null
        return if (effectiveExpiresAt == expiresAtEpochMillis) {
            this
        } else {
            copy(expiresAtEpochMillis = effectiveExpiresAt)
        }
    }
}
