package com.example.core.model

import android.net.Uri

enum class CaptureMode(val label: String) {
    PHOTO("PHOTO"),
    VIDEO("VIDEO"),
}

enum class CameraAspectRatio(val label: String, val ratioValue: Float) {
    RATIO_4_3("4:3", 4f / 3f),
    RATIO_3_2("3:2", 3f / 2f),
    RATIO_1_1("1:1", 1f),
    RATIO_16_9("16:9", 16f / 9f),
    RATIO_9_16("9:16", 9f / 16f),
    ;

    /** Width / height expressed in portrait orientation for vertical capture. */
    fun portraitWidthOverHeight(): Float = when (this) {
        RATIO_4_3 -> 3f / 4f
        RATIO_3_2 -> 2f / 3f
        RATIO_1_1 -> 1f
        RATIO_16_9 -> 9f / 16f
        RATIO_9_16 -> 9f / 16f
    }

    /** Normalized crop width/height inside a portrait buffer. */
    fun displayRatioLabel(): String = label
}

enum class FlashMode(val label: String) {
    OFF("OFF"),
    AUTO("AUTO"),
    ON("ON"),
    TORCH("TORCH"),
}

enum class VideoQualityTier(val label: String, val heightPx: Int) {
    HD("HD", 720),
    FHD("FHD", 1080),
    UHD_4K("4K", 2160),
}

enum class GridMode(val label: String) {
    OFF("OFF"),
    RULE_OF_THIRDS("3×3"),
    CROSSHAIR("CENTER"),
}

enum class TimerMode(val label: String, val seconds: Int) {
    OFF("OFF", 0),
    THREE_SEC("3S", 3),
    TEN_SEC("10S", 10),
}

enum class PerformanceProfile(val label: String, val subtitle: String) {
    AUTO("AUTO", "Adapts quality to frame time, memory & thermals"),
    ECO("ECO", "Lowest GPU/battery load for older or warm devices"),
    BALANCED("BALANCED", "Smooth 30 FPS preview with full core retro look"),
    QUALITY("QUALITY", "Higher preview precision & richer optical glow"),
}

enum class AdaptiveQualityTier(
    val label: String,
    val bloomScale: Float,
    val previewScale: Float,
    val enableMultiTapSoftness: Boolean,
    val enableSecondaryHalation: Boolean,
    val reducedAnimations: Boolean,
) {
    HIGH("QUALITY", 0.5f, 1.0f, true, true, false),
    BALANCED("BALANCED", 0.35f, 0.85f, true, true, false),
    COMPATIBILITY("ECO", 0.25f, 0.65f, false, false, true),
}

enum class OutputQualityOption(
    val label: String,
    val shortLabel: String,
    val verticalTargetPx: Int,
) {
    RETRO_NATIVE("RETRO", "RETRO", 0),
    SD("SD", "VGA", 480),
    HD("HD", "HD", 720),
    FHD("FHD", "FHD", 1080),
    ORIGINAL_CAPTURE("ORIG", "ORIG", -1),
    ;

    /**
     * Computes final exported dimensions while preserving aspect ratio (e.g. 4:3 FHD -> 1440x1080,
     * 16:9 FHD -> 1920x1080) and keeping even values when encoding video.
     */
    fun computeOutputDimensions(
        srcW: Int,
        srcH: Int,
        aspectRatio: CameraAspectRatio? = null,
        simulatedQuality: SimulatedCameraQuality = SimulatedCameraQuality.ORIGINAL,
        evenAligned: Boolean = false,
    ): Pair<Int, Int> {
        val safeW = srcW.coerceAtLeast(1)
        val safeH = srcH.coerceAtLeast(1)
        val isPortrait = safeH > safeW
        val targetRatioWOverH = if (aspectRatio != null) {
            if (isPortrait) aspectRatio.portraitWidthOverHeight() else aspectRatio.ratioValue
        } else {
            safeW.toFloat() / safeH.toFloat()
        }

        val (rawW, rawH) = when (this) {
            ORIGINAL_CAPTURE -> safeW to safeH
            RETRO_NATIVE -> {
                if (simulatedQuality.isSimulatedLowRes) {
                    simulatedQuality.computeInternalSize(safeW, safeH)
                } else {
                    safeW to safeH
                }
            }
            SD, HD, FHD -> {
                val baseShort = verticalTargetPx
                if (isPortrait) {
                    // For portrait 4:3 (3:4), width=1080 -> height=1440; for 9:16, width=1080 -> height=1920
                    val h = (baseShort / targetRatioWOverH).toInt().coerceAtLeast(baseShort)
                    baseShort to h
                } else {
                    // For landscape 4:3, height=1080 -> width=1440; for 16:9, height=1080 -> width=1920
                    val w = (baseShort * targetRatioWOverH).toInt().coerceAtLeast(baseShort)
                    w to baseShort
                }
            }
        }
        return if (evenAligned) {
            ((rawW + 1) and 1.inv()).coerceAtLeast(64) to ((rawH + 1) and 1.inv()).coerceAtLeast(64)
        } else {
            rawW.coerceAtLeast(64) to rawH.coerceAtLeast(64)
        }
    }
}

enum class ExportQualityOption(val label: String, val jpegQuality: Int, val maxLongEdgePx: Int) {
    STANDARD("STD", 92, 2560),
    HIGH("HIGH", 96, 3840),
    MASTER("MASTER", 99, 4096),
}

sealed interface CaptureState {
    data object Initializing : CaptureState
    data object Ready : CaptureState
    data object CapturingPhoto : CaptureState
    data class CountingDown(val secondsRemaining: Int) : CaptureState
    data class Recording(val elapsedMs: Long, val hasAudio: Boolean) : CaptureState
    data class RecordingPaused(val elapsedMs: Long, val hasAudio: Boolean) : CaptureState
    data object Finalizing : CaptureState
    data class Error(val message: String, val recoverable: Boolean = true) : CaptureState
}

sealed interface ExportJobState {
    data object Idle : ExportJobState
    data object Preparing : ExportJobState
    data class Processing(val progress: Float) : ExportJobState
    data object Validating : ExportJobState
    data class Completed(val outputUri: Uri, val isVideo: Boolean) : ExportJobState
    data object Cancelled : ExportJobState
    data class Failed(val message: String) : ExportJobState
}

data class LensOption(
    val id: String,
    val label: String,
    val isFront: Boolean,
    val zoomRatio: Float = 1f,
)

data class CameraCapabilities(
    val hasBackCamera: Boolean = false,
    val hasFrontCamera: Boolean = false,
    val hasFlash: Boolean = false,
    val minZoom: Float = 1f,
    val maxZoom: Float = 1f,
    val minExposureIndex: Int = 0,
    val maxExposureIndex: Int = 0,
    val exposureStepEv: Float = 0.33f,
    val supportedVideoQualities: List<VideoQualityTier> = listOf(VideoQualityTier.HD, VideoQualityTier.FHD),
    val supportedFps: List<Int> = listOf(30),
    val lensOptions: List<LensOption> = emptyList(),
)

data class MediaItemRecord(
    val id: Long,
    val uri: Uri,
    val displayName: String,
    val isVideo: Boolean,
    val dateTakenMs: Long,
    val durationMs: Long = 0L,
    val width: Int = 0,
    val height: Int = 0,
    val sizeBytes: Long = 0L,
    val isFavorite: Boolean = false,
    val presetId: String? = null,
    val originalPath: String? = null,
    val isAftertapeOwned: Boolean = false,
)

enum class ArchiveFilter(val label: String) {
    ALL("ALL"),
    PHOTOS("PHOTOS"),
    VIDEOS("VIDEOS"),
    RECENT("RECENT"),
    FAVORITES("FAVORITES"),
}

data class AppSettings(
    val defaultPhotoRatio: CameraAspectRatio = CameraAspectRatio.RATIO_4_3,
    val preferredVideoQuality: VideoQualityTier = VideoQualityTier.FHD,
    val audioRecordingEnabled: Boolean = true,
    val classicAudioMode: ClassicAudioMode = ClassicAudioMode.ORIGINAL,
    val gridMode: GridMode = GridMode.OFF,
    val timerMode: TimerMode = TimerMode.OFF,
    val defaultPresetId: String = "forgotten_98",
    val defaultTimestampFormat: TimestampFormat = TimestampFormat.NONE,
    val defaultTimestampStyle: TimestampStyle = TimestampStyle.CLASSIC_ORANGE,
    val defaultFrameStyle: FrameStyle = FrameStyle.NONE,
    val hapticFeedbackEnabled: Boolean = true,
    val captureSoundEnabled: Boolean = true,
    val keepOriginalMedia: Boolean = false,
    val exportQuality: ExportQualityOption = ExportQualityOption.HIGH,
    val outputQuality: OutputQualityOption = OutputQualityOption.FHD,
    val defaultSimulatedQuality: SimulatedCameraQuality = SimulatedCameraQuality.ORIGINAL,
    val performanceProfile: PerformanceProfile = PerformanceProfile.AUTO,
)
