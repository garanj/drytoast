package com.garan.drytoast.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class BarcodeTagValidatorTest {

    @Test
    fun `rejects drytoast deep links across all casing and whitespace variants`() {
        val reservedUris = listOf(
            "drytoast://tag",
            "  DRYTOAST://settings/lock?key=abc  ",
            "DryToast://hardened/disable?key=123",
            "drytoast:anything",
        )
        for (uri in reservedUris) {
            val result = BarcodeTagValidator.validateForRegistration(uri, BarcodeSymbology.QR_CODE)
            assertThat(result).isEqualTo(
                BarcodeTagValidationResult.Rejected(BarcodeTagRejectionReason.RESERVED_DRY_TOAST_URI),
            )
        }
    }

    @Test
    fun `rejects 6-tap Device Owner provisioning JSON, companion console URLs, and backup JSON blobs`() {
        val provisioningJson =
            """{"android.app.extra.PROVISIONING_DEVICE_ADMIN_COMPONENT_NAME":""" +
                """"com.garan.drytoast/.dpc.DryToastDeviceAdminReceiver"}"""
        assertThat(
            BarcodeTagValidator.validateForRegistration(provisioningJson, BarcodeSymbology.QR_CODE),
        ).isEqualTo(
            BarcodeTagValidationResult.Rejected(BarcodeTagRejectionReason.RESERVED_PROVISIONING_PAYLOAD),
        )

        val consoleUrl = "https://drytoast.app/console#unlock"
        assertThat(
            BarcodeTagValidator.validateForRegistration(consoleUrl, BarcodeSymbology.QR_CODE),
        ).isEqualTo(
            BarcodeTagValidationResult.Rejected(BarcodeTagRejectionReason.RESERVED_CONSOLE_URL),
        )

        val backupJson = """{"format":"drytoast-config","version":3,"encrypted":false}"""
        assertThat(
            BarcodeTagValidator.validateForRegistration(backupJson, BarcodeSymbology.QR_CODE),
        ).isEqualTo(
            BarcodeTagValidationResult.Rejected(BarcodeTagRejectionReason.RESERVED_BACKUP_JSON),
        )
    }

    @Test
    fun `rejects blank, control characters, shorter than 4 chars, and longer than 512 chars`() {
        assertThat(
            BarcodeTagValidator.validateForRegistration("   ", BarcodeSymbology.QR_CODE),
        ).isEqualTo(
            BarcodeTagValidationResult.Rejected(BarcodeTagRejectionReason.EMPTY_OR_CONTROL_CHARS),
        )

        assertThat(
            BarcodeTagValidator.validateForRegistration("ABC\u0007DEF", BarcodeSymbology.CODE_128),
        ).isEqualTo(
            BarcodeTagValidationResult.Rejected(BarcodeTagRejectionReason.EMPTY_OR_CONTROL_CHARS),
        )

        assertThat(
            BarcodeTagValidator.validateForRegistration("123", BarcodeSymbology.CODE_128),
        ).isEqualTo(
            BarcodeTagValidationResult.Rejected(BarcodeTagRejectionReason.TOO_SHORT),
        )

        assertThat(
            BarcodeTagValidator.validateForRegistration("X".repeat(513), BarcodeSymbology.QR_CODE),
        ).isEqualTo(
            BarcodeTagValidationResult.Rejected(BarcodeTagRejectionReason.TOO_LONG),
        )
    }

    @Test
    fun `rejects bidirectional Break-Glass and profile barcode collisions including UPC_A vs EAN_13 equivalence`() {
        val breakGlassTag = BarcodeTagHasher.createRegisteredBarcode(
            rawPayload = "012345678905",
            symbology = BarcodeSymbology.UPC_A,
            id = "bg-1",
            iterations = 1_000,
        )

        // Same cereal box scanned as 0-prefixed EAN-13 must collide with Break-Glass UPC-A,
        // even when pbkdf2Iterations is omitted (uses breakGlassTag.kdfIterations)!
        val breakGlassCollision = BarcodeTagValidator.validateForRegistration(
            rawPayload = "0012345678905",
            symbology = BarcodeSymbology.EAN_13,
            reservedBreakGlassBarcode = breakGlassTag,
        )
        assertThat(breakGlassCollision).isEqualTo(
            BarcodeTagValidationResult.Rejected(BarcodeTagRejectionReason.BREAK_GLASS_COLLISION),
        )

        val profileCollision = BarcodeTagValidator.validateForRegistration(
            rawPayload = "0012345678905",
            symbology = BarcodeSymbology.EAN_13,
            reservedProfileBarcodes = listOf(breakGlassTag),
        )
        assertThat(profileCollision).isEqualTo(
            BarcodeTagValidationResult.Rejected(BarcodeTagRejectionReason.PROFILE_TAG_COLLISION),
        )
    }

    @Test
    fun `accepts multi-line and GS1 payloads while blocking BOM zero-width NFKC lookalikes and bidi controls`() {
        val multilineQr = "BEGIN:VCARD\r\nFN:Kitchen Fridge\nTEL:\t0123456789\r\nEND:VCARD"
        assertThat(BarcodeTagValidator.validateForRegistration(multilineQr, BarcodeSymbology.QR_CODE))
            .isInstanceOf(BarcodeTagValidationResult.Valid::class.java)

        val gs1Payload = "0105000168001234\u001D17271231"
        assertThat(BarcodeTagValidator.validateForRegistration(gs1Payload, BarcodeSymbology.CODE_128))
            .isInstanceOf(BarcodeTagValidationResult.Valid::class.java)

        val spoofedReservedUris = listOf(
            "\uFEFFdrytoast://settings/lock",
            "drytoast\u200B://hardened/disable",
            "drytoast\n://scan",
            "ｄｒｙｔｏａｓｔ://settings/lock",
            " ".repeat(5_000) + "drytoast://settings/lock",
        )
        for (spoofed in spoofedReservedUris) {
            assertThat(BarcodeTagValidator.validateForRegistration(spoofed, BarcodeSymbology.QR_CODE))
                .isEqualTo(BarcodeTagValidationResult.Rejected(BarcodeTagRejectionReason.RESERVED_DRY_TOAST_URI))
        }

        for (disallowed in listOf("safe\u202Eevil", "abc\u200Ddef", "abc\u0085def", "abc\u0000def")) {
            assertThat(BarcodeTagValidator.validateForRegistration(disallowed, BarcodeSymbology.QR_CODE))
                .isEqualTo(BarcodeTagValidationResult.Rejected(BarcodeTagRejectionReason.EMPTY_OR_CONTROL_CHARS))
        }
    }

    @Test
    fun `accepts ordinary household barcodes and classifies authenticated runtime rescue QRs`() {
        val validCereal = BarcodeTagValidator.validateForRegistration("5000168001234", BarcodeSymbology.EAN_13)
        assertThat(validCereal).isInstanceOf(BarcodeTagValidationResult.Valid::class.java)

        assertThat(
            BarcodeTagValidator.classifyRuntimeRescueUri(BarcodeTagValidator.RESCUE_SETTINGS_LOCK_URI),
        ).isEqualTo(RuntimeRescueAction.SETTINGS_LOCK)
        assertThat(
            BarcodeTagValidator.classifyRuntimeRescueUri(BarcodeTagValidator.RESCUE_DISABLE_URI),
        ).isEqualTo(RuntimeRescueAction.DISABLE_HARDENED_MODE)
        assertThat(
            BarcodeTagValidator.classifyRuntimeRescueUri("drytoast://settings/lock?key=wrong"),
        ).isNull()
    }
}
