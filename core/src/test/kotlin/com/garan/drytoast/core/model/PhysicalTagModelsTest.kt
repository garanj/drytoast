package com.garan.drytoast.core.model

import com.garan.drytoast.core.backup.ConfigBackupCodec
import com.garan.drytoast.core.backup.ConfigImportResult
import com.garan.drytoast.core.cascading.CascadingResolutionEngine
import com.garan.drytoast.core.cascading.NfcTapOutcome
import com.garan.drytoast.core.port.ProfileCapabilityChecker
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class PhysicalTagModelsTest {

    @Test
    fun `salted PBKDF2 barcode verifier matches canonical payload and never leaks raw digits in backup`() {
        val cerealEan = "5000168001234"
        val barcodeTag = BarcodeTagHasher.createRegisteredBarcode(
            rawPayload = cerealEan,
            symbology = BarcodeSymbology.EAN_13,
            label = "Fridge Weetabix",
            id = "tag-cereal-1",
            iterations = BarcodeTagHasher.DEFAULT_ITERATIONS,
        )

        assertThat(barcodeTag.tagId).isEqualTo("bc:tag-cereal-1")
        assertThat(barcodeTag.maskedTail).isEqualTo("••••1234")
        assertThat(barcodeTag.saltBase64).doesNotContain(cerealEan)
        assertThat(barcodeTag.verifierHashBase64).doesNotContain(cerealEan)

        assertThat(
            BarcodeTagHasher.matches(
                registered = barcodeTag,
                scanned = ScannedTag.Barcode(cerealEan, BarcodeSymbology.EAN_13),
            ),
        ).isTrue()
        assertThat(
            BarcodeTagHasher.matches(
                registered = barcodeTag,
                scanned = ScannedTag.Barcode("5000168001235", BarcodeSymbology.EAN_13),
            ),
        ).isFalse()

        // Verify unencrypted JSON backup never contains raw barcode digits
        val breakGlassEan = "5000168009995"
        val breakGlassTag = BarcodeTagHasher.createRegisteredBarcode(
            rawPayload = breakGlassEan,
            symbology = BarcodeSymbology.EAN_13,
            label = "Safe Emergency",
            id = "tag-bg-1",
            iterations = BarcodeTagHasher.DEFAULT_ITERATIONS,
        )
        val snapshot = StagedSettingsSnapshot(
            general = GeneralSettings(breakGlassBarcodeTag = breakGlassTag),
            savedTriggers = listOf(
                SavedTrigger(
                    id = "t-cereal",
                    name = "Fridge",
                    trigger = ProfileTrigger.Nfc(NfcTrigger(barcodeTags = listOf(barcodeTag))),
                ),
            ),
        )
        val codec = ConfigBackupCodec(pbkdf2Iterations = 1_000)
        val exportedJson = codec.encode(snapshot)
        assertThat(exportedJson).doesNotContain(cerealEan)
        assertThat(exportedJson).doesNotContain(breakGlassEan)

        val decoded = (codec.decode(exportedJson) as ConfigImportResult.Success).snapshot
        assertThat(decoded.general.breakGlassBarcodeTag).isEqualTo(breakGlassTag)
        val decodedTrigger = (decoded.savedTriggers.single().trigger as ProfileTrigger.Nfc).nfc
        assertThat(decodedTrigger.barcodeTags).containsExactly(barcodeTag)
    }

    @Test
    fun `12-digit UPC_A and 0-prefixed 13-digit EAN_13 canonicalize to identical GTIN13 verifier`() {
        val upcA = "012345678905"
        val ean13ZeroPrefixed = "0012345678905"

        val registeredAsUpc = BarcodeTagHasher.createRegisteredBarcode(
            rawPayload = upcA,
            symbology = BarcodeSymbology.UPC_A,
            id = "gtin-upc",
            iterations = 1_000,
        )
        assertThat(
            BarcodeTagHasher.matches(
                registered = registeredAsUpc,
                scanned = ScannedTag.Barcode(ean13ZeroPrefixed, BarcodeSymbology.EAN_13),
                iterations = 1_000,
            ),
        ).isTrue()

        val registeredAsEan = BarcodeTagHasher.createRegisteredBarcode(
            rawPayload = ean13ZeroPrefixed,
            symbology = BarcodeSymbology.EAN_13,
            id = "gtin-ean",
            iterations = 1_000,
        )
        assertThat(
            BarcodeTagHasher.matches(
                registered = registeredAsEan,
                scanned = ScannedTag.Barcode(upcA, BarcodeSymbology.UPC_A),
                iterations = 1_000,
            ),
        ).isTrue()
    }

    @Test
    fun `maskedTail omits trailing digits on short EAN_8 and UPC_E codes and scales on longer payloads`() {
        assertThat(BarcodeTagHasher.computeMaskedTail("96385074", BarcodeSymbology.EAN_8)).isEqualTo("••••")
        assertThat(BarcodeTagHasher.computeMaskedTail("04252614", BarcodeSymbology.UPC_E)).isEqualTo("••••")
        assertThat(BarcodeTagHasher.computeMaskedTail("SHORT123", BarcodeSymbology.CODE_128)).isEqualTo("••••")
        assertThat(BarcodeTagHasher.computeMaskedTail("MEDIUM1234", BarcodeSymbology.CODE_128)).isEqualTo("••••34")
        assertThat(BarcodeTagHasher.computeMaskedTail("5000168001234", BarcodeSymbology.EAN_13)).isEqualTo("••••1234")
        assertThat(
            BarcodeTagHasher.computeMaskedTail("https://example.org/fridge-lock\n", BarcodeSymbology.QR_CODE),
        ).isEqualTo("••••lock")
    }

    @Test
    fun `persisted kdfIterations verifies custom iteration counts and rejects out-of-bounds backups`() {
        val customIterTag = BarcodeTagHasher.createRegisteredBarcode(
            rawPayload = "5000168001234",
            symbology = BarcodeSymbology.EAN_13,
            id = "tag-custom-kdf",
            iterations = 25_000,
        )
        assertThat(customIterTag.kdfIterations).isEqualTo(25_000)

        // Verify matches() uses the tag's own persisted kdfIterations (25_000), not DEFAULT_ITERATIONS (10_000)!
        assertThat(
            BarcodeTagHasher.matches(
                registered = customIterTag,
                scanned = ScannedTag.Barcode("5000168001234", BarcodeSymbology.EAN_13),
            ),
        ).isTrue()

        val codec = ConfigBackupCodec(pbkdf2Iterations = 1_000)
        val json = codec.encode(StagedSettingsSnapshot(general = GeneralSettings(breakGlassBarcodeTag = customIterTag)))
        val decoded = (codec.decode(json) as ConfigImportResult.Success).snapshot.general.breakGlassBarcodeTag!!
        assertThat(decoded.kdfIterations).isEqualTo(25_000)
        assertThat(
            BarcodeTagHasher.matches(
                registered = decoded,
                scanned = ScannedTag.Barcode("5000168001234", BarcodeSymbology.EAN_13),
            ),
        ).isTrue()

        // Malicious backup attempting CPU DoS with kdfIterations = 999_999_999 is rejected cleanly
        val tamperedDoSJson = json.replace("\"kdfIterations\": 25000", "\"kdfIterations\": 999999999")
            .replace("\"kdfIterations\":25000", "\"kdfIterations\":999999999")
        assertThat(codec.decode(tamperedDoSJson) is ConfigImportResult.Success).isFalse()
    }

    @Test
    fun `ScannedTag channel isolation blocks QR code containing registered NFC UID or NFC Break-Glass UID`() {
        val engine = CascadingResolutionEngine()
        val nfcUid = "04:A2:3F:8B:1C:90:80"
        val breakGlassUid = "04:FF:EE:DD:CC:BB:AA"

        val trigger = SavedTrigger(
            id = "desk-nfc",
            name = "Desk",
            trigger = ProfileTrigger.Nfc(
                NfcTrigger(
                    tags = listOf(NfcTagEntry(uid = nfcUid, label = "Sticker")),
                    mode = NfcTriggerMode.TOGGLE_ON_TAP,
                ),
            ),
        )
        val profile = CustomProfile(
            id = "focus",
            name = "Focus",
            enabled = true,
            trigger = null,
            activationRules = listOf(TriggerRule(listOf("desk-nfc"))),
            defaultRule = ProfileDefaultRule.BLOCK_ALL,
        )

        // Camera scan of a QR code containing the exact NFC UID string MUST NOT match NFC trigger or Break-Glass
        assertThat(
            engine.matchesBreakGlassTag(
                scannedTag = ScannedTag.Barcode(rawPayload = breakGlassUid, symbology = BarcodeSymbology.QR_CODE),
                registeredBreakGlassUid = breakGlassUid,
                registeredBreakGlassBarcode = null,
            ),
        ).isFalse()

        val spoofAttempt = engine.processTagScan(
            scannedTag = ScannedTag.Barcode(rawPayload = nfcUid, symbology = BarcodeSymbology.QR_CODE),
            savedTriggers = listOf(trigger),
            customProfiles = listOf(profile),
            currentDay = DayOfWeek.MONDAY,
            currentTime = TimeOfDay(10, 0),
        )
        assertThat(spoofAttempt.outcome).isEqualTo(NfcTapOutcome.UNRECOGNIZED_TAG)
        assertThat(spoofAttempt.updatedLatches).isEmpty()

        // Genuine hardware NFC tap matches immediately
        val realNfcTap = engine.processTagScan(
            scannedTag = ScannedTag.Nfc(rawUid = nfcUid),
            savedTriggers = listOf(trigger),
            customProfiles = listOf(profile),
            currentDay = DayOfWeek.MONDAY,
            currentTime = TimeOfDay(10, 0),
        )
        assertThat(realNfcTap.outcome).isEqualTo(NfcTapOutcome.LATCHED_ON)
    }

    @Test
    fun `mixed NFC and Barcode trigger satisfies hardware capability via NFC OR CAMERA disjunction`() {
        val barcodeTag = BarcodeTagHasher.createRegisteredBarcode(
            rawPayload = "5000168001234",
            symbology = BarcodeSymbology.EAN_13,
            id = "bc-1",
            iterations = 1_000,
        )
        val mixedTrigger = SavedTrigger(
            id = "mixed-tag",
            name = "Fridge",
            trigger = ProfileTrigger.Nfc(
                NfcTrigger(
                    tags = listOf(NfcTagEntry("04:A2:3F:8B")),
                    barcodeTags = listOf(barcodeTag),
                    mode = NfcTriggerMode.AUTO_LOCK,
                ),
            ),
        )
        val profile = CustomProfile(
            id = "night",
            name = "Night",
            enabled = true,
            trigger = null,
            activationRules = listOf(TriggerRule(listOf("mixed-tag"))),
        )

        // 1. Camera-only phone (no NFC, Camera granted, Exact Alarm granted) -> ZERO capability issues!
        val cameraOnlyChecker = ProfileCapabilityChecker { cap ->
            cap == ProfileCapability.CAMERA_ACCESS || cap == ProfileCapability.EXACT_ALARM
        }
        assertThat(cameraOnlyChecker.findCapabilityIssues(listOf(profile), listOf(mixedTrigger))).isEmpty()

        // 2. NFC-only device (NFC enabled, no Camera, Exact Alarm granted) -> ZERO capability issues!
        val nfcOnlyChecker = ProfileCapabilityChecker { cap ->
            cap == ProfileCapability.NFC_HARDWARE_ENABLED || cap == ProfileCapability.EXACT_ALARM
        }
        assertThat(nfcOnlyChecker.findCapabilityIssues(listOf(profile), listOf(mixedTrigger))).isEmpty()

        // 3. Neither NFC nor Camera available -> reports missing hardware capabilities
        val neitherChecker = ProfileCapabilityChecker { cap -> cap == ProfileCapability.EXACT_ALARM }
        val issues = neitherChecker.findCapabilityIssues(listOf(profile), listOf(mixedTrigger))
        assertThat(issues).hasSize(1)
        assertThat(issues.single().missingCapabilities).containsExactly(
            ProfileCapability.NFC_HARDWARE_ENABLED,
            ProfileCapability.CAMERA_ACCESS,
        )
    }
}
