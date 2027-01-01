package com.garan.drytoast.core.model

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Supported optical symbologies for QR and household barcode tags.
 */
enum class BarcodeSymbology {
    QR_CODE,
    EAN_13,
    UPC_A,
    EAN_8,
    UPC_E,
    CODE_128,
}

/**
 * Controls visibility of the Home footer Barcode Scan action.
 */
enum class BarcodeScanButtonVisibility {
    /** Show only when at least one enabled profile references a barcode tag (default). */
    AUTO,

    /** Always show on devices with camera hardware. */
    ALWAYS,

    /** Hide the Home footer scan button (still reachable via Search `scan` or shortcut). */
    HIDDEN,
}

/**
 * Unified registered physical tag hierarchy isolating hardware NFC UIDs from camera-scanned
 * QR/barcode verifiers.
 */
sealed interface RegisteredTag {
    val tagId: String
    val label: String

    data class Nfc(val uid: String, override val label: String = "") : RegisteredTag {
        val normalizedUid: String = NfcTagEntry.normalizeUid(uid)

        init {
            require(normalizedUid.isNotBlank()) { "NFC tag UID must not be blank" }
        }

        override val tagId: String
            get() = "$NFC_TAG_ID_PREFIX$normalizedUid"

        fun toEntry(): NfcTagEntry = NfcTagEntry(uid = normalizedUid, label = label)
    }

    data class Barcode(
        val id: String,
        val symbology: BarcodeSymbology,
        val saltBase64: String,
        val verifierHashBase64: String,
        val maskedTail: String,
        override val label: String = "",
    ) : RegisteredTag {
        init {
            require(id.isNotBlank()) { "Barcode tag ID must not be blank" }
            require(saltBase64.isNotBlank()) { "Barcode tag saltBase64 must not be blank" }
            require(verifierHashBase64.isNotBlank()) { "Barcode tag verifierHashBase64 must not be blank" }
        }

        override val tagId: String
            get() = "$BARCODE_TAG_ID_PREFIX$id"
    }

    companion object {
        const val NFC_TAG_ID_PREFIX = "nfc:"
        const val BARCODE_TAG_ID_PREFIX = "bc:"

        fun normalizeLatchedTagKey(raw: String): String? {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return null
            if (trimmed.startsWith(BARCODE_TAG_ID_PREFIX)) {
                val id = trimmed.removePrefix(BARCODE_TAG_ID_PREFIX).trim()
                return if (id.isNotEmpty()) "$BARCODE_TAG_ID_PREFIX$id" else null
            }
            val strippedNfc = trimmed.removePrefix(NFC_TAG_ID_PREFIX)
            return NfcTagEntry.normalizeUid(strippedNfc).ifBlank { null }
        }
    }
}

/**
 * Type-safe physical scan event isolating hardware NFC reads from optical camera reads so a
 * camera-scanned QR code containing a plaintext NFC UID can never spoof an NFC tag or NFC
 * Break-Glass card.
 */
sealed interface ScannedTag {
    data class Nfc(val rawUid: String) : ScannedTag

    data class Barcode(val rawPayload: String, val symbology: BarcodeSymbology) : ScannedTag
}

/**
 * Canonicalized barcode payload + symbology family used for PBKDF2 hashing and verification.
 */
data class CanonicalBarcodePayload(val family: String, val payload: String) {
    fun toHashInput(): String = "$family|$payload"
}

/**
 * Pure-JVM salted `PBKDF2WithHmacSHA256` verifier and GTIN-13 canonicalizer for
 * [RegisteredTag.Barcode]. Unencrypted config backups store only the salt, verifier hash, and
 * length-scaled [RegisteredTag.Barcode.maskedTail] — never raw barcode digits.
 */
object BarcodeTagHasher {
    const val KDF_ALGORITHM = "PBKDF2WithHmacSHA256"
    const val DEFAULT_ITERATIONS = 10_000
    const val SALT_LENGTH_BYTES = 16
    const val HASH_LENGTH_BITS = 256

    private const val GTIN_13_FAMILY = "GTIN13"
    private val secureRandom = SecureRandom()

    /**
     * Canonicalizes 12-digit `UPC_A` (`012345678905`) and `0`-prefixed 13-digit `EAN_13`
     * (`0012345678905`) into a unified 13-digit `GTIN13` representation so ZXing framing
     * differences across scanners match the same household package reliably.
     */
    fun canonicalize(rawPayload: String, symbology: BarcodeSymbology): CanonicalBarcodePayload {
        val trimmed = rawPayload.trim()
        return when (symbology) {
            BarcodeSymbology.UPC_A -> {
                if (trimmed.length == 12 && trimmed.all { it.isDigit() }) {
                    CanonicalBarcodePayload(family = GTIN_13_FAMILY, payload = "0$trimmed")
                } else {
                    CanonicalBarcodePayload(family = symbology.name, payload = trimmed)
                }
            }

            BarcodeSymbology.EAN_13 -> {
                if (trimmed.length == 13 && trimmed.all { it.isDigit() }) {
                    CanonicalBarcodePayload(family = GTIN_13_FAMILY, payload = trimmed)
                } else {
                    CanonicalBarcodePayload(family = symbology.name, payload = trimmed)
                }
            }

            else -> CanonicalBarcodePayload(family = symbology.name, payload = trimmed)
        }
    }

    /**
     * Computes a length-scaled masked display suffix for a barcode payload:
     * - `<= 8` chars (`EAN-8`, `UPC-E`, short codes): max `2` trailing chars (`••56`)
     * - `9..11` chars: max `3` trailing chars (`•••456`)
     * - `>= 12` chars (`EAN-13`, `UPC-A`, `QR_CODE`, `CODE_128`): max `4` trailing chars (`••••0016`)
     */
    fun computeMaskedTail(rawPayload: String, symbology: BarcodeSymbology): String {
        val trimmed = rawPayload.trim()
        if (trimmed.isEmpty()) return ""
        val tailChars = when {
            symbology == BarcodeSymbology.EAN_8 || symbology == BarcodeSymbology.UPC_E || trimmed.length <= 8 -> 2
            trimmed.length < 12 -> 3
            else -> 4
        }.coerceAtMost(trimmed.length)
        val suffix = trimmed.takeLast(tailChars)
        val dots = "•".repeat(tailChars.coerceAtLeast(2))
        return "$dots$suffix"
    }

    /**
     * Creates a new salted [RegisteredTag.Barcode] verifier for [rawPayload] + [symbology].
     */
    fun createRegisteredBarcode(
        rawPayload: String,
        symbology: BarcodeSymbology,
        label: String = "",
        id: String = UUID.randomUUID().toString(),
        saltBytes: ByteArray? = null,
        iterations: Int = DEFAULT_ITERATIONS,
    ): RegisteredTag.Barcode {
        val canonical = canonicalize(rawPayload, symbology)
        val salt = saltBytes?.copyOf() ?: ByteArray(SALT_LENGTH_BYTES).also { secureRandom.nextBytes(it) }
        val hash = deriveVerifierBytes(canonical.toHashInput(), salt, iterations)
        val encoder = Base64.getEncoder()
        return RegisteredTag.Barcode(
            id = id.trim(),
            symbology = symbology,
            saltBase64 = encoder.encodeToString(salt),
            verifierHashBase64 = encoder.encodeToString(hash),
            maskedTail = computeMaskedTail(rawPayload, symbology),
            label = label.trim(),
        )
    }

    /**
     * Constant-time verification of [scanned] against [registered].
     */
    fun matches(
        registered: RegisteredTag.Barcode,
        scanned: ScannedTag.Barcode,
        iterations: Int = DEFAULT_ITERATIONS,
    ): Boolean = matchesRawPayload(
        registered = registered,
        rawPayload = scanned.rawPayload,
        symbology = scanned.symbology,
        iterations = iterations,
    )

    /**
     * Constant-time verification of [rawPayload] + [symbology] against [registered].
     */
    fun matchesRawPayload(
        registered: RegisteredTag.Barcode,
        rawPayload: String,
        symbology: BarcodeSymbology,
        iterations: Int = DEFAULT_ITERATIONS,
    ): Boolean {
        val salt = decodeBase64(registered.saltBase64) ?: return false
        val expectedHash = decodeBase64(registered.verifierHashBase64) ?: return false
        if (salt.isEmpty() || expectedHash.isEmpty()) return false
        val canonical = canonicalize(rawPayload, symbology)
        val candidateHash = deriveVerifierBytes(canonical.toHashInput(), salt, iterations)
        return try {
            MessageDigest.isEqual(expectedHash, candidateHash)
        } finally {
            candidateHash.fill(0)
        }
    }

    fun isValidBase64Verifier(registered: RegisteredTag.Barcode): Boolean {
        val salt = decodeBase64(registered.saltBase64) ?: return false
        val hash = decodeBase64(registered.verifierHashBase64) ?: return false
        return salt.size >= 8 && hash.size == HASH_LENGTH_BITS / 8
    }

    private fun decodeBase64(value: String): ByteArray? {
        if (value.isBlank()) return null
        return try {
            Base64.getDecoder().decode(value)
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun deriveVerifierBytes(input: String, salt: ByteArray, iterations: Int): ByteArray {
        val factory = SecretKeyFactory.getInstance(KDF_ALGORITHM)
        val spec = PBEKeySpec(input.toCharArray(), salt, iterations, HASH_LENGTH_BITS)
        return try {
            factory.generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }
}
