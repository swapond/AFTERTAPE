package com.example.feature.editor

import android.app.Application
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.AppContainer
import com.example.core.graphics.OffscreenPhotoProcessor
import com.example.core.model.AdaptiveQualityTier
import com.example.core.model.AdjustmentGroup
import com.example.core.model.CameraAspectRatio
import com.example.core.model.ClassicAudioMode
import com.example.core.model.EffectParameters
import com.example.core.model.ExportJobState
import com.example.core.model.ExportQualityOption
import com.example.core.model.FilmPreset
import com.example.core.model.OutputQualityOption
import com.example.data.presets.BuiltInPresets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class EditorUiState(
    val sourceUri: Uri? = null,
    val effectiveSourceUri: Uri? = null,
    val isVideo: Boolean = false,
    val isEditingProcessedCopy: Boolean = false,
    val presets: List<FilmPreset> = BuiltInPresets.all,
    val activePreset: FilmPreset = BuiltInPresets.byId(BuiltInPresets.ORIGINAL_ID),
    val parameters: EffectParameters = BuiltInPresets.byId(BuiltInPresets.ORIGINAL_ID).parameters,
    val selectedGroup: AdjustmentGroup = AdjustmentGroup.COLOR,
    val cropRatio: CameraAspectRatio? = null,
    val rotationDegrees: Int = 0,
    val videoDurationMs: Long = 0L,
    val trimStartMs: Long = 0L,
    val trimEndMs: Long = 0L,
    val isComparingOriginal: Boolean = false,
    val previewBitmap: Bitmap? = null,
    val originalPreviewBitmap: Bitmap? = null,
    val isLoading: Boolean = true,
    val exportState: ExportJobState = ExportJobState.Idle,
    val exportQuality: ExportQualityOption = ExportQualityOption.HIGH,
    val outputQuality: OutputQualityOption = OutputQualityOption.FHD,
    val classicAudioMode: ClassicAudioMode = ClassicAudioMode.ORIGINAL,
)

class EditorViewModel(
    application: Application,
    private val container: AppContainer,
) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(EditorUiState())
    val uiState: StateFlow<EditorUiState> = _uiState.asStateFlow()

    private var previewRenderJob: Job? = null
    private var loadedBaseBitmap: Bitmap? = null

    init {
        viewModelScope.launch {
            container.presetRepository.allPresets.collect { list ->
                _uiState.update { it.copy(presets = list) }
            }
        }
        viewModelScope.launch {
            container.exportManager.jobState.collect { jobState ->
                _uiState.update { it.copy(exportState = jobState) }
            }
        }
    }

    fun loadMedia(uri: Uri, isVideo: Boolean) {
        container.exportManager.resetState()
        viewModelScope.launch {
            val settings = container.settingsRepository.settings.first()
            val meta = container.mediaRepository.getMediaMeta(uri)
            val cleanOriginalFile = meta?.originalPath?.let { File(it) }?.takeIf { it.exists() }
            val effectiveUri = cleanOriginalFile?.let { Uri.fromFile(it) } ?: uri
            val processedAlready = meta?.isAftertapeOwned == true && cleanOriginalFile == null

            if (isVideo) {
                val durMs = withContext(Dispatchers.IO) { readVideoDurationMs(effectiveUri) }
                _uiState.update {
                    it.copy(
                        sourceUri = uri,
                        effectiveSourceUri = effectiveUri,
                        isVideo = true,
                        isEditingProcessedCopy = processedAlready,
                        videoDurationMs = durMs,
                        trimStartMs = 0L,
                        trimEndMs = durMs,
                        isLoading = false,
                        exportQuality = settings.exportQuality,
                        outputQuality = settings.outputQuality,
                        classicAudioMode = settings.classicAudioMode,
                        activePreset = BuiltInPresets.byId(BuiltInPresets.ORIGINAL_ID),
                        parameters = BuiltInPresets.byId(BuiltInPresets.ORIGINAL_ID).parameters,
                    )
                }
            } else {
                val bmp = container.mediaRepository.loadBitmapForEditing(effectiveUri, maxEdgePx = 1280)
                loadedBaseBitmap?.recycle()
                loadedBaseBitmap = bmp
                _uiState.update {
                    it.copy(
                        sourceUri = uri,
                        effectiveSourceUri = effectiveUri,
                        isVideo = false,
                        isEditingProcessedCopy = processedAlready,
                        originalPreviewBitmap = bmp,
                        previewBitmap = bmp,
                        isLoading = false,
                        exportQuality = settings.exportQuality,
                        outputQuality = settings.outputQuality,
                        classicAudioMode = settings.classicAudioMode,
                        activePreset = BuiltInPresets.byId(BuiltInPresets.ORIGINAL_ID),
                        parameters = BuiltInPresets.byId(BuiltInPresets.ORIGINAL_ID).parameters,
                    )
                }
            }
        }
    }

    fun selectPreset(preset: FilmPreset) {
        _uiState.update {
            it.copy(
                activePreset = preset,
                parameters = preset.parameters.copy(
                    timestampFormat = it.parameters.timestampFormat,
                    timestampStyle = it.parameters.timestampStyle,
                    frameStyle = it.parameters.frameStyle,
                    showRecIndicator = it.parameters.showRecIndicator,
                ),
            )
        }
        schedulePhotoPreviewRender()
    }

    fun updateParameters(transform: (EffectParameters) -> EffectParameters) {
        _uiState.update { it.copy(parameters = transform(it.parameters).clamped()) }
        schedulePhotoPreviewRender()
    }

    fun selectGroup(group: AdjustmentGroup) {
        _uiState.update { it.copy(selectedGroup = group) }
    }

    fun cycleCropRatio() {
        val options: List<CameraAspectRatio?> = listOf(null) + CameraAspectRatio.entries
        val current = _uiState.value.cropRatio
        val next = options[(options.indexOf(current) + 1) % options.size]
        _uiState.update { it.copy(cropRatio = next) }
        schedulePhotoPreviewRender()
    }

    fun rotate90() {
        _uiState.update { it.copy(rotationDegrees = (it.rotationDegrees + 90) % 360) }
        schedulePhotoPreviewRender()
    }

    fun updateTrimRange(startMs: Long, endMs: Long) {
        val dur = _uiState.value.videoDurationMs.coerceAtLeast(1000L)
        val safeStart = startMs.coerceIn(0L, dur - 500L)
        val safeEnd = endMs.coerceIn(safeStart + 500L, dur)
        _uiState.update { it.copy(trimStartMs = safeStart, trimEndMs = safeEnd) }
    }

    fun setComparingOriginal(comparing: Boolean) {
        _uiState.update { it.copy(isComparingOriginal = comparing) }
    }

    fun resetAll() {
        val original = BuiltInPresets.byId(BuiltInPresets.ORIGINAL_ID)
        _uiState.update {
            it.copy(
                activePreset = original,
                parameters = original.parameters,
                cropRatio = null,
                rotationDegrees = 0,
                trimStartMs = 0L,
                trimEndMs = it.videoDurationMs,
            )
        }
        schedulePhotoPreviewRender()
    }

    fun cycleOutputQuality() {
        val values = OutputQualityOption.entries
        val current = _uiState.value.outputQuality
        val next = values[(values.indexOf(current) + 1) % values.size]
        _uiState.update { it.copy(outputQuality = next) }
    }

    fun setClassicAudioMode(mode: ClassicAudioMode) {
        _uiState.update { it.copy(classicAudioMode = mode) }
    }

    fun exportMedia() {
        val state = _uiState.value
        val src = state.effectiveSourceUri ?: return
        if (state.isVideo) {
            container.exportManager.exportVideo(
                scope = viewModelScope,
                sourceUri = src,
                params = state.parameters,
                presetId = state.activePreset.id,
                trimStartMs = state.trimStartMs,
                trimEndMs = state.trimEndMs,
                rotationDegrees = state.rotationDegrees,
                outputQuality = state.outputQuality,
                classicAudioMode = state.classicAudioMode,
                aspectRatio = state.cropRatio,
            )
        } else {
            viewModelScope.launch {
                container.exportManager.exportPhoto(
                    sourceUri = src,
                    params = state.parameters,
                    presetId = state.activePreset.id,
                    aspectRatio = state.cropRatio,
                    rotationDegrees = state.rotationDegrees,
                    quality = state.exportQuality,
                    outputQuality = state.outputQuality,
                )
            }
        }
    }

    fun cancelExport() {
        container.exportManager.cancelExport()
    }

    fun dismissExportResult() {
        container.exportManager.resetState()
    }

    private fun schedulePhotoPreviewRender() {
        if (_uiState.value.isVideo) return
        val base = loadedBaseBitmap ?: return
        previewRenderJob?.cancel()
        previewRenderJob = viewModelScope.launch {
            delay(50L)
            val s = _uiState.value
            val tier = container.performanceManager.activeTier.value
            val rendered = OffscreenPhotoProcessor.processPhoto(
                source = base,
                params = s.parameters,
                aspectRatio = s.cropRatio,
                rotationDegrees = s.rotationDegrees,
                maxLongEdgePx = if (tier == AdaptiveQualityTier.COMPATIBILITY) 720 else 1080,
                qualityTier = tier,
                outputQuality = OutputQualityOption.ORIGINAL_CAPTURE,
            )
            _uiState.update { it.copy(previewBitmap = rendered) }
        }
    }

    private fun readVideoDurationMs(uri: Uri): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(getApplication<Application>(), uri)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (_: Throwable) {
            0L
        } finally {
            runCatching { retriever.release() }
        }
    }

    override fun onCleared() {
        previewRenderJob?.cancel()
        loadedBaseBitmap?.recycle()
        loadedBaseBitmap = null
        super.onCleared()
    }
}
