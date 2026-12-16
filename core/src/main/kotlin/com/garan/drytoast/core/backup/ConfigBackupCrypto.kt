package com.garan.drytoast.core.backup

import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Pure-JVM PBKDF2-HMAC-SHA256 + AES-256-GCM cryptographic primitives for [ConfigBackupCodec].
 */
internal object ConfigBackupCrypto {

    fun decodeBase64(value: String): ByteArray? {
        if (value.isBlank()) return null
        return try {
            Base64.getDecoder().decode(value)
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    fun aadBytesForVersion(version: Int): ByteArray =
        "${ConfigBackupCodec.FORMAT_ID}:v$version".toByteArray(Charsets.UTF_8)

    fun encryptAesGcm(
        plaintext: ByteArray,
        passphrase: String,
        salt: ByteArray,
        iv: ByteArray,
        iterations: Int,
        aadBytes: ByteArray,
    ): ByteArray {
        val keyBytes = deriveKeyBytes(passphrase, salt, iterations)
        return try {
            val cipher = Cipher.getInstance(ConfigBackupCodec.CIPHER_TRANSFORMATION)
            cipher.init(
                Cipher.ENCRYPT_MODE,
                SecretKeySpec(keyBytes, "AES"),
                GCMParameterSpec(ConfigBackupCodec.GCM_TAG_LENGTH_BITS, iv),
            )
            cipher.updateAAD(aadBytes)
            cipher.doFinal(plaintext)
        } finally {
            keyBytes.fill(0)
        }
    }

    fun decryptAesGcm(
        ciphertext: ByteArray,
        passphrase: String,
        salt: ByteArray,
        iv: ByteArray,
        iterations: Int,
        aadBytes: ByteArray,
    ): ByteArray {
        val keyBytes = deriveKeyBytes(passphrase, salt, iterations)
        return try {
            val cipher = Cipher.getInstance(ConfigBackupCodec.CIPHER_TRANSFORMATION)
            cipher.init(
                Cipher.DECRYPT_MODE,
                SecretKeySpec(keyBytes, "AES"),
                GCMParameterSpec(ConfigBackupCodec.GCM_TAG_LENGTH_BITS, iv),
            )
            cipher.updateAAD(aadBytes)
            cipher.doFinal(ciphertext)
        } finally {
            keyBytes.fill(0)
        }
    }

    private fun deriveKeyBytes(passphrase: String, salt: ByteArray, iterations: Int): ByteArray {
        val factory = SecretKeyFactory.getInstance(ConfigBackupCodec.KDF_ALGORITHM)
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, iterations, ConfigBackupCodec.KEY_LENGTH_BITS)
        return try {
            factory.generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }
}
