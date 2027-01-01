package com.garan.drytoast.core.model

import com.garan.drytoast.core.backup.ConfigBackupCodec
import java.text.Normalizer

/**
 * Reason a scanned QR or barcode payload was rejected during tag registration.
 */
enum class BarcodeTagRejectionReason {
    EMPTY_OR_CONTROL_CHARS,
    TOO_SHORT,
    TOO_LONG,
    RESERVED_DRY_TOAST_URI,
    RESERVED_PROVISIONING_PAYLOAD,
    RESERVED_CONSOLE_URL,
    RESERVED_BACKUP_JSON,
    BREAK_GLASS_COLLISION,
    PROFILE_TAG_COLLISION,
}

/**
 * Validation outcome for a scanned QR/barcode during tag or Break-Glass registration.
 */
sealed interface BarcodeTagValidationResult {
    data class Valid(val canonicalPayload: CanonicalBarcodePayload, val symbology: BarcodeSymbology) :
        BarcodeTagValidationResult

    data class Rejected(val reason: BarcodeTagRejectionReason) : BarcodeTagValidationResult
}

/**
 * Built-in Dry Toast rescue QR actions recognized during runtime scanning so users under
 * `BLOCK_ALL` / Hardened Mode always have an on-device QR reader for recovery.
 */
enum class RuntimeRescueAction {
    SETTINGS_LOCK,
    DISABLE_HARDENED_MODE,
}

/**
 * Validates QR and household barcode payloads at registration time (rejecting Dry Toast's own
 * deep links, Device Owner provisioning JSON, companion console URLs, backup JSON blobs,
 * control characters, out-of-range lengths, and Break-Glass / profile tag collisions) and
 * classifies valid rescue QR payloads during runtime scanning.
 */
object BarcodeTagValidator {
    const val MIN_PAYLOAD_LENGTH = 4
    const val MAX_PAYLOAD_LENGTH = 512

    private const val DRY_TOAST_SCHEME_PREFIX = "drytoast:"
    private const val CONSOLE_URL_FRAGMENT = "drytoast.app/console"
    private const val PROVISIONING_EXTRA_KEY = "provisioning_device_admin_component_name"
    private const val DRY_TOAST_PACKAGE_FRAGMENT = "com.garan.drytoast"

    const val RESCUE_DISABLE_URI =
        "drytoast://hardened/disable?key=4e07408562bedb8b60ce05c1decfe3ad16b72230967de01f640b7e4729b49fce"
    const val RESCUE_SETTINGS_LOCK_URI =
        "drytoast://settings/lock?key=8b2f91c4e7d03a65f1298e4c7b3a1d509e6f2c8a4b7d1e3f5a9c2e4b6d8f0a1c"

    /**
     * Classifies a runtime-scanned payload as a Dry Toast rescue deep link when it matches
     * Dry Toast's exact authenticated Settings Lock or Disable Hardened Mode QR URI.
     */
    fun classifyRuntimeRescueUri(rawPayload: String): RuntimeRescueAction? {
        val trimmed = rawPayload.trim()
        return when {
            trimmed.equals(RESCUE_SETTINGS_LOCK_URI, ignoreCase = true) -> RuntimeRescueAction.SETTINGS_LOCK
            trimmed.equals(RESCUE_DISABLE_URI, ignoreCase = true) -> RuntimeRescueAction.DISABLE_HARDENED_MODE
            else -> null
        }
    }

    /**
     * Validates [rawPayload] + [symbology] for registration as a profile trigger tag or Break-Glass tag.
     */
    fun validateForRegistration(
        rawPayload: String,
        symbology: BarcodeSymbology,
        reservedBreakGlassBarcode: RegisteredTag.Barcode? = null,
        reservedProfileBarcodes: Collection<RegisteredTag.Barcode> = emptyList(),
        pbkdf2Iterations: Int? = null,
    ): BarcodeTagValidationResult {
        val trimmed = rawPayload.trim()
        if (trimmed.isEmpty()) {
            return BarcodeTagValidationResult.Rejected(BarcodeTagRejectionReason.EMPTY_OR_CONTROL_CHARS)
        }

        // Run NFKC + format-char-stripped + whitespace-collapsed reserved checks on `trimmed` BEFORE
        // character/length filtering so leading spaces, BOM (U+FEFF), zero-width chars (U+200B), fullwidth
        // lookalikes, or embedded newlines around `drytoast:` / provisioning / console / backup payloads
        // always surface the reserved error.
        val reservedProbe = normalizeForReservedCheck(trimmed)
        if (reservedProbe.startsWith(DRY_TOAST_SCHEME_PREFIX)) {
            return BarcodeTagValidationResult.Rejected(BarcodeTagRejectionReason.RESERVED_DRY_TOAST_URI)
        }
        if (reservedProbe.contains(CONSOLE_URL_FRAGMENT)) {
            return BarcodeTagValidationResult.Rejected(BarcodeTagRejectionReason.RESERVED_CONSOLE_URL)
        }
        if (reservedProbe.startsWith("{") &&
            (reservedProbe.contains(PROVISIONING_EXTRA_KEY) || reservedProbe.contains(DRY_TOAST_PACKAGE_FRAGMENT))
        ) {
            return BarcodeTagValidationResult.Rejected(BarcodeTagRejectionReason.RESERVED_PROVISIONING_PAYLOAD)
        }
        if (reservedProbe.startsWith("{") && reservedProbe.contains(ConfigBackupCodec.FORMAT_ID.lowercase())) {
            return BarcodeTagValidationResult.Rejected(BarcodeTagRejectionReason.RESERVED_BACKUP_JSON)
        }

        if (hasDisallowedCodePoints(rawPayload)) {
            return BarcodeTagValidationResult.Rejected(BarcodeTagRejectionReason.EMPTY_OR_CONTROL_CHARS)
        }
        if (trimmed.length < MIN_PAYLOAD_LENGTH) {
            return BarcodeTagValidationResult.Rejected(BarcodeTagRejectionReason.TOO_SHORT)
        }
        if (trimmed.length > MAX_PAYLOAD_LENGTH) {
            return BarcodeTagValidationResult.Rejected(BarcodeTagRejectionReason.TOO_LONG)
        }

        if (reservedBreakGlassBarcode != null &&
            BarcodeTagHasher.matchesRawPayload(
                registered = reservedBreakGlassBarcode,
                rawPayload = trimmed,
                symbology = symbology,
                iterations = pbkdf2Iterations,
            )
        ) {
            return BarcodeTagValidationResult.Rejected(BarcodeTagRejectionReason.BREAK_GLASS_COLLISION)
        }

        if (reservedProfileBarcodes.any { existing ->
                BarcodeTagHasher.matchesRawPayload(
                    registered = existing,
                    rawPayload = trimmed,
                    symbology = symbology,
                    iterations = pbkdf2Iterations,
                )
            }
        ) {
            return BarcodeTagValidationResult.Rejected(BarcodeTagRejectionReason.PROFILE_TAG_COLLISION)
        }

        return BarcodeTagValidationResult.Valid(
            canonicalPayload = BarcodeTagHasher.canonicalize(trimmed, symbology),
            symbology = symbology,
        )
    }

    private const val GS1_GROUP_SEPARATOR = 0x1D

    private fun isAllowedControlCodePoint(cp: Int): Boolean =
        cp == '\t'.code || cp == '\n'.code || cp == '\r'.code || cp == GS1_GROUP_SEPARATOR

    private fun hasDisallowedCodePoints(value: String): Boolean {
        var idx = 0
        while (idx < value.length) {
            val ch = value[idx]
            if (ch.isHighSurrogate()) {
                if (idx + 1 >= value.length || !value[idx + 1].isLowSurrogate()) {
                    return true
                }
            } else if (ch.isLowSurrogate()) {
                return true
            }
            val cp = value.codePointAt(idx)
            if (!isAllowedControlCodePoint(cp)) {
                val category = Character.getType(cp)
                if (cp < 0x20 ||
                    cp in 0x7F..0x9F ||
                    category == Character.CONTROL.toInt() ||
                    category == Character.FORMAT.toInt() ||
                    category == Character.SURROGATE.toInt()
                ) {
                    return true
                }
            }
            idx += Character.charCount(cp)
        }
        return false
    }

    private const val MAX_RESERVED_PROBE_CHARS = 4_096

    private fun normalizeForReservedCheck(rawPayload: String): String {
        val bounded = if (rawPayload.length > MAX_RESERVED_PROBE_CHARS) {
            rawPayload.substring(0, MAX_RESERVED_PROBE_CHARS)
        } else {
            rawPayload
        }
        val nfkc = Normalizer.normalize(bounded, Normalizer.Form.NFKC)
        val sb = StringBuilder(nfkc.length)
        var idx = 0
        while (idx < nfkc.length) {
            val cp = nfkc.codePointAt(idx)
            val category = Character.getType(cp)
            if (category != Character.FORMAT.toInt() &&
                category != Character.CONTROL.toInt() &&
                !Character.isWhitespace(cp)
            ) {
                sb.appendCodePoint(Character.toLowerCase(cp))
            }
            idx += Character.charCount(cp)
        }
        return sb.toString()
    }
}
