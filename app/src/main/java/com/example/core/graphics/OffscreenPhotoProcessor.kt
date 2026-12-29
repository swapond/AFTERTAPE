package com.example.core.graphics

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.opengl.GLUtils
import android.util.Log
import com.example.core.model.AdaptiveQualityTier
import com.example.core.model.CameraAspectRatio
import com.example.core.model.EffectParameters
import com.example.core.model.OutputQualityOption
import com.example.core.util.AspectRatioMath
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.sin
import kotlin.random.Random

/**
 * Full-resolution still-image analog processor using the exact same GLSL shaders
 * and OverlayRenderer as the live CameraX pipeline via an offscreen EGL pbuffer.
 * Supports decoupled internal simulated camera quality vs final output resolution.
 */
object OffscreenPhotoProcessor {
    private const val TAG = "OffscreenPhotoProc"

    suspend fun processPhoto(
        source: Bitmap,
        params: EffectParameters,
        aspectRatio: CameraAspectRatio?,
        rotationDegrees: Int = 0,
        maxLongEdgePx: Int = 3840,
        timestampMs: Long = System.currentTimeMillis(),
        qualityTier: AdaptiveQualityTier = AdaptiveQualityTier.HIGH,
        outputQuality: OutputQualityOption = OutputQualityOption.ORIGINAL_CAPTURE,
    ): Bitmap = withContext(Dispatchers.Default) {
        val oriented = applyRotationAndScale(source, rotationDegrees, maxLongEdgePx)
        val cropped = if (aspectRatio != null) {
            val crop = AspectRatioMath.computeCenterCropRect(
                srcW = oriented.width,
                srcH = oriented.height,
                targetWidthOverHeight = if (oriented.height >= oriented.width) {
                    aspectRatio.portraitWidthOverHeight()
                } else {
                    aspectRatio.ratioValue
                },
            )
            if (crop.left == 0 && crop.top == 0 && crop.width == oriented.width && crop.height == oriented.height) {
                oriented
            } else {
                Bitmap.createBitmap(oriented, crop.left, crop.top, crop.width, crop.height)
            }
        } else {
            oriented
        }

        val (rawOutW, rawOutH) = outputQuality.computeOutputDimensions(
            srcW = cropped.width,
            srcH = cropped.height,
            aspectRatio = aspectRatio,
            simulatedQuality = params.simulatedQuality,
            evenAligned = false,
        )
        val outLongEdge = maxOf(rawOutW, rawOutH)
        val outCapScale = if (outLongEdge > maxLongEdgePx) maxLongEdgePx.toFloat() / outLongEdge else 1f
        val outW = (rawOutW * outCapScale).toInt().coerceAtLeast(64)
        val outH = (rawOutH * outCapScale).toInt().coerceAtLeast(64)

        if (params.isEffectivelyOriginal()) {
            val finalOrig = if (outW != cropped.width || outH != cropped.height) {
                Bitmap.createScaledBitmap(cropped, outW, outH, true)
            } else {
                cropped
            }
            if (oriented !== source && oriented !== cropped && oriented !== finalOrig) oriented.recycle()
            if (cropped !== source && cropped !== finalOrig) cropped.recycle()
            return@withContext finalOrig
        }

        val useRetroInternal = params.simulatedQuality.isSimulatedLowRes
        val (simW, simH) = if (useRetroInternal) {
            params.simulatedQuality.computeInternalSize(cropped.width, cropped.height)
        } else {
            outW to outH
        }

        // Downscale strictly before grading so softness, noise, and 8x8 DCT blocks feel authentically low-res
        val workingInput = if (simW != cropped.width || simH != cropped.height) {
            Bitmap.createScaledBitmap(cropped, simW, simH, true)
        } else {
            cropped
        }

        // Render grade WITHOUT overlay when we still need to bilinearly upscale,
        // so overlays stay razor-sharp at final output resolution.
        val needsPostScaleOverlay = (simW != outW || simH != outH) && OverlayRenderer.hasOverlay(params)
        val renderParams = if (needsPostScaleOverlay) {
            params.copy(timestampFormat = com.example.core.model.TimestampFormat.NONE, frameStyle = com.example.core.model.FrameStyle.NONE, showRecIndicator = false)
        } else {
            params
        }

        val gpuResult = runCatching {
            renderWithEgl(
                input = workingInput,
                params = renderParams,
                timestampMs = timestampMs,
                qualityTier = qualityTier,
                simulatedWidth = simW.toFloat(),
                simulatedHeight = simH.toFloat(),
            )
        }.onFailure { err ->
            Log.w(TAG, "Offscreen EGL unavailable, falling back to software analog render", err)
        }.getOrNull()

        val graded = gpuResult ?: renderSoftwareFallback(workingInput, renderParams, timestampMs)

        // Bilinear upscale to requested output dimensions (never introduces artificial modern sharpness)
        val scaledOutput = if (graded.width != outW || graded.height != outH) {
            val mutable = Bitmap.createScaledBitmap(graded, outW, outH, true)
            if (graded !== workingInput && graded !== mutable) graded.recycle()
            if (mutable.isMutable) mutable else mutable.copy(Bitmap.Config.ARGB_8888, true).also { mutable.recycle() }
        } else if (needsPostScaleOverlay && !graded.isMutable) {
            graded.copy(Bitmap.Config.ARGB_8888, true).also { if (graded !== workingInput) graded.recycle() }
        } else {
            graded
        }

        if (needsPostScaleOverlay) {
            OverlayRenderer.drawOverlay(Canvas(scaledOutput), outW, outH, params, timestampMs)
        }

        if (oriented !== source && oriented !== cropped && oriented !== scaledOutput) oriented.recycle()
        if (workingInput !== cropped && workingInput !== source && workingInput !== scaledOutput) workingInput.recycle()
        if (cropped !== source && cropped !== scaledOutput) cropped.recycle()
        scaledOutput
    }

    private fun applyRotationAndScale(src: Bitmap, rotationDegrees: Int, maxLongEdgePx: Int): Bitmap {
        val normRot = ((rotationDegrees % 360) + 360) % 360
        val longEdge = maxOf(src.width, src.height)
        val scale = if (longEdge > maxLongEdgePx) maxLongEdgePx.toFloat() / longEdge else 1f
        if (normRot == 0 && scale >= 0.999f) return src
        val matrix = Matrix().apply {
            if (scale < 0.999f) postScale(scale, scale)
            if (normRot != 0) postRotate(normRot.toFloat())
        }
        return Bitmap.createBitmap(src, 0, 0, src.width, src.height, matrix, true)
    }

    private fun renderWithEgl(
        input: Bitmap,
        params: EffectParameters,
        timestampMs: Long,
        qualityTier: AdaptiveQualityTier,
        simulatedWidth: Float = input.width.toFloat(),
        simulatedHeight: Float = input.height.toFloat(),
    ): Bitmap {
        val w = input.width
        val h = input.height
        val eglDisplay: EGLDisplay? = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        check(eglDisplay != null && eglDisplay != EGL14.EGL_NO_DISPLAY) { "No EGL display" }
        val version = IntArray(2)
        check(EGL14.eglInitialize(eglDisplay, version, 0, version, 1)) { "EGL init failed" }

        val cfgAttribs = intArrayOf(
            EGL14.EGL_RED_SIZE, 8,
            EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
            EGL14.EGL_NONE,
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val numCfg = IntArray(1)
        check(EGL14.eglChooseConfig(eglDisplay, cfgAttribs, 0, configs, 0, 1, numCfg, 0) && numCfg[0] > 0) {
            "No EGL pbuffer config"
        }
        val config = configs[0]
        val eglContext = EGL14.eglCreateContext(
            eglDisplay,
            config,
            EGL14.EGL_NO_CONTEXT,
            intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE),
            0,
        )
        check(eglContext != EGL14.EGL_NO_CONTEXT) { "No EGL context" }
        val eglSurface: EGLSurface = EGL14.eglCreatePbufferSurface(
            eglDisplay,
            config,
            intArrayOf(EGL14.EGL_WIDTH, w, EGL14.EGL_HEIGHT, h, EGL14.EGL_NONE),
            0,
        )
        check(eglSurface != EGL14.EGL_NO_SURFACE) { "No EGL pbuffer surface" }

        var program: ShaderProgram? = null
        val texIds = IntArray(2)
        var overlayBmp: Bitmap? = null
        try {
            check(EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) { "eglMakeCurrent failed" }
            GLES20.glViewport(0, 0, w, h)

            program = ShaderManager.buildProgram(
                AnalogShaders.FULLSCREEN_VERTEX_SHADER,
                AnalogShaders.mainAnalogFragmentShader(isExternalOes = false),
            )
            GLES20.glGenTextures(2, texIds, 0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texIds[0])
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, input, 0)

            val hasOverlay = OverlayRenderer.hasOverlay(params)
            if (hasOverlay) {
                overlayBmp = OverlayRenderer.renderOverlayBitmap(w, h, params, timestampMs)
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texIds[1])
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
                GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, overlayBmp, 0)
            }

            program.use()
            ShaderManager.bindQuad(program)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texIds[0])
            GLES20.glUniform1i(program.uniformLocation("uTexture"), 0)

            GLES20.glActiveTexture(GLES20.GL_TEXTURE2)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texIds[1])
            GLES20.glUniform1i(program.uniformLocation("uOverlayTexture"), 2)

            GLES20.glUniformMatrix4fv(
                program.uniformLocation("uTexMatrix"),
                1,
                false,
                ShaderManager.identityMatrix,
                0,
            )
            ShaderManager.uploadEffectUniforms(
                program = program,
                params = params,
                timeSeconds = (timestampMs % 10000L) / 1000f,
                texelW = 1f / w.coerceAtLeast(1),
                texelH = 1f / h.coerceAtLeast(1),
                bypass = false,
                useBloomTex = false,
                useOverlayTex = hasOverlay,
                qualityTier = qualityTier,
                topDownOutput = true,
                simulatedWidth = simulatedWidth,
                simulatedHeight = simulatedHeight,
            )
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            GLES20.glFinish()

            val buffer = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder())
            GLES20.glReadPixels(0, 0, w, h, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, buffer)
            check(GLES20.glGetError() == GLES20.GL_NO_ERROR) { "OpenGL error during offscreen readback" }
            // Fragment shader always emits opaque alpha=1.0; alpha==0 indicates a silent driver/stub failure.
            val centerAlphaOffset = ((h / 2) * w + (w / 2)) * 4 + 3
            check(buffer.get(centerAlphaOffset).toInt() and 0xFF != 0) { "Offscreen EGL produced blank frame" }
            buffer.rewind()
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            out.copyPixelsFromBuffer(buffer)
            return out
        } finally {
            overlayBmp?.recycle()
            program?.release()
            GLES20.glDeleteTextures(2, texIds, 0)
            EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            EGL14.eglDestroySurface(eglDisplay, eglSurface)
            EGL14.eglDestroyContext(eglDisplay, eglContext)
            EGL14.eglTerminate(eglDisplay)
        }
    }

    /**
     * Faithful CPU fallback implementing the same color, fade, contrast, classic mobile banding/noise,
     * grain, vignette, and overlay burn-in math when an offscreen EGL context is unavailable.
     */
    fun renderSoftwareFallback(
        input: Bitmap,
        params: EffectParameters,
        timestampMs: Long = System.currentTimeMillis(),
    ): Bitmap {
        val p = params.clamped()
        val w = input.width
        val h = input.height
        val pixels = IntArray(w * h)
        input.getPixels(pixels, 0, w, 0, 0, w, h)
        val rng = Random(timestampMs)

        val cAmount = 1f + p.contrast * 0.45f
        val blackLift = p.fade * 0.135f
        val whiteCeil = 0.965f - p.fade * 0.04f
        val satFactor = (1f + p.saturation).coerceIn(0f, 2f)
        val invW = 1f / w.coerceAtLeast(1)
        val invH = 1f / h.coerceAtLeast(1)
        val bandingLevels = 64f + (14f - 64f) * p.colorBanding

        for (y in 0 until h) {
            val ny = y * invH
            val dy = ny - 0.5f
            val scanFactor = if (p.tapeDistortion > 0.01f) {
                1f - (0.08f * p.tapeDistortion * (1f - (sin(ny * 540f) * 0.5f + 0.5f)))
            } else {
                1f
            }
            for (x in 0 until w) {
                val idx = y * w + x
                val px = pixels[idx]
                val or = Color.red(px) / 255f
                val og = Color.green(px) / 255f
                val ob = Color.blue(px) / 255f

                var r = (or + p.temperature * 0.11f + p.tint * 0.045f) * scanFactor
                var g = (og - p.tint * 0.09f) * scanFactor
                var b = (ob - p.temperature * 0.11f + p.tint * 0.045f) * scanFactor

                val luma = 0.2126f * r + 0.7152f * g + 0.0722f * b
                val sMask = (1f - ((luma - 0.05f) / 0.53f).coerceIn(0f, 1f))
                val hMask = ((luma - 0.42f) / 0.54f).coerceIn(0f, 1f)
                r += p.shadowCastR * sMask + p.highlightWarmth * hMask * 0.10f
                g += p.shadowCastG * sMask + p.highlightWarmth * hMask * 0.04f
                b += p.shadowCastB * sMask - p.highlightWarmth * hMask * 0.08f

                r = blackLift + (whiteCeil - blackLift) * (((r - 0.5f) * cAmount + 0.5f).coerceIn(0f, 1f))
                g = blackLift + (whiteCeil - blackLift) * (((g - 0.5f) * cAmount + 0.5f).coerceIn(0f, 1f))
                b = blackLift + (whiteCeil - blackLift) * (((b - 0.5f) * cAmount + 0.5f).coerceIn(0f, 1f))

                if (p.colorBanding > 0.005f) {
                    val qr = floor(r * bandingLevels + 0.5f) / bandingLevels
                    val qg = floor(g * bandingLevels + 0.5f) / bandingLevels
                    val qb = floor(b * bandingLevels + 0.5f) / bandingLevels
                    val mixB = p.colorBanding * 0.62f
                    r += (qr - r) * mixB
                    g += (qg - g) * mixB
                    b += (qb - b) * mixB
                }

                val gluma = 0.29f * r + 0.57f * g + 0.14f * b
                r = gluma + (r - gluma) * satFactor
                g = gluma + (g - gluma) * satFactor
                b = gluma + (b - gluma) * satFactor

                if (p.monochrome > 0.005f) {
                    val s = (0.32f * r + 0.56f * g + 0.12f * b).coerceIn(0f, 1f)
                    r += (s * 1.01f - r) * p.monochrome
                    g += (s - g) * p.monochrome
                    b += (s * 0.975f - b) * p.monochrome
                }

                if (p.grainAmount > 0.005f) {
                    val gVal = (rng.nextFloat() - 0.5f) * p.grainAmount * 0.13f *
                        (1f - abs(gluma * 2f - 1f) * 0.65f)
                    r += gVal
                    g += gVal
                    b += gVal
                }

                if (p.lowLightNoise > 0.005f) {
                    val darkMask = (1f - ((luma - 0.02f) / 0.48f).coerceIn(0f, 1f)) * p.lowLightNoise
                    val nr = (rng.nextFloat() - 0.5f) * 0.14f * darkMask
                    val ng = (rng.nextFloat() - 0.42f) * 0.18f * darkMask
                    val nb = (rng.nextFloat() - 0.5f) * 0.15f * darkMask
                    r += nr
                    g += ng
                    b += nb
                }

                if (p.lightLeak > 0.005f) {
                    val nx = x * invW
                    val waveArg = (nx + sin(ny * 2.4f + 0.6f) * 0.12f)
                    val leakWave = (1f - (waveArg / 0.45f).coerceIn(0f, 1f))
                    val leakTop = (1f - (ny / 0.75f).coerceIn(0f, 1f)) * 0.55f
                    val strength = leakWave * (0.45f + leakTop) * p.lightLeak * 0.28f
                    r += (0.95f + (0.78f - 0.95f) * ny) * strength
                    g += (0.36f + (0.28f - 0.36f) * ny) * strength
                    b += (0.16f + (0.42f - 0.16f) * ny) * strength
                }

                if (p.vignette > 0.005f) {
                    val dx = x * invW - 0.5f
                    val dist = kotlin.math.sqrt(dx * dx + dy * dy)
                    val vig = ((dist - 0.28f) / 0.64f).coerceIn(0f, 1f)
                    val mult = 1f - vig * p.vignette * 0.58f
                    r *= mult
                    g *= mult
                    b *= mult
                }

                val fr = (or + (r.coerceIn(0f, 1f) - or) * p.intensity).coerceIn(0f, 1f)
                val fg = (og + (g.coerceIn(0f, 1f) - og) * p.intensity).coerceIn(0f, 1f)
                val fb = (ob + (b.coerceIn(0f, 1f) - ob) * p.intensity).coerceIn(0f, 1f)
                pixels[idx] = Color.argb(255, (fr * 255f).toInt(), (fg * 255f).toInt(), (fb * 255f).toInt())
            }
        }

        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(pixels, 0, w, 0, 0, w, h)
        if (OverlayRenderer.hasOverlay(p)) {
            OverlayRenderer.drawOverlay(Canvas(out), w, h, p, timestampMs)
        }
        return out
    }
}
