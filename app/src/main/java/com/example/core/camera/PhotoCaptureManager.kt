package com.example.core.camera

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import com.example.core.graphics.OffscreenPhotoProcessor
import com.example.core.model.AdaptiveQualityTier
import com.example.core.model.CameraAspectRatio
import com.example.core.model.EffectParameters
import com.example.core.model.ExportQualityOption
import com.example.core.model.OutputQualityOption
import com.example.data.repository.MediaRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.util.concurrent.Executor
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Captures genuine full-resolution stills via CameraX ImageCapture (never preview screenshots),
 * processes them through OffscreenPhotoProcessor using the active analog parameters,
 * optionally preserves an unfiltered original copy, and persists to MediaStore.
 */
class PhotoCaptureManager(
    private val mediaRepository: MediaRepository,
) {
    suspend fun captureAndProcessPhoto(
        imageCapture: ImageCapture,
        captureExecutor: Executor,
        params: EffectParameters,
        presetId: String,
        aspectRatio: CameraAspectRatio,
        isFrontCamera: Boolean,
        keepOriginal: Boolean,
        exportQuality: ExportQualityOption,
        qualityTier: AdaptiveQualityTier,
        outputQuality: OutputQualityOption = OutputQualityOption.ORIGINAL_CAPTURE,
    ): Result<Uri> = runCatching {
        val raw = takePhotoBytes(imageCapture, captureExecutor)
        val processed = withContext(Dispatchers.Default) {
            val decoded = BitmapFactory.decodeByteArray(raw.jpegBytes, 0, raw.jpegBytes.size)
                ?: error("Failed to decode captured JPEG")
            val oriented = orientBitmap(decoded, raw.rotationDegrees, mirrorHorizontal = isFrontCamera)
            val originalCopy = if (keepOriginal) {
                oriented.copy(Bitmap.Config.ARGB_8888, false)
            } else {
                null
            }
            val graded = OffscreenPhotoProcessor.processPhoto(
                source = oriented,
                params = params,
                aspectRatio = aspectRatio,
                rotationDegrees = 0,
                maxLongEdgePx = exportQuality.maxLongEdgePx,
                qualityTier = qualityTier,
                outputQuality = outputQuality,
            )
            if (oriented !== decoded && oriented !== graded) oriented.recycle()
            if (decoded !== graded) decoded.recycle()
            graded to originalCopy
        }

        val (finalBitmap, originalCopy) = processed
        try {
            mediaRepository.savePhotoToMediaStore(
                bitmap = finalBitmap,
                presetId = presetId,
                jpegQuality = exportQuality.jpegQuality,
                originalCopy = originalCopy,
            ).getOrThrow()
        } finally {
            finalBitmap.recycle()
            originalCopy?.recycle()
        }
    }

    private data class RawCapture(val jpegBytes: ByteArray, val rotationDegrees: Int)

    private suspend fun takePhotoBytes(
        imageCapture: ImageCapture,
        executor: Executor,
    ): RawCapture = suspendCancellableCoroutine { cont ->
        imageCapture.takePicture(
            executor,
            object : ImageCapture.OnImageCapturedCallback() {
                override fun onCaptureSuccess(image: ImageProxy) {
                    try {
                        val buffer = image.planes[0].buffer
                        val bytes = ByteArray(buffer.remaining())
                        buffer.get(bytes)
                        val rotation = image.imageInfo.rotationDegrees
                        if (cont.isActive) cont.resume(RawCapture(bytes, rotation))
                    } catch (t: Throwable) {
                        if (cont.isActive) cont.resumeWithException(t)
                    } finally {
                        image.close()
                    }
                }

                override fun onError(exception: ImageCaptureException) {
                    if (cont.isActive) cont.resumeWithException(exception)
                }
            },
        )
    }

    private fun orientBitmap(src: Bitmap, rotationDegrees: Int, mirrorHorizontal: Boolean): Bitmap {
        val norm = ((rotationDegrees % 360) + 360) % 360
        if (norm == 0 && !mirrorHorizontal) return src
        val matrix = Matrix().apply {
            if (norm != 0) postRotate(norm.toFloat())
            if (mirrorHorizontal) postScale(-1f, 1f)
        }
        return Bitmap.createBitmap(src, 0, 0, src.width, src.height, matrix, true)
    }
}
