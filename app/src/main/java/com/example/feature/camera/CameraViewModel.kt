package com.example.feature.camera

import android.app.Application
import android.net.Uri
import androidx.camera.view.PreviewView
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.viewModelScope
import com.example.core.AppContainer
import com.example.core.camera.CameraController
import com.example.core.camera.PhotoCaptureManager
import com.example.core.camera.VideoRecordingManager
import com.example.core.model.AdjustmentGroup
import com.example.core.model.CameraAspectRatio
import com.example.core.model.CaptureMode
import com.example.core.model.CaptureState
import com.example.core.model.EffectParameters
import com.example.core.model.FilmPreset
import com.example.core.model.FlashMode
import com.example.core.model.GridMode
import com.example.core.model.TimerMode
import com.example.core.model.VideoQualityTier
import com.example.data.presets.BuiltInPresets
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class CameraViewModel(
    application: Application,
    private val container: AppContainer,
) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(CameraUiState())
    val uiState: StateFlow<CameraUiState> = _uiState.asStateFlow()

    val cameraController = CameraController(
        context = application,
        onCapabilitiesUpdated = { caps ->
            _uiState.update { state ->
                val adjustedQuality = if (caps.supportedVideoQualities.contains(state.videoQuality)) {
                    state.videoQuality
                } else {
                    caps.supportedVideoQualities.lastOrNull() ?: VideoQualityTier.HD
                }
                val clampedExposure = state.exposureIndex.coerceIn(caps.minExposureIndex, caps.maxExposureIndex)
                val clampedZoom = state.zoomRatio.coerceIn(caps.minZoom, caps.maxZoom)
                state.copy(
                    capabilities = caps,
                    videoQuality = adjustedQuality,
                    exposureIndex = clampedExposure,
                    zoomRatio = clampedZoom,
                    captureState = if (state.captureState is CaptureState.Initializing) CaptureState.Ready else state.captureState,
                )
            }
        },
        onError = { message ->
            _uiState.update { it.copy(captureState = CaptureState.Error(message)) }
        },
    )

    private val photoCaptureManager = PhotoCaptureManager(container.mediaRepository)
    private val videoRecordingManager = VideoRecordingManager(application)
    private var timerJob: Job? = null
    private var bannerJob: Job? = null
    private var settingsInitialized = false

    init {
        val tier = container.thermalMonitor.recommendedQualityTier()
        cameraController.setQualityTier(tier)
        _uiState.update { it.copy(qualityTier = tier) }

        viewModelScope.launch {
            container.presetRepository.allPresets.collect { list ->
                _uiState.update { state ->
                    val current = list.firstOrNull { it.id == state.activePreset.id }
                        ?: BuiltInPresets.byId(BuiltInPresets.DEFAULT_ID)
                    state.copy(
                        presets = list,
                        activePreset = current,
                    )
                }
            }
        }

        viewModelScope.launch {
            container.settingsRepository.settings.collect { settings ->
                _uiState.update { state ->
                    if (!settingsInitialized) {
                        settingsInitialized = true
                        val preset = state.presets.firstOrNull { it.id == settings.defaultPresetId }
                            ?: BuiltInPresets.byId(settings.defaultPresetId)
                        val merged = preset.parameters.copy(
                            timestampFormat = settings.defaultTimestampFormat,
                            timestampStyle = settings.defaultTimestampStyle,
                            frameStyle = settings.defaultFrameStyle,
                        )
                        cameraController.updateEffectParameters(merged)
                        state.copy(
                            settings = settings,
                            aspectRatio = settings.defaultPhotoRatio,
                            videoQuality = settings.preferredVideoQuality,
                            audioEnabled = settings.audioRecordingEnabled,
                            gridMode = settings.gridMode,
                            timerMode = settings.timerMode,
                            activePreset = preset,
                            parameters = merged,
                            settingsLoaded = true,
                        )
                    } else {
                        state.copy(settings = settings, settingsLoaded = true)
                    }
                }
            }
        }

        viewModelScope.launch {
            container.mediaRepository.mediaItems.collect { items ->
                val latest = items.firstOrNull()
                _uiState.update {
                    it.copy(
                        latestMediaUri = latest?.uri,
                        latestMediaIsVideo = latest?.isVideo ?: false,
                    )
                }
            }
        }

        viewModelScope.launch {
            container.mediaRepository.refreshMediaStore()
        }
    }

    suspend fun bindCamera(lifecycleOwner: LifecycleOwner, previewView: PreviewView) {
        val state = _uiState.value
        if (state.isRecordingActive) return
        cameraController.updateEffectParameters(state.parameters)
        cameraController.bindCamera(
            lifecycleOwner = lifecycleOwner,
            previewView = previewView,
            mode = state.captureMode,
            frontCamera = state.isFrontCamera,
            aspectRatio = state.aspectRatio,
            videoQuality = state.videoQuality,
            flashMode = state.flashMode,
        )
    }

    fun selectPreset(preset: FilmPreset) {
        val current = _uiState.value
        container.hapticManager.tick(current.settings.hapticFeedbackEnabled)
        val merged = preset.parameters.copy(
            timestampFormat = current.parameters.timestampFormat,
            timestampStyle = current.parameters.timestampStyle,
            customTimestampText = current.parameters.customTimestampText,
            showRecIndicator = current.parameters.showRecIndicator,
            frameStyle = current.parameters.frameStyle,
        )
        // Push uniforms directly to GL thread without recreating CameraX session
        cameraController.updateEffectParameters(merged)
        _uiState.update {
            it.copy(
                activePreset = preset,
                parameters = merged,
                isPresetModified = false,
            )
        }
    }

    fun updateParameters(transform: (EffectParameters) -> EffectParameters) {
        val next = transform(_uiState.value.parameters).clamped()
        cameraController.updateEffectParameters(next)
        _uiState.update {
            it.copy(
                parameters = next,
                isPresetModified = true,
            )
        }
    }

    fun resetActivePreset() {
        val state = _uiState.value
        container.hapticManager.tick(state.settings.hapticFeedbackEnabled)
        val resetParams = state.activePreset.parameters.copy(
            timestampFormat = state.parameters.timestampFormat,
            timestampStyle = state.parameters.timestampStyle,
            customTimestampText = state.parameters.customTimestampText,
            showRecIndicator = state.parameters.showRecIndicator,
            frameStyle = state.parameters.frameStyle,
        )
        cameraController.updateEffectParameters(resetParams)
        _uiState.update { it.copy(parameters = resetParams, isPresetModified = false) }
    }

    fun setComparingOriginal(comparing: Boolean) {
        cameraController.setBypassOriginal(comparing)
        _uiState.update { it.copy(isComparingOriginal = comparing) }
    }

    fun toggleAdjustmentsPanel() {
        container.hapticManager.tick(_uiState.value.settings.hapticFeedbackEnabled)
        _uiState.update { it.copy(isAdjustmentsOpen = !it.isAdjustmentsOpen) }
    }

    fun closeAdjustmentsPanel() {
        _uiState.update { it.copy(isAdjustmentsOpen = false) }
    }

    fun selectAdjustmentGroup(group: AdjustmentGroup) {
        _uiState.update { it.copy(selectedAdjustmentGroup = group) }
    }

    fun setCaptureMode(mode: CaptureMode) {
        val state = _uiState.value
        if (state.isRecordingActive || state.captureMode == mode) return
        container.hapticManager.tick(state.settings.hapticFeedbackEnabled)
        val nextFlash = if (mode == CaptureMode.PHOTO && state.flashMode == FlashMode.TORCH) {
            FlashMode.OFF
        } else if (mode == CaptureMode.VIDEO && (state.flashMode == FlashMode.AUTO || state.flashMode == FlashMode.ON)) {
            FlashMode.OFF
        } else {
            state.flashMode
        }
        _uiState.update { it.copy(captureMode = mode, flashMode = nextFlash) }
    }

    fun switchCamera() {
        val state = _uiState.value
        if (state.isRecordingActive) return
        container.hapticManager.tick(state.settings.hapticFeedbackEnabled)
        _uiState.update { it.copy(isFrontCamera = !it.isFrontCamera, zoomRatio = 1f, exposureIndex = 0) }
    }

    fun cycleFlashMode() {
        val state = _uiState.value
        if (!state.capabilities.hasFlash) {
            showBanner("No flash available on this lens")
            return
        }
        container.hapticManager.tick(state.settings.hapticFeedbackEnabled)
        val next = if (state.captureMode == CaptureMode.PHOTO) {
            when (state.flashMode) {
                FlashMode.OFF -> FlashMode.AUTO
                FlashMode.AUTO -> FlashMode.ON
                else -> FlashMode.OFF
            }
        } else {
            if (state.flashMode == FlashMode.TORCH) FlashMode.OFF else FlashMode.TORCH
        }
        cameraController.applyFlashOrTorch(next)
        _uiState.update { it.copy(flashMode = next) }
    }

    fun cycleAspectRatio() {
        val state = _uiState.value
        if (state.isRecordingActive) return
        container.hapticManager.tick(state.settings.hapticFeedbackEnabled)
        val values = CameraAspectRatio.entries
        val next = values[(values.indexOf(state.aspectRatio) + 1) % values.size]
        _uiState.update { it.copy(aspectRatio = next) }
    }

    fun cycleVideoQuality() {
        val state = _uiState.value
        if (state.isRecordingActive) return
        val supported = state.capabilities.supportedVideoQualities
        if (supported.size <= 1) return
        container.hapticManager.tick(state.settings.hapticFeedbackEnabled)
        val idx = supported.indexOf(state.videoQuality).coerceAtLeast(0)
        val next = supported[(idx + 1) % supported.size]
        _uiState.update { it.copy(videoQuality = next) }
    }

    fun cycleGridMode() {
        val values = GridMode.entries
        val next = values[(values.indexOf(_uiState.value.gridMode) + 1) % values.size]
        _uiState.update { it.copy(gridMode = next) }
    }

    fun cycleTimerMode() {
        val values = TimerMode.entries
        val next = values[(values.indexOf(_uiState.value.timerMode) + 1) % values.size]
        _uiState.update { it.copy(timerMode = next) }
    }

    fun setZoomRatio(ratio: Float) {
        val caps = _uiState.value.capabilities
        val clamped = ratio.coerceIn(caps.minZoom, caps.maxZoom)
        cameraController.setZoomRatio(clamped)
        _uiState.update { it.copy(zoomRatio = clamped) }
    }

    fun setExposureIndex(index: Int) {
        val caps = _uiState.value.capabilities
        val clamped = index.coerceIn(caps.minExposureIndex, caps.maxExposureIndex)
        cameraController.setExposureIndex(clamped)
        _uiState.update { it.copy(exposureIndex = clamped) }
    }

    fun focusAt(previewView: PreviewView, x: Float, y: Float) {
        cameraController.focusAt(previewView, x, y)
    }

    fun onPhotoShutterPressed() {
        val state = _uiState.value
        if (state.captureState is CaptureState.CountingDown) {
            timerJob?.cancel()
            _uiState.update { it.copy(captureState = CaptureState.Ready) }
            return
        }
        if (state.captureState !is CaptureState.Ready) return

        val seconds = state.timerMode.seconds
        if (seconds > 0) {
            timerJob?.cancel()
            timerJob = viewModelScope.launch {
                for (remaining in seconds downTo 1) {
                    _uiState.update { it.copy(captureState = CaptureState.CountingDown(remaining)) }
                    container.hapticManager.tick(state.settings.hapticFeedbackEnabled)
                    delay(1000L)
                }
                executePhotoCapture()
            }
        } else {
            executePhotoCapture()
        }
    }

    private fun executePhotoCapture() {
        val imgCap = cameraController.imageCapture ?: run {
            showBanner("Camera still initializing")
            return
        }
        val state = _uiState.value
        container.hapticManager.shutter(state.settings.hapticFeedbackEnabled)
        container.shutterSoundPlayer.playShutter(state.settings.captureSoundEnabled)
        _uiState.update {
            it.copy(
                captureState = CaptureState.CapturingPhoto,
                shutterPulseToken = it.shutterPulseToken + 1,
            )
        }
        viewModelScope.launch {
            photoCaptureManager.captureAndProcessPhoto(
                imageCapture = imgCap,
                captureExecutor = cameraController.getCaptureExecutor(),
                params = state.parameters,
                presetId = state.activePreset.id,
                aspectRatio = state.aspectRatio,
                isFrontCamera = cameraController.isFrontLensActive(),
                keepOriginal = state.settings.keepOriginalMedia,
                exportQuality = state.settings.exportQuality,
                qualityTier = state.qualityTier,
            ).onSuccess { uri ->
                _uiState.update {
                    it.copy(
                        captureState = CaptureState.Ready,
                        latestMediaUri = uri,
                        latestMediaIsVideo = false,
                    )
                }
                showBanner("Saved to ARCHIVE")
            }.onFailure { err ->
                _uiState.update { it.copy(captureState = CaptureState.Ready) }
                showBanner(err.message ?: "Photo capture failed")
            }
        }
    }

    fun onVideoShutterPressed(audioPermissionGranted: Boolean) {
        val state = _uiState.value
        if (state.isRecordingActive) {
            _uiState.update { it.copy(captureState = CaptureState.Finalizing) }
            container.shutterSoundPlayer.playStopVideo(state.settings.captureSoundEnabled)
            container.hapticManager.shutter(state.settings.hapticFeedbackEnabled)
            videoRecordingManager.stopRecording()
            return
        }
        if (state.captureState !is CaptureState.Ready) return
        val vidCap = cameraController.videoCapture ?: run {
            showBanner("Video pipeline initializing")
            return
        }

        val recordAudio = state.audioEnabled && audioPermissionGranted
        if (state.audioEnabled && !audioPermissionGranted) {
            showBanner("Mic unavailable — recording silent video")
        }

        container.shutterSoundPlayer.playStartVideo(state.settings.captureSoundEnabled)
        container.hapticManager.shutter(state.settings.hapticFeedbackEnabled)

        videoRecordingManager.startRecording(
            videoCapture = vidCap,
            executor = cameraController.getCaptureExecutor(),
            enableAudio = recordAudio,
            listener = object : VideoRecordingManager.Listener {
                override fun onStarted(hasAudio: Boolean) {
                    _uiState.update { it.copy(captureState = CaptureState.Recording(0L, hasAudio)) }
                }

                override fun onStatus(elapsedMs: Long, hasAudio: Boolean) {
                    _uiState.update { it.copy(captureState = CaptureState.Recording(elapsedMs, hasAudio)) }
                }

                override fun onPaused(elapsedMs: Long, hasAudio: Boolean) {
                    _uiState.update { it.copy(captureState = CaptureState.RecordingPaused(elapsedMs, hasAudio)) }
                }

                override fun onResumed(elapsedMs: Long, hasAudio: Boolean) {
                    _uiState.update { it.copy(captureState = CaptureState.Recording(elapsedMs, hasAudio)) }
                }

                override fun onFinalized(outputUri: Uri?, errorMessage: String?) {
                    if (outputUri == null) {
                        _uiState.update { it.copy(captureState = CaptureState.Ready) }
                        showBanner(errorMessage ?: "Recording failed")
                        return
                    }
                    viewModelScope.launch {
                        if (cameraController.videoRequiresPostProcess && !state.parameters.isEffectivelyOriginal()) {
                            showBanner("Applying analog grade to video…")
                            container.exportManager.exportVideo(
                                scope = viewModelScope,
                                sourceUri = outputUri,
                                params = state.parameters,
                                presetId = state.activePreset.id,
                                trimStartMs = 0L,
                                trimEndMs = 0L,
                                rotationDegrees = 0,
                            )
                            val finalState = container.exportManager.jobState.first {
                                it is com.example.core.model.ExportJobState.Completed ||
                                    it is com.example.core.model.ExportJobState.Failed ||
                                    it is com.example.core.model.ExportJobState.Cancelled
                            }
                            if (finalState is com.example.core.model.ExportJobState.Completed) {
                                container.mediaRepository.recordSavedVideoMeta(finalState.outputUri, state.activePreset.id)
                                _uiState.update {
                                    it.copy(
                                        captureState = CaptureState.Ready,
                                        latestMediaUri = finalState.outputUri,
                                        latestMediaIsVideo = true,
                                    )
                                }
                                showBanner("Video saved to ARCHIVE")
                            } else {
                                _uiState.update { it.copy(captureState = CaptureState.Ready) }
                                showBanner("Video saved; grading fallback failed")
                            }
                            container.exportManager.resetState()
                        } else {
                            container.mediaRepository.recordSavedVideoMeta(outputUri, state.activePreset.id)
                            _uiState.update {
                                it.copy(
                                    captureState = CaptureState.Ready,
                                    latestMediaUri = outputUri,
                                    latestMediaIsVideo = true,
                                )
                            }
                            showBanner("Video saved to ARCHIVE")
                        }
                    }
                }
            },
        )
    }

    fun togglePauseResumeRecording() {
        if (!_uiState.value.isRecordingActive) return
        container.hapticManager.tick(_uiState.value.settings.hapticFeedbackEnabled)
        videoRecordingManager.togglePauseResume()
    }

    fun saveCustomPreset(name: String) {
        viewModelScope.launch {
            val saved = container.presetRepository.saveCustomPreset(name, _uiState.value.parameters)
            _uiState.update { it.copy(activePreset = saved, isPresetModified = false) }
            showBanner("Saved ${saved.name}")
        }
    }

    fun renameCustomPreset(id: String, newName: String) {
        viewModelScope.launch {
            container.presetRepository.renameCustomPreset(id, newName)
            showBanner("Preset renamed")
        }
    }

    fun deleteCustomPreset(id: String) {
        viewModelScope.launch {
            container.presetRepository.deleteCustomPreset(id)
            val fallback = BuiltInPresets.byId(BuiltInPresets.DEFAULT_ID)
            selectPreset(fallback)
            showBanner("Preset deleted")
        }
    }

    fun clearError() {
        _uiState.update { it.copy(captureState = CaptureState.Ready) }
    }

    fun onAppPaused() {
        if (videoRecordingManager.isRecording) {
            videoRecordingManager.stopRecording()
        }
    }

    private fun showBanner(message: String) {
        bannerJob?.cancel()
        _uiState.update { it.copy(statusBanner = message) }
        bannerJob = viewModelScope.launch {
            delay(2600L)
            _uiState.update { it.copy(statusBanner = null) }
        }
    }

    override fun onCleared() {
        timerJob?.cancel()
        videoRecordingManager.release()
        cameraController.release()
        container.shutterSoundPlayer.release()
        super.onCleared()
    }
}
