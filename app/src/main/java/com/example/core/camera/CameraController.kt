package com.example.core.camera

import android.content.Context
import android.util.Log
import androidx.camera.core.AspectRatio
import androidx.camera.core.Camera
import androidx.camera.core.CameraEffect
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.Preview
import androidx.camera.core.UseCaseGroup
import androidx.camera.core.ViewPort
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.VideoCapture
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.example.core.graphics.AnalogSurfaceProcessor
import com.example.core.model.AdaptiveQualityTier
import com.example.core.model.CameraAspectRatio
import com.example.core.model.CameraCapabilities
import com.example.core.model.CaptureMode
import com.example.core.model.EffectParameters
import com.example.core.model.FlashMode
import com.example.core.model.VideoQualityTier
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Owns CameraX session lifecycle separately from Compose UI.
 * Binds real Preview + ImageCapture or VideoCapture with a shared GLSL CameraEffect
 * so live analog looks reach both viewfinder and recorded media directly.
 */
class CameraController(
    private val context: Context,
    private val onCapabilitiesUpdated: (CameraCapabilities) -> Unit,
    private val onError: (String) -> Unit,
    private val onFrameTimeMs: (Float) -> Unit = {},
) {
    private val mainExecutor = ContextCompat.getMainExecutor(context)
    private val captureExecutor = Executors.newSingleThreadExecutor()

    private var cameraProvider: ProcessCameraProvider? = null
    private var activeCamera: Camera? = null
    var imageCapture: ImageCapture? = null
        private set
    var videoCapture: VideoCapture<Recorder>? = null
        private set
    private var previewUseCase: Preview? = null

    val surfaceProcessor = AnalogSurfaceProcessor(
        onProcessingError = { err -> Log.e(TAG, "SurfaceProcessor error: $err") },
        onFrameTimeMs = onFrameTimeMs,
    )

    /** True when the device couldn't bind CameraEffect to VideoCapture and requires post-process export. */
    var videoRequiresPostProcess: Boolean = false
        private set

    private var isFrontCamera: Boolean = false

    fun updateEffectParameters(params: EffectParameters) {
        surfaceProcessor.updateParameters(params)
    }

    fun setBypassOriginal(bypass: Boolean) {
        surfaceProcessor.setBypassOriginal(bypass)
    }

    fun setQualityTier(tier: AdaptiveQualityTier) {
        surfaceProcessor.setQualityTier(tier)
    }

    fun getCaptureExecutor() = captureExecutor

    suspend fun bindCamera(
        lifecycleOwner: LifecycleOwner,
        previewView: PreviewView,
        mode: CaptureMode,
        frontCamera: Boolean,
        aspectRatio: CameraAspectRatio,
        videoQuality: VideoQualityTier,
        flashMode: FlashMode,
    ) {
        isFrontCamera = frontCamera
        val provider = cameraProvider ?: obtainProvider().also { cameraProvider = it }
        val selector = if (frontCamera && runCatching { provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA) }.getOrDefault(false)) {
            CameraSelector.DEFAULT_FRONT_CAMERA
        } else {
            isFrontCamera = false
            CameraSelector.DEFAULT_BACK_CAMERA
        }

        val cxAspect = when (aspectRatio) {
            CameraAspectRatio.RATIO_16_9, CameraAspectRatio.RATIO_9_16 -> AspectRatio.RATIO_16_9
            else -> AspectRatio.RATIO_4_3
        }
        val resolutionSelector = ResolutionSelector.Builder()
            .setAspectRatioStrategy(
                AspectRatioStrategy(cxAspect, AspectRatioStrategy.FALLBACK_RULE_AUTO),
            )
            .build()

        val preview = Preview.Builder()
            .setResolutionSelector(resolutionSelector)
            .build()
            .also { it.surfaceProvider = previewView.surfaceProvider }
        previewUseCase = preview

        val viewPort = previewView.viewPort
            ?: ViewPort.Builder(
                android.util.Rational(aspectRatio.portraitWidthOverHeight().times(1000).toInt().coerceAtLeast(1), 1000),
                previewView.display?.rotation ?: android.view.Surface.ROTATION_0,
            ).build()

        val bound = runCatching {
            provider.unbindAll()
            if (mode == CaptureMode.PHOTO) {
                val imgCap = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                    .setResolutionSelector(resolutionSelector)
                    .setFlashMode(mapFlashMode(flashMode))
                    .build()
                imageCapture = imgCap
                videoCapture = null
                videoRequiresPostProcess = false

                // Try attaching live GPU analog effect directly to Preview
                val previewEffect = AnalogCameraEffect(
                    targets = CameraEffect.PREVIEW,
                    executor = surfaceProcessor.glExecutor,
                    surfaceProcessor = surfaceProcessor,
                    errorListener = { t ->
                        Log.e(TAG, "Preview CameraEffect error", t)
                    },
                )

                val group = UseCaseGroup.Builder()
                    .addUseCase(preview)
                    .addUseCase(imgCap)
                    .setViewPort(viewPort)
                    .addEffect(previewEffect)
                    .build()
                provider.bindToLifecycle(lifecycleOwner, selector, group)
            } else {
                val targetInfo = provider.availableCameraInfos.firstOrNull { info ->
                    val targetFacing = if (isFrontCamera) {
                        CameraSelector.LENS_FACING_FRONT
                    } else {
                        CameraSelector.LENS_FACING_BACK
                    }
                    info.lensFacing == targetFacing
                }
                val recorder = if (targetInfo != null && CameraCapabilityManager.hasCamcorderProfiles(targetInfo)) {
                    val supported = CameraCapabilityManager.supportedVideoQualities(targetInfo)
                    val chosenTier = if (supported.contains(videoQuality)) videoQuality else supported.first()
                    val q = CameraCapabilityManager.toCameraXQuality(chosenTier)
                    val qualitySelector = QualitySelector.from(q, FallbackStrategy.lowerQualityOrHigherThan(q))
                    Recorder.Builder()
                        .setQualitySelector(qualitySelector)
                        .build()
                } else {
                    Recorder.Builder().build()
                }
                val vidCap = VideoCapture.withOutput(recorder)
                videoCapture = vidCap
                imageCapture = null

                // Prefer real-time analog GPU effect on BOTH Preview and VideoCapture
                val fullResult = runCatching {
                    val dualEffect = AnalogCameraEffect(
                        targets = CameraEffect.PREVIEW or CameraEffect.VIDEO_CAPTURE,
                        executor = surfaceProcessor.glExecutor,
                        surfaceProcessor = surfaceProcessor,
                        errorListener = { t ->
                            Log.e(TAG, "Video CameraEffect error", t)
                        },
                    )
                    val group = UseCaseGroup.Builder()
                        .addUseCase(preview)
                        .addUseCase(vidCap)
                        .setViewPort(viewPort)
                        .addEffect(dualEffect)
                        .build()
                    videoRequiresPostProcess = false
                    provider.bindToLifecycle(lifecycleOwner, selector, group)
                }

                fullResult.getOrElse {
                    Log.w(TAG, "Dual Preview+Video CameraEffect unsupported, falling back to Preview effect + Media3 post-process", it)
                    provider.unbindAll()
                    videoRequiresPostProcess = true
                    val previewOnlyEffect = AnalogCameraEffect(
                        targets = CameraEffect.PREVIEW,
                        executor = surfaceProcessor.glExecutor,
                        surfaceProcessor = surfaceProcessor,
                        errorListener = { t ->
                            Log.e(TAG, "Preview fallback CameraEffect error", t)
                        },
                    )
                    val fallbackGroup = UseCaseGroup.Builder()
                        .addUseCase(preview)
                        .addUseCase(vidCap)
                        .setViewPort(viewPort)
                        .addEffect(previewOnlyEffect)
                        .build()
                    provider.bindToLifecycle(lifecycleOwner, selector, fallbackGroup)
                }
            }
        }

        bound.onSuccess { cam ->
            activeCamera = cam
            applyFlashOrTorch(flashMode)
            onCapabilitiesUpdated(CameraCapabilityManager.inspect(provider, cam.cameraInfo))
        }.onFailure { err ->
            Log.e(TAG, "CameraX bind failed, attempting safe plain fallback", err)
            runCatching {
                provider.unbindAll()
                val fallbackImg = if (mode == CaptureMode.PHOTO) {
                    ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build()
                        .also { imageCapture = it }
                } else {
                    null
                }
                val fallbackVid = if (mode == CaptureMode.VIDEO) {
                    VideoCapture.withOutput(Recorder.Builder().build())
                        .also {
                            videoCapture = it
                            videoRequiresPostProcess = true
                        }
                } else {
                    null
                }
                val useCases = listOfNotNull(preview, fallbackImg, fallbackVid).toTypedArray()
                activeCamera = provider.bindToLifecycle(lifecycleOwner, selector, *useCases)
                activeCamera?.let { onCapabilitiesUpdated(CameraCapabilityManager.inspect(provider, it.cameraInfo)) }
            }.onFailure { inner ->
                onError(inner.message ?: "Unable to initialize camera hardware")
            }
        }
    }

    fun applyFlashOrTorch(flashMode: FlashMode) {
        val cam = activeCamera ?: return
        imageCapture?.flashMode = mapFlashMode(flashMode)
        if (cam.cameraInfo.hasFlashUnit()) {
            cam.cameraControl.enableTorch(flashMode == FlashMode.TORCH)
        }
    }

    fun setZoomRatio(ratio: Float) {
        val cam = activeCamera ?: return
        val zs = cam.cameraInfo.zoomState.value ?: return
        cam.cameraControl.setZoomRatio(ratio.coerceIn(zs.minZoomRatio, zs.maxZoomRatio))
    }

    fun setExposureIndex(index: Int) {
        val cam = activeCamera ?: return
        val es = cam.cameraInfo.exposureState
        if (!es.isExposureCompensationSupported) return
        val clamped = index.coerceIn(es.exposureCompensationRange.lower, es.exposureCompensationRange.upper)
        cam.cameraControl.setExposureCompensationIndex(clamped)
    }

    fun focusAt(previewView: PreviewView, x: Float, y: Float) {
        val cam = activeCamera ?: return
        val point = previewView.meteringPointFactory.createPoint(x, y)
        val action = FocusMeteringAction.Builder(point, FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE)
            .setAutoCancelDuration(3, TimeUnit.SECONDS)
            .build()
        cam.cameraControl.startFocusAndMetering(action)
    }

    fun isFrontLensActive(): Boolean = isFrontCamera

    private fun mapFlashMode(mode: FlashMode): Int = when (mode) {
        FlashMode.OFF, FlashMode.TORCH -> ImageCapture.FLASH_MODE_OFF
        FlashMode.AUTO -> ImageCapture.FLASH_MODE_AUTO
        FlashMode.ON -> ImageCapture.FLASH_MODE_ON
    }

    private suspend fun obtainProvider(): ProcessCameraProvider = suspendCancellableCoroutine { cont ->
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener(
            {
                runCatching { future.get() }
                    .onSuccess { if (cont.isActive) cont.resume(it) }
                    .onFailure { if (cont.isActive) cont.resumeWithException(it) }
            },
            mainExecutor,
        )
    }

    fun release() {
        runCatching { cameraProvider?.unbindAll() }
        surfaceProcessor.release()
        captureExecutor.shutdown()
    }

    private class AnalogCameraEffect(
        targets: Int,
        executor: java.util.concurrent.Executor,
        surfaceProcessor: androidx.camera.core.SurfaceProcessor,
        errorListener: (Throwable) -> Unit,
    ) : CameraEffect(targets, executor, surfaceProcessor, { t -> errorListener(t) })

    companion object {
        private const val TAG = "CameraController"
    }
}
