package com.garan.drytoast.core.backup

import com.garan.drytoast.core.model.StagedSettingsSnapshot
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.AEADBadTagException

/**
 * Categorized failure reasons returned by [ConfigBackupCodec.decode].
 */
enum class ConfigImportError {
    /** Input string is empty or blank. */
    EMPTY_INPUT,

    /** Input exceeds the maximum permitted backup size. */
    INPUT_TOO_LARGE,

    /** Input is not valid JSON or does not match the expected JSON structure. */
    INVALID_JSON,

    /** The `"format"` header is missing or does not equal `"drytoast-config"`. */
    UNSUPPORTED_FORMAT,

    /** The `"version"` header is missing or not supported by this version of Dry Toast. */
    UNSUPPORTED_VERSION,

    /** Plaintext envelope (`encrypted = false`) is missing the `"config"` object. */
    MISSING_CONFIG_PAYLOAD,

    /** Encrypted envelope (`encrypted = true`) is missing the `"crypto"` object. */
    MISSING_CRYPTO_PAYLOAD,

    /** Encrypted envelope specifies an unsupported KDF, cipher, or iteration count. */
    UNSUPPORTED_CRYPTO_PARAMETERS,

    /** Base64 decoding failed or salt/IV/ciphertext byte lengths are invalid. */
    CORRUPT_CRYPTO_DATA,

    /** AES-GCM authentication failed due to an incorrect passphrase or modified ciphertext/IV/salt. */
    INVALID_PASSPHRASE_OR_TAMPERED,

    /** Decoded configuration contains invalid enum names, out-of-range values, duplicates, or dangling references. */
    INVALID_CONFIG_VALUES,
}

/**
 * Outcome of decoding a Dry Toast JSON configuration backup via [ConfigBackupCodec.decode].
 */
sealed interface ConfigImportResult {
    /**
     * Configuration decoded and validated cleanly.
     * [sourceVersion] records the backup envelope schema version (`1` or `2`) so callers can
     * warn when importing a v1 backup (which predates Managed App Restrictions) over existing rules.
     */
    data class Success(
        val snapshot: StagedSettingsSnapshot,
        val sourceVersion: Int = ConfigBackupCodec.CURRENT_VERSION,
    ) : ConfigImportResult

    /** Valid encrypted backup envelope detected; caller must prompt for a passphrase and retry. */
    data object PassphraseRequired : ConfigImportResult

    /** Backup could not be decoded or validated. */
    data class Error(val reason: ConfigImportError, val detail: String) : ConfigImportResult
}

/**
 * Pure-Kotlin versioned JSON serializer and optional AES-256-GCM encryptor for Dry Toast
 * configuration backups ([StagedSettingsSnapshot]).
 *
 * Uses zero `android.*` imports and zero external cryptography dependencies:
 * - KDF: `PBKDF2WithHmacSHA256` with 16-byte random salt and 256-bit derived key.
 * - Cipher: `AES/GCM/NoPadding` with 12-byte random IV, 128-bit auth tag, and version-bound AAD.
 */
class ConfigBackupCodec(
    private val pbkdf2Iterations: Int = DEFAULT_PBKDF2_ITERATIONS,
    private val secureRandom: SecureRandom = SecureRandom(),
) {
    init {
        require(pbkdf2Iterations in MIN_PBKDF2_ITERATIONS..MAX_PBKDF2_ITERATIONS) {
            "pbkdf2Iterations must be in $MIN_PBKDF2_ITERATIONS..$MAX_PBKDF2_ITERATIONS, was $pbkdf2Iterations"
        }
    }

    private val json = Json {
        prettyPrint = true
        encodeDefaults = true
        ignoreUnknownKeys = true
        explicitNulls = false
    }

    /**
     * Encodes [snapshot] into a versioned JSON backup string.
     *
     * When [passphrase] is `null` or empty, exports plaintext (`encrypted = false`).
     * When [passphrase] is non-empty, encrypts the serialized config JSON with AES-256-GCM
     * derived via PBKDF2-HMAC-SHA256 (`encrypted = true`).
     */
    fun encode(snapshot: StagedSettingsSnapshot, passphrase: String? = null): String {
        val configDto = snapshot.toDto()
        if (passphrase.isNullOrEmpty()) {
            val envelope = ConfigBackupEnvelopeDto(
                format = FORMAT_ID,
                version = CURRENT_VERSION,
                encrypted = false,
                config = configDto,
            )
            return json.encodeToString(ConfigBackupEnvelopeDto.serializer(), envelope)
        }

        val plaintextBytes = json.encodeToString(ConfigPayloadDto.serializer(), configDto)
            .toByteArray(Charsets.UTF_8)
        val salt = ByteArray(SALT_LENGTH_BYTES).also { secureRandom.nextBytes(it) }
        val iv = ByteArray(IV_LENGTH_BYTES).also { secureRandom.nextBytes(it) }
        val ciphertext = ConfigBackupCrypto.encryptAesGcm(
            plaintext = plaintextBytes,
            passphrase = passphrase,
            salt = salt,
            iv = iv,
            iterations = pbkdf2Iterations,
            aadBytes = ConfigBackupCrypto.aadBytesForVersion(CURRENT_VERSION),
        )

        val encoder = Base64.getEncoder()
        val envelope = ConfigBackupEnvelopeDto(
            format = FORMAT_ID,
            version = CURRENT_VERSION,
            encrypted = true,
            crypto = CryptoEnvelopeDto(
                kdf = KDF_ALGORITHM,
                iterations = pbkdf2Iterations,
                cipher = CIPHER_TRANSFORMATION,
                salt = encoder.encodeToString(salt),
                iv = encoder.encodeToString(iv),
                ciphertext = encoder.encodeToString(ciphertext),
            ),
        )
        return json.encodeToString(ConfigBackupEnvelopeDto.serializer(), envelope)
    }

    /**
     * Decodes and validates a Dry Toast JSON backup string.
     *
     * Returns [ConfigImportResult.PassphraseRequired] when the envelope is valid and encrypted
     * (`encrypted = true`) but [passphrase] is `null` or empty.
     */
    fun decode(rawJson: String, passphrase: String? = null): ConfigImportResult {
        if (rawJson.isBlank()) {
            return ConfigImportResult.Error(
                reason = ConfigImportError.EMPTY_INPUT,
                detail = "Configuration file is empty.",
            )
        }
        if (rawJson.length > MAX_INPUT_CHARS) {
            return ConfigImportResult.Error(
                reason = ConfigImportError.INPUT_TOO_LARGE,
                detail = "Configuration file exceeds maximum size (${MAX_INPUT_CHARS / 1024} KB).",
            )
        }

        val envelope = try {
            json.decodeFromString(ConfigBackupEnvelopeDto.serializer(), rawJson)
        } catch (e: SerializationException) {
            return ConfigImportResult.Error(
                reason = ConfigImportError.INVALID_JSON,
                detail = "Malformed JSON: ${e.message ?: "unexpected syntax"}",
            )
        } catch (e: IllegalArgumentException) {
            return ConfigImportResult.Error(
                reason = ConfigImportError.INVALID_JSON,
                detail = "Malformed JSON: ${e.message ?: "invalid structure"}",
            )
        }

        if (envelope.format != FORMAT_ID) {
            return ConfigImportResult.Error(
                reason = ConfigImportError.UNSUPPORTED_FORMAT,
                detail = "Unsupported format '${envelope.format ?: "<missing>"}'. Expected '$FORMAT_ID'.",
            )
        }
        val version = envelope.version
        if (version == null || version !in MIN_SUPPORTED_VERSION..CURRENT_VERSION) {
            return ConfigImportResult.Error(
                reason = ConfigImportError.UNSUPPORTED_VERSION,
                detail = "Unsupported backup version '${version ?: "<missing>"}'. " +
                    "Expected $MIN_SUPPORTED_VERSION..$CURRENT_VERSION.",
            )
        }

        val configDto: ConfigPayloadDto = if (envelope.encrypted) {
            val crypto = envelope.crypto ?: return ConfigImportResult.Error(
                reason = ConfigImportError.MISSING_CRYPTO_PAYLOAD,
                detail = "Encrypted backup is missing the 'crypto' block.",
            )
            val cryptoValidationError = validateCryptoParams(crypto)
            if (cryptoValidationError != null) return cryptoValidationError

            if (passphrase.isNullOrEmpty()) {
                return ConfigImportResult.PassphraseRequired
            }

            val salt = ConfigBackupCrypto.decodeBase64(crypto.salt)
                ?: return ConfigImportResult.Error(
                    reason = ConfigImportError.CORRUPT_CRYPTO_DATA,
                    detail = "Invalid Base64 in 'crypto.salt'.",
                )
            val iv = ConfigBackupCrypto.decodeBase64(crypto.iv)
                ?: return ConfigImportResult.Error(
                    reason = ConfigImportError.CORRUPT_CRYPTO_DATA,
                    detail = "Invalid Base64 in 'crypto.iv'.",
                )
            val ciphertext = ConfigBackupCrypto.decodeBase64(crypto.ciphertext)
                ?: return ConfigImportResult.Error(
                    reason = ConfigImportError.CORRUPT_CRYPTO_DATA,
                    detail = "Invalid Base64 in 'crypto.ciphertext'.",
                )

            if (salt.size < MIN_SALT_LENGTH_BYTES) {
                return ConfigImportResult.Error(
                    reason = ConfigImportError.CORRUPT_CRYPTO_DATA,
                    detail = "Salt must be at least $MIN_SALT_LENGTH_BYTES bytes, was ${salt.size}.",
                )
            }
            if (iv.size != IV_LENGTH_BYTES) {
                return ConfigImportResult.Error(
                    reason = ConfigImportError.CORRUPT_CRYPTO_DATA,
                    detail = "IV must be exactly $IV_LENGTH_BYTES bytes, was ${iv.size}.",
                )
            }
            if (ciphertext.size < GCM_TAG_LENGTH_BYTES) {
                return ConfigImportResult.Error(
                    reason = ConfigImportError.CORRUPT_CRYPTO_DATA,
                    detail = "Ciphertext is truncated (fewer than $GCM_TAG_LENGTH_BYTES auth tag bytes).",
                )
            }

            val decryptedBytes = try {
                ConfigBackupCrypto.decryptAesGcm(
                    ciphertext = ciphertext,
                    passphrase = passphrase,
                    salt = salt,
                    iv = iv,
                    iterations = crypto.iterations,
                    aadBytes = ConfigBackupCrypto.aadBytesForVersion(version),
                )
            } catch (_: AEADBadTagException) {
                return ConfigImportResult.Error(
                    reason = ConfigImportError.INVALID_PASSPHRASE_OR_TAMPERED,
                    detail = "Incorrect passphrase or backup file has been tampered with.",
                )
            } catch (e: GeneralSecurityException) {
                return ConfigImportResult.Error(
                    reason = ConfigImportError.INVALID_PASSPHRASE_OR_TAMPERED,
                    detail = "Decryption failed: ${e.message ?: "security error"}",
                )
            }

            val decryptedText = decryptedBytes.toString(Charsets.UTF_8)
            try {
                json.decodeFromString(ConfigPayloadDto.serializer(), decryptedText)
            } catch (e: SerializationException) {
                return ConfigImportResult.Error(
                    reason = ConfigImportError.INVALID_JSON,
                    detail = "Decrypted payload is not valid configuration JSON: ${e.message ?: "syntax error"}",
                )
            } catch (e: IllegalArgumentException) {
                return ConfigImportResult.Error(
                    reason = ConfigImportError.INVALID_JSON,
                    detail = "Decrypted payload is not valid configuration JSON: ${e.message ?: "invalid structure"}",
                )
            }
        } else {
            envelope.config ?: return ConfigImportResult.Error(
                reason = ConfigImportError.MISSING_CONFIG_PAYLOAD,
                detail = "Unencrypted backup is missing the 'config' block.",
            )
        }

        return try {
            ConfigImportResult.Success(snapshot = configDto.toDomain(), sourceVersion = version)
        } catch (e: ConfigValidationException) {
            ConfigImportResult.Error(
                reason = ConfigImportError.INVALID_CONFIG_VALUES,
                detail = e.message ?: "Invalid configuration values.",
            )
        } catch (e: IllegalArgumentException) {
            ConfigImportResult.Error(
                reason = ConfigImportError.INVALID_CONFIG_VALUES,
                detail = e.message ?: "Invalid configuration values.",
            )
        }
    }

    private fun validateCryptoParams(crypto: CryptoEnvelopeDto): ConfigImportResult.Error? {
        if (crypto.kdf != KDF_ALGORITHM) {
            return ConfigImportResult.Error(
                reason = ConfigImportError.UNSUPPORTED_CRYPTO_PARAMETERS,
                detail = "Unsupported KDF '${crypto.kdf}'. Expected '$KDF_ALGORITHM'.",
            )
        }
        if (crypto.cipher != CIPHER_TRANSFORMATION) {
            return ConfigImportResult.Error(
                reason = ConfigImportError.UNSUPPORTED_CRYPTO_PARAMETERS,
                detail = "Unsupported cipher '${crypto.cipher}'. Expected '$CIPHER_TRANSFORMATION'.",
            )
        }
        if (crypto.iterations !in MIN_PBKDF2_ITERATIONS..MAX_PBKDF2_ITERATIONS) {
            return ConfigImportResult.Error(
                reason = ConfigImportError.UNSUPPORTED_CRYPTO_PARAMETERS,
                detail = "Unsupported PBKDF2 iterations ${crypto.iterations} " +
                    "(allowed: $MIN_PBKDF2_ITERATIONS..$MAX_PBKDF2_ITERATIONS).",
            )
        }
        return null
    }

    companion object {
        const val FORMAT_ID = "drytoast-config"
        const val MIN_SUPPORTED_VERSION = 1
        const val CURRENT_VERSION = 2
        const val KDF_ALGORITHM = "PBKDF2WithHmacSHA256"
        const val CIPHER_TRANSFORMATION = "AES/GCM/NoPadding"
        const val DEFAULT_PBKDF2_ITERATIONS = 210_000
        const val MIN_PBKDF2_ITERATIONS = 1_000
        const val MAX_PBKDF2_ITERATIONS = 1_000_000
        const val SALT_LENGTH_BYTES = 16
        const val MIN_SALT_LENGTH_BYTES = 16
        const val IV_LENGTH_BYTES = 12
        const val KEY_LENGTH_BITS = 256
        const val GCM_TAG_LENGTH_BITS = 128
        const val GCM_TAG_LENGTH_BYTES = GCM_TAG_LENGTH_BITS / 8
        const val MAX_INPUT_CHARS = 2 * 1024 * 1024
    }
}
