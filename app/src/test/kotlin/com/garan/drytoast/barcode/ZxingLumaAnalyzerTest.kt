package com.garan.drytoast.barcode

import com.garan.drytoast.core.model.BarcodeSymbology
import com.garan.drytoast.core.model.BarcodeTagHasher
import com.garan.drytoast.core.model.ScannedTag
import com.google.common.truth.Truth.assertThat
import com.google.zxing.BarcodeFormat
import com.google.zxing.MultiFormatWriter
import com.google.zxing.common.BitMatrix
import org.junit.Test
import java.nio.ByteBuffer

class ZxingLumaAnalyzerTest {

    private val writer = MultiFormatWriter()

    @Test
    fun `decodes 0-degree horizontal and 90-degree portrait 1D household barcodes and QR codes`() {
        val analyzer = ZxingLumaAnalyzer(requiredConsecutiveMatches = 1)

        val cases = listOf(
            Triple("https://example.org/cereal-fridge", BarcodeFormat.QR_CODE, BarcodeSymbology.QR_CODE),
            Triple("5000168001234", BarcodeFormat.EAN_13, BarcodeSymbology.EAN_13),
            Triple("96385074", BarcodeFormat.EAN_8, BarcodeSymbology.EAN_8),
            Triple("04252614", BarcodeFormat.UPC_E, BarcodeSymbology.UPC_E),
            Triple("FRIDGE-LOCK-42", BarcodeFormat.CODE_128, BarcodeSymbology.CODE_128),
        )

        for ((payload, zxingFormat, expectedSymbology) in cases) {
            val matrix0 = renderMatrix(payload, zxingFormat)

            // 1. 0-degree horizontal frame
            val frame0 = matrixToYuvBuffer(matrix0, width = 640, height = 480, rowStride = 640)
            val decoded0 = analyzer.decodeLumaFrame(frame0, width = 640, height = 480, rowStride = 640)
            assertThat(decoded0).isNotNull()
            assertThat(decoded0!!.rawPayload).isEqualTo(payload)
            assertThat(decoded0.symbology).isEqualTo(expectedSymbology)

            // 2. 90-degree rotated portrait frame (vertical 1D bars!)
            val matrix90 = rotateMatrix90CounterClockwise(matrix0)
            val frame90 = matrixToYuvBuffer(matrix90, width = 640, height = 480, rowStride = 640)
            val decoded90 = analyzer.decodeLumaFrame(frame90, width = 640, height = 480, rowStride = 640)
            assertThat(decoded90).isNotNull()
            assertThat(decoded90!!.rawPayload).isEqualTo(payload)
            assertThat(decoded90.symbology).isEqualTo(expectedSymbology)
        }

        // UPC-A 12-digit barcode rendered at 0° and 90° matches registered UPC-A tag via GTIN-13 canonicalization
        val upcA = "012345678905"
        val registeredUpc = BarcodeTagHasher.createRegisteredBarcode(
            rawPayload = upcA,
            symbology = BarcodeSymbology.UPC_A,
            id = "upc-test",
            iterations = 1_000,
        )
        val upcMatrix90 = rotateMatrix90CounterClockwise(renderMatrix(upcA, BarcodeFormat.UPC_A))
        val upcFrame90 = matrixToYuvBuffer(upcMatrix90, width = 640, height = 480, rowStride = 640)
        val decodedUpc = analyzer.decodeLumaFrame(upcFrame90, width = 640, height = 480, rowStride = 640)
        assertThat(decodedUpc).isNotNull()
        assertThat(
            BarcodeTagHasher.matches(
                registered = registeredUpc,
                scanned = ScannedTag.Barcode(decodedUpc!!.rawPayload, decodedUpc.symbology),
                iterations = 1_000,
            ),
        ).isTrue()
    }

    @Test
    fun `padded ISP rowStride with unpadded final row decodes without shear or BufferUnderflowException`() {
        val analyzer = ZxingLumaAnalyzer(requiredConsecutiveMatches = 1)
        val payload = "5000168001234"
        val matrix = renderMatrix(payload, BarcodeFormat.EAN_13)

        val width = 640
        val height = 480
        val rowStride = 768 // Typical 128-byte aligned Qualcomm/Tensor ISP stride

        // Exact capacity omits trailing padding on the final row: rowStride * (height - 1) + width
        val unpaddedFinalRowBuffer = matrixToYuvBuffer(
            matrix = matrix,
            width = width,
            height = height,
            rowStride = rowStride,
            omitFinalRowPadding = true,
        )
        assertThat(unpaddedFinalRowBuffer.remaining()).isEqualTo(rowStride * (height - 1) + width)

        val decoded = analyzer.decodeLumaFrame(
            yBuffer = unpaddedFinalRowBuffer,
            width = width,
            height = height,
            rowStride = rowStride,
        )
        assertThat(decoded).isEqualTo(DecodedBarcodeFrame(payload, BarcodeSymbology.EAN_13))
    }

    @Test
    fun `registration requires 2 consecutive matching frames while runtime matches on 1 frame and reuses scratch`() {
        val emitted = mutableListOf<ScannedTag.Barcode>()
        val regAnalyzer = ZxingLumaAnalyzer(
            requiredConsecutiveMatches = 2,
            onBarcodeDecoded = { emitted += it },
        )

        val codeA = "5000168001234"
        val codeB = "96385074"
        val bufA = matrixToYuvBuffer(renderMatrix(codeA, BarcodeFormat.EAN_13), 640, 480, 640)
        val bufB = matrixToYuvBuffer(renderMatrix(codeB, BarcodeFormat.EAN_8), 640, 480, 640)
        val blankBuf = ByteBuffer.allocate(640 * 480).apply {
            for (i in 0 until 640 * 480) put(i, 0xFF.toByte())
        }

        // Frame 1 of codeA -> not yet confirmed
        assertThat(regAnalyzer.processLumaFrame(bufA.duplicate(), 640, 480, 640)).isNull()
        assertThat(emitted).isEmpty()

        // Intervening different codeB -> resets streak for codeA!
        assertThat(regAnalyzer.processLumaFrame(bufB.duplicate(), 640, 480, 640)).isNull()
        assertThat(emitted).isEmpty()

        // Intervening blank frame -> resets streak for codeB!
        assertThat(regAnalyzer.processLumaFrame(blankBuf.duplicate(), 640, 480, 640)).isNull()

        // Two consecutive frames of codeA -> confirmed on 2nd frame!
        assertThat(regAnalyzer.processLumaFrame(bufA.duplicate(), 640, 480, 640)).isNull()
        val confirmed = regAnalyzer.processLumaFrame(bufA.duplicate(), 640, 480, 640)
        assertThat(confirmed).isEqualTo(ScannedTag.Barcode(codeA, BarcodeSymbology.EAN_13))
        assertThat(emitted).containsExactly(ScannedTag.Barcode(codeA, BarcodeSymbology.EAN_13))

        // Zero scratch buffer reallocations across 10 consecutive 640x480 frames
        val initialAllocs = regAnalyzer.scratchAllocationCountForTesting
        repeat(10) {
            regAnalyzer.decodeLumaFrame(bufA.duplicate(), 640, 480, 640)
        }
        assertThat(regAnalyzer.scratchAllocationCountForTesting).isEqualTo(initialAllocs)
        assertThat(initialAllocs).isEqualTo(0)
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
        val code = "5000168001234"
        val frame = matrixToYuvBuffer(renderMatrix(code, BarcodeFormat.EAN_13), 640, 480, 640)
        val blank = ByteBuffer.allocate(640 * 480).apply {
            for (i in 0 until 640 * 480) put(i, 0xFF.toByte())
        }

        // 30 consecutive camera frames over 1 second -> emits EXACTLY ONCE!
        repeat(30) {
            runtimeAnalyzer.processLumaFrame(frame.duplicate(), 640, 480, 640)
            nowMonoMs += 33L
        }
        assertThat(emitted).hasSize(1)

        // Removing the barcode for 2 blank frames clears the repeat cooldown immediately
        runtimeAnalyzer.processLumaFrame(blank.duplicate(), 640, 480, 640)
        runtimeAnalyzer.processLumaFrame(blank.duplicate(), 640, 480, 640)
        runtimeAnalyzer.processLumaFrame(frame.duplicate(), 640, 480, 640)
        assertThat(emitted).hasSize(2)

        // Once isPaused = true, all subsequent frames are ignored immediately
        runtimeAnalyzer.isPaused = true
        nowMonoMs += 5_000L
        runtimeAnalyzer.processLumaFrame(frame.duplicate(), 640, 480, 640)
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

        // Both runnables were enqueued prior to frame 1 running, yet draining mainQueue delivers ONLY frame 1!
        assertThat(mainQueue).hasSize(2)
        while (mainQueue.isNotEmpty()) {
            mainQueue.removeFirst().run()
        }
        assertThat(delivered).containsExactly(sample)
    }

    private fun renderMatrix(payload: String, format: BarcodeFormat): BitMatrix = when (format) {
        BarcodeFormat.QR_CODE -> writer.encode(payload, format, 260, 260)
        else -> writer.encode(payload, format, 360, 140)
    }

    private fun rotateMatrix90CounterClockwise(src: BitMatrix): BitMatrix {
        val dst = BitMatrix(src.height, src.width)
        for (y in 0 until src.height) {
            for (x in 0 until src.width) {
                if (src.get(x, y)) {
                    dst.set(y, src.width - 1 - x)
                }
            }
        }
        return dst
    }

    private fun matrixToYuvBuffer(
        matrix: BitMatrix,
        width: Int,
        height: Int,
        rowStride: Int,
        omitFinalRowPadding: Boolean = false,
    ): ByteBuffer {
        val capacity = if (omitFinalRowPadding) {
            rowStride * (height - 1) + width
        } else {
            rowStride * height
        }
        val bytes = ByteArray(capacity) { 0xF0.toByte() } // Crisp white paper background
        val offsetX = ((width - matrix.width) / 2).coerceAtLeast(0)
        val offsetY = ((height - matrix.height) / 2).coerceAtLeast(0)

        for (my in 0 until matrix.height) {
            val dstY = offsetY + my
            if (dstY >= height) break
            val rowStart = dstY * rowStride
            for (mx in 0 until matrix.width) {
                val dstX = offsetX + mx
                if (dstX >= width) break
                bytes[rowStart + dstX] = if (matrix.get(mx, my)) 0x10.toByte() else 0xF0.toByte()
            }
        }
        // Fill rowStride padding bytes with synthetic junk noise to catch any stride bug immediately
        for (y in 0 until height) {
            val padEnd = if (omitFinalRowPadding && y == height - 1) width else rowStride
            val rowStart = y * rowStride
            for (x in width until padEnd) {
                bytes[rowStart + x] = ((x * 37 + y * 13) and 0xFF).toByte()
            }
        }
        return ByteBuffer.wrap(bytes)
    }
}
