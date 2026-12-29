package com.example.feature.camera

import android.net.Uri
import com.example.core.model.AdaptiveQualityTier
import com.example.core.model.AdjustmentGroup
import com.example.core.model.AppSettings
import com.example.core.model.CameraAspectRatio
import com.example.core.model.CameraCapabilities
import com.example.core.model.CaptureMode
import com.example.core.model.CaptureState
import com.example.core.model.ClassicAudioMode
import com.example.core.model.EffectParameters
import com.example.core.model.FilmPreset
import com.example.core.model.FlashMode
import com.example.core.model.GridMode
import com.example.core.model.OutputQualityOption
import com.example.core.model.PerformanceProfile
import com.example.core.model.TimerMode
import com.example.core.model.VideoQualityTier
import com.example.data.presets.BuiltInPresets

data class CameraUiState(
    val captureState: CaptureState = CaptureState.Initializing,
    val captureMode: CaptureMode = CaptureMode.PHOTO,
    val isFrontCamera: Boolean = false,
    val flashMode: FlashMode = FlashMode.OFF,
    val aspectRatio: CameraAspectRatio = CameraAspectRatio.RATIO_4_3,
    val videoQuality: VideoQualityTier = VideoQualityTier.FHD,
    val outputQuality: OutputQualityOption = OutputQualityOption.FHD,
    val audioEnabled: Boolean = true,
    val classicAudioMode: ClassicAudioMode = ClassicAudioMode.ORIGINAL,
    val gridMode: GridMode = GridMode.OFF,
    val timerMode: TimerMode = TimerMode.OFF,
    val zoomRatio: Float = 1f,
    val exposureIndex: Int = 0,
    val capabilities: CameraCapabilities = CameraCapabilities(),
    val presets: List<FilmPreset> = BuiltInPresets.all,
    val activePreset: FilmPreset = BuiltInPresets.byId(BuiltInPresets.DEFAULT_ID),
    val parameters: EffectParameters = BuiltInPresets.byId(BuiltInPresets.DEFAULT_ID).parameters,
    val isComparingOriginal: Boolean = false,
    val isAdjustmentsOpen: Boolean = false,
    val selectedAdjustmentGroup: AdjustmentGroup = AdjustmentGroup.COLOR,
    val latestMediaUri: Uri? = null,
    val latestMediaIsVideo: Boolean = false,
    val qualityTier: AdaptiveQualityTier = AdaptiveQualityTier.BALANCED,
    val performanceProfile: PerformanceProfile = PerformanceProfile.AUTO,
    val thermalCriticalWarning: String? = null,
    val statusBanner: String? = null,
    val shutterPulseToken: Int = 0,
    val settings: AppSettings = AppSettings(),
    val settingsLoaded: Boolean = false,
    val isPresetModified: Boolean = false,
) {
    val isRecordingActive: Boolean
        get() = captureState is CaptureState.Recording || captureState is CaptureState.RecordingPaused
}
