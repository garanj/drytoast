package com.garan.drytoast.barcode

import android.content.Context
import android.hardware.display.DisplayManager
import android.util.Size
import android.view.Display
import android.view.Surface
import androidx.camera.compose.CameraXViewfinder
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceOrientedMeteringPointFactory
import androidx.camera.core.SurfaceRequest
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.camera.viewfinder.compose.MutableCoordinateTransformer
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Observer
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.garan.drytoast.core.model.ScannedTag
import kotlinx.coroutines.CancellationException
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Reason the live camera viewfinder is currently unavailable despite granted runtime `CAMERA` permission.
 */
internal enum class ScannerCameraUnavailableReason {
    /** Camera disabled by Android 12+ Camera Quick Settings privacy toggle, DND, or Device Policy. */
    DISABLED_OR_BLOCKED,

    /** Camera held exclusively by another app or failed to open/bind. */
    IN_USE_OR_UNAVAILABLE,
}

/**
 * Marshals a background-decoded [ScannedTag.Barcode] onto [mainExecutor], checking both
 * [isDisposed] and [isPaused] before posting AND again on the Main thread before invoking
 * [onMainDecoded] so queued frames never fire after a terminal match or screen teardown.
 */
internal fun dispatchDecodedBarcodeOnMain(
    mainExecutor: Executor,
    isDisposed: AtomicBoolean,
    isPaused: AtomicBoolean,
    onMainDecoded: (ScannedTag.Barcode) -> Unit,
    scanned: ScannedTag.Barcode,
) {
    if (isDisposed.get() || isPaused.get()) return
    mainExecutor.execute {
        if (!isDisposed.get() && !isPaused.get()) {
            onMainDecoded(scanned)
        }
    }
}

internal fun resolveCurrentDisplayRotation(context: Context): Int {
    val dm = context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
    return runCatching { dm?.getDisplay(Display.DEFAULT_DISPLAY)?.rotation }
        .getOrNull()
        ?: Surface.ROTATION_0
}

internal fun mapCameraStateErrorToUnavailableReason(errorCode: Int?): ScannerCameraUnavailableReason? =
    when (errorCode) {
        null -> null
        CameraState.ERROR_CAMERA_DISABLED,
        CameraState.ERROR_DO_NOT_DISTURB_MODE_ENABLED,
        -> ScannerCameraUnavailableReason.DISABLED_OR_BLOCKED
        CameraState.ERROR_CAMERA_IN_USE,
        CameraState.ERROR_MAX_CAMERAS_IN_USE,
        CameraState.ERROR_OTHER_RECOVERABLE_ERROR,
        CameraState.ERROR_CAMERA_FATAL_ERROR,
        CameraState.ERROR_STREAM_CONFIG,
        -> ScannerCameraUnavailableReason.IN_USE_OR_UNAVAILABLE
        else -> ScannerCameraUnavailableReason.IN_USE_OR_UNAVAILABLE
    }

/**
 * `1280×720` CameraX preview + [ZxingLumaAnalyzer] binding with center-reticle autofocus and
 * tap-to-focus that selects `DEFAULT_BACK_CAMERA` falling back to `DEFAULT_FRONT_CAMERA`, marshals
 * decoded callbacks onto the Main thread, observes camera privacy/in-use error states, and clears
 * the analyzer before unbinding and shutting down the analysis executor on exit to prevent
 * `RejectedExecutionException` races and keep resting Home PSS `< 30 MB`.
 */
@Composable
internal fun BarcodeScannerCameraPreview(
    requiredConsecutiveMatches: Int,
    isScanningPaused: Boolean,
    torchEnabled: Boolean,
    onTorchAvailableChanged: (Boolean) -> Unit,
    onCameraUnavailableReasonChanged: (ScannerCameraUnavailableReason?) -> Unit,
    onBarcodeDecoded: (ScannedTag.Barcode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val mainExecutor = remember(context) { ContextCompat.getMainExecutor(context) }
    val currentOnDecoded by rememberUpdatedState(onBarcodeDecoded)
    val currentOnTorchAvailable by rememberUpdatedState(onTorchAvailableChanged)
    val currentOnCameraUnavailable by rememberUpdatedState(onCameraUnavailableReasonChanged)

    var surfaceRequest by remember { mutableStateOf<SurfaceRequest?>(null) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    var boundProvider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    var boundPreview by remember { mutableStateOf<Preview?>(null) }
    var boundAnalysis by remember { mutableStateOf<ImageAnalysis?>(null) }
    var boundAnalyzer by remember { mutableStateOf<ZxingLumaAnalyzer?>(null) }
    val coordinateTransformer = remember { MutableCoordinateTransformer() }
    val isDisposed = remember { AtomicBoolean(false) }
    val isPausedRef = remember { AtomicBoolean(isScanningPaused) }
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }

    LaunchedEffect(isScanningPaused) {
        isPausedRef.set(isScanningPaused)
        boundAnalyzer?.isPaused = isScanningPaused
        if (isScanningPaused) {
            runCatching { boundAnalysis?.clearAnalyzer() }
        } else {
            val activeAnalyzer = boundAnalyzer
            if (activeAnalyzer != null && !isDisposed.get()) {
                runCatching { boundAnalysis?.setAnalyzer(analysisExecutor, activeAnalyzer) }
            }
        }
    }

    LaunchedEffect(context, lifecycleOwner, requiredConsecutiveMatches) {
        val provider = try {
            ProcessCameraProvider.awaitInstance(context)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            null
        }
        if (isDisposed.get()) return@LaunchedEffect
        if (provider == null) {
            currentOnCameraUnavailable(ScannerCameraUnavailableReason.IN_USE_OR_UNAVAILABLE)
            return@LaunchedEffect
        }
        boundProvider = provider

        val selector = when {
            runCatching { provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) }.getOrDefault(false) ->
                CameraSelector.DEFAULT_BACK_CAMERA
            runCatching { provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA) }.getOrDefault(false) ->
                CameraSelector.DEFAULT_FRONT_CAMERA
            else -> CameraSelector.DEFAULT_BACK_CAMERA
        }

        val resolutionSelector = ResolutionSelector.Builder()
            .setResolutionStrategy(
                ResolutionStrategy(
                    Size(ZxingLumaAnalyzer.DEFAULT_WIDTH, ZxingLumaAnalyzer.DEFAULT_HEIGHT),
                    ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER,
                ),
            )
            .build()

        val initialRotation = resolveCurrentDisplayRotation(context)
        val preview = Preview.Builder()
            .setResolutionSelector(resolutionSelector)
            .setTargetRotation(initialRotation)
            .build()
            .apply {
                setSurfaceProvider { request ->
                    surfaceRequest = request
                }
            }

        val analyzer = ZxingLumaAnalyzer(
            requiredConsecutiveMatches = requiredConsecutiveMatches,
            repeatEmissionCooldownMillis = ZxingLumaAnalyzer.DEFAULT_REPEAT_EMISSION_COOLDOWN_MILLIS,
            onBarcodeDecoded = { scanned ->
                dispatchDecodedBarcodeOnMain(
                    mainExecutor = mainExecutor,
                    isDisposed = isDisposed,
                    isPaused = isPausedRef,
                    onMainDecoded = { mainScanned -> currentOnDecoded(mainScanned) },
                    scanned = scanned,
                )
            },
        ).also { it.isPaused = isPausedRef.get() }

        val imageAnalysis = ImageAnalysis.Builder()
            .setResolutionSelector(resolutionSelector)
            .setTargetRotation(initialRotation)
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
            .build()
            .apply {
                if (!isPausedRef.get()) {
                    setAnalyzer(analysisExecutor, analyzer)
                }
            }
        val previousAnalysis = boundAnalysis
        runCatching { previousAnalysis?.clearAnalyzer() }
        boundPreview = preview
        boundAnalyzer = analyzer
        boundAnalysis = imageAnalysis

        if (isDisposed.get()) {
            runCatching { imageAnalysis.clearAnalyzer() }
            return@LaunchedEffect
        }

        val bindResult = runCatching {
            provider.unbindAll()
            val camera = provider.bindToLifecycle(lifecycleOwner, selector, preview, imageAnalysis)
            boundCamera = camera
            currentOnTorchAvailable(camera.cameraInfo.hasFlashUnit())
            // Trigger initial center-reticle autofocus & exposure metering so close-up QR codes lock fast.
            val centerPoint = SurfaceOrientedMeteringPointFactory(1f, 1f).createPoint(0.5f, 0.5f)
            val focusAction = FocusMeteringAction.Builder(
                centerPoint,
                FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE,
            ).setAutoCancelDuration(3L, TimeUnit.SECONDS).build()
            runCatching { camera.cameraControl.startFocusAndMetering(focusAction) }
        }
        if (bindResult.isFailure) {
            currentOnCameraUnavailable(ScannerCameraUnavailableReason.IN_USE_OR_UNAVAILABLE)
        }
    }

    DisposableEffect(context, boundPreview, boundAnalysis) {
        val preview = boundPreview
        val analysis = boundAnalysis
        val dm = context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
        if (dm == null || (preview == null && analysis == null)) {
            return@DisposableEffect onDispose {}
        }
        val listener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) = Unit
            override fun onDisplayRemoved(displayId: Int) = Unit
            override fun onDisplayChanged(displayId: Int) {
                if (displayId != Display.DEFAULT_DISPLAY || isDisposed.get()) return
                val nextRotation = resolveCurrentDisplayRotation(context)
                runCatching { preview?.targetRotation = nextRotation }
                runCatching { analysis?.targetRotation = nextRotation }
            }
        }
        runCatching { dm.registerDisplayListener(listener, null) }
        onDispose {
            runCatching { dm.unregisterDisplayListener(listener) }
        }
    }

    DisposableEffect(boundCamera, lifecycleOwner) {
        val camera = boundCamera
        val stateLiveData = camera?.cameraInfo?.cameraState
        val observer = Observer<CameraState> { state ->
            currentOnCameraUnavailable(mapCameraStateErrorToUnavailableReason(state.error?.code))
        }
        stateLiveData?.observe(lifecycleOwner, observer)
        onDispose {
            stateLiveData?.removeObserver(observer)
        }
    }

    LaunchedEffect(boundCamera, torchEnabled) {
        val camera = boundCamera ?: return@LaunchedEffect
        if (camera.cameraInfo.hasFlashUnit()) {
            runCatching { camera.cameraControl.enableTorch(torchEnabled) }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            isDisposed.set(true)
            isPausedRef.set(true)
            boundAnalyzer?.isPaused = true
            runCatching { boundAnalysis?.clearAnalyzer() }
            runCatching { boundProvider?.unbindAll() }
            surfaceRequest = null
            boundCamera = null
            boundPreview = null
            boundAnalysis = null
            boundAnalyzer = null
            currentOnTorchAvailable(false)
            analysisExecutor.shutdown()
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(boundCamera, surfaceRequest) {
                detectTapGestures { offset ->
                    val camera = boundCamera ?: return@detectTapGestures
                    val activeReq = surfaceRequest
                    val point = if (activeReq != null &&
                        activeReq.resolution.width > 0 &&
                        activeReq.resolution.height > 0
                    ) {
                        val surfaceCoords = with(coordinateTransformer) { offset.transform() }
                        SurfaceOrientedMeteringPointFactory(
                            activeReq.resolution.width.toFloat(),
                            activeReq.resolution.height.toFloat(),
                        ).createPoint(surfaceCoords.x, surfaceCoords.y)
                    } else {
                        val width = size.width.toFloat().coerceAtLeast(1f)
                        val height = size.height.toFloat().coerceAtLeast(1f)
                        SurfaceOrientedMeteringPointFactory(width, height).createPoint(offset.x, offset.y)
                    }
                    val action = FocusMeteringAction.Builder(
                        point,
                        FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE,
                    ).setAutoCancelDuration(3L, TimeUnit.SECONDS).build()
                    runCatching { camera.cameraControl.startFocusAndMetering(action) }
                }
            },
    ) {
        val activeRequest = surfaceRequest
        if (activeRequest != null) {
            CameraXViewfinder(
                surfaceRequest = activeRequest,
                coordinateTransformer = coordinateTransformer,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}
