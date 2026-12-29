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
) : GlEffect {

    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        return AnalogGlShaderProgram(
            effect = this,
            qualityTier = qualityTier,
            timestampMs = timestampMs,
            useHdr = useHdr,
        )
    }

    private class AnalogGlShaderProgram(
        private val effect: Media3AnalogGlEffect,
        private val qualityTier: AdaptiveQualityTier,
        private val timestampMs: Long,
        useHdr: Boolean,
    ) : BaseGlShaderProgram(useHdr, /* inputTexturePoolCapacity= */ 1) {

        private var shaderProgram: ShaderProgram? = null
        private var inputWidth = 1
        private var inputHeight = 1
        private var overlayTextureId = 0
        private var overlayBitmap: Bitmap? = null
        private var lastOverlayKey = ""

        init {
            try {
                shaderProgram = ShaderManager.buildProgram(
                    AnalogShaders.FULLSCREEN_VERTEX_SHADER,
                    AnalogShaders.mainAnalogFragmentShader(isExternalOes = false),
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

        override fun configure(inputWidth: Int, inputHeight: Int): Size {
            this.inputWidth = inputWidth.coerceAtLeast(1)
            this.inputHeight = inputHeight.coerceAtLeast(1)
            return Size(this.inputWidth, this.inputHeight)
        }

        override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
            val program = shaderProgram
                ?: throw VideoFrameProcessingException("Shader program released")
            val params = effect.parameters
            val bypass = effect.bypassOriginal
            val hasOverlay = !bypass && OverlayRenderer.hasOverlay(params)

            if (hasOverlay) {
                val key = "${inputWidth}x${inputHeight}_${params.timestampFormat}_${params.timestampStyle}_${params.customTimestampText}_${params.showRecIndicator}_${params.frameStyle}"
                if (key != lastOverlayKey) {
                    lastOverlayKey = key
                    overlayBitmap = OverlayRenderer.renderOverlayBitmap(
                        width = inputWidth.coerceAtMost(1280),
                        height = ((inputWidth.coerceAtMost(1280).toFloat() / inputWidth) * inputHeight).toInt().coerceAtLeast(16),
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
            )
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        }

        override fun release() {
            super.release()
            overlayBitmap?.recycle()
            overlayBitmap = null
            shaderProgram?.release()
            shaderProgram = null
            if (overlayTextureId != 0) {
                GLES20.glDeleteTextures(1, intArrayOf(overlayTextureId), 0)
                overlayTextureId = 0
            }
        }
    }
}
