package com.example

import com.example.core.media.RetroMobileAudioProcessor
import com.example.core.model.AdaptiveQualityTier
import com.example.core.model.AppSettings
import com.example.core.model.CameraAspectRatio
import com.example.core.model.ClassicAudioMode
import com.example.core.model.EffectParameters
import com.example.core.model.FrameStyle
import com.example.core.model.OutputQualityOption
import com.example.core.model.PerformanceProfile
import com.example.core.model.PresetCollection
import com.example.core.model.SimulatedCameraQuality
import com.example.core.model.TimestampFormat
import com.example.core.util.AspectRatioMath
import com.example.core.util.DateFormatter
import com.example.core.util.PerformanceManager
import com.example.data.presets.BuiltInPresets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AftertapeUnitTests {

    @Test
    fun builtInPresets_containOriginalAndEightDistinctFilmsPlusFourClassicMobile() {
        val all = BuiltInPresets.all
        assertEquals(13, all.size)
        assertEquals(BuiltInPresets.ORIGINAL_ID, all.first().id)
        assertTrue(all.first().parameters.isEffectivelyOriginal())

        val filmAndTape = all.drop(1).filter { it.collection == PresetCollection.FILM_TAPE }
        assertEquals(8, filmAndTape.size)
        assertEquals(8, filmAndTape.map { it.id }.toSet().size)
        assertEquals(8, filmAndTape.map { it.parameters }.toSet().size)

        // Default preset must be FORGOTTEN 98
        assertEquals("forgotten_98", BuiltInPresets.DEFAULT_ID)
        val forgotten = BuiltInPresets.byId(BuiltInPresets.DEFAULT_ID)
        assertEquals("FORGOTTEN 98", forgotten.name)
        assertFalse(forgotten.isPremiumTier)

        // Silver preset must be full monochrome
        val silver = BuiltInPresets.byId("silver")
        assertEquals(1.0f, silver.parameters.monochrome, 0.001f)
        assertFalse(silver.isPremiumTier)
    }

    @Test
    fun classicMobilePresets_areDistinctAndBrandFree() {
        val classic = BuiltInPresets.all.filter { it.collection == PresetCollection.CLASSIC_MOBILE }
        assertEquals(4, classic.size)
        assertEquals(
            setOf(
                BuiltInPresets.MOBILE_03_ID,
                BuiltInPresets.MOBILE_NIGHT_ID,
                BuiltInPresets.POCKET_VIDEO_06_ID,
                BuiltInPresets.MOBILE_2008_ID,
            ),
            classic.map { it.id }.toSet(),
        )
        assertEquals(4, classic.map { it.parameters }.toSet().size)
        for (preset in classic) {
            assertTrue(preset.parameters.hasClassicMobileEffects())
            assertFalse(preset.parameters.isEffectivelyOriginal())
            assertFalse(preset.name.contains("nokia", ignoreCase = true))
            assertFalse(preset.mood.contains("nokia", ignoreCase = true))
            assertFalse(preset.code.contains("nokia", ignoreCase = true))
        }
        assertEquals(
            SimulatedCameraQuality.MP_0_3_VGA,
            BuiltInPresets.byId(BuiltInPresets.MOBILE_03_ID).parameters.simulatedQuality,
        )
        assertEquals(
            15,
            BuiltInPresets.byId(BuiltInPresets.POCKET_VIDEO_06_ID).parameters.simulatedFps,
        )
    }

    @Test
    fun appSettings_matchConfirmedDefaults() {
        val defaults = AppSettings()
        assertEquals(TimestampFormat.NONE, defaults.defaultTimestampFormat)
        assertEquals(FrameStyle.NONE, defaults.defaultFrameStyle)
        assertFalse(defaults.keepOriginalMedia)
        assertEquals(BuiltInPresets.DEFAULT_ID, defaults.defaultPresetId)
        assertEquals(PerformanceProfile.AUTO, defaults.performanceProfile)
        assertEquals(ClassicAudioMode.ORIGINAL, defaults.classicAudioMode)
        assertEquals(OutputQualityOption.FHD, defaults.outputQuality)
    }

    @Test
    fun effectParameters_clampAndRoundTripJsonIncludingClassicMobile() {
        val raw = EffectParameters(
            intensity = 1.8f,
            fade = -0.3f,
            contrast = 2.0f,
            grainAmount = 0.45f,
            bloom = 0.55f,
            halation = 0.30f,
            tapeDistortion = 0.72f,
            simulatedQuality = SimulatedCameraQuality.MP_0_3_VGA,
            jpegArtifacts = 1.4f,
            colorBanding = -0.2f,
            oversharpen = 0.52f,
            chromaBleed = 0.38f,
            purpleFringing = 0.44f,
            lowLightNoise = 0.85f,
            simulatedFps = 17, // invalid -> should clamp to 0
            timestampFormat = TimestampFormat.MM_DD_YYYY,
            frameStyle = FrameStyle.CAMCORDER,
            customTimestampText = "'98 05 12",
        )
        val clamped = raw.clamped()
        assertEquals(1.0f, clamped.intensity, 0.001f)
        assertEquals(0.0f, clamped.fade, 0.001f)
        assertEquals(1.0f, clamped.contrast, 0.001f)
        assertEquals(1.0f, clamped.jpegArtifacts, 0.001f)
        assertEquals(0.0f, clamped.colorBanding, 0.001f)
        assertEquals(0, clamped.simulatedFps)

        val withValidFps = clamped.copy(simulatedFps = 15)
        val roundTripped = EffectParameters.fromJsonString(withValidFps.toJsonString())
        assertEquals(withValidFps, roundTripped)

        // Legacy JSON without Classic Mobile keys must deserialize safely with neutral defaults
        val legacyJson = """{"intensity":0.9,"fade":0.2,"grainAmount":0.35,"timestampFormat":"NONE","frameStyle":"NONE"}"""
        val legacy = EffectParameters.fromJsonString(legacyJson)
        assertEquals(SimulatedCameraQuality.ORIGINAL, legacy.simulatedQuality)
        assertEquals(0f, legacy.jpegArtifacts, 0.001f)
        assertEquals(0f, legacy.colorBanding, 0.001f)
        assertEquals(0f, legacy.oversharpen, 0.001f)
        assertEquals(0f, legacy.chromaBleed, 0.001f)
        assertEquals(0f, legacy.purpleFringing, 0.001f)
        assertEquals(0f, legacy.lowLightNoise, 0.001f)
        assertEquals(0, legacy.simulatedFps)
        assertFalse(legacy.hasClassicMobileEffects())
    }

    @Test
    fun outputQualityOption_decouplesVisualQualityAndAlignsDimensions() {
        val fhd43Landscape = OutputQualityOption.FHD.computeOutputDimensions(
            srcW = 640,
            srcH = 480,
            aspectRatio = CameraAspectRatio.RATIO_4_3,
            simulatedQuality = SimulatedCameraQuality.MP_0_3_VGA,
            evenAligned = true,
        )
        assertEquals(1440 to 1080, fhd43Landscape)

        val fhd169Landscape = OutputQualityOption.FHD.computeOutputDimensions(
            srcW = 1280,
            srcH = 720,
            aspectRatio = CameraAspectRatio.RATIO_16_9,
            evenAligned = true,
        )
        assertEquals(1920 to 1080, fhd169Landscape)

        val fhd916Portrait = OutputQualityOption.FHD.computeOutputDimensions(
            srcW = 720,
            srcH = 1280,
            aspectRatio = CameraAspectRatio.RATIO_9_16,
            evenAligned = true,
        )
        assertEquals(1080 to 1920, fhd916Portrait)

        val retroLandscape = OutputQualityOption.RETRO_NATIVE.computeOutputDimensions(
            srcW = 1920,
            srcH = 1440,
            aspectRatio = CameraAspectRatio.RATIO_4_3,
            simulatedQuality = SimulatedCameraQuality.MP_0_3_VGA,
            evenAligned = true,
        )
        assertEquals(640 to 480, retroLandscape)

        val retroPortrait = OutputQualityOption.RETRO_NATIVE.computeOutputDimensions(
            srcW = 1440,
            srcH = 1920,
            aspectRatio = CameraAspectRatio.RATIO_4_3,
            simulatedQuality = SimulatedCameraQuality.MP_0_3_VGA,
            evenAligned = true,
        )
        assertEquals(480 to 640, retroPortrait)

        // Even-alignment check for arbitrary odd sizes
        val oddHd = OutputQualityOption.HD.computeOutputDimensions(
            srcW = 1001,
            srcH = 751,
            aspectRatio = null,
            evenAligned = true,
        )
        assertEquals(0, oddHd.first % 2)
        assertEquals(0, oddHd.second % 2)
    }

    @Test
    fun performanceManager_appliesHysteresisRecordingLockAndCriticalThermalStop() {
        var fakeNow = 100_000L
        val pm = PerformanceManager(context = null, clockMs = { fakeNow })
        assertEquals(PerformanceProfile.AUTO, pm.profile.value)
        assertEquals(AdaptiveQualityTier.HIGH, pm.activeTier.value)

        // Single brief spike (15 frames) must NOT downgrade quality
        repeat(15) { pm.recordFrameTimeMs(45f) }
        assertEquals(AdaptiveQualityTier.HIGH, pm.activeTier.value)

        // Sustained slow frames after downgrade cooldown MUST step down from HIGH -> BALANCED
        fakeNow += PerformanceManager.DOWNGRADE_COOLDOWN_MS + 1_000L
        repeat(60) { pm.recordFrameTimeMs(45f) }
        assertEquals(AdaptiveQualityTier.BALANCED, pm.activeTier.value)

        // Recording lock prevents tier downgrades even under severe thermal signal
        pm.setRecordingActive(true)
        pm.onThermalStatusChanged(PerformanceManager.THERMAL_SEVERE)
        assertEquals(AdaptiveQualityTier.BALANCED, pm.activeTier.value)
        assertFalse(pm.shouldSafelyStopRecording.value)

        // Critical thermal while recording raises safe-stop warning without crashing
        pm.onThermalStatusChanged(PerformanceManager.THERMAL_CRITICAL)
        assertTrue(pm.shouldSafelyStopRecording.value)
        assertEquals(AdaptiveQualityTier.BALANCED, pm.activeTier.value)

        // Ending recording clears warning and applies queued downgrade pressure
        pm.setRecordingActive(false)
        assertFalse(pm.shouldSafelyStopRecording.value)
        assertEquals(AdaptiveQualityTier.COMPATIBILITY, pm.activeTier.value)
    }

    @Test
    fun retroBandState_attenuatesSubBassAndBoundsOutput() {
        val sampleRate = 44_100
        val lowFreqRms = measureSteadyRms(sampleRate, freqHz = 60.0, amp = 0.6f)
        val midFreqRms = measureSteadyRms(sampleRate, freqHz = 1000.0, amp = 0.6f)
        assertTrue("Expected low-frequency attenuation ($lowFreqRms < $midFreqRms)", lowFreqRms < midFreqRms * 0.55)

        val state = RetroMobileAudioProcessor.RetroBandState()
        state.configure(sampleRate)
        var peak = 0f
        repeat(400) { idx ->
            val input = if (idx % 2 == 0) 2.5f else -2.5f // extreme overload test
            val out = state.processSample(input)
            assertTrue(out.isFinite())
            if (abs(out) > peak) peak = abs(out)
        }
        assertTrue("Expected bounded output <= 0.98, got $peak", peak <= 0.981f)
    }

    private fun measureSteadyRms(sampleRate: Int, freqHz: Double, amp: Float): Double {
        val state = RetroMobileAudioProcessor.RetroBandState()
        state.configure(sampleRate)
        val total = 4_000
        val skip = 1_500
        var sumSq = 0.0
        for (n in 0 until total) {
            val s = (sin(2.0 * PI * freqHz * n / sampleRate) * amp).toFloat()
            val out = state.processSample(s)
            if (n >= skip) sumSq += out * out
        }
        return sqrt(sumSq / (total - skip))
    }

    @Test
    fun aspectRatioCrop_computesCenteredRectAccurately() {
        // Landscape 1600x900 cropped to 1:1 square
        val sq = AspectRatioMath.computeCenterCropRect(1600, 900, 1f)
        assertEquals(900, sq.width)
        assertEquals(900, sq.height)
        assertEquals(350, sq.left)
        assertEquals(0, sq.top)

        // Portrait 1080x1920 cropped to 4:3 portrait (3/4 = 0.75)
        val p43 = AspectRatioMath.computeCenterCropRect(1080, 1920, CameraAspectRatio.RATIO_4_3.portraitWidthOverHeight())
        assertEquals(1080, p43.width)
        assertEquals(1440, p43.height)
        assertEquals(240, p43.top)

        assertNotEquals(sq.width, p43.height)
    }

    @Test
    fun dateFormatter_formatsDurationTimestampAndSize() {
        assertEquals("00:00", DateFormatter.formatDuration(0L))
        assertEquals("01:05", DateFormatter.formatDuration(65_000L))
        assertEquals("1:02:03", DateFormatter.formatDuration(3_723_000L))
        assertEquals("", DateFormatter.formatTimestamp(TimestampFormat.NONE))
        assertEquals("'98 08 14", DateFormatter.formatTimestamp(TimestampFormat.CUSTOM, "'98 08 14"))
        assertEquals("512 KB", DateFormatter.formatFileSize(512 * 1024L))
        assertEquals("2.5 MB", DateFormatter.formatFileSize((2.5 * 1024 * 1024).toLong()))
    }
}
