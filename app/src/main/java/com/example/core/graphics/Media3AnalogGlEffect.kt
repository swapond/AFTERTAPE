package com.example.core.graphics

import android.content.Context
import android.graphics.Bitmap
import android.opengl.GLES20
import android.opengl.GLUtils
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import com.example.core.model.AdaptiveQualityTier
import com.example.core.model.EffectParameters

/**
 * Media3 GlEffect wrapping AFTERTAPE's shared GLSL analog shader pipeline so
 * ExoPlayer video preview and Media3 Transformer export match the live camera.
 */
@UnstableApi
class Media3AnalogGlEffect(
    @Volatile var parameters: EffectParameters,
    @Volatile var bypassOriginal: Boolean = false,
    private val qualityTier: AdaptiveQualityTier = AdaptiveQualityTier.BALANCED,
    private val timestampMs: Long = System.currentTimeMillis(),
    private val targetWidth: Int = 0,
    private val targetHeight: Int = 0,
) : GlEffect {

    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        return AnalogGlShaderProgram(
            effect = this,
            qualityTier = qualityTier,
            timestampMs = timestampMs,
            targetWidth = targetWidth,
            targetHeight = targetHeight,
            useHdr = useHdr,
        )
    }

    private class AnalogGlShaderProgram(
        private val effect: Media3AnalogGlEffect,
        private val qualityTier: AdaptiveQualityTier,
        private val timestampMs: Long,
        private val targetWidth: Int,
        private val targetHeight: Int,
        useHdr: Boolean,
    ) : BaseGlShaderProgram(useHdr, /* inputTexturePoolCapacity= */ 1) {

        private var shaderProgram: ShaderProgram? = null
        private var upscaleProgram: ShaderProgram? = null
        private var inputWidth = 1
        private var inputHeight = 1
        private var outputWidth = 1
        private var outputHeight = 1
        private var overlayTextureId = 0
        private var overlayBitmap: Bitmap? = null
        private var lastOverlayKey = ""

        // Lazy reusable retro internal framebuffer
        private val retroFboId = IntArray(1)
        private val retroFboTexId = IntArray(1)
        private var retroFboW = 0
        private var retroFboH = 0
        private var lastSimulatedPtsUs = Long.MIN_VALUE
        private var hasHeldFrame = false
        private val prevFbo = IntArray(1)

        init {
            try {
                shaderProgram = ShaderManager.buildProgram(
                    AnalogShaders.FULLSCREEN_VERTEX_SHADER,
                    AnalogShaders.mainAnalogFragmentShader(isExternalOes = false),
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
            } catch (t: Throwable) {
                throw VideoFrameProcessingException("Unable to compile AFTERTAPE video shader", t)
            }
        }

        private fun ensureRetroFbo(w: Int, h: Int) {
            if (retroFboId[0] == 0) {
                GLES20.glGenFramebuffers(1, retroFboId, 0)
                GLES20.glGenTextures(1, retroFboTexId, 0)
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, retroFboTexId[0])
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            }
            if (w == retroFboW && h == retroFboH) return
            retroFboW = w
            retroFboH = h
            hasHeldFrame = false
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, retroFboTexId[0])
            GLES20.glTexImage2D(
                GLES20.GL_TEXTURE_2D,
                0,
                GLES20.GL_RGBA,
                w,
                h,
                0,
                GLES20.GL_RGBA,
                GLES20.GL_UNSIGNED_BYTE,
                null,
            )
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, retroFboId[0])
            GLES20.glFramebufferTexture2D(
                GLES20.GL_FRAMEBUFFER,
                GLES20.GL_COLOR_ATTACHMENT0,
                GLES20.GL_TEXTURE_2D,
                retroFboTexId[0],
                0,
            )
        }

        override fun configure(inputWidth: Int, inputHeight: Int): Size {
            this.inputWidth = inputWidth.coerceAtLeast(1)
            this.inputHeight = inputHeight.coerceAtLeast(1)
            this.outputWidth = if (targetWidth > 0) ((targetWidth + 1) and 1.inv()).coerceAtLeast(64) else this.inputWidth
            this.outputHeight = if (targetHeight > 0) ((targetHeight + 1) and 1.inv()).coerceAtLeast(64) else this.inputHeight
            return Size(this.outputWidth, this.outputHeight)
        }

        override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
            val program = shaderProgram
                ?: throw VideoFrameProcessingException("Shader program released")
            val upscale = upscaleProgram
                ?: throw VideoFrameProcessingException("Upscale program released")
            val params = effect.parameters
            val bypass = effect.bypassOriginal || params.isEffectivelyOriginal()
            val hasOverlay = !bypass && OverlayRenderer.hasOverlay(params)

            if (hasOverlay) {
                val key = "${outputWidth}x${outputHeight}_${params.timestampFormat}_${params.timestampStyle}_${params.customTimestampText}_${params.showRecIndicator}_${params.frameStyle}"
                if (key != lastOverlayKey) {
                    lastOverlayKey = key
                    overlayBitmap = OverlayRenderer.renderOverlayBitmap(
                        width = outputWidth.coerceAtMost(1280),
                        height = ((outputWidth.coerceAtMost(1280).toFloat() / outputWidth) * outputHeight).toInt().coerceAtLeast(16),
                        params = params,
                        timestampMs = timestampMs,
                        targetBitmap = overlayBitmap,
                    )
                    overlayBitmap?.let { bmp ->
                        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, overlayTextureId)
                        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
                    }
                }
            }

            val useRetroFbo = !bypass && (params.simulatedQuality.isSimulatedLowRes || params.simulatedFps > 0)
            if (useRetroFbo) {
                GLES20.glGetIntegerv(GLES20.GL_FRAMEBUFFER_BINDING, prevFbo, 0)
                val (simW, simH) = if (params.simulatedQuality.isSimulatedLowRes) {
                    params.simulatedQuality.computeInternalSize(outputWidth, outputHeight)
                } else {
                    outputWidth to outputHeight
                }
                ensureRetroFbo(simW, simH)

                val minIntervalUs = if (params.simulatedFps > 0) 1_000_000L / params.simulatedFps else 0L
                val shouldUpdateFrame = !hasHeldFrame ||
                    minIntervalUs == 0L ||
                    presentationTimeUs < lastSimulatedPtsUs ||
                    (presentationTimeUs - lastSimulatedPtsUs) >= minIntervalUs

                if (shouldUpdateFrame) {
                    lastSimulatedPtsUs = presentationTimeUs
                    hasHeldFrame = true
                    GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, retroFboId[0])
                    GLES20.glViewport(0, 0, simW, simH)
                    program.use()
                    ShaderManager.bindQuad(program)
                    GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
                    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, inputTexId)
                    GLES20.glUniform1i(program.uniformLocation("uTexture"), 0)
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
                        timeSeconds = (presentationTimeUs / 1_000_000f),
                        texelW = 1f / simW,
                        texelH = 1f / simH,
                        bypass = false,
                        useBloomTex = false,
                        useOverlayTex = false,
                        qualityTier = qualityTier,
                        topDownOutput = false,
                        simulatedWidth = simW.toFloat(),
                        simulatedHeight = simH.toFloat(),
                    )
                    GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
                }

                // Restore Media3 output FBO and bilinearly upscale + composite crisp overlay post-scale
                GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, prevFbo[0])
                GLES20.glViewport(0, 0, outputWidth, outputHeight)
                upscale.use()
                ShaderManager.bindQuad(upscale)
                GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, retroFboTexId[0])
                GLES20.glUniform1i(upscale.uniformLocation("uTexture"), 0)
                GLES20.glActiveTexture(GLES20.GL_TEXTURE2)
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, overlayTextureId)
                GLES20.glUniform1i(upscale.uniformLocation("uOverlayTexture"), 2)
                GLES20.glUniform1f(upscale.uniformLocation("uUseOverlayTex"), if (hasOverlay) 1f else 0f)
                GLES20.glUniform1f(upscale.uniformLocation("uTopDownOutput"), 0f)
                GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
                return
            }

            GLES20.glViewport(0, 0, outputWidth, outputHeight)
            program.use()
            ShaderManager.bindQuad(program)

            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, inputTexId)
            GLES20.glUniform1i(program.uniformLocation("uTexture"), 0)

            GLES20.glActiveTexture(GLES20.GL_TEXTURE2)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, overlayTextureId)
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
                timeSeconds = (presentationTimeUs / 1_000_000f),
                texelW = 1f / inputWidth,
                texelH = 1f / inputHeight,
                bypass = bypass,
                useBloomTex = false,
                useOverlayTex = hasOverlay,
                qualityTier = qualityTier,
                topDownOutput = false,
            )
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        }

        override fun release() {
            super.release()
            overlayBitmap?.recycle()
            overlayBitmap = null
            shaderProgram?.release()
            shaderProgram = null
            upscaleProgram?.release()
            upscaleProgram = null
            if (retroFboId[0] != 0) {
                GLES20.glDeleteFramebuffers(1, retroFboId, 0)
                retroFboId[0] = 0
            }
            if (retroFboTexId[0] != 0) {
                GLES20.glDeleteTextures(1, retroFboTexId, 0)
                retroFboTexId[0] = 0
            }
            if (overlayTextureId != 0) {
                GLES20.glDeleteTextures(1, intArrayOf(overlayTextureId), 0)
                overlayTextureId = 0
            }
        }
    }
}
