package com.example.feature.settings

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.AppContainer
import com.example.core.model.AppSettings
import com.example.core.model.CameraAspectRatio
import com.example.core.model.ClassicAudioMode
import com.example.core.model.ExportQualityOption
import com.example.core.model.FilmPreset
import com.example.core.model.FrameStyle
import com.example.core.model.GridMode
import com.example.core.model.OutputQualityOption
import com.example.core.model.PerformanceProfile
import com.example.core.model.SimulatedCameraQuality
import com.example.core.model.TimerMode
import com.example.core.model.TimestampFormat
import com.example.core.model.TimestampStyle
import com.example.core.model.VideoQualityTier
import com.example.core.util.DateFormatter
import com.example.data.presets.BuiltInPresets
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SettingsUiState(
    val settings: AppSettings = AppSettings(),
    val presets: List<FilmPreset> = BuiltInPresets.all,
    val statusMessage: String? = null,
    val performanceStatus: String = "AUTO · BALANCED · NORMAL",
)

class SettingsViewModel(
    application: Application,
    private val container: AppContainer,
) : AndroidViewModel(application) {

    private val statusMessage = MutableStateFlow<String?>(null)

    val uiState: StateFlow<SettingsUiState> = combine(
        container.settingsRepository.settings,
        container.presetRepository.allPresets,
        statusMessage,
        container.performanceManager.statusSummary,
    ) { settings, presets, msg, perfStatus ->
        SettingsUiState(
            settings = settings,
            presets = presets,
            statusMessage = msg,
            performanceStatus = perfStatus,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = SettingsUiState(),
    )

    fun setDefaultRatio(ratio: CameraAspectRatio) = update { it.copy(defaultPhotoRatio = ratio) }
    fun setPreferredVideoQuality(quality: VideoQualityTier) = update { it.copy(preferredVideoQuality = quality) }
    fun setOutputQuality(quality: OutputQualityOption) = update { it.copy(outputQuality = quality) }
    fun setDefaultSimulatedQuality(quality: SimulatedCameraQuality) = update { it.copy(defaultSimulatedQuality = quality) }
    fun setAudioRecording(enabled: Boolean) = update { it.copy(audioRecordingEnabled = enabled) }
    fun setClassicAudioMode(mode: ClassicAudioMode) = update { it.copy(classicAudioMode = mode) }
    fun setGridMode(grid: GridMode) = update { it.copy(gridMode = grid) }
    fun setTimerMode(timer: TimerMode) = update { it.copy(timerMode = timer) }
    fun setDefaultPreset(presetId: String) = update { it.copy(defaultPresetId = presetId) }
    fun setTimestampFormat(format: TimestampFormat) = update { it.copy(defaultTimestampFormat = format) }
    fun setTimestampStyle(style: TimestampStyle) = update { it.copy(defaultTimestampStyle = style) }
    fun setFrameStyle(frame: FrameStyle) = update { it.copy(defaultFrameStyle = frame) }
    fun setHaptics(enabled: Boolean) = update { it.copy(hapticFeedbackEnabled = enabled) }
    fun setCaptureSound(enabled: Boolean) = update { it.copy(captureSoundEnabled = enabled) }
    fun setKeepOriginal(enabled: Boolean) = update { it.copy(keepOriginalMedia = enabled) }
    fun setExportQuality(quality: ExportQualityOption) = update { it.copy(exportQuality = quality) }
    fun setPerformanceProfile(profile: PerformanceProfile) {
        container.performanceManager.setProfile(profile)
        update { it.copy(performanceProfile = profile) }
    }

    fun clearTemporaryFiles() {
        viewModelScope.launch {
            val freed = container.mediaRepository.clearTemporaryCache()
            statusMessage.value = "Cleared ${DateFormatter.formatFileSize(freed)} of temporary cache"
        }
    }

    fun clearStatusMessage() {
        statusMessage.value = null
    }

    private fun update(transform: (AppSettings) -> AppSettings) {
        viewModelScope.launch {
            container.settingsRepository.update(transform)
        }
    }
}
