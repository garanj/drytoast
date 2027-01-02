package com.garan.drytoast.barcode

import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.garan.drytoast.core.model.BarcodeSymbology
import com.garan.drytoast.core.model.ScannedTag
import zxingcpp.BarcodeReader
import kotlin.math.abs

/**
 * Decoded optical frame before consecutive-frame confirmation gating.
 */
data class DecodedBarcodeFrame(val rawPayload: String, val symbology: BarcodeSymbology)

/**
 * Zero-GMS CameraX YUV luma analyzer backed natively by `zxing-cpp` ([BarcodeReader]).
 *
 * - Reads directly from CameraX's `YUV_420_888` Y-plane `ByteBuffer` via JNI with native stride
 *   handling, multi-orientation (`tryRotate`), inversion (`tryInvert`), downscaling
 *   (`tryDownscale`), and `tryHarder` enabled — eliminating per-frame JVM byte copies and
 *   manual 90° transpose scratch buffers.
 * - Restricts symbologies strictly to `[QR_CODE, EAN_13, EAN_8, UPC_A, UPC_E, CODE_128]` so
 *   unchecksummed `ITF`/`CODABAR`/`CODE_39` never hallucinate false reads off stripes or blinds.
 * - Lazily instantiates [BarcodeReader] so `libzxingcpp_android.so` is never loaded until the
 *   first live scanner frame arrives (zero impact on Home screen cold start).
 */
class ZxingLumaAnalyzer(
    private val requiredConsecutiveMatches: Int = 1,
    private val repeatEmissionCooldownMillis: Long = 0L,
    private val maxConsecutiveMissesToKeepCandidate: Int = DEFAULT_MAX_MISSES_TO_KEEP_CANDIDATE,
    private val monotonicMillisProvider: () -> Long = { System.nanoTime() / 1_000_000L },
    private val frameDecoder: ((ImageProxy) -> DecodedBarcodeFrame?)? = null,
    private val onBarcodeDecoded: (ScannedTag.Barcode) -> Unit = {},
) : ImageAnalysis.Analyzer {

    init {
        require(requiredConsecutiveMatches >= 1) {
            "requiredConsecutiveMatches must be >= 1, was $requiredConsecutiveMatches"
        }
        require(repeatEmissionCooldownMillis >= 0L) {
            "repeatEmissionCooldownMillis must be >= 0, was $repeatEmissionCooldownMillis"
        }
        require(maxConsecutiveMissesToKeepCandidate >= 0) {
            "maxConsecutiveMissesToKeepCandidate must be >= 0, was $maxConsecutiveMissesToKeepCandidate"
        }
    }

    @Volatile
    var isPaused: Boolean = false

    private val nativeReader: BarcodeReader by lazy {
        BarcodeReader(defaultReaderOptions())
    }

    private var candidatePayload: String? = null
    private var candidateSymbology: BarcodeSymbology? = null
    private var consecutiveMatches: Int = 0
    private var lastEmittedPayload: String? = null
    private var lastEmittedSymbology: BarcodeSymbology? = null
    private var lastEmittedMonoMillis: Long = 0L
    private var consecutiveBlankFrames: Int = 0

    override fun analyze(image: ImageProxy) {
        try {
            if (isPaused) return
            val decoded = frameDecoder?.invoke(image) ?: decodeWithNativeReader(image)
            processDecodedFrame(decoded)
        } finally {
            image.close()
        }
    }

    /**
     * Applies [requiredConsecutiveMatches] confirmation gating (tolerating up to
     * [maxConsecutiveMissesToKeepCandidate] dropped frames) and [repeatEmissionCooldownMillis]
     * suppression to a decoded frame, invoking [onBarcodeDecoded] when confirmed.
     */
    fun processDecodedFrame(decoded: DecodedBarcodeFrame?): ScannedTag.Barcode? {
        if (isPaused) return null
        if (decoded == null) {
            consecutiveBlankFrames++
            if (consecutiveBlankFrames > maxConsecutiveMissesToKeepCandidate) {
                resetConfirmationState()
            }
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

    fun resetConfirmationState() {
        candidatePayload = null
        candidateSymbology = null
        consecutiveMatches = 0
    }

    private fun decodeWithNativeReader(image: ImageProxy): DecodedBarcodeFrame? = try {
        val results = nativeReader.read(image)
        selectClosestValidFrame(
            results = results,
            frameWidth = image.width,
            frameHeight = image.height,
        )
    } catch (_: Exception) {
        null
    }

    companion object {
        const val DEFAULT_WIDTH = 1280
        const val DEFAULT_HEIGHT = 720
        const val MAX_SYMBOLS_PER_FRAME = 4
        const val DEFAULT_REPEAT_EMISSION_COOLDOWN_MILLIS = 1_500L
        const val BLANK_FRAMES_TO_CLEAR_REPEAT_COOLDOWN = 2
        const val DEFAULT_MAX_MISSES_TO_KEEP_CANDIDATE = 2

        internal fun defaultReaderOptions(): BarcodeReader.Options = BarcodeReader.Options(
            formats = setOf(
                BarcodeReader.Format.QR_CODE,
                BarcodeReader.Format.EAN_13,
                BarcodeReader.Format.EAN_8,
                BarcodeReader.Format.UPC_A,
                BarcodeReader.Format.UPC_E,
                BarcodeReader.Format.CODE_128,
            ),
            tryHarder = true,
            tryRotate = true,
            tryInvert = true,
            tryDownscale = true,
            maxNumberOfSymbols = MAX_SYMBOLS_PER_FRAME,
            textMode = BarcodeReader.TextMode.PLAIN,
        )

        /**
         * Selects the valid decoded symbol whose 4-corner bounding quad centroid lies closest to
         * the frame center `(frameWidth / 2, frameHeight / 2)` so peripheral marketing QR codes on
         * retail packaging never starve the centered barcode inside the user's aiming reticle.
         */
        internal fun selectClosestValidFrame(
            results: List<BarcodeReader.Result>,
            frameWidth: Int,
            frameHeight: Int,
        ): DecodedBarcodeFrame? {
            if (results.isEmpty()) return null
            val centerX = frameWidth * 0.5
            val centerY = frameHeight * 0.5
            var bestFrame: DecodedBarcodeFrame? = null
            var bestDistSq = Double.POSITIVE_INFINITY
            for (result in results) {
                if (result.error != null) continue
                val text = result.text
                val symbology = result.format.toDryToastSymbology()
                if (text.isNullOrEmpty() || symbology == null) continue
                val pos = result.position
                val cx = (pos.topLeft.x + pos.topRight.x + pos.bottomRight.x + pos.bottomLeft.x) * 0.25
                val cy = (pos.topLeft.y + pos.topRight.y + pos.bottomRight.y + pos.bottomLeft.y) * 0.25
                val dx = cx - centerX
                val dy = cy - centerY
                val distSq = dx * dx + dy * dy
                if (bestFrame == null || distSq < bestDistSq) {
                    bestDistSq = distSq
                    bestFrame = DecodedBarcodeFrame(rawPayload = text, symbology = symbology)
                }
            }
            return bestFrame
        }

        internal fun BarcodeReader.Format.toDryToastSymbology(): BarcodeSymbology? = when (this) {
            BarcodeReader.Format.QR_CODE,
            BarcodeReader.Format.QR_CODE_MODEL_1,
            BarcodeReader.Format.QR_CODE_MODEL_2,
            -> BarcodeSymbology.QR_CODE
            BarcodeReader.Format.EAN_13 -> BarcodeSymbology.EAN_13
            BarcodeReader.Format.UPC_A -> BarcodeSymbology.UPC_A
            BarcodeReader.Format.EAN_8 -> BarcodeSymbology.EAN_8
            BarcodeReader.Format.UPC_E -> BarcodeSymbology.UPC_E
            BarcodeReader.Format.CODE_128 -> BarcodeSymbology.CODE_128
            else -> null
        }
    }
}
