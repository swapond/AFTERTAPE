package com.example.core.graphics

import android.opengl.GLES20
import android.util.Log
import com.example.core.model.AdaptiveQualityTier
import com.example.core.model.EffectParameters
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

class ShaderProgram(
    val programId: Int,
) {
    private val uniformCache = HashMap<String, Int>()
    private val attribCache = HashMap<String, Int>()

    fun uniformLocation(name: String): Int =
        uniformCache.getOrPut(name) { GLES20.glGetUniformLocation(programId, name) }

    fun attribLocation(name: String): Int =
        attribCache.getOrPut(name) { GLES20.glGetAttribLocation(programId, name) }

    fun use() {
        GLES20.glUseProgram(programId)
    }

    fun release() {
        if (programId != 0) {
            GLES20.glDeleteProgram(programId)
        }
    }
}

object ShaderManager {
    private const val TAG = "AftertapeShader"

    private val QUAD_VERTICES = floatArrayOf(
        -1f, -1f,
        1f, -1f,
        -1f, 1f,
        1f, 1f,
    )

    private val QUAD_TEX_COORDS = floatArrayOf(
        0f, 0f,
        1f, 0f,
        0f, 1f,
        1f, 1f,
    )

    val vertexBuffer: FloatBuffer = ByteBuffer.allocateDirect(QUAD_VERTICES.size * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .apply {
            put(QUAD_VERTICES)
            position(0)
        }

    val texCoordBuffer: FloatBuffer = ByteBuffer.allocateDirect(QUAD_TEX_COORDS.size * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .apply {
            put(QUAD_TEX_COORDS)
            position(0)
        }

    val identityMatrix: FloatArray = floatArrayOf(
        1f, 0f, 0f, 0f,
        0f, 1f, 0f, 0f,
        0f, 0f, 1f, 0f,
        0f, 0f, 0f, 1f,
    )

    fun buildProgram(vertexSource: String, fragmentSource: String): ShaderProgram {
        val vertexShader = compileShader(GLES20.GL_VERTEX_SHADER, vertexSource)
        val fragmentShader = compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentSource)
        val program = GLES20.glCreateProgram()
        check(program != 0) { "glCreateProgram returned 0" }
        GLES20.glAttachShader(program, vertexShader)
        GLES20.glAttachShader(program, fragmentShader)
        GLES20.glLinkProgram(program)
        val linkStatus = IntArray(1)
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, linkStatus, 0)
        GLES20.glDeleteShader(vertexShader)
        GLES20.glDeleteShader(fragmentShader)
        if (linkStatus[0] == 0) {
            val info = GLES20.glGetProgramInfoLog(program)
            GLES20.glDeleteProgram(program)
            Log.e(TAG, "Shader link failed: $info")
            error("Shader link failed: $info")
        }
        return ShaderProgram(program)
    }

    private fun compileShader(type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        check(shader != 0) { "glCreateShader returned 0 for type $type" }
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)
        val compileStatus = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, compileStatus, 0)
        if (compileStatus[0] == 0) {
            val info = GLES20.glGetShaderInfoLog(shader)
            GLES20.glDeleteShader(shader)
            Log.e(TAG, "Shader compile failed (type=$type): $info")
            error("Shader compile failed: $info")
        }
        return shader
    }

    fun bindQuad(program: ShaderProgram) {
        val posLoc = program.attribLocation("aPosition")
        val tcLoc = program.attribLocation("aTexCoord")
        GLES20.glEnableVertexAttribArray(posLoc)
        GLES20.glVertexAttribPointer(posLoc, 2, GLES20.GL_FLOAT, false, 0, vertexBuffer)
        GLES20.glEnableVertexAttribArray(tcLoc)
        GLES20.glVertexAttribPointer(tcLoc, 2, GLES20.GL_FLOAT, false, 0, texCoordBuffer)
    }

    fun uploadEffectUniforms(
        program: ShaderProgram,
        params: EffectParameters,
        timeSeconds: Float,
        texelW: Float,
        texelH: Float,
        bypass: Boolean,
        useBloomTex: Boolean,
        useOverlayTex: Boolean,
        qualityTier: AdaptiveQualityTier,
        topDownOutput: Boolean = false,
        simulatedWidth: Float = 0f,
        simulatedHeight: Float = 0f,
    ) {
        val p = params.clamped()
        GLES20.glUniform2f(program.uniformLocation("uTexelSize"), texelW, texelH)
        GLES20.glUniform1f(program.uniformLocation("uTime"), timeSeconds)
        GLES20.glUniform1f(program.uniformLocation("uBypass"), if (bypass) 1f else 0f)
        GLES20.glUniform1f(program.uniformLocation("uUseBloomTex"), if (useBloomTex) 1f else 0f)
        GLES20.glUniform1f(program.uniformLocation("uUseOverlayTex"), if (useOverlayTex) 1f else 0f)
        GLES20.glUniform1f(program.uniformLocation("uTopDownOutput"), if (topDownOutput) 1f else 0f)
        GLES20.glUniform1f(program.uniformLocation("uIntensity"), p.intensity)
        GLES20.glUniform1f(program.uniformLocation("uFade"), p.fade)
        GLES20.glUniform1f(program.uniformLocation("uContrast"), p.contrast)
        GLES20.glUniform1f(program.uniformLocation("uSaturation"), p.saturation)
        GLES20.glUniform1f(program.uniformLocation("uTemperature"), p.temperature)
        GLES20.glUniform1f(program.uniformLocation("uTint"), p.tint)
        GLES20.glUniform3f(program.uniformLocation("uShadowCast"), p.shadowCastR, p.shadowCastG, p.shadowCastB)
        GLES20.glUniform1f(program.uniformLocation("uHighlightWarmth"), p.highlightWarmth)
        GLES20.glUniform1f(program.uniformLocation("uMonochrome"), p.monochrome)
        GLES20.glUniform1f(program.uniformLocation("uGrainAmount"), p.grainAmount)
        GLES20.glUniform1f(program.uniformLocation("uGrainSize"), p.grainSize)
        GLES20.glUniform1f(program.uniformLocation("uAnalogNoise"), p.analogNoise)
        GLES20.glUniform1f(program.uniformLocation("uBloom"), p.bloom)
        GLES20.glUniform1f(program.uniformLocation("uHalation"), p.halation)
        GLES20.glUniform1f(program.uniformLocation("uSoftness"), p.softness)
        GLES20.glUniform1f(program.uniformLocation("uVignette"), p.vignette)
        GLES20.glUniform1f(program.uniformLocation("uChromaticAberration"), p.chromaticAberration)
        GLES20.glUniform1f(program.uniformLocation("uTapeDistortion"), p.tapeDistortion)
        GLES20.glUniform1f(program.uniformLocation("uFlicker"), p.flicker)
        GLES20.glUniform1f(program.uniformLocation("uLightLeak"), p.lightLeak)
        GLES20.glUniform2f(program.uniformLocation("uSimulatedRes"), simulatedWidth, simulatedHeight)
        GLES20.glUniform1f(program.uniformLocation("uJpegArtifacts"), p.jpegArtifacts)
        GLES20.glUniform1f(program.uniformLocation("uColorBanding"), p.colorBanding)
        GLES20.glUniform1f(program.uniformLocation("uOversharpen"), p.oversharpen)
        GLES20.glUniform1f(program.uniformLocation("uChromaBleed"), p.chromaBleed)
        GLES20.glUniform1f(program.uniformLocation("uPurpleFringing"), p.purpleFringing)
        GLES20.glUniform1f(program.uniformLocation("uLowLightNoise"), p.lowLightNoise)
        val qVal = when (qualityTier) {
            AdaptiveQualityTier.HIGH -> 1.0f
            AdaptiveQualityTier.BALANCED -> 0.5f
            AdaptiveQualityTier.COMPATIBILITY -> 0.0f
        }
        GLES20.glUniform1f(program.uniformLocation("uQualityMode"), qVal)
    }
}
