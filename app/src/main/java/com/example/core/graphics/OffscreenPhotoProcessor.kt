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
import com.example.core.util.AspectRatioMath
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

/**
 * Full-resolution still-image analog processor using the exact same GLSL shaders
 * and OverlayRenderer as the live CameraX pipeline via an offscreen EGL pbuffer.
 * Includes a faithful software fallback if an environment cannot allocate EGL pbuffers.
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

        if (params.isEffectivelyOriginal()) {
            return@withContext cropped
        }

        val gpuResult = runCatching {
            renderWithEgl(cropped, params, timestampMs, qualityTier)
        }.onFailure { err ->
            Log.w(TAG, "Offscreen EGL unavailable, falling back to software analog render", err)
        }.getOrNull()

        val result = gpuResult ?: renderSoftwareFallback(cropped, params, timestampMs)
        if (oriented !== source && oriented !== cropped) oriented.recycle()
        if (cropped !== source && cropped !== result) cropped.recycle()
        result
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
    ): Bitmap {
        val w = input.width
        val h = input.height
        val eglDisplay: EGLDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        check(eglDisplay != EGL14.EGL_NO_DISPLAY) { "No EGL display" }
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
            EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)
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
                flipOverlayY = false,
            )
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

            val buffer = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder())
            GLES20.glReadPixels(0, 0, w, h, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, buffer)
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
     * Faithful CPU fallback implementing the same color, fade, contrast, grain,
     * vignette, and overlay burn-in math when an offscreen EGL context is unavailable.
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

                val gluma = 0.29f * r + 0.57f * g + 0.14f * b
                r = gluma + (r - gluma) * satFactor
                g = gluma + (g - gluma) * satFactor
                b = gluma + (b - gluma) * satFactor

                if (p.monochrome > 0.001f) {
                    val s = (0.32f * r + 0.56f * g + 0.12f * b).coerceIn(0f, 1f)
                    r = r + (s * 1.01f - r) * p.monochrome
                    g = g + (s - g) * p.monochrome
                    b = b + (s * 0.975f - b) * p.monochrome
                }

                if (p.grainAmount > 0.001f) {
                    val gVal = (rng.nextFloat() - 0.5f) * p.grainAmount * 0.13f *
                        (1f - abs(gluma * 2f - 1f) * 0.65f)
                    r += gVal
                    g += gVal
                    b += gVal
                }

                if (p.vignette > 0.001f) {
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
