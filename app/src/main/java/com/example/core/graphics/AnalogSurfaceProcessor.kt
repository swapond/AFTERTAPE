package com.example.core.graphics

import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLUtils
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.Surface
import androidx.camera.core.CameraEffect
import androidx.camera.core.SurfaceOutput
import androidx.camera.core.SurfaceProcessor
import androidx.camera.core.SurfaceRequest
import com.example.core.model.AdaptiveQualityTier
import com.example.core.model.EffectParameters
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Real-time GPU SurfaceProcessor powering CameraX Preview & VideoCapture via CameraEffect.
 * Uses a dedicated GL thread, reused reduced-resolution bloom/halation FBOs, and atomic
 * EffectParameters updates so slider/preset changes never restart the CameraX session.
 */
class AnalogSurfaceProcessor(
    private val onProcessingError: (String) -> Unit = {},
    private val onFrameTimeMs: (Float) -> Unit = {},
) : SurfaceProcessor {

    private val glThread = HandlerThread("AftertapeGL").apply { start() }
    val glHandler = Handler(glThread.looper)
    val glExecutor: Executor = Executor { command ->
        if (!released.get()) {
            glHandler.post(command)
        }
    }

    private val released = AtomicBoolean(false)

    @Volatile
    private var effectParameters: EffectParameters = EffectParameters()

    @Volatile
    private var bypassOriginal: Boolean = false

    @Volatile
    private var qualityTier: AdaptiveQualityTier = AdaptiveQualityTier.HIGH

    // EGL state (owned strictly by glThread)
    private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglConfig: EGLConfig? = null
    private var placeholderSurface: EGLSurface = EGL14.EGL_NO_SURFACE

    // Active surfaces
    private val outputSurfaces = LinkedHashMap<SurfaceOutput, EGLSurface>()
    private val outputSizes = HashMap<SurfaceOutput, Pair<Int, Int>>()
    private val inputTexIds = HashMap<SurfaceTexture, Int>()
    private var inputTextureId: Int = 0
    private var inputSurfaceTexture: SurfaceTexture? = null
    private var inputSurface: Surface? = null
    private var activeInputCount = 0

    // Shaders & reusable FBOs
    private var mainProgram: ShaderProgram? = null
    private var brightProgram: ShaderProgram? = null
    private var blurProgram: ShaderProgram? = null
    private var upscaleProgram: ShaderProgram? = null
    private var overlayTextureId: Int = 0
    private var overlayBitmapCache: Bitmap? = null
    private var lastOverlayKey: String = ""
    private var lastOverlayMinute: Long = -1L

    private val fboIds = IntArray(2)
    private val fboTexIds = IntArray(2)
    private var fboWidth = 0
    private var fboHeight = 0

    // Lazily allocated per-SurfaceOutput retro internal framebuffers so PREVIEW and VIDEO_CAPTURE
    // never inherit each other's mirroring, crop, or resolution during simulated FPS holds.
    private class RetroTargetState(
        val fboId: IntArray = IntArray(1),
        val texId: IntArray = IntArray(1),
        var width: Int = 0,
        var height: Int = 0,
        var hasHeldFrame: Boolean = false,
        var lastRenderNs: Long = 0L,
    )

    private val retroStates = HashMap<SurfaceOutput, RetroTargetState>()

    private val rawTexMatrix = FloatArray(16)
    private val outputTexMatrix = FloatArray(16)
    private val startTimeNs = System.nanoTime()

    private var frameCount = 0
    private var frameTimeSumMs = 0f

    init {
        glHandler.post { initGlSafely() }
    }

    fun updateParameters(params: EffectParameters) {
        val clamped = params.clamped()
        if (clamped.simulatedQuality != effectParameters.simulatedQuality ||
            clamped.simulatedFps != effectParameters.simulatedFps
        ) {
            glHandler.post {
                retroStates.values.forEach { state ->
                    state.hasHeldFrame = false
                    state.lastRenderNs = 0L
                }
            }
        }
        effectParameters = clamped
    }

    fun setBypassOriginal(bypass: Boolean) {
        bypassOriginal = bypass
    }

    fun setQualityTier(tier: AdaptiveQualityTier) {
        qualityTier = tier
    }

    private fun initGlSafely() {
        runCatching {
            eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            check(eglDisplay != EGL14.EGL_NO_DISPLAY) { "EGL display unavailable" }
            val version = IntArray(2)
            check(EGL14.eglInitialize(eglDisplay, version, 0, version, 1)) { "EGL init failed" }

            val attribListRecordable = intArrayOf(
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGLExt.EGL_RECORDABLE_ANDROID, 1,
                EGL14.EGL_NONE,
            )
            val attribListPlain = intArrayOf(
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_NONE,
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val numConfigs = IntArray(1)
            val chosen = (EGL14.eglChooseConfig(eglDisplay, attribListRecordable, 0, configs, 0, 1, numConfigs, 0) && numConfigs[0] > 0) ||
                (EGL14.eglChooseConfig(eglDisplay, attribListPlain, 0, configs, 0, 1, numConfigs, 0) && numConfigs[0] > 0)
            check(chosen) { "No suitable EGL config available" }
            eglConfig = configs[0]

            val ctxAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE)
            eglContext = EGL14.eglCreateContext(eglDisplay, eglConfig, EGL14.EGL_NO_CONTEXT, ctxAttribs, 0)
            check(eglContext != EGL14.EGL_NO_CONTEXT) { "EGL context creation failed" }

            val pbufAttribs = intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE)
            placeholderSurface = EGL14.eglCreatePbufferSurface(eglDisplay, eglConfig, pbufAttribs, 0)
            check(placeholderSurface != EGL14.EGL_NO_SURFACE) { "EGL pbuffer surface creation failed" }
            EGL14.eglMakeCurrent(eglDisplay, placeholderSurface, placeholderSurface, eglContext)

            mainProgram = ShaderManager.buildProgram(
                AnalogShaders.FULLSCREEN_VERTEX_SHADER,
                AnalogShaders.mainAnalogFragmentShader(isExternalOes = true),
            )
            brightProgram = ShaderManager.buildProgram(
                AnalogShaders.FULLSCREEN_VERTEX_SHADER,
                AnalogShaders.brightPassFragmentShader(isExternalOes = true),
            )
            blurProgram = ShaderManager.buildProgram(
                AnalogShaders.SIMPLE_VERTEX_SHADER,
                AnalogShaders.BLUR_FRAGMENT_SHADER,
            )
            upscaleProgram = ShaderManager.buildProgram(
                AnalogShaders.SIMPLE_VERTEX_SHADER,
                AnalogShaders.UPSCALE_COMPOSITE_FRAGMENT_SHADER,
            )

            val tex = IntArray(1)
            GLES20.glGenTextures(1, tex, 0)
            overlayTextureId = tex[0]
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, overlayTextureId)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)

            GLES20.glGenFramebuffers(2, fboIds, 0)
            GLES20.glGenTextures(2, fboTexIds, 0)
            for (i in 0..1) {
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, fboTexIds[i])
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            }
        }.onFailure { err ->
            Log.e(TAG, "GL initialization error", err)
            onProcessingError(err.message ?: "GPU effect pipeline initialization failed")
        }
    }

    private fun createExternalOesTexture(): Int {
        val tex = IntArray(1)
        GLES20.glGenTextures(1, tex, 0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, tex[0])
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        return tex[0]
    }

    override fun onInputSurface(request: SurfaceRequest) {
        glExecutor.execute {
            if (released.get() || eglContext == EGL14.EGL_NO_CONTEXT) {
                request.willNotProvideSurface()
                return@execute
            }
            if (placeholderSurface != EGL14.EGL_NO_SURFACE) {
                EGL14.eglMakeCurrent(eglDisplay, placeholderSurface, placeholderSurface, eglContext)
            }
            // Detach listener from any prior SurfaceTexture so stale frames don't render;
            // each request owns its own OES texture ID so releases never race across rebinds.
            inputSurfaceTexture?.setOnFrameAvailableListener(null)
            activeInputCount++
            val dedicatedTexId = createExternalOesTexture()
            val surfaceTexture = SurfaceTexture(dedicatedTexId)
            surfaceTexture.setDefaultBufferSize(request.resolution.width, request.resolution.height)
            val surface = Surface(surfaceTexture)
            inputTexIds[surfaceTexture] = dedicatedTexId
            inputTextureId = dedicatedTexId
            surfaceTexture.setOnFrameAvailableListener({ st -> renderFrame(st) }, glHandler)
            inputSurfaceTexture = surfaceTexture
            inputSurface = surface
            request.provideSurface(surface, glExecutor) {
                surfaceTexture.setOnFrameAvailableListener(null)
                runCatching { surface.release() }
                runCatching { surfaceTexture.release() }
                inputTexIds.remove(surfaceTexture)?.let { texId ->
                    if (eglDisplay != EGL14.EGL_NO_DISPLAY && eglContext != EGL14.EGL_NO_CONTEXT && placeholderSurface != EGL14.EGL_NO_SURFACE) {
                        EGL14.eglMakeCurrent(eglDisplay, placeholderSurface, placeholderSurface, eglContext)
                        GLES20.glDeleteTextures(1, intArrayOf(texId), 0)
                    }
                    if (inputTextureId == texId) inputTextureId = 0
                }
                activeInputCount = (activeInputCount - 1).coerceAtLeast(0)
                if (inputSurfaceTexture === surfaceTexture) inputSurfaceTexture = null
                if (inputSurface === surface) inputSurface = null
            }
        }
    }

    override fun onOutputSurface(surfaceOutput: SurfaceOutput) {
        glExecutor.execute {
            if (released.get() || eglContext == EGL14.EGL_NO_CONTEXT) {
                surfaceOutput.close()
                return@execute
            }
            val surface = surfaceOutput.getSurface(glExecutor) {
                // Always unbind any active EGL window surface BEFORE destroying it and closing SurfaceOutput,
                // otherwise BufferQueue frees dequeued buffers and logs unknown buffer errors.
                destroyOutputSurface(surfaceOutput)
                surfaceOutput.close()
            }
            if (!surface.isValid) {
                surfaceOutput.close()
                return@execute
            }
            runCatching {
                val eglSurf = EGL14.eglCreateWindowSurface(
                    eglDisplay,
                    eglConfig,
                    surface,
                    intArrayOf(EGL14.EGL_NONE),
                    0,
                )
                if (eglSurf == null || eglSurf == EGL14.EGL_NO_SURFACE) {
                    surfaceOutput.close()
                    return@execute
                }
                outputSurfaces[surfaceOutput] = eglSurf
                outputSizes[surfaceOutput] = surfaceOutput.size.width to surfaceOutput.size.height
            }.onFailure { err ->
                Log.e(TAG, "Failed to create output EGL surface", err)
                surfaceOutput.close()
            }
        }
    }

    private fun destroyOutputSurface(surfaceOutput: SurfaceOutput) {
        outputSizes.remove(surfaceOutput)
        releaseRetroState(retroStates.remove(surfaceOutput))
        val eglSurf = outputSurfaces.remove(surfaceOutput) ?: return
        if (eglDisplay != EGL14.EGL_NO_DISPLAY && eglContext != EGL14.EGL_NO_CONTEXT && placeholderSurface != EGL14.EGL_NO_SURFACE) {
            if (EGL14.eglGetCurrentSurface(EGL14.EGL_DRAW) == eglSurf ||
                EGL14.eglGetCurrentSurface(EGL14.EGL_READ) == eglSurf
            ) {
                EGL14.eglMakeCurrent(eglDisplay, placeholderSurface, placeholderSurface, eglContext)
            }
        }
        if (eglDisplay != EGL14.EGL_NO_DISPLAY && eglSurf != EGL14.EGL_NO_SURFACE) {
            EGL14.eglDestroySurface(eglDisplay, eglSurf)
        }
    }

    private fun releaseRetroState(state: RetroTargetState?) {
        if (state == null) return
        if (eglDisplay != EGL14.EGL_NO_DISPLAY && eglContext != EGL14.EGL_NO_CONTEXT) {
            if (state.fboId[0] != 0) {
                GLES20.glDeleteFramebuffers(1, state.fboId, 0)
                state.fboId[0] = 0
            }
            if (state.texId[0] != 0) {
                GLES20.glDeleteTextures(1, state.texId, 0)
                state.texId[0] = 0
            }
        }
    }

    private fun ensureBloomFbos(targetW: Int, targetH: Int) {
        if (targetW <= 0 || targetH <= 0) return
        if (targetW == fboWidth && targetH == fboHeight) return
        fboWidth = targetW
        fboHeight = targetH
        for (i in 0..1) {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, fboTexIds[i])
            GLES20.glTexImage2D(
                GLES20.GL_TEXTURE_2D,
                0,
                GLES20.GL_RGBA,
                targetW,
                targetH,
                0,
                GLES20.GL_RGBA,
                GLES20.GL_UNSIGNED_BYTE,
                null,
            )
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fboIds[i])
            GLES20.glFramebufferTexture2D(
                GLES20.GL_FRAMEBUFFER,
                GLES20.GL_COLOR_ATTACHMENT0,
                GLES20.GL_TEXTURE_2D,
                fboTexIds[i],
                0,
            )
        }
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
    }

    private fun ensureRetroFbo(surfaceOutput: SurfaceOutput, targetW: Int, targetH: Int): RetroTargetState {
        val state = retroStates.getOrPut(surfaceOutput) { RetroTargetState() }
        if (targetW <= 0 || targetH <= 0) return state
        if (state.fboId[0] == 0) {
            GLES20.glGenFramebuffers(1, state.fboId, 0)
            GLES20.glGenTextures(1, state.texId, 0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, state.texId[0])
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        }
        if (targetW == state.width && targetH == state.height) return state
        state.width = targetW
        state.height = targetH
        state.hasHeldFrame = false
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, state.texId[0])
        GLES20.glTexImage2D(
            GLES20.GL_TEXTURE_2D,
            0,
            GLES20.GL_RGBA,
            targetW,
            targetH,
            0,
            GLES20.GL_RGBA,
            GLES20.GL_UNSIGNED_BYTE,
            null,
        )
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, state.fboId[0])
        GLES20.glFramebufferTexture2D(
            GLES20.GL_FRAMEBUFFER,
            GLES20.GL_COLOR_ATTACHMENT0,
            GLES20.GL_TEXTURE_2D,
            state.texId[0],
            0,
        )
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        return state
    }

    private fun updateOverlayTextureIfNeeded(outW: Int, outH: Int, params: EffectParameters): Boolean {
        if (!OverlayRenderer.hasOverlay(params) || bypassOriginal) return false
        val currentMinute = System.currentTimeMillis() / 60_000L
        val key = "${outW}x${outH}_${params.timestampFormat}_${params.timestampStyle}_${params.customTimestampText}_${params.showRecIndicator}_${params.frameStyle}"
        if (key != lastOverlayKey || currentMinute != lastOverlayMinute) {
            lastOverlayKey = key
            lastOverlayMinute = currentMinute
            val bmp = OverlayRenderer.renderOverlayBitmap(
                width = outW.coerceAtMost(1280),
                height = ((outW.coerceAtMost(1280).toFloat() / outW.coerceAtLeast(1)) * outH).toInt().coerceAtLeast(16),
                params = params,
                targetBitmap = overlayBitmapCache,
            )
            overlayBitmapCache = bmp
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, overlayTextureId)
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
        }
        return true
    }

    private fun renderFrame(surfaceTexture: SurfaceTexture) {
        if (released.get() || surfaceTexture !== inputSurfaceTexture || inputTextureId == 0) return
        if (eglDisplay == EGL14.EGL_NO_DISPLAY || eglContext == EGL14.EGL_NO_CONTEXT || placeholderSurface == EGL14.EGL_NO_SURFACE) return
        val renderStartNs = System.nanoTime()
        val deadOutputs = mutableListOf<SurfaceOutput>()
        try {
            EGL14.eglMakeCurrent(eglDisplay, placeholderSurface, placeholderSurface, eglContext)
            surfaceTexture.updateTexImage()
            surfaceTexture.getTransformMatrix(rawTexMatrix)

            val main = mainProgram ?: return
            val bright = brightProgram ?: return
            val blur = blurProgram ?: return
            val upscale = upscaleProgram ?: return
            val params = effectParameters
            val tier = qualityTier
            val isEffectOriginal = bypassOriginal || params.isEffectivelyOriginal()
            val timeSec = (renderStartNs - startTimeNs) / 1_000_000_000f

            for ((surfaceOutput, eglSurf) in outputSurfaces.entries.toList()) {
                if (eglSurf == EGL14.EGL_NO_SURFACE) {
                    deadOutputs += surfaceOutput
                    continue
                }
                val (w, h) = outputSizes[surfaceOutput] ?: continue
                if (w <= 0 || h <= 0) continue

                surfaceOutput.updateTransformMatrix(outputTexMatrix, rawTexMatrix)

                // ViewfinderGuideOverlay renders live frame/timestamp guides in Compose on PREVIEW;
                // burn overlays in GL strictly for VIDEO_CAPTURE to prevent double overlapping guides.
                val shouldBurnOverlay = !isEffectOriginal &&
                    (surfaceOutput.targets and CameraEffect.VIDEO_CAPTURE) != 0

                val useRetroFbo = !isEffectOriginal &&
                    (params.simulatedQuality.isSimulatedLowRes || params.simulatedFps > 0)

                if (useRetroFbo) {
                    val (simW, simH) = if (params.simulatedQuality.isSimulatedLowRes) {
                        params.simulatedQuality.computeInternalSize(w, h)
                    } else {
                        val s = tier.previewScale.coerceIn(0.5f, 1.0f)
                        (((w * s).toInt() + 1) and 1.inv()).coerceAtLeast(64) to
                            (((h * s).toInt() + 1) and 1.inv()).coerceAtLeast(64)
                    }
                    val retroState = ensureRetroFbo(surfaceOutput, simW, simH)

                    val minIntervalNs = if (params.simulatedFps > 0) 1_000_000_000L / params.simulatedFps else 0L
                    val shouldUpdate = !retroState.hasHeldFrame ||
                        minIntervalNs == 0L ||
                        (renderStartNs - retroState.lastRenderNs) >= minIntervalNs

                    if (shouldUpdate) {
                        retroState.lastRenderNs = renderStartNs
                        retroState.hasHeldFrame = true
                        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, retroState.fboId[0])
                        GLES20.glViewport(0, 0, simW, simH)
                        main.use()
                        ShaderManager.bindQuad(main)
                        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
                        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, inputTextureId)
                        GLES20.glUniform1i(main.uniformLocation("uTexture"), 0)
                        GLES20.glUniformMatrix4fv(main.uniformLocation("uTexMatrix"), 1, false, outputTexMatrix, 0)
                        ShaderManager.uploadEffectUniforms(
                            program = main,
                            params = params,
                            timeSeconds = timeSec,
                            texelW = 1f / simW.coerceAtLeast(1),
                            texelH = 1f / simH.coerceAtLeast(1),
                            bypass = false,
                            useBloomTex = false,
                            useOverlayTex = false,
                            qualityTier = tier,
                            topDownOutput = false,
                            simulatedWidth = simW.toFloat(),
                            simulatedHeight = simH.toFloat(),
                        )
                        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
                        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
                    }

                    if (!EGL14.eglMakeCurrent(eglDisplay, eglSurf, eglSurf, eglContext)) {
                        deadOutputs += surfaceOutput
                        continue
                    }
                    GLES20.glViewport(0, 0, w, h)
                    val useOverlay = shouldBurnOverlay && updateOverlayTextureIfNeeded(w, h, params)
                    upscale.use()
                    ShaderManager.bindQuad(upscale)
                    GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
                    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, retroState.texId[0])
                    GLES20.glUniform1i(upscale.uniformLocation("uTexture"), 0)
                    GLES20.glActiveTexture(GLES20.GL_TEXTURE2)
                    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, overlayTextureId)
                    GLES20.glUniform1i(upscale.uniformLocation("uOverlayTexture"), 2)
                    GLES20.glUniform1f(upscale.uniformLocation("uUseOverlayTex"), if (useOverlay) 1f else 0f)
                    GLES20.glUniform1f(upscale.uniformLocation("uTopDownOutput"), 0f)
                    GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
                    EGLExt.eglPresentationTimeANDROID(eglDisplay, eglSurf, surfaceTexture.timestamp)
                    if (!EGL14.eglSwapBuffers(eglDisplay, eglSurf)) {
                        deadOutputs += surfaceOutput
                    }
                    continue
                }

                val useBloom = !isEffectOriginal &&
                    tier != AdaptiveQualityTier.COMPATIBILITY &&
                    (params.bloom > 0.04f || params.halation > 0.04f) &&
                    params.intensity > 0.01f

                if (useBloom) {
                    val bw = (w * tier.bloomScale).toInt().coerceIn(64, 512)
                    val bh = (h * tier.bloomScale).toInt().coerceIn(64, 512)
                    ensureBloomFbos(bw, bh)

                    // Bright-pass extract into FBO 0
                    GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fboIds[0])
                    GLES20.glViewport(0, 0, bw, bh)
                    bright.use()
                    ShaderManager.bindQuad(bright)
                    GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
                    GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, inputTextureId)
                    GLES20.glUniform1i(bright.uniformLocation("uTexture"), 0)
                    GLES20.glUniformMatrix4fv(bright.uniformLocation("uTexMatrix"), 1, false, outputTexMatrix, 0)
                    GLES20.glUniform1f(bright.uniformLocation("uThreshold"), 0.56f)
                    GLES20.glUniform1f(bright.uniformLocation("uHalationThreshold"), 0.72f)
                    GLES20.glUniform1f(bright.uniformLocation("uBloomStrength"), params.bloom * 0.65f)
                    GLES20.glUniform1f(
                        bright.uniformLocation("uHalationStrength"),
                        if (tier.enableSecondaryHalation) params.halation * 0.62f else 0f,
                    )
                    GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

                    // Horizontal blur FBO 0 -> FBO 1
                    GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fboIds[1])
                    blur.use()
                    ShaderManager.bindQuad(blur)
                    GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
                    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, fboTexIds[0])
                    GLES20.glUniform1i(blur.uniformLocation("uTexture"), 0)
                    GLES20.glUniform2f(blur.uniformLocation("uDirection"), 1.6f / bw, 0f)
                    GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

                    // Vertical blur FBO 1 -> FBO 0
                    GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fboIds[0])
                    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, fboTexIds[1])
                    GLES20.glUniform2f(blur.uniformLocation("uDirection"), 0f, 1.6f / bh)
                    GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

                    GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
                }

                if (!EGL14.eglMakeCurrent(eglDisplay, eglSurf, eglSurf, eglContext)) {
                    deadOutputs += surfaceOutput
                    continue
                }
                GLES20.glViewport(0, 0, w, h)

                val useOverlay = shouldBurnOverlay && updateOverlayTextureIfNeeded(w, h, params)

                main.use()
                ShaderManager.bindQuad(main)
                GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
                GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, inputTextureId)
                GLES20.glUniform1i(main.uniformLocation("uTexture"), 0)

                GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, fboTexIds[0])
                GLES20.glUniform1i(main.uniformLocation("uBloomTexture"), 1)

                GLES20.glActiveTexture(GLES20.GL_TEXTURE2)
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, overlayTextureId)
                GLES20.glUniform1i(main.uniformLocation("uOverlayTexture"), 2)

                GLES20.glUniformMatrix4fv(main.uniformLocation("uTexMatrix"), 1, false, outputTexMatrix, 0)
                ShaderManager.uploadEffectUniforms(
                    program = main,
                    params = params,
                    timeSeconds = timeSec,
                    texelW = 1f / w.coerceAtLeast(1),
                    texelH = 1f / h.coerceAtLeast(1),
                    bypass = isEffectOriginal,
                    useBloomTex = useBloom,
                    useOverlayTex = useOverlay,
                    qualityTier = tier,
                    topDownOutput = false,
                )
                GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
                EGLExt.eglPresentationTimeANDROID(eglDisplay, eglSurf, surfaceTexture.timestamp)
                if (!EGL14.eglSwapBuffers(eglDisplay, eglSurf)) {
                    deadOutputs += surfaceOutput
                }
            }

            // Report batched frame time to PerformanceManager (single source of truth with hysteresis)
            val elapsedMs = (System.nanoTime() - renderStartNs) / 1_000_000f
            frameCount++
            frameTimeSumMs += elapsedMs
            if (frameCount >= 5) {
                onFrameTimeMs(frameTimeSumMs / frameCount)
                frameCount = 0
                frameTimeSumMs = 0f
            }
        } catch (err: Throwable) {
            Log.e(TAG, "Frame render error", err)
        } finally {
            // Never leave an output window EGLSurface current between frames.
            if (eglDisplay != EGL14.EGL_NO_DISPLAY && eglContext != EGL14.EGL_NO_CONTEXT && placeholderSurface != EGL14.EGL_NO_SURFACE) {
                EGL14.eglMakeCurrent(eglDisplay, placeholderSurface, placeholderSurface, eglContext)
            }
            deadOutputs.forEach { destroyOutputSurface(it) }
        }
    }

    fun release() {
        if (!released.compareAndSet(false, true)) return
        glHandler.post {
            inputSurfaceTexture?.setOnFrameAvailableListener(null)
            if (eglDisplay != EGL14.EGL_NO_DISPLAY && eglContext != EGL14.EGL_NO_CONTEXT && placeholderSurface != EGL14.EGL_NO_SURFACE) {
                EGL14.eglMakeCurrent(eglDisplay, placeholderSurface, placeholderSurface, eglContext)
            }
            outputSurfaces.keys.toList().forEach { destroyOutputSurface(it) }
            outputSurfaces.clear()
            outputSizes.clear()
            runCatching { inputSurface?.release() }
            runCatching { inputSurfaceTexture?.release() }
            inputSurface = null
            inputSurfaceTexture = null
            overlayBitmapCache?.recycle()
            overlayBitmapCache = null
            mainProgram?.release()
            brightProgram?.release()
            blurProgram?.release()
            upscaleProgram?.release()
            if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
                GLES20.glDeleteFramebuffers(2, fboIds, 0)
                GLES20.glDeleteTextures(2, fboTexIds, 0)
                retroStates.values.forEach { releaseRetroState(it) }
                retroStates.clear()
                if (overlayTextureId != 0) GLES20.glDeleteTextures(1, intArrayOf(overlayTextureId), 0)
                inputTexIds.values.forEach { texId ->
                    if (texId != 0) GLES20.glDeleteTextures(1, intArrayOf(texId), 0)
                }
                inputTexIds.clear()
                EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                if (placeholderSurface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(eglDisplay, placeholderSurface)
                if (eglContext != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(eglDisplay, eglContext)
                EGL14.eglTerminate(eglDisplay)
            }
            eglDisplay = EGL14.EGL_NO_DISPLAY
            eglContext = EGL14.EGL_NO_CONTEXT
            glThread.quitSafely()
        }
    }

    companion object {
        private const val TAG = "AnalogSurfaceProcessor"
    }
}
