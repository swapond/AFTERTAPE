package com.example.core.media

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.example.core.graphics.Media3AnalogGlEffect
import com.example.core.graphics.OffscreenPhotoProcessor
import com.example.core.model.AdaptiveQualityTier
import com.example.core.model.CameraAspectRatio
import com.example.core.model.ClassicAudioMode
import com.example.core.model.EffectParameters
import com.example.core.model.ExportJobState
import com.example.core.model.ExportQualityOption
import com.example.core.model.OutputQualityOption
import com.example.data.repository.MediaRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Handles background photo & video exports using the exact shared analog shader pipeline.
 * Supports decoupled simulated camera quality vs final output resolution, optional classic
 * mobile audio processing, real Media3 Transformer progress, cancellation, and output validation.
 */
class ExportManager(
    private val context: Context,
    private val mediaRepository: MediaRepository,
) {
    private val _jobState = MutableStateFlow<ExportJobState>(ExportJobState.Idle)
    val jobState: StateFlow<ExportJobState> = _jobState.asStateFlow()

    private val mainHandler = Handler(Looper.getMainLooper())
    private var activeTransformer: Transformer? = null
    private var progressJob: Job? = null

    fun resetState() {
        _jobState.value = ExportJobState.Idle
    }

    suspend fun exportPhoto(
        sourceUri: Uri,
        params: EffectParameters,
        presetId: String,
        aspectRatio: CameraAspectRatio?,
        rotationDegrees: Int,
        quality: ExportQualityOption,
        outputQuality: OutputQualityOption = OutputQualityOption.ORIGINAL_CAPTURE,
    ): Result<Uri> {
        _jobState.value = ExportJobState.Preparing
        return runCatching {
            val sourceBitmap = mediaRepository.loadBitmapForEditing(sourceUri, quality.maxLongEdgePx)
                ?: error("Unable to open source image")
            _jobState.value = ExportJobState.Processing(0.35f)
            val rendered = OffscreenPhotoProcessor.processPhoto(
                source = sourceBitmap,
                params = params,
                aspectRatio = aspectRatio,
                rotationDegrees = rotationDegrees,
                maxLongEdgePx = quality.maxLongEdgePx,
                qualityTier = AdaptiveQualityTier.HIGH,
                outputQuality = outputQuality,
            )
            _jobState.value = ExportJobState.Validating
            val savedUri = try {
                mediaRepository.savePhotoToMediaStore(
                    bitmap = rendered,
                    presetId = presetId,
                    jpegQuality = quality.jpegQuality,
                ).getOrThrow()
            } finally {
                if (sourceBitmap !== rendered) sourceBitmap.recycle()
                rendered.recycle()
            }
            _jobState.value = ExportJobState.Completed(savedUri, isVideo = false)
            savedUri
        }.onFailure { err ->
            _jobState.value = ExportJobState.Failed(err.message ?: "Photo export failed")
        }
    }

    @OptIn(UnstableApi::class)
    fun exportVideo(
        scope: CoroutineScope,
        sourceUri: Uri,
        params: EffectParameters,
        presetId: String,
        trimStartMs: Long,
        trimEndMs: Long,
        rotationDegrees: Int,
        outputQuality: OutputQualityOption = OutputQualityOption.ORIGINAL_CAPTURE,
        classicAudioMode: ClassicAudioMode = ClassicAudioMode.ORIGINAL,
        aspectRatio: CameraAspectRatio? = null,
    ) {
        cancelExport()
        _jobState.value = ExportJobState.Preparing

        scope.launch(Dispatchers.IO) {
            mediaRepository.cleanStaleExportCache()
            val (targetW, targetH) = resolveTargetVideoDimensions(
                sourceUri = sourceUri,
                rotationDegrees = rotationDegrees,
                outputQuality = outputQuality,
                params = params,
                aspectRatio = aspectRatio,
            )

            val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
            val tempOut = File(exportDir, "aftertape_export_${System.currentTimeMillis()}.mp4")

            val mediaItemBuilder = MediaItem.Builder().setUri(sourceUri)
            if (trimStartMs > 0L || trimEndMs > trimStartMs) {
                val clipBuilder = MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(trimStartMs.coerceAtLeast(0L))
                if (trimEndMs > trimStartMs) {
                    clipBuilder.setEndPositionMs(trimEndMs)
                }
                mediaItemBuilder.setClippingConfiguration(clipBuilder.build())
            }

            val videoEffects = buildList<Effect> {
                val normRot = ((rotationDegrees % 360) + 360) % 360
                if (normRot != 0) {
                    add(
                        ScaleAndRotateTransformation.Builder()
                            .setRotationDegrees((360 - normRot) % 360f)
                            .build(),
                    )
                }
                add(
                    Media3AnalogGlEffect(
                        parameters = params,
                        bypassOriginal = false,
                        qualityTier = AdaptiveQualityTier.BALANCED,
                        targetWidth = targetW,
                        targetHeight = targetH,
                    ),
                )
            }

            val audioEffects = when (classicAudioMode) {
                ClassicAudioMode.RETRO_MOBILE -> listOf(RetroMobileAudioProcessor(enabled = true))
                else -> emptyList()
            }

            val editedItemBuilder = EditedMediaItem.Builder(mediaItemBuilder.build())
                .setEffects(Effects(audioEffects, videoEffects))
            if (classicAudioMode == ClassicAudioMode.MUTE) {
                editedItemBuilder.setRemoveAudio(true)
            }
            val editedItem = editedItemBuilder.build()

            mainHandler.post {
                val transformer = Transformer.Builder(context)
                    .addListener(object : Transformer.Listener {
                        override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                            progressJob?.cancel()
                            activeTransformer = null
                            scope.launch {
                                _jobState.value = ExportJobState.Validating
                                val valid = validateVideoFile(tempOut)
                                if (!valid) {
                                    tempOut.delete()
                                    _jobState.value = ExportJobState.Failed("Exported video failed validation")
                                    return@launch
                                }
                                mediaRepository.saveVideoFileToMediaStore(tempOut, presetId)
                                    .onSuccess { uri ->
                                        tempOut.delete()
                                        _jobState.value = ExportJobState.Completed(uri, isVideo = true)
                                    }
                                    .onFailure { err ->
                                        tempOut.delete()
                                        _jobState.value = ExportJobState.Failed(err.message ?: "Failed to save video")
                                    }
                            }
                        }

                        override fun onError(
                            composition: Composition,
                            exportResult: ExportResult,
                            exportException: ExportException,
                        ) {
                            progressJob?.cancel()
                            activeTransformer = null
                            tempOut.delete()
                            _jobState.value = ExportJobState.Failed(exportException.message ?: "Video export failed")
                        }
                    })
                    .build()

                activeTransformer = transformer
                transformer.start(editedItem, tempOut.absolutePath)

                val progressHolder = ProgressHolder()
                progressJob = scope.launch(Dispatchers.Main) {
                    while (isActive && activeTransformer != null) {
                        val state = transformer.getProgress(progressHolder)
                        if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                            _jobState.value = ExportJobState.Processing(progressHolder.progress / 100f)
                        }
                        delay(200L)
                    }
                }
            }
        }
    }

    private fun resolveTargetVideoDimensions(
        sourceUri: Uri,
        rotationDegrees: Int,
        outputQuality: OutputQualityOption,
        params: EffectParameters,
        aspectRatio: CameraAspectRatio?,
    ): Pair<Int, Int> {
        if (outputQuality == OutputQualityOption.ORIGINAL_CAPTURE && !params.simulatedQuality.isSimulatedLowRes) {
            return 0 to 0
        }
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, sourceUri)
            val rawW = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val rawH = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val metaRot = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            if (rawW <= 0 || rawH <= 0) return 0 to 0
            val totalRot = ((metaRot + rotationDegrees) % 360 + 360) % 360
            val displayW = if (totalRot == 90 || totalRot == 270) rawH else rawW
            val displayH = if (totalRot == 90 || totalRot == 270) rawW else rawH
            outputQuality.computeOutputDimensions(
                srcW = displayW,
                srcH = displayH,
                aspectRatio = aspectRatio,
                simulatedQuality = params.simulatedQuality,
                evenAligned = true,
            )
        } catch (_: Throwable) {
            0 to 0
        } finally {
            runCatching { retriever.release() }
        }
    }

    fun cancelExport() {
        progressJob?.cancel()
        progressJob = null
        mainHandler.post {
            activeTransformer?.cancel()
            activeTransformer = null
        }
        if (_jobState.value is ExportJobState.Processing || _jobState.value is ExportJobState.Preparing) {
            _jobState.value = ExportJobState.Cancelled
        }
    }

    private suspend fun validateVideoFile(file: File): Boolean = withContext(Dispatchers.IO) {
        if (!file.exists() || file.length() < 1024L) return@withContext false
        val retriever = MediaMetadataRetriever()
        return@withContext try {
            retriever.setDataSource(file.absolutePath)
            val dur = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            dur > 0L
        } catch (_: Throwable) {
            false
        } finally {
            runCatching { retriever.release() }
        }
    }
}
