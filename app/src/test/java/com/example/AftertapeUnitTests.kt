package com.example

import com.example.core.model.AppSettings
import com.example.core.model.CameraAspectRatio
import com.example.core.model.EffectParameters
import com.example.core.model.FrameStyle
import com.example.core.model.TimestampFormat
import com.example.core.util.AspectRatioMath
import com.example.core.util.DateFormatter
import com.example.data.presets.BuiltInPresets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AftertapeUnitTests {

    @Test
    fun builtInPresets_containOriginalAndEightDistinctFilms() {
        val all = BuiltInPresets.all
        assertEquals(9, all.size)
        assertEquals(BuiltInPresets.ORIGINAL_ID, all.first().id)
        assertTrue(all.first().parameters.isEffectivelyOriginal())

        val films = all.drop(1)
        assertEquals(8, films.size)
        assertEquals(8, films.map { it.id }.toSet().size)
        assertEquals(8, films.map { it.parameters }.toSet().size)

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
    fun appSettings_matchConfirmedDefaults() {
        val defaults = AppSettings()
        assertEquals(TimestampFormat.NONE, defaults.defaultTimestampFormat)
        assertEquals(FrameStyle.NONE, defaults.defaultFrameStyle)
        assertFalse(defaults.keepOriginalMedia)
        assertEquals(BuiltInPresets.DEFAULT_ID, defaults.defaultPresetId)
    }

    @Test
    fun effectParameters_clampAndRoundTripJson() {
        val raw = EffectParameters(
            intensity = 1.8f,
            fade = -0.3f,
            contrast = 2.0f,
            grainAmount = 0.45f,
            bloom = 0.55f,
            halation = 0.30f,
            tapeDistortion = 0.72f,
            timestampFormat = TimestampFormat.MM_DD_YYYY,
            frameStyle = FrameStyle.CAMCORDER,
            customTimestampText = "'98 05 12",
        )
        val clamped = raw.clamped()
        assertEquals(1.0f, clamped.intensity, 0.001f)
        assertEquals(0.0f, clamped.fade, 0.001f)
        assertEquals(1.0f, clamped.contrast, 0.001f)

        val roundTripped = EffectParameters.fromJsonString(clamped.toJsonString())
        assertEquals(clamped, roundTripped)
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
