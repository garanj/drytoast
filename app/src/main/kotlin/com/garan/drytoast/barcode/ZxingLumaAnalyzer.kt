package com.garan.drytoast.barcode

import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.garan.drytoast.core.model.BarcodeSymbology
import com.garan.drytoast.core.model.ScannedTag
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.Reader
import com.google.zxing.ReaderException
import com.google.zxing.Result
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.oned.Code128Reader
import com.google.zxing.oned.EAN13Reader
import com.google.zxing.oned.EAN8Reader
import com.google.zxing.oned.UPCEReader
import com.google.zxing.qrcode.QRCodeReader
import java.nio.ByteBuffer
import java.util.EnumMap
import kotlin.math.abs

/**
 * Decoded optical frame before consecutive-frame confirmation gating.
 */
data class DecodedBarcodeFrame(val rawPayload: String, val symbology: BarcodeSymbology)

/**
 * Zero-GMS, allocation-reusing dual-orientation (`0°` + `90°`) CameraX YUV luma analyzer backed
 * directly by pure-Java ZXing readers (`[QRCodeReader, EAN13Reader, EAN8Reader, UPCEReader, Code128Reader]`).
 *
 * - Compacts `yPlane` row-by-row using `rowStride` so padded ISP buffers (e.g. `rowStride = 768`
 *   for `640×480`) and unpadded final rows (`rowStride * (height - 1) + width`) never shear or
 *   throw [java.nio.BufferUnderflowException].
 * - Transposes into a second preallocated `height × width` scratch buffer when `0°` misses so
 *   vertical 1D household barcodes decode reliably in portrait and landscape without per-frame
 *   `ByteArray` allocations.
 * - Avoids `MultiFormatReader` so R8 strips unused symbologies and unchecksummed `ITF`/`CODABAR`/`CODE_39`
 *   never hallucinate false reads off stripes or blinds.
 */
class ZxingLumaAnalyzer(
    private val requiredConsecutiveMatches: Int = 1,
    private val repeatEmissionCooldownMillis: Long = 0L,
    private val monotonicMillisProvider: () -> Long = { System.nanoTime() / 1_000_000L },
    private val onBarcodeDecoded: (ScannedTag.Barcode) -> Unit = {},
) : ImageAnalysis.Analyzer {

    init {
        require(requiredConsecutiveMatches >= 1) {
            "requiredConsecutiveMatches must be >= 1, was $requiredConsecutiveMatches"
        }
        require(repeatEmissionCooldownMillis >= 0L) {
            "repeatEmissionCooldownMillis must be >= 0, was $repeatEmissionCooldownMillis"
        }
    }

    @Volatile
    var isPaused: Boolean = false

    private val qrReader = QRCodeReader()
    private val oneDReaders: Array<Reader> = arrayOf(
        EAN13Reader(),
        EAN8Reader(),
        UPCEReader(),
        Code128Reader(),
    )
    private val decodeHints: Map<DecodeHintType, Any> = EnumMap<DecodeHintType, Any>(DecodeHintType::class.java).apply {
        put(DecodeHintType.TRY_HARDER, java.lang.Boolean.TRUE)
    }

    private var luma0Scratch = ByteArray(DEFAULT_WIDTH * DEFAULT_HEIGHT)
    private var luma90Scratch = ByteArray(DEFAULT_WIDTH * DEFAULT_HEIGHT)

    private var candidatePayload: String? = null
    private var candidateSymbology: BarcodeSymbology? = null
    private var consecutiveMatches: Int = 0
    private var lastEmittedPayload: String? = null
    private var lastEmittedSymbology: BarcodeSymbology? = null
    private var lastEmittedMonoMillis: Long = 0L
    private var consecutiveBlankFrames: Int = 0

    internal var scratchAllocationCountForTesting: Int = 0
        private set

    override fun analyze(image: ImageProxy) {
        try {
            val planes = image.planes
            if (planes.isEmpty()) return
            val yPlane = planes[0]
            processLumaFrame(
                yBuffer = yPlane.buffer,
                width = image.width,
                height = image.height,
                rowStride = yPlane.rowStride,
                pixelStride = yPlane.pixelStride,
            )
        } finally {
            image.close()
        }
    }

    /**
     * Processes a single YUV Y-plane frame, applying [requiredConsecutiveMatches] confirmation
     * gating and invoking [onBarcodeDecoded] when confirmed. Returns the confirmed [ScannedTag.Barcode]
     * if emitted on this frame, or `null` otherwise.
     */
    fun processLumaFrame(
        yBuffer: ByteBuffer,
        width: Int,
        height: Int,
        rowStride: Int,
        pixelStride: Int = 1,
    ): ScannedTag.Barcode? {
        if (isPaused) return null
        val decoded = decodeLumaFrame(
            yBuffer = yBuffer,
            width = width,
            height = height,
            rowStride = rowStride,
            pixelStride = pixelStride,
        )
        if (decoded == null) {
            resetConfirmationState()
            consecutiveBlankFrames++
            if (consecutiveBlankFrames >= BLANK_FRAMES_TO_CLEAR_REPEAT_COOLDOWN) {
                lastEmittedPayload = null
                lastEmittedSymbology = null
            }
            return null
        }

        consecutiveBlankFrames = 0
        if (repeatEmissionCooldownMillis > 0L &&
            decoded.rawPayload == lastEmittedPayload &&
            decoded.symbology == lastEmittedSymbology
        ) {
            val elapsed = abs(monotonicMillisProvider() - lastEmittedMonoMillis)
            if (elapsed < repeatEmissionCooldownMillis) {
                return null
            }
        }

        if (decoded.rawPayload == candidatePayload && decoded.symbology == candidateSymbology) {
            consecutiveMatches++
        } else {
            candidatePayload = decoded.rawPayload
            candidateSymbology = decoded.symbology
            consecutiveMatches = 1
        }

        if (consecutiveMatches >= requiredConsecutiveMatches) {
            resetConfirmationState()
            lastEmittedPayload = decoded.rawPayload
            lastEmittedSymbology = decoded.symbology
            lastEmittedMonoMillis = monotonicMillisProvider()
            val confirmed = ScannedTag.Barcode(
                rawPayload = decoded.rawPayload,
                symbology = decoded.symbology,
            )
            onBarcodeDecoded(confirmed)
            return confirmed
        }
        return null
    }

    /**
     * Pure-JVM dual-orientation (`0°` + `90°`) luma decoder operating on reused scratch buffers.
     */
    fun decodeLumaFrame(
        yBuffer: ByteBuffer,
        width: Int,
        height: Int,
        rowStride: Int,
        pixelStride: Int = 1,
    ): DecodedBarcodeFrame? {
        if (width <= 0 || height <= 0 || rowStride < width || pixelStride <= 0) return null
        val framePixelCount = width * height
        ensureScratchCapacity(framePixelCount)

        if (!compactLumaPlane(yBuffer, width, height, rowStride, pixelStride, luma0Scratch)) {
            return null
        }

        // 1. 0° pass: QR (orientation-invariant) + horizontal 1D barcodes
        val bitmap0 = BinaryBitmap(
            HybridBinarizer(
                PlanarYUVLuminanceSource(luma0Scratch, width, height, 0, 0, width, height, false),
            ),
        )
        decodeWithReader(qrReader, bitmap0)?.let { return it }
        for (reader in oneDReaders) {
            decodeWithReader(reader, bitmap0)?.let { return it }
        }

        // 2. 90° clockwise pass: vertical 1D household barcodes held in portrait
        transpose90Clockwise(
            src = luma0Scratch,
            width = width,
            height = height,
            dst = luma90Scratch,
        )
        val bitmap90 = BinaryBitmap(
            HybridBinarizer(
                PlanarYUVLuminanceSource(luma90Scratch, height, width, 0, 0, height, width, false),
            ),
        )
        for (reader in oneDReaders) {
            decodeWithReader(reader, bitmap90)?.let { return it }
        }

        return null
    }

    fun resetConfirmationState() {
        candidatePayload = null
        candidateSymbology = null
        consecutiveMatches = 0
    }

    private fun ensureScratchCapacity(requiredSize: Int) {
        if (luma0Scratch.size < requiredSize) {
            luma0Scratch = ByteArray(requiredSize)
            scratchAllocationCountForTesting++
        }
        if (luma90Scratch.size < requiredSize) {
            luma90Scratch = ByteArray(requiredSize)
            scratchAllocationCountForTesting++
        }
    }

    private fun compactLumaPlane(
        yBuffer: ByteBuffer,
        width: Int,
        height: Int,
        rowStride: Int,
        pixelStride: Int,
        dst: ByteArray,
    ): Boolean {
        val dup = yBuffer.duplicate()
        val requiredLastByteExclusive = if (pixelStride == 1) {
            rowStride * (height - 1) + width
        } else {
            rowStride * (height - 1) + (width - 1) * pixelStride + 1
        }
        if (dup.remaining() < requiredLastByteExclusive) return false

        val basePos = dup.position()
        if (pixelStride == 1 && rowStride == width) {
            dup.get(dst, 0, width * height)
            return true
        }
        if (pixelStride == 1) {
            var dstOffset = 0
            for (row in 0 until height) {
                dup.position(basePos + row * rowStride)
                dup.get(dst, dstOffset, width)
                dstOffset += width
            }
            return true
        }
        var dstIdx = 0
        for (row in 0 until height) {
            val rowBase = basePos + row * rowStride
            for (col in 0 until width) {
                dst[dstIdx++] = dup.get(rowBase + col * pixelStride)
            }
        }
        return true
    }

    private fun transpose90Clockwise(src: ByteArray, width: Int, height: Int, dst: ByteArray) {
        var srcOffset = 0
        for (y in 0 until height) {
            val dstCol = height - 1 - y
            for (x in 0 until width) {
                dst[x * height + dstCol] = src[srcOffset + x]
            }
            srcOffset += width
        }
    }

    private fun decodeWithReader(reader: Reader, bitmap: BinaryBitmap): DecodedBarcodeFrame? = try {
        val result: Result = reader.decode(bitmap, decodeHints)
        val text = result.text
        val symbology = result.barcodeFormat.toDryToastSymbology()
        if (!text.isNullOrEmpty() && symbology != null) {
            DecodedBarcodeFrame(rawPayload = text, symbology = symbology)
        } else {
            null
        }
    } catch (_: ReaderException) {
        null
    } catch (_: Exception) {
        null
    } finally {
        reader.reset()
    }

    companion object {
        const val DEFAULT_WIDTH = 640
        const val DEFAULT_HEIGHT = 480
        const val DEFAULT_REPEAT_EMISSION_COOLDOWN_MILLIS = 1_500L
        const val BLANK_FRAMES_TO_CLEAR_REPEAT_COOLDOWN = 2

        private fun BarcodeFormat.toDryToastSymbology(): BarcodeSymbology? = when (this) {
            BarcodeFormat.QR_CODE -> BarcodeSymbology.QR_CODE
            BarcodeFormat.EAN_13 -> BarcodeSymbology.EAN_13
            BarcodeFormat.UPC_A -> BarcodeSymbology.UPC_A
            BarcodeFormat.EAN_8 -> BarcodeSymbology.EAN_8
            BarcodeFormat.UPC_E -> BarcodeSymbology.UPC_E
            BarcodeFormat.CODE_128 -> BarcodeSymbology.CODE_128
            else -> null
        }
    }
}
