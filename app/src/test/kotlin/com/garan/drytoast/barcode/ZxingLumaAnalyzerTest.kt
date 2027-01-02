package com.garan.drytoast.barcode

import com.garan.drytoast.barcode.ZxingLumaAnalyzer.Companion.toDryToastSymbology
import com.garan.drytoast.core.model.BarcodeSymbology
import com.garan.drytoast.core.model.BarcodeTagHasher
import com.garan.drytoast.core.model.ScannedTag
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import zxingcpp.BarcodeReader

class ZxingLumaAnalyzerTest {

    @Test
    fun `defaultReaderOptions enables native rotation, inversion, downscaling, and exact symbology allowlist`() {
        val options = ZxingLumaAnalyzer.defaultReaderOptions()

        assertThat(options.formats).containsExactly(
            BarcodeReader.Format.QR_CODE,
            BarcodeReader.Format.EAN_13,
            BarcodeReader.Format.EAN_8,
            BarcodeReader.Format.UPC_A,
            BarcodeReader.Format.UPC_E,
            BarcodeReader.Format.CODE_128,
        )
        assertThat(options.tryHarder).isTrue()
        assertThat(options.tryRotate).isTrue()
        assertThat(options.tryInvert).isTrue()
        assertThat(options.tryDownscale).isTrue()
        assertThat(options.maxNumberOfSymbols).isEqualTo(ZxingLumaAnalyzer.MAX_SYMBOLS_PER_FRAME)
        assertThat(options.textMode).isEqualTo(BarcodeReader.TextMode.PLAIN)
    }

    @Test
    fun `maps supported zxing-cpp formats to Dry Toast symbologies and rejects unsupported formats`() {
        assertThat(BarcodeReader.Format.QR_CODE.toDryToastSymbology()).isEqualTo(BarcodeSymbology.QR_CODE)
        assertThat(BarcodeReader.Format.QR_CODE_MODEL_1.toDryToastSymbology()).isEqualTo(BarcodeSymbology.QR_CODE)
        assertThat(BarcodeReader.Format.QR_CODE_MODEL_2.toDryToastSymbology()).isEqualTo(BarcodeSymbology.QR_CODE)
        assertThat(BarcodeReader.Format.EAN_13.toDryToastSymbology()).isEqualTo(BarcodeSymbology.EAN_13)
        assertThat(BarcodeReader.Format.UPC_A.toDryToastSymbology()).isEqualTo(BarcodeSymbology.UPC_A)
        assertThat(BarcodeReader.Format.EAN_8.toDryToastSymbology()).isEqualTo(BarcodeSymbology.EAN_8)
        assertThat(BarcodeReader.Format.UPC_E.toDryToastSymbology()).isEqualTo(BarcodeSymbology.UPC_E)
        assertThat(BarcodeReader.Format.CODE_128.toDryToastSymbology()).isEqualTo(BarcodeSymbology.CODE_128)

        // Unchecksummed or unsupported formats must never pass through
        assertThat(BarcodeReader.Format.ITF.toDryToastSymbology()).isNull()
        assertThat(BarcodeReader.Format.CODABAR.toDryToastSymbology()).isNull()
        assertThat(BarcodeReader.Format.CODE_39.toDryToastSymbology()).isNull()
        assertThat(BarcodeReader.Format.PDF_417.toDryToastSymbology()).isNull()
        assertThat(BarcodeReader.Format.DATA_MATRIX.toDryToastSymbology()).isNull()

        // UPC-A 12-digit barcode matches registered UPC-A tag via GTIN-13 canonicalization
        val upcA = "012345678905"
        val registeredUpc = BarcodeTagHasher.createRegisteredBarcode(
            rawPayload = upcA,
            symbology = BarcodeSymbology.UPC_A,
            id = "upc-test",
            iterations = 1_000,
        )
        assertThat(
            BarcodeTagHasher.matches(
                registered = registeredUpc,
                scanned = ScannedTag.Barcode(upcA, BarcodeSymbology.UPC_A),
                iterations = 1_000,
            ),
        ).isTrue()
    }

    @Test
    fun `registration requires 2 matching frames and resets on different payload`() {
        val emitted = mutableListOf<ScannedTag.Barcode>()
        val regAnalyzer = ZxingLumaAnalyzer(
            requiredConsecutiveMatches = 2,
            onBarcodeDecoded = { emitted += it },
        )

        val frameA = DecodedBarcodeFrame("5000168001234", BarcodeSymbology.EAN_13)
        val frameB = DecodedBarcodeFrame("96385074", BarcodeSymbology.EAN_8)

        // Frame 1 of codeA -> not yet confirmed
        assertThat(regAnalyzer.processDecodedFrame(frameA)).isNull()
        assertThat(emitted).isEmpty()

        // Intervening different codeB -> resets streak for codeA
        assertThat(regAnalyzer.processDecodedFrame(frameB)).isNull()
        assertThat(emitted).isEmpty()

        // Two matching frames of codeA -> confirmed on 2nd frame
        assertThat(regAnalyzer.processDecodedFrame(frameA)).isNull()
        val confirmed = regAnalyzer.processDecodedFrame(frameA)
        assertThat(confirmed).isEqualTo(ScannedTag.Barcode("5000168001234", BarcodeSymbology.EAN_13))
        assertThat(emitted).containsExactly(ScannedTag.Barcode("5000168001234", BarcodeSymbology.EAN_13))
    }

    @Test
    fun `registration tolerates up to 2 brief missed frames without resetting streak`() {
        val emitted = mutableListOf<ScannedTag.Barcode>()
        val regAnalyzer = ZxingLumaAnalyzer(
            requiredConsecutiveMatches = 2,
            maxConsecutiveMissesToKeepCandidate = 2,
            onBarcodeDecoded = { emitted += it },
        )

        val qrFrame = DecodedBarcodeFrame("https://example.org/fridge-qr", BarcodeSymbology.QR_CODE)

        // Hit -> 2 missed frames -> Hit confirms immediately on the 2nd hit
        assertThat(regAnalyzer.processDecodedFrame(qrFrame)).isNull()
        assertThat(regAnalyzer.processDecodedFrame(null)).isNull()
        assertThat(regAnalyzer.processDecodedFrame(null)).isNull()
        val confirmed = regAnalyzer.processDecodedFrame(qrFrame)
        assertThat(confirmed).isEqualTo(ScannedTag.Barcode(qrFrame.rawPayload, BarcodeSymbology.QR_CODE))
        assertThat(emitted).hasSize(1)

        // Hit -> 3 missed frames (> tolerance) resets streak so next Hit needs a fresh 2nd Hit
        assertThat(regAnalyzer.processDecodedFrame(qrFrame)).isNull()
        repeat(3) {
            assertThat(regAnalyzer.processDecodedFrame(null)).isNull()
        }
        assertThat(regAnalyzer.processDecodedFrame(qrFrame)).isNull()
        val confirmedAfterReset = regAnalyzer.processDecodedFrame(qrFrame)
        assertThat(confirmedAfterReset).isEqualTo(ScannedTag.Barcode(qrFrame.rawPayload, BarcodeSymbology.QR_CODE))
        assertThat(emitted).hasSize(2)
    }

    @Test
    fun `repeatEmissionCooldownMillis suppresses 30fps repeats until blank frames and respects isPaused`() {
        var nowMonoMs = 5_000L
        val emitted = mutableListOf<ScannedTag.Barcode>()
        val runtimeAnalyzer = ZxingLumaAnalyzer(
            requiredConsecutiveMatches = 1,
            repeatEmissionCooldownMillis = 1_500L,
            monotonicMillisProvider = { nowMonoMs },
            onBarcodeDecoded = { emitted += it },
        )
        val frame = DecodedBarcodeFrame("5000168001234", BarcodeSymbology.EAN_13)

        // 30 consecutive camera frames over 1 second -> emits EXACTLY ONCE
        repeat(30) {
            runtimeAnalyzer.processDecodedFrame(frame)
            nowMonoMs += 33L
        }
        assertThat(emitted).hasSize(1)

        // Removing the barcode for 2 blank frames clears the repeat cooldown immediately
        runtimeAnalyzer.processDecodedFrame(null)
        runtimeAnalyzer.processDecodedFrame(null)
        runtimeAnalyzer.processDecodedFrame(frame)
        assertThat(emitted).hasSize(2)

        // Once isPaused = true, all subsequent frames are ignored immediately
        runtimeAnalyzer.isPaused = true
        nowMonoMs += 5_000L
        runtimeAnalyzer.processDecodedFrame(frame)
        assertThat(emitted).hasSize(2)
    }

    @Test
    fun `dispatchDecodedBarcodeOnMain marshals background worker onto main queue and drops queued frames on pause`() {
        val mainQueue = ArrayDeque<Runnable>()
        val queuedMainExecutor = java.util.concurrent.Executor { runnable -> mainQueue.addLast(runnable) }
        val isDisposed = java.util.concurrent.atomic.AtomicBoolean(false)
        val isPaused = java.util.concurrent.atomic.AtomicBoolean(false)
        val delivered = mutableListOf<ScannedTag.Barcode>()
        val sample = ScannedTag.Barcode("5000168001234", BarcodeSymbology.EAN_13)

        // Background camera thread posts TWO frames before the main thread drains its queue
        val bgPool = java.util.concurrent.Executors.newSingleThreadExecutor()
        try {
            repeat(2) {
                bgPool.submit {
                    dispatchDecodedBarcodeOnMain(
                        mainExecutor = queuedMainExecutor,
                        isDisposed = isDisposed,
                        isPaused = isPaused,
                        onMainDecoded = { scanned ->
                            delivered += scanned
                            // Frame 1 marks scanning paused on Main thread (terminal match accepted)
                            isPaused.set(true)
                        },
                        scanned = sample,
                    )
                }.get()
            }
        } finally {
            bgPool.shutdown()
        }

        // Both runnables were enqueued prior to frame 1 running, yet draining mainQueue delivers ONLY frame 1
        assertThat(mainQueue).hasSize(2)
        while (mainQueue.isNotEmpty()) {
            mainQueue.removeFirst().run()
        }
        assertThat(delivered).containsExactly(sample)
    }
}
