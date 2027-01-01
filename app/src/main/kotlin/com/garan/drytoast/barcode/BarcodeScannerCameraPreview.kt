package com.garan.drytoast.barcode

import android.util.Size
import androidx.camera.compose.CameraXViewfinder
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceRequest
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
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
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Observer
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.garan.drytoast.core.model.ScannedTag
import java.util.concurrent.Executors

/**
 * Low-footprint `640×480` CameraX preview + [ZxingLumaAnalyzer] binding that selects
 * `DEFAULT_BACK_CAMERA` falling back to `DEFAULT_FRONT_CAMERA`, observes Android 12+
 * `CameraState.ERROR_CAMERA_DISABLED` (global Camera Quick Settings privacy mute), and
 * deterministically unbinds all surfaces and shuts down the analysis executor on exit to keep
 * resting Home PSS `< 30 MB`.
 */
@Composable
internal fun BarcodeScannerCameraPreview(
    requiredConsecutiveMatches: Int,
    torchEnabled: Boolean,
    onTorchAvailableChanged: (Boolean) -> Unit,
    onCameraDisabledByPrivacyToggleChanged: (Boolean) -> Unit,
    onBarcodeDecoded: (ScannedTag.Barcode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnDecoded by rememberUpdatedState(onBarcodeDecoded)
    val currentOnTorchAvailable by rememberUpdatedState(onTorchAvailableChanged)
    val currentOnCameraDisabled by rememberUpdatedState(onCameraDisabledByPrivacyToggleChanged)

    var surfaceRequest by remember { mutableStateOf<SurfaceRequest?>(null) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    var boundProvider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }

    LaunchedEffect(context, lifecycleOwner, requiredConsecutiveMatches) {
        val provider = runCatching { ProcessCameraProvider.awaitInstance(context) }.getOrNull()
            ?: return@LaunchedEffect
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
                    ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER,
                ),
            )
            .build()

        val preview = Preview.Builder()
            .setResolutionSelector(resolutionSelector)
            .build()
            .apply {
                setSurfaceProvider { request ->
                    surfaceRequest = request
                }
            }

        val imageAnalysis = ImageAnalysis.Builder()
            .setResolutionSelector(resolutionSelector)
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
            .build()
            .apply {
                setAnalyzer(
                    analysisExecutor,
                    ZxingLumaAnalyzer(
                        requiredConsecutiveMatches = requiredConsecutiveMatches,
                        onBarcodeDecoded = { scanned -> currentOnDecoded(scanned) },
                    ),
                )
            }

        runCatching {
            provider.unbindAll()
            val camera = provider.bindToLifecycle(lifecycleOwner, selector, preview, imageAnalysis)
            boundCamera = camera
            currentOnTorchAvailable(camera.cameraInfo.hasFlashUnit())
        }
    }

    DisposableEffect(boundCamera, lifecycleOwner) {
        val camera = boundCamera
        val stateLiveData = camera?.cameraInfo?.cameraState
        val observer = Observer<CameraState> { state ->
            val errCode = state.error?.code
            currentOnCameraDisabled(errCode == CameraState.ERROR_CAMERA_DISABLED)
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
            runCatching { boundProvider?.unbindAll() }
            surfaceRequest = null
            boundCamera = null
            currentOnTorchAvailable(false)
            analysisExecutor.shutdown()
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        val activeRequest = surfaceRequest
        if (activeRequest != null) {
            CameraXViewfinder(
                surfaceRequest = activeRequest,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}
