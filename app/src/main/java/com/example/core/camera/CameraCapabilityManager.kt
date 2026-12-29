package com.example.core.camera

import android.hardware.camera2.CameraCharacteristics
import android.media.CamcorderProfile
import android.media.MediaCodecList
import android.media.MediaRecorder
import android.os.Build
import android.util.Range
import android.util.Size
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.Quality
import com.example.core.model.CameraCapabilities
import com.example.core.model.LensOption
import com.example.core.model.VideoQualityTier
import java.util.concurrent.ConcurrentHashMap

object CameraCapabilityManager {

    private val videoQualitiesCache = ConcurrentHashMap<String, List<VideoQualityTier>>()
    private val verifiedStandardProfilesCache = ConcurrentHashMap<String, Set<Int>>()

    private val STANDARD_PROFILE_QUALITIES = listOf(
        CamcorderProfile.QUALITY_480P,
        CamcorderProfile.QUALITY_720P,
        CamcorderProfile.QUALITY_1080P,
        CamcorderProfile.QUALITY_2160P,
    )

    private val regularEncoders by lazy {
        runCatching {
            MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { it.isEncoder }
        }.getOrDefault(emptyList())
    }

    private fun hasVideoEncoderForMime(mimeType: String, width: Int, height: Int): Boolean {
        if (mimeType.isBlank() || width <= 0 || height <= 0) return false
        return regularEncoders.any { info ->
            info.supportedTypes.any { type ->
                if (!type.equals(mimeType, ignoreCase = true)) {
                    false
                } else {
                    val caps = runCatching { info.getCapabilitiesForType(type).videoCapabilities }.getOrNull()
                    caps == null || caps.isSizeSupported(width, height) || caps.isSizeSupported(height, width)
                }
            }
        }
    }

    private fun hasAnyVideoEncoder(width: Int, height: Int): Boolean {
        if (width <= 0 || height <= 0) return false
        return regularEncoders.any { info ->
            info.supportedTypes.any { type ->
                if (!type.startsWith("video/", ignoreCase = true)) {
                    false
                } else {
                    val caps = runCatching { info.getCapabilitiesForType(type).videoCapabilities }.getOrNull()
                    caps == null || caps.isSizeSupported(width, height) || caps.isSizeSupported(height, width)
                }
            }
        }
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun verifiedStandardProfiles(cameraInfo: CameraInfo): Set<Int> {
        val camId = runCatching { Camera2CameraInfo.from(cameraInfo).cameraId }.getOrNull() ?: return emptySet()
        return verifiedStandardProfilesCache.getOrPut(camId) {
            val numericId = camId.toIntOrNull() ?: return@getOrPut emptySet()
            val supportedRecorderSizes: Set<Size>? = runCatching {
                val map = Camera2CameraInfo.from(cameraInfo)
                    .getCameraCharacteristic(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
                map?.getOutputSizes(MediaRecorder::class.java)?.toSet()
            }.getOrNull()

            val valid = LinkedHashSet<Int>()
            for (profileQuality in STANDARD_PROFILE_QUALITIES) {
                val isSupported = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    runCatching {
                        val profiles = CamcorderProfile.getAll(camId, profileQuality)
                        profiles?.videoProfiles?.any { vp ->
                            val sizeOk = supportedRecorderSizes == null ||
                                supportedRecorderSizes.contains(Size(vp.width, vp.height))
                            vp.width > 0 && vp.height > 0 && sizeOk &&
                                hasVideoEncoderForMime(vp.mediaType, vp.width, vp.height)
                        } == true
                    }.getOrDefault(false)
                } else {
                    @Suppress("DEPRECATION")
                    runCatching {
                        if (!CamcorderProfile.hasProfile(numericId, profileQuality)) {
                            false
                        } else {
                            val profile = CamcorderProfile.get(numericId, profileQuality)
                            val sizeOk = supportedRecorderSizes == null ||
                                supportedRecorderSizes.contains(Size(profile.videoFrameWidth, profile.videoFrameHeight))
                            sizeOk && hasAnyVideoEncoder(profile.videoFrameWidth, profile.videoFrameHeight)
                        }
                    }.getOrDefault(false)
                }
                if (isSupported) {
                    valid.add(profileQuality)
                }
            }
            valid
        }
    }

    fun hasCamcorderProfiles(cameraInfo: CameraInfo): Boolean =
        verifiedStandardProfiles(cameraInfo).isNotEmpty()

    @OptIn(ExperimentalCamera2Interop::class)
    fun supportedVideoQualities(cameraInfo: CameraInfo?): List<VideoQualityTier> {
        if (cameraInfo == null) return listOf(VideoQualityTier.HD, VideoQualityTier.FHD)
        val camId = runCatching { Camera2CameraInfo.from(cameraInfo).cameraId }.getOrNull() ?: "default"
        return videoQualitiesCache.getOrPut(camId) {
            val profiles = verifiedStandardProfiles(cameraInfo)
            // Derive directly from verified EncoderProfiles/CamcorderProfiles so emulators and
            // devices without valid media_profiles never trigger CapabilitiesByQuality error logs.
            buildList {
                if (profiles.contains(CamcorderProfile.QUALITY_720P)) add(VideoQualityTier.HD)
                if (profiles.contains(CamcorderProfile.QUALITY_1080P)) add(VideoQualityTier.FHD)
                if (profiles.contains(CamcorderProfile.QUALITY_2160P)) add(VideoQualityTier.UHD_4K)
            }.ifEmpty { listOf(VideoQualityTier.HD) }
        }
    }

    fun inspect(
        provider: ProcessCameraProvider,
        activeCameraInfo: CameraInfo?,
    ): CameraCapabilities {
        val hasBack = runCatching { provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) }.getOrDefault(false)
        val hasFront = runCatching { provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA) }.getOrDefault(false)
        val hasFlash = activeCameraInfo?.hasFlashUnit() ?: false

        val zoomState = activeCameraInfo?.zoomState?.value
        val minZoom = zoomState?.minZoomRatio ?: 1f
        val maxZoom = zoomState?.maxZoomRatio ?: 1f

        val expState = activeCameraInfo?.exposureState
        val expRange: Range<Int>? = expState?.exposureCompensationRange
        val minExp = if (expState?.isExposureCompensationSupported == true) expRange?.lower ?: 0 else 0
        val maxExp = if (expState?.isExposureCompensationSupported == true) expRange?.upper ?: 0 else 0
        val expStep = if (expState?.isExposureCompensationSupported == true) {
            expState.exposureCompensationStep.toFloat()
        } else {
            0.33f
        }

        val supportedQualities = supportedVideoQualities(activeCameraInfo)

        val lenses = buildList {
            if (hasBack) {
                if (minZoom <= 0.75f) {
                    add(LensOption("back_uw", "0.5×", isFront = false, zoomRatio = minZoom.coerceAtLeast(0.5f)))
                }
                add(LensOption("back_1x", "1×", isFront = false, zoomRatio = 1f))
                if (maxZoom >= 2.0f) {
                    add(LensOption("back_2x", "2×", isFront = false, zoomRatio = 2f))
                }
                if (maxZoom >= 3.0f) {
                    add(LensOption("back_3x", "3×", isFront = false, zoomRatio = 3f))
                }
            }
            if (hasFront) {
                add(LensOption("front_1x", "FRONT", isFront = true, zoomRatio = 1f))
            }
        }

        return CameraCapabilities(
            hasBackCamera = hasBack,
            hasFrontCamera = hasFront,
            hasFlash = hasFlash,
            minZoom = minZoom,
            maxZoom = maxZoom,
            minExposureIndex = minExp,
            maxExposureIndex = maxExp,
            exposureStepEv = expStep,
            supportedVideoQualities = supportedQualities,
            supportedFps = listOf(30),
            lensOptions = lenses,
        )
    }

    fun toCameraXQuality(tier: VideoQualityTier): Quality = when (tier) {
        VideoQualityTier.HD -> Quality.HD
        VideoQualityTier.FHD -> Quality.FHD
        VideoQualityTier.UHD_4K -> Quality.UHD
    }
}
