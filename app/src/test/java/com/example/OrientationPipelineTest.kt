package com.example

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Typeface
import androidx.exifinterface.media.ExifInterface
import com.example.core.graphics.AnalogShaders
import com.example.core.graphics.CoordinateSpace
import com.example.core.graphics.OffscreenPhotoProcessor
import com.example.core.graphics.OverlayRenderer
import com.example.core.model.CameraAspectRatio
import com.example.core.model.EffectParameters
import com.example.core.model.FrameStyle
import com.example.core.model.OutputQualityOption
import com.example.core.model.TimestampFormat
import com.example.core.model.TimestampStyle
import com.example.data.presets.BuiltInPresets
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Developer-only diagnostic verification suite for AFTERTAPE's global orientation
 * and compositing coordinate pipeline. Lives exclusively under src/test so no
 * diagnostic overlays ever ship in production builds.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class OrientationPipelineTest {

    /**
     * Generates an asymmetric diagnostic bitmap with distinct quadrant colors, labels,
     * directional arrows, and a bright light source in the TOP-LEFT corner.
     */
    private fun createDiagnosticTestBitmap(width: Int = 240, height: Int = 320): Bitmap {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val hw = width / 2f
        val hh = height / 2f

        // Distinct asymmetric quadrant backgrounds
        val paint = Paint()
        paint.color = Color.rgb(210, 40, 40) // TOP-LEFT = Red
        canvas.drawRect(0f, 0f, hw, hh, paint)
        paint.color = Color.rgb(40, 195, 40) // TOP-RIGHT = Green
        canvas.drawRect(hw, 0f, width.toFloat(), hh, paint)
        paint.color = Color.rgb(40, 65, 220) // BOTTOM-LEFT = Blue
        canvas.drawRect(0f, hh, hw, height.toFloat(), paint)
        paint.color = Color.rgb(225, 205, 35) // BOTTOM-RIGHT = Yellow
        canvas.drawRect(hw, hh, width.toFloat(), height.toFloat(), paint)

        // Bright light source exclusively in TOP-LEFT quadrant
        paint.color = Color.WHITE
        canvas.drawCircle(width * 0.16f, height * 0.14f, minOf(width, height) * 0.08f, paint)

        // Asymmetric labels & directional arrows positioned near midline so corner markers stay unobstructed
        paint.color = Color.BLACK
        paint.textSize = minOf(width, height) * 0.06f
        paint.typeface = Typeface.MONOSPACE
        canvas.drawText("TOP LEFT →", 6f, height * 0.44f, paint)
        canvas.drawText("TOP RIGHT", hw + 6f, height * 0.44f, paint)
        canvas.drawText("BOT LEFT ↓", 6f, height * 0.58f, paint)
        canvas.drawText("BOT RIGHT", hw + 6f, height * 0.58f, paint)
        return bmp
    }

    private fun sampleCornerColors(bmp: Bitmap): List<Triple<Int, Int, Int>> {
        val coords = listOf(
            (bmp.width * 0.35f).toInt() to (bmp.height * 0.25f).toInt(), // TL
            (bmp.width * 0.75f).toInt() to (bmp.height * 0.25f).toInt(), // TR
            (bmp.width * 0.25f).toInt() to (bmp.height * 0.75f).toInt(), // BL
            (bmp.width * 0.75f).toInt() to (bmp.height * 0.75f).toInt(), // BR
        )
        return coords.map { (x, y) ->
            val c = bmp.getPixel(x.coerceIn(0, bmp.width - 1), y.coerceIn(0, bmp.height - 1))
            Triple(Color.red(c), Color.green(c), Color.blue(c))
        }
    }

    private fun assertDiagnosticQuadrantsUpright(bmp: Bitmap, label: String) {
        val (tl, tr, bl, br) = sampleCornerColors(bmp)
        // TL must stay predominantly Red
        assertTrue("$label TL should be red-dominant, got $tl", tl.first > tl.second + 40 && tl.first > tl.third + 40)
        // TR must stay predominantly Green
        assertTrue("$label TR should be green-dominant, got $tr", tr.second > tr.first + 40 && tr.second > tr.third + 40)
        // BL must stay predominantly Blue
        assertTrue("$label BL should be blue-dominant, got $bl", bl.third > bl.first + 40 && bl.third > bl.second + 40)
        // BR must stay predominantly Yellow (R & G high, B low)
        assertTrue("$label BR should be yellow-dominant, got $br", br.first > br.third + 40 && br.second > br.third + 40)
    }

    @Test
    fun allBuiltInPresets_preserveCanonicalOrientationOnAsymmetricImage() = runBlocking {
        val src = createDiagnosticTestBitmap(240, 320)
        for (preset in BuiltInPresets.all) {
            val out = OffscreenPhotoProcessor.processPhoto(
                source = src,
                params = preset.parameters,
                aspectRatio = CameraAspectRatio.RATIO_4_3,
                rotationDegrees = 0,
                maxLongEdgePx = 640,
                outputQuality = OutputQualityOption.ORIGINAL_CAPTURE,
            )
            // Skip monochrome channel dominance check for pure B&W Silver preset
            if (preset.parameters.monochrome < 0.8f) {
                assertDiagnosticQuadrantsUpright(out, preset.name)
            }
            // Bright light source in TOP-LEFT must remain strictly brighter than bottom-right across ALL presets
            val tlSpot = out.getPixel((out.width * 0.16f).toInt(), (out.height * 0.14f).toInt())
            val blSpot = out.getPixel((out.width * 0.16f).toInt(), (out.height * 0.86f).toInt())
            val tlLuma = 0.2126 * Color.red(tlSpot) + 0.7152 * Color.green(tlSpot) + 0.0722 * Color.blue(tlSpot)
            val blLuma = 0.2126 * Color.red(blSpot) + 0.7152 * Color.green(blSpot) + 0.0722 * Color.blue(blSpot)
            assertTrue("${preset.name}: top-left light source ($tlLuma) must exceed bottom-left ($blLuma)", tlLuma > blLuma + 20)
            if (out !== src) out.recycle()
        }
        src.recycle()
    }

    @Test
    fun expiredLightLeak_appearsOnTopLeftNotOppositeCorner() {
        val neutral = Bitmap.createBitmap(160, 200, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(40, 40, 40))
        }
        val expiredParams = EffectParameters(intensity = 1f, lightLeak = 1f)
        val out = OffscreenPhotoProcessor.renderSoftwareFallback(neutral, expiredParams, timestampMs = 1_700_000_000_000L)

        val tl = out.getPixel(10, 12)
        val br = out.getPixel(out.width - 10, out.height - 12)
        val tr = out.getPixel(out.width - 10, 12)
        val bl = out.getPixel(10, out.height - 12)

        assertTrue("Light leak must warm TOP-LEFT red ($tl) over BOTTOM-RIGHT ($br)", Color.red(tl) > Color.red(br) + 35)
        assertTrue("Light leak must warm TOP-LEFT red ($tl) over TOP-RIGHT ($tr)", Color.red(tl) > Color.red(tr) + 35)
        assertTrue("Light leak must be stronger at TOP-LEFT ($tl) than BOTTOM-LEFT ($bl)", Color.red(tl) > Color.red(bl))

        neutral.recycle()
        out.recycle()
    }

    @Test
    fun overlayRenderer_placesRecAndTimestampsInExactCanonicalCorners() {
        val recBmp = OverlayRenderer.renderOverlayBitmap(
            width = 400,
            height = 300,
            params = EffectParameters(showRecIndicator = true),
        )
        assertTrue("REC dot/label must appear in TOP-LEFT", countOpaquePixels(recBmp, 0, 0, 160, 90) > 20)
        assertEquals(0, countOpaquePixels(recBmp, 240, 0, 400, 90))
        assertEquals(0, countOpaquePixels(recBmp, 0, 210, 400, 300))
        recBmp.recycle()

        val orangeStamp = OverlayRenderer.renderOverlayBitmap(
            width = 400,
            height = 300,
            params = EffectParameters(
                timestampFormat = TimestampFormat.CUSTOM,
                timestampStyle = TimestampStyle.CLASSIC_ORANGE,
                customTimestampText = "'98 08 14",
            ),
        )
        assertTrue("CLASSIC_ORANGE stamp must appear in BOTTOM-RIGHT", countOpaquePixels(orangeStamp, 200, 220, 400, 300) > 40)
        assertEquals(0, countOpaquePixels(orangeStamp, 0, 0, 400, 120))
        orangeStamp.recycle()

        val camcorderStamp = OverlayRenderer.renderOverlayBitmap(
            width = 400,
            height = 300,
            params = EffectParameters(
                timestampFormat = TimestampFormat.CUSTOM,
                timestampStyle = TimestampStyle.CAMCORDER_WHITE,
                customTimestampText = "'06 04 11",
            ),
        )
        assertTrue("CAMCORDER_WHITE stamp must appear in BOTTOM-LEFT", countOpaquePixels(camcorderStamp, 0, 220, 200, 300) > 40)
        assertEquals(0, countOpaquePixels(camcorderStamp, 0, 0, 400, 120))
        camcorderStamp.recycle()
    }

    @Test
    fun exifOrientation_restoresAllEightTagsToCanonicalUpright() {
        val canonical = createDiagnosticTestBitmap(160, 200)
        // For each EXIF tag, apply the INVERSE transform to simulate how a raw camera sensor stores bytes,
        // then verify CoordinateSpace.applyExifOrientation restores TL=R, TR=G, BL=B, BR=Y.
        val tags = listOf(
            ExifInterface.ORIENTATION_NORMAL,
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL,
            ExifInterface.ORIENTATION_ROTATE_180,
            ExifInterface.ORIENTATION_FLIP_VERTICAL,
            ExifInterface.ORIENTATION_TRANSPOSE,
            ExifInterface.ORIENTATION_ROTATE_90,
            ExifInterface.ORIENTATION_TRANSVERSE,
            ExifInterface.ORIENTATION_ROTATE_270,
        )
        for (tag in tags) {
            val forward = CoordinateSpace.exifOrientationToMatrix(tag)
            val simulatedRaw = if (forward == null) {
                canonical.copy(Bitmap.Config.ARGB_8888, false)
            } else {
                val inv = Matrix()
                assertTrue("Matrix must be invertible for EXIF tag $tag", forward.invert(inv))
                Bitmap.createBitmap(canonical, 0, 0, canonical.width, canonical.height, inv, true)
            }
            val restored = CoordinateSpace.applyExifOrientation(simulatedRaw, tag, recycleSource = true)
            assertEquals("Width mismatch after EXIF $tag", canonical.width, restored.width)
            assertEquals("Height mismatch after EXIF $tag", canonical.height, restored.height)
            assertDiagnosticQuadrantsUpright(restored, "EXIF_$tag")
            restored.recycle()
        }
        canonical.recycle()
    }

    @Test
    fun outputQualitiesAndAspectRatios_keepUprightOrientationPostScale() = runBlocking {
        val landscape = createDiagnosticTestBitmap(400, 300)
        val cases = listOf(
            Triple(CameraAspectRatio.RATIO_4_3, OutputQualityOption.SD, 640 to 480),
            Triple(CameraAspectRatio.RATIO_4_3, OutputQualityOption.HD, 960 to 720),
            Triple(CameraAspectRatio.RATIO_16_9, OutputQualityOption.FHD, 1920 to 1080),
        )
        val params = BuiltInPresets.byId(BuiltInPresets.MOBILE_03_ID).parameters.copy(
            frameStyle = FrameStyle.CAMCORDER,
            timestampFormat = TimestampFormat.CUSTOM,
            customTimestampText = "'04 07 22",
        )
        for ((ratio, outQ, expected) in cases) {
            val result = OffscreenPhotoProcessor.processPhoto(
                source = landscape,
                params = params,
                aspectRatio = ratio,
                rotationDegrees = 0,
                maxLongEdgePx = 2560,
                outputQuality = outQ,
            )
            assertEquals("Unexpected width for $ratio / $outQ", expected.first, result.width)
            assertEquals("Unexpected height for $ratio / $outQ", expected.second, result.height)
            assertDiagnosticQuadrantsUpright(result, "${ratio.label}_${outQ.label}")
            result.recycle()
        }
        landscape.recycle()
    }

    @Test
    fun coordinateSpace_separatesDisplayAndCameraSensorTransforms() {
        // Round-trip canonical screen <-> display UV for both GL bottom-up and Bitmap top-down
        for (topDown in listOf(false, true)) {
            val (du, dv) = CoordinateSpace.screenToDisplayUv(0.15f, 0.85f, topDown)
            val (su, sv) = CoordinateSpace.displayToScreenUv(du, dv, topDown)
            assertEquals(0.15f, su, 0.0001f)
            assertEquals(0.85f, sv, 0.0001f)
        }
        // GL bottom-up top-left is screen (0, 1) -> display (0, 0)
        assertEquals(0f to 0f, CoordinateSpace.screenToDisplayUv(0f, 1f, topDownOutput = false))
        // Bitmap top-down top-left is screen (0, 0) -> display (0, 0)
        assertEquals(0f to 0f, CoordinateSpace.screenToDisplayUv(0f, 0f, topDownOutput = true))

        // Front camera 270° + horizontal mirror matrix maps screen LEFT (0.1, 0.5) cleanly
        val frontMatrix = floatArrayOf(
            0f, 1f, 0f, 0f,
            1f, 0f, 0f, 0f,
            0f, 0f, 1f, 0f,
            0f, 0f, 0f, 1f,
        )
        val (u, v) = CoordinateSpace.transformScreenToSourceUv(frontMatrix, 0.1f, 0.5f)
        assertEquals(0.5f, u, 0.001f)
        assertEquals(0.1f, v, 0.001f)
        // Meanwhile displayUv remains independent of frontMatrix!
        val (dispU, dispV) = CoordinateSpace.screenToDisplayUv(0.1f, 0.5f, topDownOutput = false)
        assertEquals(0.1f, dispU, 0.001f)
        assertEquals(0.5f, dispV, 0.001f)
    }

    @Test
    fun shaders_enforceUnifiedCoordinateContractWithoutLegacyFlipUniform() {
        val vs = AnalogShaders.FULLSCREEN_VERTEX_SHADER
        val fsOes = AnalogShaders.mainAnalogFragmentShader(isExternalOes = true)
        val fs2d = AnalogShaders.mainAnalogFragmentShader(isExternalOes = false)
        val upscale = AnalogShaders.UPSCALE_COMPOSITE_FRAGMENT_SHADER

        assertTrue(vs.contains("varying vec2 vScreenCoord;"))
        assertTrue(vs.contains("vScreenCoord = aTexCoord;"))

        for (fs in listOf(fsOes, fs2d)) {
            assertFalse("Legacy uFlipOverlayY must be removed", fs.contains("uFlipOverlayY"))
            assertTrue("Fragment shader must declare uTopDownOutput", fs.contains("uniform float uTopDownOutput;"))
            assertTrue("Fragment shader must declare uTexMatrix", fs.contains("uniform mat4 uTexMatrix;"))
            assertTrue("Bloom must be sampled in screenUv space", fs.contains("texture2D(uBloomTexture, clamp(screenUv"))
            assertTrue("Overlay must be sampled in canonical displayUv space", fs.contains("texture2D(uOverlayTexture, clamp(displayUv"))
            assertTrue("Light leak must use canonical displayUv", fs.contains("displayUv.x + sin(displayUv.y"))
            assertTrue("Scanlines must use canonical displayUv.y", fs.contains("sin(displayUv.y * 540.0)"))
            assertTrue("Source lookups must map via uTexMatrix", fs.contains("vec2 toSourceUv(vec2 screenUv)"))
        }

        assertFalse("Upscale shader must not use legacy uFlipOverlayY", upscale.contains("uFlipOverlayY"))
        assertTrue("Upscale shader must use uTopDownOutput", upscale.contains("uniform float uTopDownOutput;"))
        assertTrue("Upscale overlay must use displayUv", upscale.contains("texture2D(uOverlayTexture, clamp(displayUv"))
    }

    private fun countOpaquePixels(bmp: Bitmap, left: Int, top: Int, right: Int, bottom: Int): Int {
        var count = 0
        for (y in top until bottom.coerceAtMost(bmp.height)) {
            for (x in left until right.coerceAtMost(bmp.width)) {
                if (Color.alpha(bmp.getPixel(x, y)) > 32) count++
            }
        }
        return count
    }
}
